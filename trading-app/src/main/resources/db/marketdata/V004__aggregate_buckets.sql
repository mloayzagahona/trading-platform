-- V004 — D4 aggregate bucket definitions, SQL materialization, parity attestation.
-- Controlled migrator-owned operations persist staging-scoped definitions/memberships, reduce
-- staged M1 independently in SQL, and expose ordered readback for Java parity verification.
-- Operational roles have no direct base-table privileges. No automatic compression, retention,
-- drop, continuous-aggregate, or refresh policy is created.

CREATE TABLE market_data.calendar_definition (
    dataset_id uuid NOT NULL REFERENCES market_data.dataset_generation (dataset_id),
    root text NOT NULL,
    version text NOT NULL,
    digest text NOT NULL,
    zone text NOT NULL,
    days jsonb NOT NULL,
    PRIMARY KEY (dataset_id, root)
);

CREATE TABLE market_data.bucket_definition (
    dataset_id uuid NOT NULL,
    contract_id text NOT NULL,
    frame text NOT NULL CHECK (frame IN ('M1', 'M5', 'M15', 'M30', 'H1', 'H4', 'D1', 'W1')),
    bucket_start timestamptz NOT NULL,
    root text NOT NULL,
    scheduled_start timestamptz NOT NULL,
    scheduled_end timestamptz NOT NULL,
    actual_end timestamptz NOT NULL,
    trading_date date NOT NULL,
    week_monday date NOT NULL,
    partial_range boolean NOT NULL,
    truncated boolean NOT NULL,
    PRIMARY KEY (dataset_id, contract_id, frame, bucket_start),
    FOREIGN KEY (dataset_id, root)
        REFERENCES market_data.calendar_definition (dataset_id, root)
);

CREATE TABLE market_data.bucket_membership (
    dataset_id uuid NOT NULL,
    contract_id text NOT NULL,
    frame text NOT NULL,
    bucket_start timestamptz NOT NULL,
    minute_start timestamptz NOT NULL,
    kind text NOT NULL CHECK (kind IN ('SCHEDULED_TRADING', 'VERIFIED_NO_TRADE', 'CLOSURE')),
    PRIMARY KEY (dataset_id, contract_id, frame, bucket_start, minute_start),
    FOREIGN KEY (dataset_id, contract_id, frame, bucket_start)
        REFERENCES market_data.bucket_definition (dataset_id, contract_id, frame, bucket_start)
        ON DELETE CASCADE
);

CREATE TABLE market_data.candle_aggregate (
    dataset_id uuid NOT NULL,
    contract_id text NOT NULL,
    frame text NOT NULL CHECK (frame IN ('M5', 'M15', 'M30', 'H1', 'H4', 'D1', 'W1')),
    bar_start timestamptz NOT NULL,
    bar_end timestamptz NOT NULL,
    availability timestamptz NOT NULL,
    root text NOT NULL,
    open numeric NOT NULL,
    high numeric NOT NULL,
    low numeric NOT NULL,
    close numeric NOT NULL,
    volume bigint NOT NULL CHECK (volume >= 0),
    dollar_volume numeric CHECK (dollar_volume IS NULL OR dollar_volume >= 0),
    trade_count bigint CHECK (trade_count IS NULL OR trade_count >= 0),
    expected_trading_minutes bigint NOT NULL CHECK (expected_trading_minutes >= 0),
    observed_minutes bigint NOT NULL CHECK (observed_minutes >= 0),
    verified_no_trade_minutes bigint NOT NULL CHECK (verified_no_trade_minutes >= 0),
    scheduled_closure_minutes bigint NOT NULL CHECK (scheduled_closure_minutes >= 0),
    unknown_minutes bigint NOT NULL CHECK (unknown_minutes >= 0),
    quality text NOT NULL CHECK (
        quality IN ('COMPLETE', 'TRUNCATED', 'PARTIAL_RANGE', 'UNKNOWN_GAP', 'INVALID')),
    trading_date date NOT NULL,
    week_monday date NOT NULL,
    partial_range boolean NOT NULL,
    truncated boolean NOT NULL,
    PRIMARY KEY (dataset_id, contract_id, frame, bar_start),
    FOREIGN KEY (dataset_id, contract_id, frame, bar_start)
        REFERENCES market_data.bucket_definition (dataset_id, contract_id, frame, bucket_start)
);

SELECT create_hypertable(
    'market_data.candle_aggregate',
    'bar_start',
    chunk_time_interval => INTERVAL '7 days'
);

