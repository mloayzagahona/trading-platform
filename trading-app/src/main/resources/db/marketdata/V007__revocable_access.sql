-- Keyed by dataset ID without a generation foreign key so the denial tombstone survives purge.
CREATE TABLE market_data.access_revocation (
    dataset_id uuid PRIMARY KEY,
    effective_at timestamptz NOT NULL,
    recorded_at timestamptz NOT NULL DEFAULT now(),
    drain_job integer,
    reader_blocked boolean NOT NULL DEFAULT false
);

CREATE FUNCTION market_data.access_revoked(p_dataset uuid, p_now timestamptz)
RETURNS boolean
LANGUAGE sql VOLATILE SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
    SELECT EXISTS (
        SELECT 1 FROM market_data.access_revocation
        WHERE dataset_id = p_dataset AND effective_at <= p_now
    );
$$;

CREATE FUNCTION market_data.dataset_suspended(p_dataset uuid)
RETURNS boolean
LANGUAGE sql VOLATILE SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
    SELECT market_data.access_revoked(p_dataset, clock_timestamp());
$$;

CREATE FUNCTION market_data.revoke_access(p_dataset uuid, p_effective_at timestamptz)
RETURNS boolean
LANGUAGE plpgsql SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_effective_at timestamptz;
    v_job integer;
BEGIN
    IF p_dataset IS NULL OR p_effective_at IS NULL
        OR to_regclass('market_data.dataset_generation') IS NULL
        OR NOT EXISTS (SELECT 1 FROM market_data.dataset_generation WHERE dataset_id = p_dataset) THEN
        RAISE EXCEPTION 'snapshot_unavailable' USING ERRCODE = 'MD002';
    END IF;
    PERFORM pg_advisory_xact_lock(207042, 7);
    SELECT effective_at, drain_job INTO v_effective_at, v_job
    FROM market_data.access_revocation WHERE dataset_id = p_dataset;
    IF NOT FOUND THEN
        v_effective_at := p_effective_at;
        v_job := public.add_job(
            'market_data.scheduled_reader_drain'::regproc,
            interval '1 minute',
            config => jsonb_build_object('dataset_id', p_dataset),
            initial_start => GREATEST(v_effective_at, clock_timestamp()),
            fixed_schedule => false);
        INSERT INTO market_data.access_revocation (dataset_id, effective_at, drain_job)
        VALUES (p_dataset, v_effective_at, v_job);
    ELSIF p_effective_at < v_effective_at THEN
        IF v_job IS NOT NULL AND v_effective_at > clock_timestamp() THEN
            PERFORM public.alter_job(v_job, next_start => GREATEST(p_effective_at, clock_timestamp()));
        END IF;
        v_effective_at := p_effective_at;
        UPDATE market_data.access_revocation SET effective_at = v_effective_at
        WHERE dataset_id = p_dataset;
    END IF;
    IF v_effective_at > clock_timestamp() THEN
        RETURN true;
    END IF;
    RETURN market_data.drain_revoked_readers(p_dataset);
END;
$$;

CREATE FUNCTION market_data.drain_revoked_readers(p_dataset uuid)
RETURNS boolean
LANGUAGE plpgsql SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_job integer;
    v_reader integer;
    v_terminated boolean := true;
BEGIN
    PERFORM pg_advisory_xact_lock(207042, 7);
    SELECT drain_job INTO v_job FROM market_data.access_revocation
    WHERE dataset_id = p_dataset AND effective_at <= clock_timestamp();
    IF NOT FOUND THEN
        RETURN false;
    END IF;

    BEGIN
        PERFORM pg_stat_clear_snapshot();
        FOR v_reader IN SELECT pid FROM pg_stat_activity WHERE usename = 'market_data_reader' LOOP
            IF NOT pg_terminate_backend(v_reader, 1000) THEN
                v_terminated := false;
            END IF;
        END LOOP;
    EXCEPTION WHEN insufficient_privilege THEN
        v_terminated := false;
    END;
    IF v_job IS NOT NULL THEN
        PERFORM public.alter_job(v_job, scheduled => false);
    END IF;
    PERFORM pg_stat_clear_snapshot();
    IF NOT v_terminated OR EXISTS (
        SELECT 1 FROM pg_stat_activity WHERE usename = 'market_data_reader'
    ) THEN
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'market_data_reader' AND rolcanlogin) THEN
            EXECUTE 'ALTER ROLE market_data_reader NOLOGIN';
        END IF;
        UPDATE market_data.access_revocation SET reader_blocked = true WHERE dataset_id = p_dataset;
        RETURN false;
    END IF;
    UPDATE market_data.access_revocation SET drain_job = NULL WHERE dataset_id = p_dataset;
    RETURN true;
