-- V003 — controlled M1 staging interface (D4 privilege cutover).
-- Revokes direct operational privileges on the registry and M1 staging relations and exposes
-- migrator-owned, search-path-pinned operations for writer staging and readback. No automatic
-- compression, retention, drop, or continuous-aggregate policy is created.
-- The reader receives no access to the staging or base relations and cannot execute writer
-- operations.

REVOKE ALL PRIVILEGES ON market_data.dataset_generation,
    market_data.dataset_current,
    market_data.candle_1m,
    market_data.dataset_metadata,
    market_data.dataset_attestation
FROM market_data_writer, market_data_reader, PUBLIC;

CREATE FUNCTION market_data.m1_state(p_dataset uuid)
RETURNS text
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
    RETURN v_state;
END;
$$;

CREATE FUNCTION market_data.m1_evidence(p_dataset uuid)
RETURNS TABLE (
    row_count bigint,
    metadata_count bigint,
    attestation_count bigint,
    metadata_source_identity text,
    metadata_schema_version text,
    metadata_logical_digest text,
    metadata_frozen_metadata jsonb,
    metadata_coverage jsonb,
    attestation_schema_version text,
    attestation_logical_digest text,
    attestation_row_count bigint,
    attestation_coverage jsonb
)
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
    SELECT
        (SELECT count(*) FROM market_data.candle_1m c WHERE c.dataset_id = p_dataset),
        (SELECT count(*) FROM market_data.dataset_metadata m WHERE m.dataset_id = p_dataset),
        (SELECT count(*) FROM market_data.dataset_attestation a WHERE a.dataset_id = p_dataset),
        m.source_identity,
        m.schema_version,
        m.logical_digest,
        m.frozen_metadata,
        m.coverage,
        a.schema_version,
        a.logical_digest,
        a.row_count,
        a.coverage
    FROM (SELECT 1) AS singleton
    LEFT JOIN market_data.dataset_metadata m ON m.dataset_id = p_dataset
    LEFT JOIN market_data.dataset_attestation a ON a.dataset_id = p_dataset;
$$;

CREATE FUNCTION market_data.m1_rows(p_dataset uuid)
RETURNS TABLE (
    contract_id text,
    timeframe text,
    bar_start timestamptz,
    bar_end timestamptz,
    open numeric,
    high numeric,
    low numeric,
    close numeric,
    volume bigint,
    dollar_volume numeric,
    trade_count bigint,
    source_bar_count bigint,
    expected_trading_minutes bigint,
    observed_minutes bigint,
    verified_no_trade_minutes bigint,
    quality text,
    source text
)
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
    SELECT
        c.contract_id,
        c.timeframe,
        c.bar_start,
        c.bar_end,
        c.open,
        c.high,
        c.low,
        c.close,
        c.volume,
        c.dollar_volume,
        c.trade_count,
        c.source_bar_count,
        c.expected_trading_minutes,
        c.observed_minutes,
        c.verified_no_trade_minutes,
        c.quality,
        c.source
    FROM market_data.candle_1m c
    WHERE c.dataset_id = p_dataset
    ORDER BY c.contract_id, c.bar_start;
$$;

CREATE FUNCTION market_data.m1_begin(p_dataset uuid)
RETURNS void
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM pg_advisory_xact_lock(hashtextextended(p_dataset::text, 0));
    IF to_regclass('pg_temp.m1_ingress') IS NOT NULL
        OR to_regclass('pg_temp.m1_attempt') IS NOT NULL THEN
        RAISE EXCEPTION 'caller-owned ingress relation exists' USING ERRCODE = '55000';
    END IF;

    CREATE TEMP TABLE pg_temp.m1_ingress (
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
        quality text NOT NULL CHECK (quality IN (
            'COMPLETE', 'TRUNCATED', 'PARTIAL_RANGE', 'UNKNOWN_GAP', 'INVALID')),
        source text NOT NULL
    ) ON COMMIT DROP;

    CREATE TEMP TABLE pg_temp.m1_attempt (
        dataset_id uuid PRIMARY KEY
    ) ON COMMIT DROP;

    INSERT INTO pg_temp.m1_attempt (dataset_id) VALUES (p_dataset);
    REVOKE ALL ON TABLE pg_temp.m1_ingress FROM PUBLIC;
    REVOKE ALL ON TABLE pg_temp.m1_attempt FROM PUBLIC;
    GRANT INSERT ON TABLE pg_temp.m1_ingress TO market_data_writer;
    IF NOT has_schema_privilege('market_data_writer', pg_my_temp_schema(), 'USAGE') THEN
        EXECUTE format(
            'GRANT USAGE ON SCHEMA %I TO market_data_writer',
            (SELECT n.nspname FROM pg_catalog.pg_namespace n
             WHERE n.oid = pg_my_temp_schema()));
    END IF;
END;
$$;

CREATE FUNCTION market_data.m1_apply(
    p_dataset uuid,
    p_metadata jsonb,
    p_attestation jsonb
)
RETURNS void
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_state text;
    v_ingress_count bigint;
    v_attempt_count bigint;
    v_attempt uuid;
    v_expected_rows bigint;
    v_actual_rows bigint;