CREATE TABLE market_data.aggregate_attestation (
    dataset_id uuid PRIMARY KEY REFERENCES market_data.dataset_generation (dataset_id),
    schema_version text NOT NULL,
    closed_through timestamptz NOT NULL,
    mapping_digest text NOT NULL,
    parity_digest text NOT NULL,
    attested_at timestamptz NOT NULL DEFAULT now()
);

REVOKE ALL PRIVILEGES ON market_data.calendar_definition,
    market_data.bucket_definition,
    market_data.bucket_membership,
    market_data.candle_aggregate,
    market_data.aggregate_attestation
FROM market_data_writer, market_data_reader, PUBLIC;

CREATE FUNCTION market_data.aggregate_prepare(
    p_dataset uuid,
    p_calendars jsonb,
    p_definitions jsonb,
    p_memberships jsonb,
    p_closed_through timestamptz
)
RETURNS void
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_state text;
BEGIN
    IF p_dataset IS NULL OR p_calendars IS NULL OR p_definitions IS NULL
        OR p_memberships IS NULL OR p_closed_through IS NULL THEN
        RAISE EXCEPTION 'aggregate preparation input is incomplete' USING ERRCODE = '55000';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_dataset::text, 0));
    SELECT g.state INTO v_state
    FROM market_data.dataset_generation g
    WHERE g.dataset_id = p_dataset;
    IF NOT FOUND OR v_state <> 'STAGED' THEN
        RAISE EXCEPTION 'generation is not staged' USING ERRCODE = '55000';
    END IF;
    IF EXISTS (SELECT 1 FROM market_data.aggregate_attestation a WHERE a.dataset_id = p_dataset)
        OR EXISTS (SELECT 1 FROM market_data.calendar_definition c WHERE c.dataset_id = p_dataset)
        OR EXISTS (SELECT 1 FROM market_data.bucket_definition b WHERE b.dataset_id = p_dataset) THEN
        RAISE EXCEPTION 'aggregate preparation already exists' USING ERRCODE = '55000';
    END IF;

    INSERT INTO market_data.calendar_definition (dataset_id, root, version, digest, zone, days)
    SELECT p_dataset, c->>'root', c->>'version', c->>'digest', c->>'zone',
        COALESCE(c->'days', '[]'::jsonb)
    FROM jsonb_array_elements(p_calendars) AS c;

    INSERT INTO market_data.bucket_definition (
        dataset_id, contract_id, frame, bucket_start, root, scheduled_start, scheduled_end,
        actual_end, trading_date, week_monday, partial_range, truncated
    )
    SELECT p_dataset, d->>'contract_id', d->>'frame', (d->>'bucket_start')::timestamptz,
        d->>'root', (d->>'scheduled_start')::timestamptz, (d->>'scheduled_end')::timestamptz,
        (d->>'actual_end')::timestamptz, (d->>'trading_date')::date, (d->>'week_monday')::date,
        (d->>'partial_range')::boolean, (d->>'truncated')::boolean
    FROM jsonb_array_elements(p_definitions) AS d;

    INSERT INTO market_data.bucket_membership (
        dataset_id, contract_id, frame, bucket_start, minute_start, kind
    )
    SELECT p_dataset, m->>'contract_id', m->>'frame', (m->>'bucket_start')::timestamptz,
        (m->>'minute_start')::timestamptz, m->>'kind'
    FROM jsonb_array_elements(p_memberships) AS m;

    WITH bucket_defs AS (
        SELECT bd.*
        FROM market_data.bucket_definition bd
        WHERE bd.dataset_id = p_dataset AND bd.frame <> 'M1'
    ),
    member_counts AS (
        SELECT bm.contract_id, bm.frame, bm.bucket_start,
            count(*) AS expected,
            count(*) FILTER (WHERE bm.kind = 'SCHEDULED_TRADING') AS trading_scheduled,
            count(*) FILTER (WHERE bm.kind = 'VERIFIED_NO_TRADE') AS verified_no_trade,
            count(*) FILTER (WHERE bm.kind = 'CLOSURE') AS scheduled_closure
        FROM market_data.bucket_membership bm
        WHERE bm.dataset_id = p_dataset AND bm.frame <> 'M1'
        GROUP BY bm.contract_id, bm.frame, bm.bucket_start
    ),
    observed AS (
        SELECT bd.contract_id, bd.frame, bd.bucket_start,
            count(*) AS observed_count,
            (array_agg(c.open ORDER BY c.bar_start))[1] AS open,
            max(c.high) AS high,
            min(c.low) AS low,
            (array_agg(c.close ORDER BY c.bar_start DESC))[1] AS close,
            sum(c.volume::numeric) AS volume_sum,
            CASE WHEN count(c.dollar_volume) = count(*)
                THEN sum(c.dollar_volume) ELSE NULL END AS dollar_sum,
            CASE WHEN count(c.trade_count) = count(*)
                THEN sum(c.trade_count::numeric) ELSE NULL END AS trade_sum,
            COALESCE(bool_or(c.quality = 'INVALID'), false) AS any_invalid
        FROM bucket_defs bd
        JOIN market_data.bucket_membership bm
            ON bm.dataset_id = p_dataset
           AND bm.contract_id = bd.contract_id
           AND bm.frame = bd.frame
           AND bm.bucket_start = bd.bucket_start
           AND bm.kind = 'SCHEDULED_TRADING'
        JOIN market_data.candle_1m c
            ON c.dataset_id = p_dataset
           AND c.contract_id = bm.contract_id
           AND c.bar_start = bm.minute_start
           AND c.timeframe = '1m'
        GROUP BY bd.contract_id, bd.frame, bd.bucket_start
    )
    INSERT INTO market_data.candle_aggregate (
        dataset_id, contract_id, frame, bar_start, bar_end, availability, root,
        open, high, low, close, volume, dollar_volume, trade_count,
        expected_trading_minutes, observed_minutes, verified_no_trade_minutes,
        scheduled_closure_minutes, unknown_minutes, quality, trading_date, week_monday,
        partial_range, truncated
    )
    SELECT bd.dataset_id, bd.contract_id, bd.frame, bd.bucket_start, bd.actual_end,
        bd.actual_end, bd.root, o.open, o.high, o.low, o.close,
        o.volume_sum::bigint,
        o.dollar_sum,
        o.trade_sum::bigint,
        m.expected,
        o.observed_count,
        m.verified_no_trade,
        m.scheduled_closure,
        m.trading_scheduled - o.observed_count,
        CASE
            WHEN o.any_invalid THEN 'INVALID'
            WHEN m.trading_scheduled - o.observed_count > 0 THEN 'UNKNOWN_GAP'
            WHEN bd.partial_range THEN 'PARTIAL_RANGE'
            WHEN bd.truncated THEN 'TRUNCATED'
            ELSE 'COMPLETE'
        END,
        bd.trading_date, bd.week_monday, bd.partial_range, bd.truncated
    FROM bucket_defs bd
    JOIN member_counts m
        ON m.contract_id = bd.contract_id
       AND m.frame = bd.frame
       AND m.bucket_start = bd.bucket_start
    JOIN observed o
        ON o.contract_id = bd.contract_id
       AND o.frame = bd.frame
       AND o.bucket_start = bd.bucket_start
    WHERE o.observed_count > 0;
