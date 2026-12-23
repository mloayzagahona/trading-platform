#!/usr/bin/env python3
"""Focused tests for the Massive aggregate fetch operator script (no network)."""

from __future__ import annotations

import sys
import unittest
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import fetch_massive_aggs as fetcher
from tp_m1_probe import VerificationError


class ParseTickerTest(unittest.TestCase):
    def test_accepts_valid_tickers(self):
        for ticker in ("MNQZ6", "ESZ6", "NQ.FUT", "mnqz6"):
            self.assertEqual(ticker, fetcher.parse_ticker(ticker))

    def test_rejects_invalid_tickers(self):
        for ticker in ("", ".", "..", "BAD TICKER", "a/b", "MN QZ6", "MN'Q"):
            with self.assertRaises(VerificationError, msg=ticker):
                fetcher.parse_ticker(ticker)


class ParseWindowTest(unittest.TestCase):
    def test_date_only_is_utc_midnight(self):
        parsed = fetcher.parse_window("2026-11-24", "--start")
        self.assertEqual(datetime(2026, 11, 24, tzinfo=timezone.utc), parsed)

    def test_z_suffix_is_accepted(self):
        parsed = fetcher.parse_window("2026-11-24T14:00:00Z", "--start")
        self.assertEqual(datetime(2026, 11, 24, 14, tzinfo=timezone.utc), parsed)

    def test_explicit_offset_is_converted_to_utc(self):
        parsed = fetcher.parse_window("2026-11-24T09:00:00-05:00", "--start")
        self.assertEqual(datetime(2026, 11, 24, 14, tzinfo=timezone.utc), parsed)

    def test_naive_datetime_is_rejected(self):
        with self.assertRaises(VerificationError):
            fetcher.parse_window("2026-11-24T14:00:00", "--start")

    def test_garbage_is_rejected(self):
        with self.assertRaises(VerificationError):
            fetcher.parse_window("last tuesday", "--start")


class EpochNanosTest(unittest.TestCase):
    def test_exact_second_alignment(self):
        moment = datetime(2026, 11, 24, tzinfo=timezone.utc)
        expected = int(moment.timestamp()) * 1_000_000_000
        self.assertEqual(expected, fetcher.to_epoch_nanos(moment))

    def test_sub_second_precision_is_preserved(self):
        moment = datetime(2026, 11, 24, 0, 0, 0, 500, tzinfo=timezone.utc)
        expected = int(moment.timestamp()) * 1_000_000_000 + 500_000
        self.assertEqual(expected, fetcher.to_epoch_nanos(moment))


class BuildFirstUrlTest(unittest.TestCase):
    def test_url_shape_matches_platform_query(self):
        url = fetcher.build_first_url("MNQZ6", 1795392000_000000000, 1795478400_000000000, "1min", 50_000)
        self.assertTrue(url.startswith("https://api.massive.com/futures/v1/aggs/MNQZ6?"))
        for fragment in (
            "resolution=1min",
            "window_start.gte=1795392000000000000",
            "window_start.lt=1795478400000000000",
            "sort=window_start.asc",
            "limit=50000",
        ):
            self.assertIn(fragment, url)


class ValidateContinuationTest(unittest.TestCase):
    def test_same_origin_market_data_url_is_kept(self):
        url = "https://api.massive.com/futures/v1/aggs/MNQZ6?cursor=abc"
        self.assertEqual(url, fetcher.validate_continuation(url))

    def test_foreign_origin_is_rejected(self):
        with self.assertRaises(VerificationError):
            fetcher.validate_continuation("https://evil.example.com/futures/v1/aggs/MNQZ6")

    def test_foreign_path_is_rejected(self):
        with self.assertRaises(VerificationError):
            fetcher.validate_continuation("https://api.massive.com/other/thing")

    def test_fragment_and_userinfo_are_rejected(self):
        with self.assertRaises(VerificationError):
            fetcher.validate_continuation("https://api.massive.com/futures/v1/aggs/x#frag")
        with self.assertRaises(VerificationError):
            fetcher.validate_continuation("https://user:pass@api.massive.com/futures/v1/aggs/x")

    def test_credential_query_params_are_dropped_and_cursor_kept(self):
        url = "https://api.massive.com/futures/v1/aggs/MNQZ6?cursor=abc&apiKey=SECRET&token=T"
        result = fetcher.validate_continuation(url)
        self.assertIn("cursor=abc", result)
        self.assertNotIn("SECRET", result)
        self.assertNotIn("apiKey", result)
        self.assertNotIn("token", result)


class CsvValueTest(unittest.TestCase):
    def test_none_float_and_plain_values(self):
        self.assertEqual("", fetcher.csv_value(None))
        self.assertEqual("0.25", fetcher.csv_value(0.25))
        self.assertEqual("19550.25", fetcher.csv_value(19550.25))
        self.assertEqual("1795392000000000000", fetcher.csv_value(1795392000000000000))
        self.assertEqual("MNQZ6", fetcher.csv_value("MNQZ6"))


if __name__ == "__main__":
    unittest.main()
