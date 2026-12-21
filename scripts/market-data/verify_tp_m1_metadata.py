#!/usr/bin/env python3
"""Verify TP-M1 MNQ contract metadata against the live Massive products API."""

from __future__ import annotations

import argparse
import json
import os
import stat
import sys
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode
from urllib.request import Request, urlopen

PRODUCTS_PATH = "/futures/v1/products"
CONTRACTS_PATH = "/futures/v1/contracts"
API_BASE = "https://api.massive.com"
AS_OF_DATE = "2026-11-20"
TICKER = "MNQZ6"
PRODUCT = "MNQ"
VENUE = "XCME"


class VerificationError(RuntimeError):
    """Raised when the MNQ metadata probe does not match the approved facts."""


def load_api_key(env_file: Path | None) -> str:
    if env_file is not None:
        if not env_file.is_file():
            raise VerificationError(f"env file missing: {env_file}")
        info = env_file.stat()
        if info.st_uid != os.geteuid():
            raise VerificationError(
                f"env file {env_file} is owned by uid {info.st_uid}, expected {os.geteuid()}"
            )
        mode = stat.S_IMODE(info.st_mode)
        if mode & 0o077:
            raise VerificationError(
                f"env file {env_file} is not owner-only (mode {mode:04o}); run: chmod 600 {env_file}"
            )
        for raw in env_file.read_text(encoding="utf-8").splitlines():
            line = raw.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            key, value = line.split("=", 1)
            if key.strip() == "MASSIVE_API_KEY":
                value = value.strip().strip('"').strip("'")
                if value:
                    return value
    key = os.environ.get("MASSIVE_API_KEY", "").strip()
    if not key:
        raise VerificationError(
            "MASSIVE_API_KEY missing from the owner-only env file and environment"
        )
    return key


def fetch_json(path: str, params: dict[str, str], api_key: str) -> dict:
    query = urlencode(params)
    request = Request(
        f"{API_BASE}{path}?{query}",
        headers={
            "Authorization": f"Bearer {api_key}",
            "Accept": "application/json",
        },
    )
    try:
        with urlopen(request, timeout=30) as response:
            if response.status != 200:
                raise VerificationError(f"Massive request failed: HTTP {response.status}")
            return json.loads(response.read())
    except HTTPError as error:
        raise VerificationError(
            f"Massive request failed: HTTP {error.code}"
        ) from None
    except URLError as error:
        raise VerificationError(
            f"Massive request failed: {type(error.reason).__name__}"
        ) from None
    except json.JSONDecodeError:
        raise VerificationError("Massive response was not valid JSON") from None


def require_equal(field: str, actual: object, expected: object) -> None:
    if actual != expected:
        raise VerificationError(
            f"unexpected {field}: got {actual!r}, expected {expected!r}"
        )


def verify_product(api_key: str) -> dict:
    payload = fetch_json(
        PRODUCTS_PATH,
        {"product_code": PRODUCT, "date": AS_OF_DATE},
        api_key,
    )
    require_equal("products status", payload.get("status"), "OK")
    rows = [
        row
        for row in payload.get("results", [])
        if row.get("product_code") == PRODUCT and row.get("type") == "single"
    ]
    if len(rows) != 1:
        raise VerificationError(
            f"expected exactly one single {PRODUCT} product row, got {len(rows)}"
        )
    row = rows[0]
    require_equal("name", row.get("name"), "Micro E-mini Nasdaq-100 Index Futures")
    require_equal("trade_currency_code", row.get("trade_currency_code"), "USD")
    require_equal("settlement_currency_code", row.get("settlement_currency_code"), "USD")
    require_equal(
        "price_quotation",
        row.get("price_quotation"),
        "U.S. dollars and cents per index point",
    )
    require_equal("unit_of_measure", row.get("unit_of_measure"), "IPNT")
    require_equal("unit_of_measure_qty", row.get("unit_of_measure_qty"), 2.0)
    require_equal("clearing_symbol", row.get("clearing_symbol"), PRODUCT)
    require_equal("clearing_venue", row.get("clearing_venue"), "CME")
    require_equal("trading_venue", row.get("trading_venue"), VENUE)
    return row


def verify_contract(api_key: str) -> dict:
    payload = fetch_json(
        CONTRACTS_PATH,
        {"ticker": TICKER, "date": AS_OF_DATE},
        api_key,
    )
    require_equal("contracts status", payload.get("status"), "OK")
    rows = [row for row in payload.get("results", []) if row.get("ticker") == TICKER]
    if len(rows) != 1:
        raise VerificationError(
            f"expected exactly one {TICKER} contract row, got {len(rows)}"
        )
    row = rows[0]
    require_equal("product_code", row.get("product_code"), PRODUCT)
    require_equal("trading_venue", row.get("trading_venue"), VENUE)
    require_equal("trade_tick_size", row.get("trade_tick_size"), 0.25)
    require_equal("settlement_tick_size", row.get("settlement_tick_size"), 0.25)
    require_equal("first_trade_date", row.get("first_trade_date"), "2025-09-19")
    require_equal("last_trade_date", row.get("last_trade_date"), "2026-12-18")
    require_equal("settlement_date", row.get("settlement_date"), "2026-12-18")
    require_equal("active", row.get("active"), True)
    return row


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--env-file",
        type=Path,
        help="owner-only env file holding MASSIVE_API_KEY",
    )
    args = parser.parse_args(argv)
    try:
        api_key = load_api_key(args.env_file)
        product = verify_product(api_key)
        contract = verify_contract(api_key)
        print(
            f"TP-M1 MNQ metadata OK as_of={AS_OF_DATE} "
            f"product={product['product_code']} type={product['type']} "
            f"unit={product['price_quotation']} "
            f"unit_of_measure={product['unit_of_measure']} "
            f"unit_of_measure_qty={product['unit_of_measure_qty']} "
            f"currency={product['trade_currency_code']} "
            f"ticker={contract['ticker']} tick={contract['trade_tick_size']} "
            f"last_trade={contract['last_trade_date']} venue={contract['trading_venue']}"
        )
        return 0
    except VerificationError as error:
        print(f"TP-M1 MNQ metadata FAILED: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
