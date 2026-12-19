-- V002 — generation-keyed M1 staging (TimescaleDB).
-- Local synthetic use only. Creates the M1 staging hypertable and generation metadata/attestation
-- relations; grants the operational writer read/write access to the staging relations.
-- Creates NO automatic compression, retention, drop, or continuous-aggregate policy.
-- Does NOT touch market_data.dataset_generation or market_data.dataset_current; the V001 state
-- values STAGED, PUBLISHED, QUARANTINED are preserved.
-- The operational reader receives no access to the staging relations.

CREATE TABLE market_data.candle_1m (
    dataset_id uuid NOT NULL REFERENCES market_data.dataset_generation (dataset_id),
    contract_id text NOT NULL,
    timeframe text NOT NULL,
    bar_start timestamptz NOT NULL,
    bar_end timestamptz NOT NULL,
    session_date date NOT NULL,
    root text NOT NULL,
    venue text NOT NULL,
    ticker text NOT NULL,
    open numeric NOT NULL,
    high numeric NOT NULL,
    low numeric NOT NULL,
    close numeric NOT NULL,
    volume bigint NOT NULL CHECK (volume >= 0),
    dollar_volume numeric CHECK (dollar_volume IS NULL OR dollar_volume >= 0),
    trade_count bigint CHECK (trade_count IS NULL OR trade_count >= 0),
    source_bar_count bigint NOT NULL CHECK (source_bar_count >= 0),
    expected_trading_minutes bigint NOT NULL CHECK (expected_trading_minutes >= 0),
    observed_minutes bigint NOT NULL CHECK (observed_minutes >= 0),
    verified_no_trade_minutes bigint NOT NULL CHECK (verified_no_trade_minutes >= 0),
    quality text NOT NULL CHECK (quality IN ('COMPLETE', 'TRUNCATED', 'PARTIAL_RANGE', 'UNKNOWN_GAP', 'INVALID')),
    source text NOT NULL,
    UNIQUE (dataset_id, contract_id, timeframe, bar_start),
    CHECK (timeframe = '1m'),
    CHECK (bar_start = date_trunc('minute', bar_start)),
    CHECK (bar_end = bar_start + interval '1 minute')
);

SELECT create_hypertable(
    'market_data.candle_1m',
    'bar_start',
    chunk_time_interval => INTERVAL '7 days'
);

CREATE TABLE market_data.dataset_metadata (
    dataset_id uuid PRIMARY KEY REFERENCES market_data.dataset_generation (dataset_id),
    source_identity text NOT NULL,
    schema_version text NOT NULL,
    logical_digest text NOT NULL,
    frozen_metadata jsonb NOT NULL,
    coverage jsonb NOT NULL
);

CREATE TABLE market_data.dataset_attestation (
    dataset_id uuid PRIMARY KEY REFERENCES market_data.dataset_generation (dataset_id),
    schema_version text NOT NULL,
    logical_digest text NOT NULL,
    row_count bigint NOT NULL CHECK (row_count >= 0),
    coverage jsonb NOT NULL,
    attested_at timestamptz NOT NULL DEFAULT now()
);

GRANT SELECT, INSERT, UPDATE ON market_data.candle_1m,
    market_data.dataset_metadata,
    market_data.dataset_attestation
TO market_data_writer;