END;
$$;

CREATE PROCEDURE market_data.scheduled_reader_drain(p_job integer, p_config jsonb)
LANGUAGE plpgsql SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_dataset uuid := (p_config->>'dataset_id')::uuid;
BEGIN
    PERFORM pg_advisory_xact_lock(207042, 7);
    IF EXISTS (
        SELECT 1 FROM market_data.access_revocation
        WHERE dataset_id = v_dataset AND drain_job = p_job AND effective_at <= clock_timestamp()
    ) THEN
        PERFORM market_data.drain_revoked_readers(v_dataset);
    END IF;
END;
$$;

CREATE FUNCTION market_data.restore_reader_access(p_dataset uuid)
RETURNS boolean
LANGUAGE plpgsql SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM pg_advisory_xact_lock(207042, 7);
    PERFORM pg_stat_clear_snapshot();
    IF p_dataset IS NULL OR NOT EXISTS (
        SELECT 1 FROM market_data.access_revocation
        WHERE dataset_id = p_dataset AND reader_blocked AND effective_at <= clock_timestamp()
    ) OR EXISTS (SELECT 1 FROM pg_stat_activity WHERE usename = 'market_data_reader') THEN
        RETURN false;
    END IF;
    EXECUTE 'ALTER ROLE market_data_reader LOGIN';
    UPDATE market_data.access_revocation SET reader_blocked = false WHERE dataset_id = p_dataset;
    RETURN true;
END;
$$;

ALTER FUNCTION market_data.snapshot_assert_published(uuid) RENAME TO snapshot_assert_integrity;

CREATE FUNCTION market_data.snapshot_assert_active(p_dataset uuid)
RETURNS void
LANGUAGE plpgsql VOLATILE SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    IF current_setting('transaction_isolation') NOT IN ('read committed', 'read uncommitted') THEN
        RAISE EXCEPTION 'read_committed_required' USING ERRCODE = 'MD007';
    END IF;
    IF market_data.access_revoked(p_dataset, clock_timestamp()) THEN
        RAISE EXCEPTION 'access_suspended' USING ERRCODE = 'MD006';
    END IF;
END;
$$;

CREATE FUNCTION market_data.snapshot_assert_published(p_dataset uuid)
RETURNS void
LANGUAGE plpgsql VOLATILE SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM market_data.snapshot_assert_active(p_dataset);
    PERFORM market_data.snapshot_assert_integrity(p_dataset);
END;
$$;

CREATE OR REPLACE FUNCTION market_data.current_snapshot_id(p_profile text)
RETURNS uuid
LANGUAGE plpgsql VOLATILE SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_dataset uuid;
BEGIN
    SELECT dc.dataset_id INTO v_dataset
    FROM market_data.dataset_current dc
    JOIN market_data.dataset_generation dg
        ON dg.dataset_id = dc.dataset_id AND dg.state = 'PUBLISHED'
    JOIN market_data.dataset_snapshot_evidence e
        ON e.dataset_id = dc.dataset_id AND e.profile_id = dc.profile_id
    WHERE dc.profile_id = p_profile;
    IF FOUND THEN
        PERFORM market_data.snapshot_assert_active(v_dataset);
    END IF;
    RETURN v_dataset;
END;
$$;

