#!/usr/bin/env python3
"""Fetch Databento historical market data for symbols and a UTC time window.

Operator tool: raw, faithful capture. No dedup, normalization, or calendar
reconciliation happens here — that is the platform's job (TP-M1.2). The
output is raw provider data: never commit it. The default output directory
``data/databento-fetch/`` is gitignored for that reason.

Credentials come from an owner-only env file (``--env-file``; mode 0600 and
owner-only, enforced by the shared ``tp_m1_probe.load_api_key``) or from the
``DATABENTO_API_KEY`` environment variable. The key is sent only as HTTP
Basic auth (the key as username, empty password), which is what the
Databento Historical API accepts; it is never printed.

The window is ``[start, end)`` in UTC. ``--start``/``--end`` accept a date
(``2026-12-17`` means UTC midnight) or an offset-bearing ISO-8601 datetime
(``2026-12-17T14:30:00Z`` or ``2026-12-17T09:30:00-05:00``). Naive datetimes
are rejected: the window must be explicit.

The API returns the whole range in one streaming response, so there is no
cursor pagination and no page delay. Server warnings arrive in the
``x-warning`` response header and are printed. A ``206 Partial Content``
status is a normal end-of-stream signal, not an error. Dataset access is
plan-limited: a range beyond your subscription fails with
``dataset_unavailable_range`` and the API reports the last available time.

Records are requested with ``pretty_ts=true``, ``pretty_px=true``, and
``map_symbols=true``: timestamps render as exact ISO-8601 nanoseconds and
prices as exact decimals at the 1e-9 scale, so the text output stays
lossless. ``--format jsonl`` keeps the JSON-lines body verbatim;
``--format csv`` keeps the CSV body verbatim.

Examples (run from the repository root):

  python3 scripts/market-data/fetch_databento.py \
      --symbols MNQZ6 --start 2026-12-17 --end 2026-12-18 \
      --env-file ~/api.env

  python3 scripts/market-data/fetch_databento.py \
      --dataset GLBX.MDP3 --symbols MNQZ6,MNQU7 --schema trades \
      --start 2026-12-17T14:30:00Z --end 2026-12-17T21:00:00Z \
      --format csv --out /tmp/opencode/mNQZ6-trades.csv --env-file ~/api.env
"""

from __future__ import annotations

import argparse
import base64
import hashlib
import json
import re
import sys
from datetime import datetime, timezone
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode
from urllib.request import Request, build_opener

sys.path.insert(0, str(Path(__file__).resolve().parent))
from tp_m1_probe import NoRedirect, VerificationError, load_api_key  # noqa: E402

ORIGIN = "https://hist.databento.com"
RANGE_PATH = "/v0/timeseries.get_range"
DEFAULT_OUTPUT_DIR = Path("data") / "databento-fetch"
FORMAT_TO_ENCODING = {"jsonl": "json", "csv": "csv"}
SYMBOL_PATTERN = re.compile(r"[A-Za-z0-9.\-]+")
DATE_ONLY_PATTERN = re.compile(r"^\d{4}-\d{2}-\d{2}$")
MAX_SYMBOLS = 2_000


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


def parse_symbols(value: str) -> list[str]:
    """Split a comma-separated symbol list and validate each token."""
    symbols = [token.strip() for token in value.split(",")]
    if any(not token for token in symbols):
        raise VerificationError("--symbols must not contain empty entries")
    if len(symbols) > MAX_SYMBOLS:
        raise VerificationError(f"--symbols accepts at most {MAX_SYMBOLS} symbols")
    for token in symbols:
        if token == "ALL_SYMBOLS" or SYMBOL_PATTERN.fullmatch(token):
            continue
        raise VerificationError(f"invalid symbol: {token!r}")
    return symbols


def iso_utc(moment: datetime) -> str:
    return moment.isoformat().replace("+00:00", "Z")


