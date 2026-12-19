-- V005 — D4 causal roll map and derived roll-aware strict eligibility.
-- Persists policy, ordered decisions (including unavailable roots), and a separate derived
-- strict_eligibility projection. Never mutates D4.1 aggregate rows. Controlled functions are
-- writer-only and migrator-owned; base relations have no direct operational grants.

CREATE TABLE market_data.roll_policy (
    dataset_id uuid PRIMARY KEY REFERENCES market_data.dataset_generation (dataset_id),
    version text NOT NULL,
    digest text NOT NULL,
    warmup_sessions integer NOT NULL CHECK (warmup_sessions >= 1),
    candidates jsonb NOT NULL
);

CREATE TABLE market_data.roll_decision (
    dataset_id uuid NOT NULL REFERENCES market_data.dataset_generation (dataset_id),
    sequence integer NOT NULL CHECK (sequence >= 0),
    root text NOT NULL,
    prior_contract_id text,
    selected_contract_id text,
    decision_time timestamptz NOT NULL,
    effective_time timestamptz NOT NULL,
    prior_volume bigint,
    selected_volume bigint,
    reason text NOT NULL,
    evidence_references jsonb NOT NULL,
    policy_digest text NOT NULL,
    unavailable boolean NOT NULL,
    PRIMARY KEY (dataset_id, sequence),
    UNIQUE (dataset_id, root, effective_time)
);

CREATE TABLE market_data.strict_eligibility (
    dataset_id uuid NOT NULL,
    contract_id text NOT NULL,
    frame text NOT NULL,
    bucket_start timestamptz NOT NULL,
    root text NOT NULL,
    eligible boolean NOT NULL,
    reason text NOT NULL,
    decision_reference text,
    PRIMARY KEY (dataset_id, contract_id, frame, bucket_start),
    FOREIGN KEY (dataset_id, contract_id, frame, bucket_start)
        REFERENCES market_data.bucket_definition (dataset_id, contract_id, frame, bucket_start)
);

CREATE TABLE market_data.roll_attestation (
    dataset_id uuid PRIMARY KEY REFERENCES market_data.dataset_generation (dataset_id),
    schema_version text NOT NULL,
    policy_version text NOT NULL,
    policy_digest text NOT NULL,
    mapping_digest text NOT NULL,
    closed_through timestamptz NOT NULL,
    decisions_digest text NOT NULL,
    projection_digest text NOT NULL,
    roll_attestation_digest text NOT NULL,
    attested_at timestamptz NOT NULL DEFAULT now()
);

REVOKE ALL PRIVILEGES ON market_data.roll_policy,
    market_data.roll_decision,
    market_data.strict_eligibility,
    market_data.roll_attestation
FROM market_data_writer, market_data_reader, PUBLIC;

CREATE FUNCTION market_data.roll_calendar(p_dataset uuid)
RETURNS TABLE (
    root text,
    version text,
    digest text,
    zone text,
    days jsonb
)
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
    SELECT c.root, c.version, c.digest, c.zone, c.days
    FROM market_data.calendar_definition c
    WHERE c.dataset_id = p_dataset
    ORDER BY c.root;
$$;

CREATE FUNCTION market_data.roll_prepare(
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
DECLARE
    v_state text;
BEGIN
    IF p_dataset IS NULL OR p_policy IS NULL OR p_decisions IS NULL OR p_projection IS NULL THEN
        RAISE EXCEPTION 'roll preparation input is incomplete' USING ERRCODE = '55000';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_dataset::text, 0));
    SELECT g.state INTO v_state
    FROM market_data.dataset_generation g
    WHERE g.dataset_id = p_dataset;
    IF NOT FOUND OR v_state <> 'STAGED' THEN
        RAISE EXCEPTION 'generation is not staged' USING ERRCODE = '55000';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM market_data.aggregate_attestation a WHERE a.dataset_id = p_dataset
    ) THEN
        RAISE EXCEPTION 'aggregate attestation is missing' USING ERRCODE = '55000';
    END IF;
    IF EXISTS (SELECT 1 FROM market_data.roll_attestation a WHERE a.dataset_id = p_dataset)
        OR EXISTS (SELECT 1 FROM market_data.roll_policy p WHERE p.dataset_id = p_dataset)
        OR EXISTS (SELECT 1 FROM market_data.roll_decision d WHERE d.dataset_id = p_dataset)
        OR EXISTS (SELECT 1 FROM market_data.strict_eligibility e WHERE e.dataset_id = p_dataset) THEN
        RAISE EXCEPTION 'roll preparation already exists' USING ERRCODE = '55000';
    END IF;

    INSERT INTO market_data.roll_policy (
        dataset_id, version, digest, warmup_sessions, candidates
    ) VALUES (
        p_dataset,
        p_policy->>'version',
        p_policy->>'digest',
        (p_policy->>'warmup_sessions')::integer,
        COALESCE(p_policy->'candidates', '[]'::jsonb)
    );

    INSERT INTO market_data.roll_decision (
        dataset_id, sequence, root, prior_contract_id, selected_contract_id, decision_time,
        effective_time, prior_volume, selected_volume, reason, evidence_references,
        policy_digest, unavailable
    )
    SELECT
        p_dataset,
        (d->>'sequence')::integer,
        d->>'root',
        d->>'prior_contract_id',
        d->>'selected_contract_id',
        (d->>'decision_time')::timestamptz,
        (d->>'effective_time')::timestamptz,
        (d->>'prior_volume')::bigint,
        (d->>'selected_volume')::bigint,
        d->>'reason',
        COALESCE(d->'evidence_references', '[]'::jsonb),
        d->>'policy_digest',
        (d->>'unavailable')::boolean
    FROM jsonb_array_elements(p_decisions) AS d;

    INSERT INTO market_data.strict_eligibility (
        dataset_id, contract_id, frame, bucket_start, root, eligible, reason, decision_reference
    )
    SELECT
        p_dataset,
        e->>'contract_id',
        e->>'frame',
        (e->>'bucket_start')::timestamptz,
        e->>'root',
        (e->>'eligible')::boolean,
        e->>'reason',
        e->>'decision_reference'
    FROM jsonb_array_elements(p_projection) AS e;

    IF EXISTS (
        SELECT 1 FROM market_data.bucket_definition b
        WHERE b.dataset_id = p_dataset AND b.frame <> 'M1'
          AND NOT EXISTS (
              SELECT 1 FROM market_data.strict_eligibility s
              WHERE s.dataset_id = b.dataset_id
                AND s.contract_id = b.contract_id
                AND s.frame = b.frame
                AND s.bucket_start = b.bucket_start))
        OR EXISTS (
            SELECT 1 FROM market_data.strict_eligibility s
            WHERE s.dataset_id = p_dataset
              AND NOT EXISTS (
                  SELECT 1 FROM market_data.bucket_definition b
                  WHERE b.dataset_id = p_dataset
                    AND b.frame <> 'M1'
                    AND b.contract_id = s.contract_id
                    AND b.frame = s.frame
                    AND b.bucket_start = s.bucket_start)) THEN
        RAISE EXCEPTION 'incomplete eligibility projection' USING ERRCODE = '55000';
    END IF;
