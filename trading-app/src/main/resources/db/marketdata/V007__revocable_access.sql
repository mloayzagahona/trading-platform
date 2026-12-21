CREATE TABLE market_data.access_revocation (
    dataset_id uuid PRIMARY KEY REFERENCES market_data.dataset_generation,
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
    RETURN v_effective_at <= clock_timestamp();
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
    IF v_job IS NULL THEN
        RETURN true;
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
    PERFORM public.alter_job(v_job, scheduled => false);
    PERFORM pg_stat_clear_snapshot();
    IF NOT v_terminated OR EXISTS (
        SELECT 1 FROM pg_stat_activity WHERE usename = 'market_data_reader'
    ) THEN
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'market_data_reader' AND rolcanlogin) THEN
            EXECUTE 'ALTER ROLE market_data_reader NOLOGIN';
            UPDATE market_data.access_revocation SET reader_blocked = true WHERE dataset_id = p_dataset;
        END IF;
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
    IF current_setting('transaction_isolation') NOT IN ('read committed', 'read uncommitted')
        OR market_data.access_revoked(p_dataset, clock_timestamp()) THEN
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
REVOKE ALL ON FUNCTION market_data.revoke_access(uuid, timestamptz) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.drain_revoked_readers(uuid) FROM PUBLIC;
REVOKE ALL ON PROCEDURE market_data.scheduled_reader_drain(integer, jsonb) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.snapshot_assert_active(uuid) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.restore_reader_access(uuid) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.snapshot_assert_published(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION market_data.revoke_access(uuid, timestamptz) TO market_data_writer;
GRANT EXECUTE ON FUNCTION market_data.drain_revoked_readers(uuid) TO market_data_writer;
GRANT EXECUTE ON FUNCTION market_data.restore_reader_access(uuid) TO market_data_writer;
