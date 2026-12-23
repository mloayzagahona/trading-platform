#!/usr/bin/env python3
"""Focused tests for the Databento fetch operator script (no network)."""

from __future__ import annotations

import base64
import contextlib
import hashlib
import io
import json
import sys
import tempfile
import unittest
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import parse_qs

sys.path.insert(0, str(Path(__file__).resolve().parent))
import fetch_databento as fetcher
from tp_m1_probe import VerificationError


class ParseWindowTest(unittest.TestCase):
    def test_date_only_is_utc_midnight(self):
        parsed = fetcher.parse_window("2026-12-17", "--start")
        self.assertEqual(datetime(2026, 12, 17, tzinfo=timezone.utc), parsed)

    def test_z_suffix_is_accepted(self):
        parsed = fetcher.parse_window("2026-12-17T14:30:00Z", "--start")
        self.assertEqual(datetime(2026, 12, 17, 14, 30, tzinfo=timezone.utc), parsed)

    def test_explicit_offset_is_converted_to_utc(self):
        parsed = fetcher.parse_window("2026-12-17T09:30:00-05:00", "--start")
        self.assertEqual(datetime(2026, 12, 17, 14, 30, tzinfo=timezone.utc), parsed)

    def test_naive_datetime_is_rejected(self):
        with self.assertRaises(VerificationError):
            fetcher.parse_window("2026-12-17T14:30:00", "--start")

    def test_garbage_is_rejected(self):
        with self.assertRaises(VerificationError):
            fetcher.parse_window("last tuesday", "--start")


class ParseSymbolsTest(unittest.TestCase):
    def test_accepts_comma_separated_symbols(self):
        self.assertEqual(["MNQZ6", "MNQU7"], fetcher.parse_symbols("MNQZ6,MNQU7"))

    def test_strips_whitespace(self):
        self.assertEqual(["MNQZ6", "MNQU7"], fetcher.parse_symbols(" MNQZ6 , MNQU7 "))

    def test_allows_continuous_and_spread_symbols(self):
        for value in ("MNQ.v", "MNQZ6-MNQH7", "ALL_SYMBOLS"):
            self.assertEqual([value], fetcher.parse_symbols(value), value)

    def test_rejects_empty_entries(self):
        for value in ("", "MNQZ6,", ",MNQZ6", "MNQZ6,,MNQU7"):
            with self.assertRaises(VerificationError, msg=repr(value)):
                fetcher.parse_symbols(value)

    def test_rejects_invalid_characters(self):
        for value in ("MN QZ6", "a/b", "MN'Q", "MNQ;Z6"):
            with self.assertRaises(VerificationError, msg=value):
                fetcher.parse_symbols(value)

    def test_rejects_more_than_two_thousand_symbols(self):
        with self.assertRaises(VerificationError):
            fetcher.parse_symbols(",".join(f"S{i}" for i in range(2_001)))


class BuildRequestTest(unittest.TestCase):
    def test_posts_to_range_endpoint_with_basic_auth(self):
        request = fetcher.build_request("secret", {"dataset": "GLBX.MDP3"})
        self.assertEqual("https://hist.databento.com/v0/timeseries.get_range", request.full_url)
        self.assertEqual("POST", request.get_method())
        expected = base64.b64encode(b"secret:").decode("ascii")
        self.assertEqual(f"Basic {expected}", request.get_header("Authorization"))

    def test_form_body_carries_query_parameters(self):
        form = {"dataset": "GLBX.MDP3", "symbols": "MNQZ6,MNQU7", "limit": "3"}
        request = fetcher.build_request("secret", form)
        decoded = parse_qs(request.data.decode("ascii"))
        self.assertEqual(
            {"dataset": ["GLBX.MDP3"], "symbols": ["MNQZ6,MNQU7"], "limit": ["3"]},
            decoded,
        )


class IsoUtcTest(unittest.TestCase):
    def test_renders_utc_with_z_suffix(self):
        moment = datetime(2026, 12, 17, 14, 30, tzinfo=timezone.utc)
        self.assertEqual("2026-12-17T14:30:00Z", fetcher.iso_utc(moment))

    def test_sub_second_precision_is_preserved(self):
        moment = datetime(2026, 12, 17, tzinfo=timezone.utc, microsecond=500_000)
        self.assertEqual("2026-12-17T00:00:00.500000Z", fetcher.iso_utc(moment))


