#!/usr/bin/env python3
"""Deterministic generator for the P4 MNQ-P4-SYNTHETIC-v1 synthetic fixture."""
from datetime import date, datetime, timedelta, timezone
from hashlib import sha256
from pathlib import Path
from zoneinfo import ZoneInfo

ROOT = Path(__file__).resolve().parent
ZONE = ZoneInfo("America/New_York")
DEFAULT = (21499, 21499, 21499, 21499)
CALENDAR_ID = "MNQ-P4-SYNTHETIC-v1"


def trading_days():
    current = date(2026, 2, 2)
    end = date(2026, 3, 10)
    days = []
    while current <= end:
        if current.weekday() < 5 and current != date(2026, 2, 16):
            days.append(current)
        current += timedelta(days=1)
    return days


def session_bounds(day):
    open_day = day - timedelta(days=1)
    open_local = datetime(open_day.year, open_day.month, open_day.day, 18, 0, tzinfo=ZONE)
    if day == date(2026, 3, 10):
        close_local = datetime(day.year, day.month, day.day, 13, 0, tzinfo=ZONE)
    else:
        close_local = datetime(day.year, day.month, day.day, 17, 0, tzinfo=ZONE)
    return open_local, close_local


def write_calendar():
    lines = [
        f"id: {CALENDAR_ID}",
        f"version: {CALENDAR_ID}",
        "exchangeTimeZone: America/New_York",
        "closedDates:",
        "  - 2026-02-16",
        "sessions:",
    ]
    for day in trading_days():
        open_local, close_local = session_bounds(day)
        lines.append(f"  - tradingDay: {day.isoformat()}")
        lines.append("    intervals:")
        lines.append(f"      - open: {open_local.isoformat()}")
        lines.append(f"        close: {close_local.isoformat()}")
    (ROOT / "calendar.yaml").write_text("\n".join(lines) + "\n")


def write_instruments():
    (ROOT / "instruments.yaml").write_text(
        "version: 2026-03\n"
        "instruments:\n"
        "  - contractId: MNQ-SYNTHETIC\n"
        "    root: MNQ\n"
        "    exchange: NQ\n"
        "    tickSize: 0.25\n"
        "    pointValue: 2.00\n"
        "    currency: USD\n"
    )


def minute_rows():
    rows = []
    sequence = 0
    for day in trading_days():
        open_local, close_local = session_bounds(day)
        minute = open_local
        while minute < close_local:
            end = minute + timedelta(minutes=1)
            o, h, l, c = DEFAULT
            local_end = end.astimezone(ZONE)
            d = local_end.date()
            hm = (local_end.hour, local_end.minute)
            if d == date(2026, 2, 24) and hm == (16, 30):
                l = 21474
            if d == date(2026, 3, 5) and hm == (16, 30):
                l = 21486
            if d == date(2026, 3, 5) and hm == (16, 40):
                h = 21505
            if day == date(2026, 3, 6) and minute == open_local:
                o, l = 21490, 21490
            if d == date(2026, 3, 6) and hm == (16, 30):
                l = 21474
            if d == date(2026, 3, 6) and hm == (16, 40):
                h = 21504
            if day == date(2026, 3, 6) and end == close_local:
                h, c = 21499.25, 21499.25
            if d == date(2026, 3, 9) and hm == (5, 0):
                h = 21500.25
            if d == date(2026, 3, 9) and hm == (5, 30):
                l = 21498.25
            if d == date(2026, 3, 9) and hm == (9, 30):
                o, h, l, c = 21499, 21499, 21498, 21498.25
            if d == date(2026, 3, 9) and hm == (9, 45):
                o, h, l, c = 21499, 21499.50, 21499, 21499.25
            if d == date(2026, 3, 9) and hm == (10, 0):
                o, h, l, c = 21499, 21499.50, 21499, 21499.50
            # P4 target-session overrides.
            if d == date(2026, 3, 9) and hm == (10, 1):
                o, h, l, c = 21499, 21500.50, 21499, 21499.25
            rows.append((end, o, h, l, c))
            sequence += 1
            minute = end
    return rows


def write_bars(rows):
    def fmt(value):
        return f"{value:.2f}"

    lines = ["timestamp,open,high,low,close,volume"]
    for end, o, h, l, c in rows:
        stamp = end.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        lines.append(f"{stamp},{fmt(o)},{fmt(h)},{fmt(l)},{fmt(c)},1")
    (ROOT / "bars.csv").write_text("\n".join(lines) + "\n")


def write_mirror(rows):
    def fmt(value):
        return f"{value:.2f}"

    lines = ["timestamp,open,high,low,close,volume"]
    for end, o, h, l, c in rows:
        mo, mh, ml, mc = 43000 - o, 43000 - l, 43000 - h, 43000 - c
        stamp = end.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        lines.append(f"{stamp},{fmt(mo)},{fmt(mh)},{fmt(ml)},{fmt(mc)},1")
    (ROOT / "bars-mirror.csv").write_text("\n".join(lines) + "\n")


def write_digests():
    lines = []
    for name in ("calendar.yaml", "instruments.yaml", "bars.csv", "bars-mirror.csv"):
        digest = sha256((ROOT / name).read_bytes()).hexdigest()
        lines.append(f"{digest}  {name}")
    (ROOT / "digests.sha256").write_text("\n".join(lines) + "\n")


if __name__ == "__main__":
    write_calendar()
    write_instruments()
    rows = minute_rows()
    write_bars(rows)
    write_mirror(rows)
    write_digests()
