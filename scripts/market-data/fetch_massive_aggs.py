#!/usr/bin/env python3
"""Fetch Massive historical aggregate bars for a ticker and UTC time window.

Operator tool: raw, faithful capture. No dedup, normalization, or calendar
reconciliation happens here — that is the platform's job (TP-M1.2). The
output is raw provider data: never commit it. The default output directory
``data/massive-fetch/`` is gitignored for that reason.

Credentials come from an owner-only env file (``--env-file``; mode 0600 and
owner-only, enforced by the shared ``tp_m1_probe.load_api_key``) or from the
``MASSIVE_API_KEY`` environment variable. The key is sent only as a Bearer
header and is never printed.

The window is ``[start, end)`` in UTC. ``--start``/``--end`` accept a date
(``2026-11-24`` means UTC midnight) or an offset-bearing ISO-8601 datetime
(``2026-11-24T14:00:00Z`` or ``2026-11-24T09:00:00-05:00``). Naive datetimes
are rejected: the window must be explicit.

Continuation pages follow ``next_url`` only to the same origin under
``/futures/v1/`` (no redirects, credential-named query parameters dropped).
The default ``--page-delay`` of 15 seconds honors the platform's ~4-requests-
per-minute contract with the provider; lower it only knowingly.

Examples (run from the repository root):

  python3 scripts/market-data/fetch_massive_aggs.py \
      --ticker MNQZ6 --start 2026-11-24 --end 2026-11-25 \
      --env-file /tmp/opencode/massive.env

  python3 scripts/market-data/fetch_massive_aggs.py \
      --ticker ESZ6 --start 2026-11-02T14:00:00Z --end 2026-11-03T21:00:00Z \
      --format csv --out /tmp/opencode/esz6-nov.csv --env-file /tmp/opencode/massive.env
"""

from __future__ import annotations

import argparse
import csv
import hashlib
import json
import re
import sys
import time
from datetime import datetime, timezone
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.parse import parse_qsl, urlencode, urlsplit, urlunsplit
from urllib.request import Request, build_opener

sys.path.insert(0, str(Path(__file__).resolve().parent))
from tp_m1_probe import NoRedirect, VerificationError, load_api_key  # noqa: E402

ORIGIN = "https://api.massive.com"
API_PATH_PREFIX = "/futures/v1/"
TICKER_PATTERN = re.compile(r"[A-Za-z0-9._-]+")
DATE_ONLY_PATTERN = re.compile(r"^\d{4}-\d{2}-\d{2}$")
CREDENTIAL_QUERY_KEYS = {"apikey", "api_key", "key", "token", "secret"}
DEFAULT_OUTPUT_DIR = Path("data") / "massive-fetch"
FORMAT_EXTENSIONS = {"jsonl": ".jsonl", "csv": ".csv", "json": ".json"}


def parse_ticker(value: str) -> str:
    if not TICKER_PATTERN.fullmatch(value) or value in {".", ".."}:
        raise VerificationError(f"invalid ticker: {value!r}")
    return value


def parse_window(value: str, field: str) -> datetime:
    """Parse a date (UTC midnight) or offset-bearing datetime into aware UTC."""
    if DATE_ONLY_PATTERN.match(value):
        parsed = datetime.strptime(value, "%Y-%m-%d").replace(tzinfo=timezone.utc)
    else:
        try:
            parsed = datetime.fromisoformat(value.replace("Z", "+00:00"))
        except ValueError:
            raise VerificationError(
                f"{field} must be a date (YYYY-MM-DD) or ISO-8601 datetime: {value!r}"
            ) from None
        if parsed.tzinfo is None:
            raise VerificationError(
                f"{field} must carry an offset (Z or +/-HH:MM): {value!r}"
            )
    return parsed.astimezone(timezone.utc)


def to_epoch_nanos(moment: datetime) -> int:
    """Exact epoch nanoseconds for an aware datetime (second-aligned edges)."""
    seconds = int(moment.timestamp())
    return seconds * 1_000_000_000 + moment.microsecond * 1_000


