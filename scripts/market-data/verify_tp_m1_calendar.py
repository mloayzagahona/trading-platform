#!/usr/bin/env python3
"""Verify or reconstruct the pinned TP-M1 CME/MNQ Sep-Dec 2026 calendar."""

from __future__ import annotations

import argparse
import collections
import hashlib
import os
import sys
import tempfile
import urllib.parse
from datetime import date, datetime, timezone
from pathlib import Path
from zoneinfo import ZoneInfo
from tp_m1_probe import VerificationError, fetch_object, load_api_key

EXPECTED_SHA256 = "d4dba0e79604ab87464a2561aaf8e5dd6c912d24676d92effb9b044f1264d860"
EXPECTED_ID = "CME"
EXPECTED_VERSION = "CME-MNQ-2026-12-21"
EXPECTED_TIMEZONE = "America/New_York"
EXPECTED_CLOSED_DATES = ["2026-12-25"]
EXPECTED_SESSIONS = 85
DEFAULT_CALENDAR = Path("data/licensed/calendar.yaml")
MASSIVE_SCHEDULES_URL = "https://api.massive.com/futures/v1/schedules"
NY = ZoneInfo("America/New_York")
UTC = timezone.utc


def sha256_file(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def parse_calendar(text: str) -> dict:
    calendar = {"closedDates": [], "sessions": {}}
    current_day = None
    pending_open = None
    mode = None
    for raw in text.splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("id:"):
            calendar["id"] = line.split(":", 1)[1].strip()
        elif line.startswith("version:"):
            calendar["version"] = line.split(":", 1)[1].strip()
        elif line.startswith("exchangeTimeZone:"):
            calendar["exchangeTimeZone"] = line.split(":", 1)[1].strip()
        elif line == "closedDates:":
            mode = "closed"
        elif line == "sessions:":
            mode = "sessions"
        elif mode == "closed" and line.startswith("- "):
            calendar["closedDates"].append(line[2:].strip())
        elif mode == "sessions" and line.startswith("- tradingDay:"):
            current_day = line.split(":", 1)[1].strip()
            if current_day in calendar["sessions"]:
                raise VerificationError(f"duplicate tradingDay {current_day}")
            calendar["sessions"][current_day] = []
        elif mode == "sessions" and line.startswith("- open:"):
            pending_open = line.split(":", 1)[1].strip()
        elif mode == "sessions" and line.startswith("close:"):
            if current_day is None or pending_open is None:
                raise VerificationError("calendar interval is missing tradingDay or open")
            calendar["sessions"][current_day].append(
                (pending_open, line.split(":", 1)[1].strip())
            )
            pending_open = None
        elif line == "intervals:":
            continue
        else:
            raise VerificationError(f"unexpected calendar line: {raw!r}")
    if pending_open is not None:
        raise VerificationError("calendar interval is missing close")
    return calendar


def validate_local(path: Path) -> tuple[str, dict]:
    if not path.is_file():
        raise VerificationError(
            f"pinned calendar missing: {path}; provide it or rebuild with "
            "--fetch-massive --write"
        )
    digest = sha256_file(path)
    if digest != EXPECTED_SHA256:
        raise VerificationError(
            f"pinned calendar SHA-256 mismatch: expected {EXPECTED_SHA256}, got {digest}"
        )
    calendar = parse_calendar(path.read_text(encoding="utf-8"))
    if calendar.get("id") != EXPECTED_ID:
        raise VerificationError(f"calendar id mismatch: {calendar.get('id')}")
    if calendar.get("version") != EXPECTED_VERSION:
        raise VerificationError(f"calendar version mismatch: {calendar.get('version')}")
    if calendar.get("exchangeTimeZone") != EXPECTED_TIMEZONE:
        raise VerificationError(
            f"calendar timezone mismatch: {calendar.get('exchangeTimeZone')}"
        )
    if calendar["closedDates"] != EXPECTED_CLOSED_DATES:
        raise VerificationError(
            f"closedDates mismatch: {calendar['closedDates']}"
        )
    if len(calendar["sessions"]) != EXPECTED_SESSIONS:
        raise VerificationError(
            f"session count mismatch: expected {EXPECTED_SESSIONS}, got {len(calendar['sessions'])}"
        )
    for day, intervals in calendar["sessions"].items():
        if not intervals:
            raise VerificationError(f"session {day} has no intervals")
        previous_close = None
        for open_value, close_value in intervals:
            open_dt = datetime.fromisoformat(open_value).astimezone(UTC)
            close_dt = datetime.fromisoformat(close_value).astimezone(UTC)
            if not open_dt < close_dt:
                raise VerificationError(f"session {day} has non-positive interval")
            if previous_close is not None and open_dt < previous_close:
                raise VerificationError(f"session {day} intervals overlap")
            previous_close = close_dt
    return digest, calendar


def fetch_massive_calendar(api_key: str) -> dict:
    params = {
        "product_code": "MNQ",
        "session_end_date.gte": "2026-09-01",
        "session_end_date.lte": "2026-12-31",
        "limit": "1000",
        "sort": "session_end_date.asc",
    }
    url = MASSIVE_SCHEDULES_URL + "?" + urllib.parse.urlencode(params)
    results = fetch_object(url, api_key)["results"]
    if not results:
        raise VerificationError("Massive schedule response has no results")
    by_date = collections.defaultdict(list)
    for row in results:
        if row.get("product_code") != "MNQ":
            raise VerificationError("Massive schedule product is not MNQ")
        day = row.get("session_end_date")
        event = row.get("event")
        timestamp = row.get("timestamp")
        if not all(isinstance(value, str) and value for value in (day, event, timestamp)):
            raise VerificationError("Massive schedule row is missing required fields")
        try:
            trade_date = date.fromisoformat(day)
            parsed = datetime.fromisoformat(timestamp)
        except ValueError:
            raise VerificationError("Massive schedule date or timestamp is invalid") from None
        if parsed.utcoffset() is None:
            raise VerificationError("Massive schedule timestamp has no UTC offset")
        by_date[trade_date.isoformat()].append((event, parsed.astimezone(UTC)))
    sessions = {}
    for day in sorted(by_date):
        events = sorted(
            set(by_date[day]),
            key=lambda item: (item[1], item[0]),
        )
        expected = ["pre_open", "open"] * (len(events) // 2) + ["close"]
        if len(events) < 3 or [kind for kind, _ in events] != expected or any(
            left[1] >= right[1] for left, right in zip(events, events[1:])
        ):
            raise VerificationError(f"Massive schedule for {day} has malformed event order")
        sessions[day] = [(events[i][1], events[i + 1][1]) for i in range(1, len(events), 2)]
    return sessions


def format_ts(instant: datetime) -> str:
    return instant.astimezone(NY).isoformat()


def render_calendar(sessions: dict) -> str:
    lines = [
        f"id: {EXPECTED_ID}",
        f"version: {EXPECTED_VERSION}",
        f"exchangeTimeZone: {EXPECTED_TIMEZONE}",
        "closedDates:",
    ]
    for day in EXPECTED_CLOSED_DATES:
        lines.append(f"  - {day}")
    lines.append("sessions:")
    for day in sorted(sessions):
        lines.append(f"  - tradingDay: {day}")
        lines.append("    intervals:")
        for open_dt, close_dt in sessions[day]:
            lines.append(f"      - open: {format_ts(open_dt)}")
            lines.append(f"        close: {format_ts(close_dt)}")
    return "\n".join(lines) + "\n"


def compare_sessions(pinned: dict, live: dict) -> None:
    if set(pinned) != set(live):
        missing = sorted(set(pinned) - set(live))
        extra = sorted(set(live) - set(pinned))
        raise VerificationError(f"session dates differ: missing={missing} extra={extra}")
    for day in sorted(pinned):
        pinned_intervals = [
            (datetime.fromisoformat(open_value).astimezone(UTC),
             datetime.fromisoformat(close_value).astimezone(UTC))
            for open_value, close_value in pinned[day]
        ]
        live_intervals = sorted(live[day])
        if pinned_intervals != live_intervals:
            raise VerificationError(f"session intervals differ on {day}")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--path", type=Path, default=DEFAULT_CALENDAR)
    parser.add_argument("--env-file", type=Path)
    parser.add_argument("--fetch-massive", action="store_true")
    parser.add_argument("--write", action="store_true")
    args = parser.parse_args(argv)
    if args.write and not args.fetch_massive:
        parser.error("--write requires --fetch-massive")
    try:
        digest = None
        pinned = None
        if args.path.is_file() or not args.write:
            digest, pinned = validate_local(args.path)
        if args.fetch_massive:
            live = fetch_massive_calendar(load_api_key(args.env_file))
            generated = render_calendar(live)
            if hashlib.sha256(generated.encode("utf-8")).hexdigest() != EXPECTED_SHA256:
                raise VerificationError("reconstructed calendar does not match pinned hash")
            if pinned is not None:
                compare_sessions(pinned["sessions"], live)
                if args.path.read_text(encoding="utf-8") != generated:
                    raise VerificationError("pinned calendar text differs from reconstruction")
            if args.write and pinned is None:
                args.path.parent.mkdir(parents=True, exist_ok=True)
                with tempfile.NamedTemporaryFile(dir=args.path.parent, delete=False) as candidate:
                    candidate.write(generated.encode("utf-8"))
                try:
                    os.link(candidate.name, args.path)
                finally:
                    Path(candidate.name).unlink()
                digest, pinned = validate_local(args.path)
        print(
            f"TP-M1 calendar OK sha256={digest} sessions={len(pinned['sessions'])}"
            + (" massive=verified" if args.fetch_massive else "")
        )
    except (VerificationError, OSError) as error:
        print(f"TP-M1 calendar verification failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