END;
$$;

CREATE FUNCTION market_data.aggregate_rows(p_dataset uuid)
RETURNS TABLE (
    contract_id text,
    frame text,
    bucket_start timestamptz,
    root text,
    scheduled_start timestamptz,
    scheduled_end timestamptz,
    actual_end timestamptz,
    trading_date date,
    week_monday date,
    partial_range boolean,
    truncated boolean,
    has_candle boolean,
    bar_end timestamptz,
    availability timestamptz,
    open numeric,
    high numeric,
    low numeric,
    close numeric,
    volume bigint,
    dollar_volume numeric,
    trade_count bigint,
    expected_trading_minutes bigint,
    observed_minutes bigint,
    verified_no_trade_minutes bigint,
    scheduled_closure_minutes bigint,
    unknown_minutes bigint,
    quality text
)
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
    WITH bucket_defs AS (
        SELECT bd.*
        FROM market_data.bucket_definition bd
        WHERE bd.dataset_id = p_dataset AND bd.frame <> 'M1'
    ),
    member_counts AS (
        SELECT bm.contract_id, bm.frame, bm.bucket_start,
            count(*) AS expected,
            count(*) FILTER (WHERE bm.kind = 'SCHEDULED_TRADING') AS trading_scheduled,
            count(*) FILTER (WHERE bm.kind = 'VERIFIED_NO_TRADE') AS verified_no_trade,
            count(*) FILTER (WHERE bm.kind = 'CLOSURE') AS scheduled_closure
        FROM market_data.bucket_membership bm
        WHERE bm.dataset_id = p_dataset AND bm.frame <> 'M1'
        GROUP BY bm.contract_id, bm.frame, bm.bucket_start
    ),
    observed AS (
        SELECT bd.contract_id, bd.frame, bd.bucket_start,
            count(c.bar_start) AS observed_count,
            COALESCE(bool_or(c.quality = 'INVALID'), false) AS any_invalid
        FROM bucket_defs bd
        JOIN market_data.bucket_membership bm
            ON bm.dataset_id = p_dataset
           AND bm.contract_id = bd.contract_id
           AND bm.frame = bd.frame
           AND bm.bucket_start = bd.bucket_start
           AND bm.kind = 'SCHEDULED_TRADING'
        LEFT JOIN market_data.candle_1m c
            ON c.dataset_id = p_dataset
           AND c.contract_id = bm.contract_id
           AND c.bar_start = bm.minute_start
           AND c.timeframe = '1m'
        GROUP BY bd.contract_id, bd.frame, bd.bucket_start
    )
    SELECT bd.contract_id, bd.frame, bd.bucket_start, bd.root, bd.scheduled_start,
        bd.scheduled_end, bd.actual_end, bd.trading_date, bd.week_monday, bd.partial_range,
        bd.truncated, ca.dataset_id IS NOT NULL, ca.bar_end, ca.availability, ca.open,
        ca.high, ca.low, ca.close, ca.volume, ca.dollar_volume, ca.trade_count,
        m.expected,
        COALESCE(o.observed_count, 0),
        m.verified_no_trade,
        m.scheduled_closure,
        m.trading_scheduled - COALESCE(o.observed_count, 0),
        CASE
            WHEN COALESCE(o.any_invalid, false) THEN 'INVALID'
            WHEN m.trading_scheduled - COALESCE(o.observed_count, 0) > 0 THEN 'UNKNOWN_GAP'
            WHEN bd.partial_range THEN 'PARTIAL_RANGE'
            WHEN bd.truncated THEN 'TRUNCATED'
            ELSE 'COMPLETE'
        END
    FROM bucket_defs bd
    JOIN member_counts m
        ON m.contract_id = bd.contract_id
       AND m.frame = bd.frame
       AND m.bucket_start = bd.bucket_start
    LEFT JOIN observed o
        ON o.contract_id = bd.contract_id
       AND o.frame = bd.frame
       AND o.bucket_start = bd.bucket_start
    LEFT JOIN market_data.candle_aggregate ca
        ON ca.dataset_id = p_dataset
       AND ca.contract_id = bd.contract_id
       AND ca.frame = bd.frame
       AND ca.bar_start = bd.bucket_start
    ORDER BY bd.contract_id,
        array_position(
            ARRAY['M1', 'M5', 'M15', 'M30', 'H1', 'H4', 'D1', 'W1'], bd.frame),
        bd.bucket_start;