def build_first_url(ticker: str, start: int, end: int, resolution: str, limit: int) -> str:
    query = urlencode(
        [
            ("resolution", resolution),
            ("window_start.gte", start),
            ("window_start.lt", end),
            ("sort", "window_start.asc"),
            ("limit", limit),
        ]
    )
    return f"{ORIGIN}{API_PATH_PREFIX}aggs/{ticker}?{query}"


def validate_continuation(url: str) -> str:
    """Restrict a next_url to the Massive market-data API; drop credential params."""
    try:
        parsed = urlsplit(url)
    except ValueError:
        raise VerificationError("continuation URL is malformed") from None
    if parsed.scheme != "https" or parsed.netloc != "api.massive.com":
        raise VerificationError("continuation URL is not the Massive origin")
    if not parsed.path.startswith(API_PATH_PREFIX):
        raise VerificationError("continuation URL leaves the market-data API")
    if parsed.fragment or parsed.username or parsed.password:
        raise VerificationError("continuation URL carries userinfo or a fragment")
    kept = [
        (key, value)
        for key, value in parse_qsl(parsed.query, keep_blank_values=True)
        if key.lower() not in CREDENTIAL_QUERY_KEYS
    ]
    return urlunsplit((parsed.scheme, parsed.netloc, parsed.path, urlencode(kept), ""))


def fetch_page(url: str, api_key: str, opener, timeout: float, max_bytes: int) -> dict:
    request = Request(
        url, headers={"Authorization": f"Bearer {api_key}", "Accept": "application/json"}
    )
    try:
        with opener.open(request, timeout=timeout) as response:
            data = response.read(max_bytes + 1)
        if len(data) > max_bytes:
            raise VerificationError("Massive response exceeds the size limit")
        envelope = json.loads(data)
    except HTTPError as error:
        if error.code == 410:
            raise VerificationError("Massive cursor expired: HTTP 410") from None
        raise VerificationError(f"Massive request failed: HTTP {error.code}") from None
    except (URLError, OSError, ValueError):
        raise VerificationError("Massive request failed or returned invalid JSON") from None
    if not isinstance(envelope, dict) or envelope.get("status") != "OK":
        raise VerificationError("Massive response is not an OK object")
    rows = envelope.get("results")
    if not isinstance(rows, list) or not all(isinstance(row, dict) for row in rows):
        raise VerificationError("Massive results must be an array of objects")
    return envelope


def fetch_all(
    first_url: str,
    api_key: str,
    *,
    timeout: float,
    max_bytes: int,
    page_delay: float,
    max_pages: int,
    progress,
) -> list[dict]:
    opener = build_opener(NoRedirect())
    rows: list[dict] = []
    url = first_url
    previous_url = None
    for page in range(1, max_pages + 1):
        envelope = fetch_page(url, api_key, opener, timeout, max_bytes)
        page_rows = envelope["results"]
        rows.extend(page_rows)
        progress(f"page {page}: +{len(page_rows)} bars (total {len(rows)})")
        next_url = envelope.get("next_url")
        if next_url is None:
            return rows
        candidate = validate_continuation(str(next_url))
        if candidate == previous_url:
            raise VerificationError("continuation repeated the same URL; stopping")
        previous_url = url
        if page_delay > 0:
            time.sleep(page_delay)
        url = candidate
    raise VerificationError(f"pagination exceeded the {max_pages}-page limit")


def csv_value(value) -> str:
    if value is None:
        return ""
    if isinstance(value, float):
        return repr(value)
    if isinstance(value, (dict, list)):
        return json.dumps(value, ensure_ascii=False)
    return str(value)


def write_output(path: Path, fmt: str, meta: dict, rows: list[dict], force: bool) -> tuple[int, str]:
    if path.exists() and not force:
        raise VerificationError(f"{path} already exists; pass --force to overwrite")
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", encoding="utf-8", newline="") as handle:
        if fmt == "jsonl":
            for row in rows:
                handle.write(json.dumps(row, ensure_ascii=False))
                handle.write("\n")
        elif fmt == "csv":
            keys = sorted({key for row in rows for key in row})
            writer = csv.writer(handle)
            writer.writerow(keys)
            for row in rows:
                writer.writerow([csv_value(row.get(key)) for key in keys])
        else:
            json.dump({**meta, "count": len(rows), "results": rows}, handle, ensure_ascii=False)
            handle.write("\n")
    with path.open("rb") as handle:
        digest = hashlib.file_digest(handle, "sha256").hexdigest()
    return path.stat().st_size, digest