END;
$$;

CREATE FUNCTION market_data.roll_attest(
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
DECLARE
    v_state text;
    v_policy_digest text;
    v_policy_version text;
    v_mapping_digest text;
    v_aggregate_closed_through timestamptz;
BEGIN
    PERFORM pg_advisory_xact_lock(hashtextextended(p_dataset::text, 0));
    SELECT g.state INTO v_state
    FROM market_data.dataset_generation g
    WHERE g.dataset_id = p_dataset;
    IF NOT FOUND OR v_state <> 'STAGED' THEN
        RAISE EXCEPTION 'generation is not staged' USING ERRCODE = '55000';
    END IF;
    SELECT a.mapping_digest, a.closed_through
    INTO v_mapping_digest, v_aggregate_closed_through
    FROM market_data.aggregate_attestation a
    WHERE a.dataset_id = p_dataset;
    IF NOT FOUND
        OR v_mapping_digest IS DISTINCT FROM p_mapping_digest
        OR v_aggregate_closed_through IS DISTINCT FROM p_closed_through THEN
        RAISE EXCEPTION 'aggregate attestation mismatch' USING ERRCODE = '55000';
    END IF;
    SELECT p.digest, p.version INTO v_policy_digest, v_policy_version
    FROM market_data.roll_policy p
    WHERE p.dataset_id = p_dataset;
    IF NOT FOUND
        OR v_policy_digest IS DISTINCT FROM p_policy_digest
        OR v_policy_version IS DISTINCT FROM p_policy_version THEN
        RAISE EXCEPTION 'roll policy mismatch' USING ERRCODE = '55000';
    END IF;
    IF EXISTS (SELECT 1 FROM market_data.roll_attestation a WHERE a.dataset_id = p_dataset) THEN
        RAISE EXCEPTION 'roll attestation already exists' USING ERRCODE = '55000';
    END IF;
    INSERT INTO market_data.roll_attestation (
        dataset_id, schema_version, policy_version, policy_digest, mapping_digest,
        closed_through, decisions_digest, projection_digest, roll_attestation_digest
    ) VALUES (
        p_dataset, p_schema_version, p_policy_version, p_policy_digest, p_mapping_digest,
        p_closed_through, p_decisions_digest, p_projection_digest, p_roll_attestation_digest
    );
END;
$$;

CREATE FUNCTION market_data.roll_attestation_row(p_dataset uuid)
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
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
    SELECT a.schema_version, a.policy_version, a.policy_digest, a.mapping_digest,
        a.closed_through, a.decisions_digest, a.projection_digest, a.roll_attestation_digest
    FROM market_data.roll_attestation a
    WHERE a.dataset_id = p_dataset;
$$;

REVOKE ALL ON FUNCTION market_data.roll_calendar(uuid) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.roll_prepare(uuid, jsonb, jsonb, jsonb) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.roll_attest(
    uuid, text, text, text, text, timestamptz, text, text, text) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.roll_attestation_row(uuid) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION market_data.roll_calendar(uuid) TO market_data_writer;
GRANT EXECUTE ON FUNCTION market_data.roll_prepare(uuid, jsonb, jsonb, jsonb)
    TO market_data_writer;
GRANT EXECUTE ON FUNCTION market_data.roll_attest(
    uuid, text, text, text, text, timestamptz, text, text, text) TO market_data_writer;
GRANT EXECUTE ON FUNCTION market_data.roll_attestation_row(uuid) TO market_data_writer;