def build_request(api_key: str, form: dict[str, str]) -> Request:
    credentials = base64.b64encode(f"{api_key}:".encode("ascii")).decode("ascii")
    return Request(
        f"{ORIGIN}{RANGE_PATH}",
        data=urlencode(form).encode("ascii"),
        headers={"Authorization": f"Basic {credentials}"},
        method="POST",
    )


def describe_http_error(error: HTTPError) -> str:
    """Turn an API error body into one operator-facing line."""
    if error.code == 401:
        return "Databento authentication failed: check DATABENTO_API_KEY"
    try:
        detail = json.loads(error.read(4096)).get("detail") or {}
    except (ValueError, AttributeError, UnicodeError):
        return f"Databento request failed: HTTP {error.code}"
    case = str(detail.get("case", "unknown"))
    message = str(detail.get("message", ""))[:200]
    extra = ""
    payload = detail.get("payload") or {}
    if isinstance(payload, dict) and payload.get("available_end"):
        extra = f"; data available until {payload['available_end']}"
    return f"Databento request failed: HTTP {error.code} {case}: {message}{extra}"


def parse_warnings(response) -> list[str]:
    raw = response.headers.get("x-warning")
    if not raw:
        return []
    try:
        parsed = json.loads(raw)
    except ValueError:
        return [str(raw)[:200]]
    if isinstance(parsed, list):
        return [str(item)[:200] for item in parsed]
    return [str(parsed)[:200]]


def fetch_range(
    api_key: str,
    form: dict[str, str],
    *,
    timeout: float,
    max_bytes: int,
    opener=None,
) -> tuple[bytes, list[str]]:
    opener = opener or build_opener(NoRedirect())
    request = build_request(api_key, form)
    try:
        with opener.open(request, timeout=timeout) as response:
            body = response.read(max_bytes + 1)
            warnings = parse_warnings(response)
    except HTTPError as error:
        raise VerificationError(describe_http_error(error)) from None
    except (URLError, OSError, TimeoutError) as error:
        raise VerificationError(f"Databento request failed: {error}") from None
    if len(body) > max_bytes:
        raise VerificationError("Databento response exceeds the size limit")
    return body, warnings


def validate_body(body: bytes, fmt: str) -> int:
    """Sanity-check the verbatim body; return the record count."""
    if fmt == "jsonl":
        count = 0
        for line in body.decode("utf-8").splitlines():
            if not line.strip():
                continue
            try:
                parsed = json.loads(line)
            except ValueError:
                raise VerificationError("Databento response is not JSON lines") from None
            if not isinstance(parsed, dict):
                raise VerificationError("Databento JSON-lines records must be objects")
            count += 1
        return count
    lines = body.decode("utf-8", errors="replace").splitlines()
    if len(lines) < 2:
        raise VerificationError("Databento CSV response is missing a header or rows")
    return len(lines) - 1


def record_timestamp(line: str) -> str | None:
    try:
        parsed = json.loads(line)
    except ValueError:
        return None
    if not isinstance(parsed, dict):
        return None
    for key in ("ts_event", "ts_recv"):
        value = parsed.get(key)
        if isinstance(value, str):
            return value
    return None


def write_output(path: Path, body: bytes, force: bool) -> tuple[int, str]:
    if path.exists() and not force:
        raise VerificationError(f"{path} already exists; pass --force to overwrite")
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(body)
    with path.open("rb") as handle:
        digest = hashlib.file_digest(handle, "sha256").hexdigest()
    return path.stat().st_size, digest