def window_iso(nanos) -> str | None:
    if not isinstance(nanos, (int, float)):
        return None
    return datetime.fromtimestamp(nanos / 1_000_000_000, tz=timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument("--ticker", required=True, help="instrument ticker, e.g. MNQZ6")
    parser.add_argument("--start", required=True, help="window start, UTC, inclusive ([start, end))")
    parser.add_argument("--end", required=True, help="window end, UTC, exclusive")
    parser.add_argument(
        "--env-file",
        type=Path,
        help="owner-only env file containing MASSIVE_API_KEY (else use the environment)",
    )
    parser.add_argument(
        "--out",
        type=Path,
        help=f"output path (default: {DEFAULT_OUTPUT_DIR}/<ticker>-<start>_<end>.<ext>)",
    )
    parser.add_argument(
        "--format",
        choices=sorted(FORMAT_EXTENSIONS),
        default="jsonl",
        help="output format; jsonl preserves exact values (default: jsonl)",
    )
    parser.add_argument("--resolution", default="1min", help="bar resolution (default: 1min)")
    parser.add_argument("--limit", type=int, default=50_000, help="page size (default: 50000)")
    parser.add_argument(
        "--page-delay",
        type=float,
        default=15.0,
        help="seconds between continuation pages (default: 15, honoring ~4 req/min)",
    )
    parser.add_argument("--max-pages", type=int, default=100, help="pagination cap (default: 100)")
    parser.add_argument(
        "--max-bytes",
        type=int,
        default=64 * 1024 * 1024,
        help="per-response size limit in bytes (default: 64 MiB)",
    )
    parser.add_argument("--timeout", type=float, default=60.0, help="per-request timeout seconds")
    parser.add_argument("--force", action="store_true", help="overwrite an existing output file")
    return parser


def run(args: argparse.Namespace) -> int:
    ticker = parse_ticker(args.ticker)
    start = parse_window(args.start, "--start")
    end = parse_window(args.end, "--end")
    if end <= start:
        raise VerificationError("--end must be after --start")
    if args.limit < 1:
        raise VerificationError("--limit must be at least 1")
    if args.page_delay < 0:
        raise VerificationError("--page-delay must not be negative")
    if args.max_pages < 1:
        raise VerificationError("--max-pages must be at least 1")
    api_key = load_api_key(args.env_file)

    first_url = build_first_url(ticker, to_epoch_nanos(start), to_epoch_nanos(end), args.resolution, args.limit)
    rows = fetch_all(
        first_url,
        api_key,
        timeout=args.timeout,
        max_bytes=args.max_bytes,
        page_delay=args.page_delay,
        max_pages=args.max_pages,
        progress=lambda message: print(message, file=sys.stderr),
    )

    start_date = start.strftime("%Y-%m-%d")
    end_date = end.strftime("%Y-%m-%d")
    out = args.out or DEFAULT_OUTPUT_DIR / f"{ticker}-{start_date}_{end_date}{FORMAT_EXTENSIONS[args.format]}"
    meta = {
        "ticker": ticker,
        "start": start.isoformat().replace("+00:00", "Z"),
        "end": end.isoformat().replace("+00:00", "Z"),
        "resolution": args.resolution,
    }
    size, digest = write_output(out, args.format, meta, rows, args.force)

    first = window_iso(rows[0].get("window_start")) if rows else None
    last = window_iso(rows[-1].get("window_start")) if rows else None
    print(
        f"bars={len(rows)} pages_fetched first_window={first or 'n/a'} last_window={last or 'n/a'}",
        file=sys.stderr,
    )
    print(f"out={out} bytes={size} sha256={digest}", file=sys.stderr)
    print("note: raw provider payload — do not commit (output directory is gitignored)", file=sys.stderr)
    return 0


def main(argv: list[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    try:
        return run(args)
    except VerificationError as error:
        print(f"fetch_massive_aggs: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