BEGIN
    PERFORM pg_advisory_xact_lock(hashtextextended(p_dataset::text, 0));
    SELECT g.state INTO v_state
    FROM market_data.dataset_generation g
    WHERE g.dataset_id = p_dataset;
    IF FOUND THEN
        RAISE EXCEPTION 'generation already exists' USING ERRCODE = '55000';
    END IF;

    SELECT
        count(*) FILTER (
            WHERE c.relname = 'm1_ingress'
              AND c.relkind = 'r'
              AND c.relpersistence = 't'
              AND pg_get_userbyid(c.relowner) = current_user),
        count(*) FILTER (
            WHERE c.relname = 'm1_attempt'
              AND c.relkind = 'r'
              AND c.relpersistence = 't'
              AND pg_get_userbyid(c.relowner) = current_user)
    INTO v_ingress_count, v_attempt_count
    FROM pg_catalog.pg_class c
    WHERE c.relnamespace = pg_my_temp_schema()
      AND c.relname IN ('m1_ingress', 'm1_attempt');
    IF v_ingress_count <> 1 OR v_attempt_count <> 1 THEN
        RAISE EXCEPTION 'invalid ingress relation' USING ERRCODE = '55000';
    END IF;

    BEGIN
        SELECT a.dataset_id INTO v_attempt FROM pg_temp.m1_attempt a;
    EXCEPTION WHEN undefined_table THEN
        RAISE EXCEPTION 'ingress attempt is missing' USING ERRCODE = '55000';
    END;
    IF NOT FOUND OR v_attempt IS DISTINCT FROM p_dataset THEN
        RAISE EXCEPTION 'ingress attempt mismatch' USING ERRCODE = '55000';
    END IF;

    IF p_metadata IS NULL OR p_attestation IS NULL
        OR p_attestation->>'row_count' IS NULL THEN
        RAISE EXCEPTION 'attestation metadata is incomplete' USING ERRCODE = '55000';
    END IF;
    v_expected_rows := (p_attestation->>'row_count')::bigint;
    SELECT count(*) INTO v_actual_rows FROM pg_temp.m1_ingress;
    IF v_expected_rows < 0 OR v_expected_rows <> v_actual_rows THEN
        RAISE EXCEPTION 'ingress row count mismatch' USING ERRCODE = '55000';
    END IF;

    INSERT INTO market_data.dataset_generation (dataset_id, state)
    VALUES (p_dataset, 'STAGED');

    INSERT INTO market_data.candle_1m (
        dataset_id, contract_id, timeframe, bar_start, bar_end, session_date, root, venue,
        ticker, open, high, low, close, volume, dollar_volume, trade_count, source_bar_count,
        expected_trading_minutes, observed_minutes, verified_no_trade_minutes, quality, source
    )
    SELECT
        p_dataset, i.contract_id, i.timeframe, i.bar_start, i.bar_end, i.session_date, i.root,
        i.venue, i.ticker, i.open, i.high, i.low, i.close, i.volume, i.dollar_volume,
        i.trade_count, i.source_bar_count, i.expected_trading_minutes, i.observed_minutes,
        i.verified_no_trade_minutes, i.quality, i.source
    FROM pg_temp.m1_ingress i;

    INSERT INTO market_data.dataset_metadata (
        dataset_id, source_identity, schema_version, logical_digest, frozen_metadata, coverage
    ) VALUES (
        p_dataset,
        p_metadata->>'source_identity',
        p_metadata->>'schema_version',
        p_metadata->>'logical_digest',
        p_metadata->'frozen_metadata',
        p_metadata->'coverage'
    );

    INSERT INTO market_data.dataset_attestation (
        dataset_id, schema_version, logical_digest, row_count, coverage
    ) VALUES (
        p_dataset,
        p_attestation->>'schema_version',
        p_attestation->>'logical_digest',
        v_expected_rows,
        p_attestation->'coverage'
    );
END;
$$;

CREATE FUNCTION market_data.m1_quarantine(p_dataset uuid)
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
    IF NOT FOUND THEN
        INSERT INTO market_data.dataset_generation (dataset_id, state)
        VALUES (p_dataset, 'QUARANTINED');
    ELSIF v_state = 'STAGED' THEN
        UPDATE market_data.dataset_generation
        SET state = 'QUARANTINED'
        WHERE dataset_id = p_dataset;
    ELSIF v_state <> 'QUARANTINED' THEN
        RAISE EXCEPTION 'generation cannot be quarantined' USING ERRCODE = '55000';
    END IF;
END;
$$;

REVOKE ALL ON FUNCTION market_data.m1_state(uuid) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.m1_evidence(uuid) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.m1_rows(uuid) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.m1_begin(uuid) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.m1_apply(uuid, jsonb, jsonb) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.m1_quarantine(uuid) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION market_data.m1_state(uuid) TO market_data_writer;
GRANT EXECUTE ON FUNCTION market_data.m1_evidence(uuid) TO market_data_writer;
GRANT EXECUTE ON FUNCTION market_data.m1_rows(uuid) TO market_data_writer;
GRANT EXECUTE ON FUNCTION market_data.m1_begin(uuid) TO market_data_writer;
GRANT EXECUTE ON FUNCTION market_data.m1_apply(uuid, jsonb, jsonb) TO market_data_writer;
GRANT EXECUTE ON FUNCTION market_data.m1_quarantine(uuid) TO market_data_writer;