REVOKE ALL ON TABLE market_data.access_revocation FROM PUBLIC, market_data_reader, market_data_writer;
REVOKE ALL ON FUNCTION market_data.access_revoked(uuid, timestamptz) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.dataset_suspended(uuid) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.revoke_access(uuid, timestamptz) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.drain_revoked_readers(uuid) FROM PUBLIC;
REVOKE ALL ON PROCEDURE market_data.scheduled_reader_drain(integer, jsonb) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.snapshot_assert_active(uuid) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.restore_reader_access(uuid) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.snapshot_assert_published(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION market_data.dataset_suspended(uuid)
    TO market_data_reader, market_data_writer;
GRANT EXECUTE ON FUNCTION market_data.revoke_access(uuid, timestamptz) TO market_data_writer;
GRANT EXECUTE ON FUNCTION market_data.restore_reader_access(uuid) TO market_data_writer;

-- Gate every dataset-scoped controlled writer entry point through the same revocation check.
ALTER FUNCTION market_data.m1_state(uuid) RENAME TO m1_state_unguarded;
CREATE OR REPLACE FUNCTION market_data.m1_state(p_dataset uuid)
RETURNS text
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM market_data.snapshot_assert_active(p_dataset);
    RETURN market_data.m1_state_unguarded(p_dataset);
END;
$$;

REVOKE ALL ON FUNCTION market_data.m1_state_unguarded(uuid) FROM PUBLIC, market_data_reader, market_data_writer;
REVOKE ALL ON FUNCTION market_data.m1_state(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION market_data.m1_state(uuid) TO market_data_writer;

ALTER FUNCTION market_data.m1_evidence(uuid) RENAME TO m1_evidence_unguarded;
CREATE OR REPLACE FUNCTION market_data.m1_evidence(p_dataset uuid)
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
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM market_data.snapshot_assert_active(p_dataset);
    RETURN QUERY SELECT * FROM market_data.m1_evidence_unguarded(p_dataset);
END;
$$;

REVOKE ALL ON FUNCTION market_data.m1_evidence_unguarded(uuid) FROM PUBLIC, market_data_reader, market_data_writer;
REVOKE ALL ON FUNCTION market_data.m1_evidence(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION market_data.m1_evidence(uuid) TO market_data_writer;

ALTER FUNCTION market_data.m1_rows(uuid) RENAME TO m1_rows_unguarded;
CREATE OR REPLACE FUNCTION market_data.m1_rows(p_dataset uuid)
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
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM market_data.snapshot_assert_active(p_dataset);
    RETURN QUERY SELECT * FROM market_data.m1_rows_unguarded(p_dataset);
END;
$$;

REVOKE ALL ON FUNCTION market_data.m1_rows_unguarded(uuid) FROM PUBLIC, market_data_reader, market_data_writer;
REVOKE ALL ON FUNCTION market_data.m1_rows(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION market_data.m1_rows(uuid) TO market_data_writer;

ALTER FUNCTION market_data.m1_begin(uuid) RENAME TO m1_begin_unguarded;
CREATE OR REPLACE FUNCTION market_data.m1_begin(p_dataset uuid)
RETURNS void
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM market_data.snapshot_assert_active(p_dataset);
    PERFORM market_data.m1_begin_unguarded(p_dataset);
END;
$$;

REVOKE ALL ON FUNCTION market_data.m1_begin_unguarded(uuid) FROM PUBLIC, market_data_reader, market_data_writer;
REVOKE ALL ON FUNCTION market_data.m1_begin(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION market_data.m1_begin(uuid) TO market_data_writer;

ALTER FUNCTION market_data.m1_apply(uuid, jsonb, jsonb) RENAME TO m1_apply_unguarded;
CREATE OR REPLACE FUNCTION market_data.m1_apply(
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
BEGIN
    PERFORM market_data.snapshot_assert_active(p_dataset);
    PERFORM market_data.m1_apply_unguarded(p_dataset, p_metadata, p_attestation);
END;
$$;

REVOKE ALL ON FUNCTION market_data.m1_apply_unguarded(uuid, jsonb, jsonb) FROM PUBLIC, market_data_reader, market_data_writer;
REVOKE ALL ON FUNCTION market_data.m1_apply(uuid, jsonb, jsonb) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION market_data.m1_apply(uuid, jsonb, jsonb) TO market_data_writer;

ALTER FUNCTION market_data.m1_quarantine(uuid) RENAME TO m1_quarantine_unguarded;
CREATE OR REPLACE FUNCTION market_data.m1_quarantine(p_dataset uuid)
RETURNS void
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM market_data.snapshot_assert_active(p_dataset);
    PERFORM market_data.m1_quarantine_unguarded(p_dataset);
END;
$$;

REVOKE ALL ON FUNCTION market_data.m1_quarantine_unguarded(uuid) FROM PUBLIC, market_data_reader, market_data_writer;
REVOKE ALL ON FUNCTION market_data.m1_quarantine(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION market_data.m1_quarantine(uuid) TO market_data_writer;

ALTER FUNCTION market_data.aggregate_prepare(uuid, jsonb, jsonb, jsonb, timestamptz) RENAME TO aggregate_prepare_unguarded;
CREATE OR REPLACE FUNCTION market_data.aggregate_prepare(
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
BEGIN
    PERFORM market_data.snapshot_assert_active(p_dataset);
    PERFORM market_data.aggregate_prepare_unguarded(p_dataset, p_calendars, p_definitions, p_memberships, p_closed_through);
END;
$$;

REVOKE ALL ON FUNCTION market_data.aggregate_prepare_unguarded(uuid, jsonb, jsonb, jsonb, timestamptz) FROM PUBLIC, market_data_reader, market_data_writer;
REVOKE ALL ON FUNCTION market_data.aggregate_prepare(uuid, jsonb, jsonb, jsonb, timestamptz) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION market_data.aggregate_prepare(uuid, jsonb, jsonb, jsonb, timestamptz) TO market_data_writer;

ALTER FUNCTION market_data.aggregate_rows(uuid) RENAME TO aggregate_rows_unguarded;
CREATE OR REPLACE FUNCTION market_data.aggregate_rows(p_dataset uuid)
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
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM market_data.snapshot_assert_active(p_dataset);
    RETURN QUERY SELECT * FROM market_data.aggregate_rows_unguarded(p_dataset);
END;
$$;

REVOKE ALL ON FUNCTION market_data.aggregate_rows_unguarded(uuid) FROM PUBLIC, market_data_reader, market_data_writer;
REVOKE ALL ON FUNCTION market_data.aggregate_rows(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION market_data.aggregate_rows(uuid) TO market_data_writer;

ALTER FUNCTION market_data.aggregate_attest(uuid, text, timestamptz, text, text) RENAME TO aggregate_attest_unguarded;
CREATE OR REPLACE FUNCTION market_data.aggregate_attest(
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
BEGIN
    PERFORM market_data.snapshot_assert_active(p_dataset);
    PERFORM market_data.aggregate_attest_unguarded(p_dataset, p_schema_version, p_closed_through, p_mapping_digest, p_parity_digest);
END;
$$;

REVOKE ALL ON FUNCTION market_data.aggregate_attest_unguarded(uuid, text, timestamptz, text, text) FROM PUBLIC, market_data_reader, market_data_writer;
REVOKE ALL ON FUNCTION market_data.aggregate_attest(uuid, text, timestamptz, text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION market_data.aggregate_attest(uuid, text, timestamptz, text, text) TO market_data_writer;

ALTER FUNCTION market_data.aggregate_attestation(uuid) RENAME TO aggregate_attestation_unguarded;
CREATE OR REPLACE FUNCTION market_data.aggregate_attestation(p_dataset uuid)
RETURNS TABLE (
    schema_version text,
    closed_through timestamptz,
    mapping_digest text,
    parity_digest text
)
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM market_data.snapshot_assert_active(p_dataset);
    RETURN QUERY SELECT * FROM market_data.aggregate_attestation_unguarded(p_dataset);
END;
$$;

REVOKE ALL ON FUNCTION market_data.aggregate_attestation_unguarded(uuid) FROM PUBLIC, market_data_reader, market_data_writer;
REVOKE ALL ON FUNCTION market_data.aggregate_attestation(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION market_data.aggregate_attestation(uuid) TO market_data_writer;

ALTER FUNCTION market_data.roll_calendar(uuid) RENAME TO roll_calendar_unguarded;
CREATE OR REPLACE FUNCTION market_data.roll_calendar(p_dataset uuid)
RETURNS TABLE (
    root text,
    version text,
    digest text,
    zone text,
    days jsonb
)
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM market_data.snapshot_assert_active(p_dataset);
    RETURN QUERY SELECT * FROM market_data.roll_calendar_unguarded(p_dataset);
END;
$$;

REVOKE ALL ON FUNCTION market_data.roll_calendar_unguarded(uuid) FROM PUBLIC, market_data_reader, market_data_writer;
REVOKE ALL ON FUNCTION market_data.roll_calendar(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION market_data.roll_calendar(uuid) TO market_data_writer;

ALTER FUNCTION market_data.roll_prepare(uuid, jsonb, jsonb, jsonb) RENAME TO roll_prepare_unguarded;
CREATE OR REPLACE FUNCTION market_data.roll_prepare(
    p_dataset uuid,
    p_policy jsonb,
    p_decisions jsonb,
    p_projection jsonb
)
RETURNS void
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM market_data.snapshot_assert_active(p_dataset);
    PERFORM market_data.roll_prepare_unguarded(p_dataset, p_policy, p_decisions, p_projection);
END;
$$;

REVOKE ALL ON FUNCTION market_data.roll_prepare_unguarded(uuid, jsonb, jsonb, jsonb) FROM PUBLIC, market_data_reader, market_data_writer;
REVOKE ALL ON FUNCTION market_data.roll_prepare(uuid, jsonb, jsonb, jsonb) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION market_data.roll_prepare(uuid, jsonb, jsonb, jsonb) TO market_data_writer;

ALTER FUNCTION market_data.roll_attest(uuid, text, text, text, text, timestamptz, text, text, text) RENAME TO roll_attest_unguarded;
CREATE OR REPLACE FUNCTION market_data.roll_attest(
    p_dataset uuid,
    p_schema_version text,
    p_policy_version text,
    p_policy_digest text,
    p_mapping_digest text,
    p_closed_through timestamptz,
    p_decisions_digest text,
    p_projection_digest text,
    p_roll_attestation_digest text
)
RETURNS void
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM market_data.snapshot_assert_active(p_dataset);
    PERFORM market_data.roll_attest_unguarded(p_dataset, p_schema_version, p_policy_version, p_policy_digest, p_mapping_digest, p_closed_through, p_decisions_digest, p_projection_digest, p_roll_attestation_digest);
END;
$$;

REVOKE ALL ON FUNCTION market_data.roll_attest_unguarded(uuid, text, text, text, text, timestamptz, text, text, text) FROM PUBLIC, market_data_reader, market_data_writer;
REVOKE ALL ON FUNCTION market_data.roll_attest(uuid, text, text, text, text, timestamptz, text, text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION market_data.roll_attest(uuid, text, text, text, text, timestamptz, text, text, text) TO market_data_writer;

ALTER FUNCTION market_data.roll_attestation_row(uuid) RENAME TO roll_attestation_row_unguarded;
CREATE OR REPLACE FUNCTION market_data.roll_attestation_row(p_dataset uuid)
RETURNS TABLE (
    schema_version text,
    policy_version text,
    policy_digest text,
    mapping_digest text,
    closed_through timestamptz,
    decisions_digest text,
    projection_digest text,
    roll_attestation_digest text
)
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM market_data.snapshot_assert_active(p_dataset);
    RETURN QUERY SELECT * FROM market_data.roll_attestation_row_unguarded(p_dataset);
END;
$$;

REVOKE ALL ON FUNCTION market_data.roll_attestation_row_unguarded(uuid) FROM PUBLIC, market_data_reader, market_data_writer;
REVOKE ALL ON FUNCTION market_data.roll_attestation_row(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION market_data.roll_attestation_row(uuid) TO market_data_writer;

ALTER FUNCTION market_data.publication_status(text, uuid) RENAME TO publication_status_unguarded;
CREATE OR REPLACE FUNCTION market_data.publication_status(p_profile text, p_dataset uuid)
RETURNS TABLE (
    current_dataset_id uuid,
    candidate_state text,
    committed_evidence boolean,
    content_digest text
)
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM market_data.snapshot_assert_active(p_dataset);
    RETURN QUERY SELECT * FROM market_data.publication_status_unguarded(p_profile, p_dataset);
END;
$$;

REVOKE ALL ON FUNCTION market_data.publication_status_unguarded(text, uuid) FROM PUBLIC, market_data_reader, market_data_writer;
REVOKE ALL ON FUNCTION market_data.publication_status(text, uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION market_data.publication_status(text, uuid) TO market_data_writer;

ALTER FUNCTION market_data.publish_snapshot(text, uuid, uuid, jsonb) RENAME TO publish_snapshot_unguarded;
CREATE OR REPLACE FUNCTION market_data.publish_snapshot(
    p_profile text,
    p_dataset uuid,
    p_prior uuid,
    p_evidence jsonb
)
RETURNS void
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM market_data.snapshot_assert_active(p_dataset);
    PERFORM market_data.publish_snapshot_unguarded(p_profile, p_dataset, p_prior, p_evidence);
END;
$$;

REVOKE ALL ON FUNCTION market_data.publish_snapshot_unguarded(text, uuid, uuid, jsonb) FROM PUBLIC, market_data_reader, market_data_writer;
REVOKE ALL ON FUNCTION market_data.publish_snapshot(text, uuid, uuid, jsonb) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION market_data.publish_snapshot(text, uuid, uuid, jsonb) TO market_data_writer;