$$;

CREATE FUNCTION market_data.aggregate_attest(
    p_dataset uuid,
    p_schema_version text,
    p_closed_through timestamptz,
    p_mapping_digest text,
    p_parity_digest text
)
RETURNS void
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_state text;
BEGIN
    PERFORM pg_advisory_xact_lock(hashtextextended(p_dataset::text, 0));
    SELECT g.state INTO v_state
    FROM market_data.dataset_generation g
    WHERE g.dataset_id = p_dataset;
    IF NOT FOUND OR v_state <> 'STAGED' THEN
        RAISE EXCEPTION 'generation is not staged' USING ERRCODE = '55000';
    END IF;
    IF EXISTS (SELECT 1 FROM market_data.aggregate_attestation a WHERE a.dataset_id = p_dataset) THEN
        RAISE EXCEPTION 'aggregate attestation already exists' USING ERRCODE = '55000';
    END IF;
    INSERT INTO market_data.aggregate_attestation (
        dataset_id, schema_version, closed_through, mapping_digest, parity_digest
    ) VALUES (
        p_dataset, p_schema_version, p_closed_through, p_mapping_digest, p_parity_digest
    );
END;
$$;

CREATE FUNCTION market_data.aggregate_attestation(p_dataset uuid)
RETURNS TABLE (
    schema_version text,
    closed_through timestamptz,
    mapping_digest text,
    parity_digest text
)
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
    SELECT a.schema_version, a.closed_through, a.mapping_digest, a.parity_digest
    FROM market_data.aggregate_attestation a
    WHERE a.dataset_id = p_dataset;
$$;

REVOKE ALL ON FUNCTION market_data.aggregate_prepare(uuid, jsonb, jsonb, jsonb, timestamptz)
    FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.aggregate_rows(uuid) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.aggregate_attest(uuid, text, timestamptz, text, text)
    FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.aggregate_attestation(uuid) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION market_data.aggregate_prepare(uuid, jsonb, jsonb, jsonb, timestamptz)
    TO market_data_writer;
GRANT EXECUTE ON FUNCTION market_data.aggregate_rows(uuid) TO market_data_writer;
GRANT EXECUTE ON FUNCTION market_data.aggregate_attest(uuid, text, timestamptz, text, text)
    TO market_data_writer;
GRANT EXECUTE ON FUNCTION market_data.aggregate_attestation(uuid) TO market_data_writer;