class DescribeHttpErrorTest(unittest.TestCase):
    def _error(self, code: int, body: bytes):
        from urllib.error import HTTPError

        return HTTPError(
            fetcher.ORIGIN + fetcher.RANGE_PATH,
            code,
            "error",
            {},
            io.BytesIO(body),
        )

    def test_401_gets_auth_hint(self):
        message = fetcher.describe_http_error(self._error(401, b"{}"))
        self.assertIn("authentication failed", message.lower())
        self.assertIn("DATABENTO_API_KEY", message)

    def test_unavailable_range_reports_available_end(self):
        payload = {
            "detail": {
                "case": "dataset_unavailable_range",
                "message": "requires a subscription",
                "payload": {"available_end": "2026-12-22T19:43:34Z"},
            }
        }
        message = fetcher.describe_http_error(self._error(422, json.dumps(payload).encode()))
        self.assertIn("dataset_unavailable_range", message)
        self.assertIn("data available until 2026-12-22T19:43:34Z", message)

    def test_unparsable_body_falls_back_to_status(self):
        message = fetcher.describe_http_error(self._error(500, b"<html>boom</html>"))
        self.assertIn("HTTP 500", message)


class ParseWarningsTest(unittest.TestCase):
    class _Response:
        def __init__(self, value):
            self.headers = {} if value is None else {"x-warning": value}

    def test_json_array_is_unpacked(self):
        raw = json.dumps(["Warning: No data found", "Warning: unresolved"])
        self.assertEqual(
            ["Warning: No data found", "Warning: unresolved"],
            fetcher.parse_warnings(self._Response(raw)),
        )

    def test_plain_string_is_kept(self):
        self.assertEqual(["Warning: something"], fetcher.parse_warnings(self._Response("Warning: something")))

    def test_missing_header_is_empty(self):
        self.assertEqual([], fetcher.parse_warnings(self._Response(None)))


class ValidateBodyTest(unittest.TestCase):
    def test_jsonl_counts_object_records(self):
        body = b'{"ts_event": "a"}\n\n{"ts_event": "b"}\n'
        self.assertEqual(2, fetcher.validate_body(body, "jsonl"))

    def test_jsonl_rejects_non_objects(self):
        with self.assertRaises(VerificationError):
            fetcher.validate_body(b'{"ts_event": "a"}\n[1, 2]\n', "jsonl")

    def test_jsonl_rejects_invalid_json(self):
        with self.assertRaises(VerificationError):
            fetcher.validate_body(b"not json\n", "jsonl")

    def test_csv_counts_rows_after_header(self):
        body = b"ts_event,open\n2026-12-17T14:30:00Z,21000.25\n2026-12-17T14:31:00Z,21001.00\n"
        self.assertEqual(2, fetcher.validate_body(body, "csv"))

    def test_csv_requires_header_and_rows(self):
        with self.assertRaises(VerificationError):
            fetcher.validate_body(b"ts_event,open\n", "csv")


class RecordTimestampTest(unittest.TestCase):
    def test_prefers_event_time(self):
        line = json.dumps({"ts_event": "2026-12-17T14:30:00Z", "ts_recv": "2026-12-17T14:30:01Z"})
        self.assertEqual("2026-12-17T14:30:00Z", fetcher.record_timestamp(line))

    def test_falls_back_to_recv_time(self):
        line = json.dumps({"ts_recv": "2026-12-17T14:30:01Z"})
        self.assertEqual("2026-12-17T14:30:01Z", fetcher.record_timestamp(line))

    def test_invalid_line_has_no_timestamp(self):
        self.assertIsNone(fetcher.record_timestamp("not json"))


