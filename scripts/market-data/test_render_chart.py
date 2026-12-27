#!/usr/bin/env python3
"""Focused tests for the candlestick chart renderer (no network, no Chrome)."""

from __future__ import annotations

import json
import sys
import tempfile
import unittest
from datetime import datetime, timedelta, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import render_chart as rc

# (open, high, low, close) fixtures.
FVG_DAILY = [(90, 100, 80, 95), (95, 105, 90, 100), (100, 130, 120, 125),
             (125, 135, 118, 130), (130, 140, 100, 128), (132, 150, 145, 148)]
BEAR_PARTIAL = [(120, 130, 100, 110), (110, 115, 95, 100), (95, 98, 90, 92), (92, 99, 85, 88)]
BEAR_FILLED = [(120, 130, 100, 110), (110, 115, 95, 100), (95, 98, 90, 92), (92, 101, 85, 88)]


def make_bars(spec, resolution="daily", ticker="MNQZ6"):
    bars = []
    for k, (o, h, lo, c) in enumerate(spec):
        if resolution == "daily":
            ws = datetime(2026, 11, 1, tzinfo=timezone.utc) + timedelta(days=k)
            sed = (ws + timedelta(days=1)).date().isoformat()
        else:
            ws = datetime(2026, 12, 1, 14, 30, tzinfo=timezone.utc) + timedelta(minutes=k)
            sed = "2026-12-01"
        bars.append({
            "ticker": ticker,
            "window_start": int(ws.timestamp()) * 1_000_000_000,
            "open": o, "high": h, "low": lo, "close": c,
            "volume": 1000, "transactions": 500, "dollar_volume": None,
            "session_end_date": sed,
        })
    return bars


class LoadBarsTest(unittest.TestCase):
    def test_sorts_by_window_start(self):
        bars = make_bars(FVG_DAILY)
        with tempfile.TemporaryDirectory() as td:
            p = Path(td) / "bars.jsonl"
            p.write_text("\n".join(json.dumps(b) for b in reversed(bars)), encoding="utf-8")
            loaded = rc.load_bars(p)
        self.assertEqual([b["window_start"] for b in loaded],
                         sorted(b["window_start"] for b in bars))

    def test_missing_field_raises(self):
        bad = {"ticker": "X", "window_start": 1, "open": 1.0, "high": 2.0, "low": 0.5}
        with tempfile.TemporaryDirectory() as td:
            p = Path(td) / "bars.jsonl"
            p.write_text(json.dumps(bad), encoding="utf-8")
            with self.assertRaises(ValueError):
                rc.load_bars(p)

    def test_garbage_line_raises(self):
        with tempfile.TemporaryDirectory() as td:
            p = Path(td) / "bars.jsonl"
            p.write_text("not json", encoding="utf-8")
            with self.assertRaises(ValueError):
                rc.load_bars(p)

    def test_empty_file_raises(self):
        with tempfile.TemporaryDirectory() as td:
            p = Path(td) / "bars.jsonl"
            p.write_text("", encoding="utf-8")
            with self.assertRaises(ValueError):
                rc.load_bars(p)


class InferIntervalTest(unittest.TestCase):
    def test_daily_gaps(self):
        self.assertEqual("daily", rc.infer_interval(make_bars(FVG_DAILY)))

    def test_minute_gaps(self):
        self.assertEqual("intraday", rc.infer_interval(make_bars(FVG_DAILY, "intraday")))


class ComputeFvgTest(unittest.TestCase):
    def test_bull_zones_and_states(self):
        fvgs = rc.compute_fvg(make_bars(FVG_DAILY))
        self.assertEqual(3, len(fvgs))
        by = {(f["kind"], f["i"]): f for f in fvgs}
        filled = by[("bull", 2)]
        self.assertEqual(100, filled["lo"])
        self.assertEqual(120, filled["hi"])
        self.assertEqual("FILLED", filled["state"])
        self.assertEqual(4, filled["fill_i"])
        live = by[("bull", 5)]
        self.assertEqual("UNFILLED", live["state"])
        self.assertIsNone(live["fill_i"])

    def test_bear_partial_and_filled(self):
        partial = rc.compute_fvg(make_bars(BEAR_PARTIAL))
        self.assertEqual(1, len(partial))
        self.assertEqual("bear", partial[0]["kind"])
        self.assertEqual("PARTIAL", partial[0]["state"])
        self.assertEqual(3, partial[0]["fill_i"])
        filled = rc.compute_fvg(make_bars(BEAR_FILLED))
        self.assertEqual(1, len(filled))
        self.assertEqual("FILLED", filled[0]["state"])

    def test_too_few_bars(self):
        self.assertEqual([], rc.compute_fvg(make_bars(FVG_DAILY[:2])))


class BuildHtmlTest(unittest.TestCase):
    def test_daily_chart_structure(self):
        html = rc.build_html(make_bars(FVG_DAILY))
        self.assertEqual(6, html.count('class="hit"'))
        self.assertIn("LIVE bull FVG 135\u2013145", html)
        self.assertIn("UNFILLED", html)
        self.assertIn("Method:", html)
        self.assertIn("11-02", html)

    def test_intraday_labels_are_et_clock(self):
        html = rc.build_html(make_bars(FVG_DAILY, "intraday"))
        self.assertIn("09:30", html)

    def test_multi_day_intraday_labels_carry_dates(self):
        bars = []
        for k, (o, h, lo, c) in enumerate(FVG_DAILY[:4]):
            ws = datetime(2026, 12, 11, 3, 0, tzinfo=timezone.utc) + timedelta(hours=4 * k)
            bars.append({"ticker": "MNQH7",
                         "window_start": int(ws.timestamp()) * 1_000_000_000,
                         "open": o, "high": h, "low": lo, "close": c,
                         "volume": 1000, "transactions": 500, "dollar_volume": None,
                         "session_end_date": "2026-12-11"})
        html = rc.build_html(bars)
        self.assertIn("12-10 22:00", html)
        self.assertIn("12-11 02:00", html)

    def test_fvg_disabled(self):
        html = rc.build_html(make_bars(FVG_DAILY), fvg=False)
        self.assertNotIn("FVG", html)
        self.assertNotIn("LIVE", html)

    def test_table_cap_adds_omitted_note(self):
        html = rc.build_html(make_bars(FVG_DAILY), max_table_rows=2)
        self.assertIn("omitted", html)

    def test_title_override_and_default(self):
        self.assertIn("MY TITLE", rc.build_html(make_bars(FVG_DAILY), title="MY TITLE"))
        self.assertIn("MNQZ6", rc.build_html(make_bars(FVG_DAILY)))


if __name__ == "__main__":
    unittest.main()