def symbols_slug(symbols: list[str]) -> str:
    slug = "+".join(symbols)
    slug = re.sub(r"[^A-Za-z0-9.+-]", "_", slug)
    return slug[:60] or "all"


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument("--symbols", required=True, help="comma-separated symbols, e.g. MNQZ6 or MNQZ6,MNQU7")
    parser.add_argument("--start", required=True, help="window start, UTC, inclusive")
    parser.add_argument("--end", required=True, help="window end, UTC, exclusive")
    parser.add_argument("--dataset", default="GLBX.MDP3", help="dataset code (default: GLBX.MDP3)")
    parser.add_argument(
        "--schema",
        default="ohlcv-1m",
        help="record schema: ohlcv-1m, ohlcv-1s, trades, tbbo, mbp-1, definition, ... (default: ohlcv-1m)",
    )
    parser.add_argument(
        "--stype-in",
        default="raw_symbol",
        choices=["raw_symbol", "instrument_id", "parent", "continuous"],
        help="symbology of --symbols (default: raw_symbol)",
    )
    parser.add_argument(
        "--stype-out",
        default="instrument_id",
        choices=["raw_symbol", "instrument_id", "parent", "continuous"],
        help="symbology of output records (default: instrument_id; map_symbols adds a symbol field)",
    )
    parser.add_argument("--limit", type=int, help="maximum records (default: no limit)")
    parser.add_argument(
        "--env-file",
        type=Path,
        help="owner-only env file containing DATABENTO_API_KEY (else use the environment)",
    )
    parser.add_argument(
        "--out",
        type=Path,
        help=f"output path (default: {DEFAULT_OUTPUT_DIR}/<dataset>-<symbols>-<start>_<end>.<ext>)",
    )
    parser.add_argument(
        "--format",
        choices=sorted(FORMAT_TO_ENCODING),
        default="jsonl",
        help="output format, captured verbatim (default: jsonl)",
    )
    parser.add_argument(
        "--max-bytes",
        type=int,
        default=64 * 1024 * 1024,
        help="response size limit in bytes (default: 64 MiB)",
    )
    parser.add_argument("--timeout", type=float, default=120.0, help="per-request timeout seconds")
    parser.add_argument("--force", action="store_true", help="overwrite an existing output file")
    return parser


def run(args: argparse.Namespace) -> int:
    symbols = parse_symbols(args.symbols)
    start = parse_window(args.start, "--start")
    end = parse_window(args.end, "--end")
    if end <= start:
        raise VerificationError("--end must be after --start")
    if args.limit is not None and args.limit < 1:
        raise VerificationError("--limit must be at least 1")
    api_key = load_api_key(args.env_file, var_name="DATABENTO_API_KEY")

    form = {
        "dataset": args.dataset,
        "symbols": ",".join(symbols),
        "schema": args.schema,
        "stype_in": args.stype_in,
        "stype_out": args.stype_out,
        "start": iso_utc(start),
        "end": iso_utc(end),
        "encoding": FORMAT_TO_ENCODING[args.format],
        "pretty_ts": "true",
        "pretty_px": "true",
        "map_symbols": "true",
    }
    if args.limit is not None:
        form["limit"] = str(args.limit)

    body, warnings = fetch_range(api_key, form, timeout=args.timeout, max_bytes=args.max_bytes)
    for warning in warnings:
        print(f"warning: {warning}", file=sys.stderr)
    records = validate_body(body, args.format)
    if args.limit is not None and records >= args.limit:
        print("warning: response hit --limit; data may be truncated", file=sys.stderr)

    start_date = start.strftime("%Y-%m-%d")
    end_date = end.strftime("%Y-%m-%d")
    extension = ".jsonl" if args.format == "jsonl" else ".csv"
    out = args.out or (
        DEFAULT_OUTPUT_DIR
        / f"{args.dataset}-{symbols_slug(symbols)}-{start_date}_{end_date}{extension}"
    )
    size, digest = write_output(out, body, args.force)

    first = last = None
    if args.format == "jsonl":
        lines = [line for line in body.decode("utf-8").splitlines() if line.strip()]
        first = record_timestamp(lines[0]) if lines else None
        last = record_timestamp(lines[-1]) if lines else None
    window = f" first={first or 'n/a'} last={last or 'n/a'}" if first or last else ""
    print(f"records={records}{window}", file=sys.stderr)
    print(f"out={out} bytes={size} sha256={digest}", file=sys.stderr)
    print("note: raw provider payload — do not commit (output directory is gitignored)", file=sys.stderr)
    return 0


def main(argv: list[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    try:
        return run(args)
    except VerificationError as error:
        print(f"fetch_databento: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())