class WriteOutputTest(unittest.TestCase):
    def test_writes_bytes_and_reports_digest(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "nested" / "capture.jsonl"
            size, digest = fetcher.write_output(path, b"hello\n", force=False)
            self.assertEqual(6, size)
            self.assertEqual(hashlib.sha256(b"hello\n").hexdigest(), digest)
            self.assertEqual(b"hello\n", path.read_bytes())

    def test_existing_file_requires_force(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "capture.jsonl"
            path.write_bytes(b"old")
            with self.assertRaises(VerificationError):
                fetcher.write_output(path, b"new", force=False)
            self.assertEqual(b"old", path.read_bytes())

    def test_force_overwrites(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "capture.jsonl"
            path.write_bytes(b"old")
            fetcher.write_output(path, b"new", force=True)
            self.assertEqual(b"new", path.read_bytes())


class SymbolsSlugTest(unittest.TestCase):
    def test_joins_and_sanitizes(self):
        self.assertEqual("MNQZ6+MNQU7", fetcher.symbols_slug(["MNQZ6", "MNQU7"]))
        self.assertLessEqual(len(fetcher.symbols_slug([f"S{i}" for i in range(100)])), 60)


class RunWiringTest(unittest.TestCase):
    """End-to-end wiring of main() with the network call stubbed out."""

    def _run(self, argv: list[str], captured: dict | None = None, body: bytes | None = None):
        body = body if body is not None else b'{"ts_event": "2026-12-17T14:30:00Z"}\n'

        def fake_fetch_range(api_key, form, *, timeout, max_bytes, opener=None):
            if captured is not None:
                captured["api_key"] = api_key
                captured["form"] = form
            return body, ["Warning: No data found for the request you submitted."]

        def fake_load_api_key(env_file, var_name="MASSIVE_API_KEY"):
            if captured is not None:
                captured["var_name"] = var_name
            return "secret-key"

        original_fetch = fetcher.fetch_range
        original_load = fetcher.load_api_key
        fetcher.fetch_range = fake_fetch_range
        fetcher.load_api_key = fake_load_api_key
        stderr = io.StringIO()
        try:
            with contextlib.redirect_stderr(stderr):
                code = fetcher.main(argv)
        finally:
            fetcher.fetch_range = original_fetch
            fetcher.load_api_key = original_load
        return code, stderr.getvalue()

    def test_success_writes_file_and_sends_expected_form(self):
        captured: dict = {}
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp) / "capture.jsonl"
            code, stderr = self._run(
                [
                    "--symbols", "MNQZ6,MNQU7",
                    "--start", "2026-12-17",
                    "--end", "2026-12-18",
                    "--out", str(out),
                ],
                captured=captured,
            )
            self.assertEqual(0, code)
            self.assertEqual("secret-key", captured["api_key"])
            self.assertEqual("DATABENTO_API_KEY", captured["var_name"])
            form = captured["form"]
            self.assertEqual("MNQZ6,MNQU7", form["symbols"])
            self.assertEqual("2026-12-17T00:00:00Z", form["start"])
            self.assertEqual("2026-12-18T00:00:00Z", form["end"])
            self.assertEqual("json", form["encoding"])
            self.assertEqual("true", form["pretty_ts"])
            self.assertTrue(out.exists())
            self.assertIn("records=1", stderr)
            self.assertIn("sha256=", stderr)
            self.assertNotIn("secret-key", stderr)

    def test_window_must_be_ordered(self):
        with tempfile.TemporaryDirectory() as tmp:
            code, stderr = self._run(
                [
                    "--symbols", "MNQZ6",
                    "--start", "2026-12-18",
                    "--end", "2026-12-17",
                    "--out", str(Path(tmp) / "unused.jsonl"),
                ]
            )
        self.assertEqual(1, code)
        self.assertIn("--end must be after --start", stderr)

    def test_server_warnings_are_surfaced(self):
        with tempfile.TemporaryDirectory() as tmp:
            code, stderr = self._run(
                [
                    "--symbols", "MNQZ6",
                    "--start", "2026-12-17",
                    "--end", "2026-12-18",
                    "--out", str(Path(tmp) / "unused.jsonl"),
                ]
            )
        self.assertEqual(0, code)
        self.assertIn("warning: Warning: No data found", stderr)


if __name__ == "__main__":
    unittest.main()