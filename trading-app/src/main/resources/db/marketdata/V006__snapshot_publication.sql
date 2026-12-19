-- V006 — D4 snapshot publication evidence, atomic publication, and controlled status.
-- Persists one profile-bound evidence package per generation and atomically marks the generation
-- PUBLISHED while switching the profile pointer. No operational role has direct base access.

CREATE TABLE market_data.dataset_snapshot_evidence (
    dataset_id uuid PRIMARY KEY REFERENCES market_data.dataset_generation (dataset_id),
    profile_id text NOT NULL CHECK (btrim(profile_id) <> ''),
    rights_reference text NOT NULL,
    rights_source text NOT NULL,
    rights_account text NOT NULL,
    rights_valid_from timestamptz NOT NULL,
    rights_valid_until timestamptz NOT NULL,
    lineage_kind text NOT NULL CHECK (lineage_kind IN ('DIRECT', 'REFRESH')),
    plan_id text NOT NULL,
    plan_fingerprint text NOT NULL,
    archive_manifest_digest text NOT NULL,
    receipt_id text NOT NULL,
    receipt_digest text NOT NULL,
    lineage_dataset_id uuid NOT NULL,
    lineage_logical_digest text NOT NULL,
    previous_plan_id text,
    previous_dataset_id text,
    previous_logical_digest text,
    revision_id text,
    revision_digest text,
    approval_status text,
    schedule_version text NOT NULL,
    schedule_hash text NOT NULL,
    calendar_identity text NOT NULL,
    calendar_digest text NOT NULL,
    mapping_digest text NOT NULL,
    parity_digest text NOT NULL,
    policy_digest text NOT NULL,
    roll_attestation_digest text NOT NULL,
    eligibility_digest text NOT NULL,
    m1_logical_digest text NOT NULL,
    m1_coverage jsonb NOT NULL,
    content_digest text NOT NULL,
    published_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (profile_id, dataset_id)
);

ALTER TABLE market_data.dataset_current
    ADD CONSTRAINT dataset_current_profile_nonblank CHECK (btrim(profile_id) <> '');
ALTER TABLE market_data.dataset_current
    ADD CONSTRAINT dataset_current_evidence_fk
    FOREIGN KEY (profile_id, dataset_id)
    REFERENCES market_data.dataset_snapshot_evidence (profile_id, dataset_id);

REVOKE ALL PRIVILEGES ON market_data.dataset_snapshot_evidence
FROM market_data_writer, market_data_reader, PUBLIC;

CREATE FUNCTION market_data.publication_status(p_profile text, p_dataset uuid)
RETURNS TABLE (
    current_dataset_id uuid,
    candidate_state text,
    committed_evidence boolean,
    content_digest text
)
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
    SELECT dc.dataset_id, dg.state, (e.dataset_id IS NOT NULL), e.content_digest
    FROM (SELECT 1) AS singleton
    LEFT JOIN market_data.dataset_generation dg ON dg.dataset_id = p_dataset
    LEFT JOIN market_data.dataset_current dc ON dc.profile_id = p_profile
    LEFT JOIN market_data.dataset_snapshot_evidence e
        ON e.dataset_id = p_dataset AND e.profile_id = p_profile;
$$;

CREATE FUNCTION market_data.publish_snapshot(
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
DECLARE
    v_state text;
    v_current uuid;
    v_existing_profile text;
    v_existing_digest text;
    v_metadata_source text;
    v_metadata_digest text;
    v_metadata_coverage jsonb;
    v_schedule_version text;
    v_schedule_hash text;
    v_attestation_digest text;
    v_attestation_coverage jsonb;
    v_attestation_rows bigint;
    v_calendar_identity text;
    v_agg_mapping text;
    v_agg_parity text;
    v_roll_mapping text;
    v_roll_policy text;
    v_roll_digest text;
    v_roll_projection text;
    v_roll_closed_through timestamptz;
    v_roll_policy_row text;
BEGIN
    IF p_profile IS NULL OR btrim(p_profile) = '' OR p_dataset IS NULL
        OR p_evidence IS NULL OR jsonb_typeof(p_evidence) <> 'object' THEN
        RAISE EXCEPTION 'publication_evidence_invalid' USING ERRCODE = 'MD003';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended('profile:' || p_profile, 1));
    PERFORM pg_advisory_xact_lock(hashtextextended(p_dataset::text, 0));

    SELECT g.state INTO v_state
    FROM market_data.dataset_generation g
    WHERE g.dataset_id = p_dataset;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'snapshot_unavailable' USING ERRCODE = 'MD002';
    END IF;
    SELECT c.dataset_id INTO v_current
    FROM market_data.dataset_current c
    WHERE c.profile_id = p_profile;
    SELECT e.profile_id, e.content_digest INTO v_existing_profile, v_existing_digest
    FROM market_data.dataset_snapshot_evidence e
    WHERE e.dataset_id = p_dataset;

    IF v_state = 'PUBLISHED' THEN
        IF v_current = p_dataset
            AND p_prior = p_dataset
            AND v_existing_profile = p_profile
            AND v_existing_digest = p_evidence->>'content_digest' THEN
            RETURN;
        END IF;
        RAISE EXCEPTION 'publication_conflict' USING ERRCODE = 'MD001';
    END IF;
    IF v_state <> 'STAGED' THEN
        RAISE EXCEPTION 'snapshot_unavailable' USING ERRCODE = 'MD002';
    END IF;
    IF v_existing_profile IS NOT NULL THEN
        RAISE EXCEPTION 'publication_conflict' USING ERRCODE = 'MD001';
    END IF;
    IF v_current IS NULL THEN
        IF p_prior IS NOT NULL THEN
            RAISE EXCEPTION 'publication_conflict' USING ERRCODE = 'MD001';
        END IF;
    ELSE
        IF p_prior IS NULL OR p_prior IS DISTINCT FROM v_current THEN
            RAISE EXCEPTION 'publication_conflict' USING ERRCODE = 'MD001';
        END IF;
    END IF;

    IF COALESCE(btrim(p_evidence->>'rights_reference'), '') = ''
        OR COALESCE(btrim(p_evidence->>'rights_source'), '') = ''
        OR COALESCE(btrim(p_evidence->>'rights_account'), '') = ''
        OR COALESCE(btrim(p_evidence->>'lineage_kind'), '') = ''
        OR COALESCE(btrim(p_evidence->>'plan_id'), '') = ''
        OR COALESCE(btrim(p_evidence->>'plan_fingerprint'), '') = ''
        OR COALESCE(btrim(p_evidence->>'archive_manifest_digest'), '') = ''
        OR COALESCE(btrim(p_evidence->>'receipt_id'), '') = ''
        OR COALESCE(btrim(p_evidence->>'receipt_digest'), '') = ''
        OR COALESCE(btrim(p_evidence->>'lineage_dataset_id'), '') = ''
        OR COALESCE(btrim(p_evidence->>'lineage_logical_digest'), '') = ''
        OR COALESCE(btrim(p_evidence->>'schedule_version'), '') = ''
        OR COALESCE(btrim(p_evidence->>'schedule_hash'), '') = ''
        OR COALESCE(btrim(p_evidence->>'calendar_identity'), '') = ''
        OR COALESCE(btrim(p_evidence->>'calendar_digest'), '') = ''
        OR COALESCE(btrim(p_evidence->>'mapping_digest'), '') = ''
        OR COALESCE(btrim(p_evidence->>'parity_digest'), '') = ''
        OR COALESCE(btrim(p_evidence->>'policy_digest'), '') = ''
        OR COALESCE(btrim(p_evidence->>'roll_attestation_digest'), '') = ''
        OR COALESCE(btrim(p_evidence->>'eligibility_digest'), '') = ''
        OR COALESCE(btrim(p_evidence->>'m1_logical_digest'), '') = ''
        OR COALESCE(btrim(p_evidence->>'content_digest'), '') = ''
        OR p_evidence->>'lineage_kind' NOT IN ('DIRECT', 'REFRESH')
        OR p_evidence->'m1_coverage' IS NULL
        OR jsonb_typeof(p_evidence->'m1_coverage') <> 'object' THEN
        RAISE EXCEPTION 'publication_evidence_invalid' USING ERRCODE = 'MD003';
    END IF;
    IF p_evidence->>'rights_valid_from' IS NULL
        OR p_evidence->>'rights_valid_until' IS NULL
        OR now() < (p_evidence->>'rights_valid_from')::timestamptz
        OR now() >= (p_evidence->>'rights_valid_until')::timestamptz THEN
        RAISE EXCEPTION 'publication_evidence_invalid' USING ERRCODE = 'MD003';
    END IF;
    IF (p_evidence->>'lineage_dataset_id') <> p_dataset::text THEN
        RAISE EXCEPTION 'publication_evidence_invalid' USING ERRCODE = 'MD003';
    END IF;

    SELECT m.source_identity,
           m.logical_digest,
           m.coverage,
           m.frozen_metadata->'schedule'->>'version',
           m.frozen_metadata->'manifestHashes'->>'schedule'
    INTO v_metadata_source, v_metadata_digest, v_metadata_coverage,
         v_schedule_version, v_schedule_hash
    FROM market_data.dataset_metadata m
    WHERE m.dataset_id = p_dataset;
    IF NOT FOUND
        OR v_metadata_source IS DISTINCT FROM p_evidence->>'rights_source'
        OR v_metadata_digest IS DISTINCT FROM p_evidence->>'m1_logical_digest'
        OR v_metadata_coverage IS DISTINCT FROM (p_evidence->'m1_coverage')
        OR v_schedule_version IS DISTINCT FROM p_evidence->>'schedule_version'
        OR v_schedule_hash IS DISTINCT FROM p_evidence->>'schedule_hash' THEN
        RAISE EXCEPTION 'publication_evidence_invalid' USING ERRCODE = 'MD003';
    END IF;

    SELECT a.logical_digest, a.coverage, a.row_count
    INTO v_attestation_digest, v_attestation_coverage, v_attestation_rows
    FROM market_data.dataset_attestation a
    WHERE a.dataset_id = p_dataset;
    IF NOT FOUND
        OR v_attestation_digest IS DISTINCT FROM p_evidence->>'m1_logical_digest'
        OR v_attestation_coverage IS DISTINCT FROM (p_evidence->'m1_coverage')
        OR v_attestation_rows IS DISTINCT FROM (
            SELECT count(*) FROM market_data.candle_1m c WHERE c.dataset_id = p_dataset)
        OR p_evidence->>'lineage_logical_digest' IS DISTINCT FROM v_attestation_digest THEN
        RAISE EXCEPTION 'publication_evidence_invalid' USING ERRCODE = 'MD003';
    END IF;

    SELECT string_agg(
               c.root || '|' || c.version || '|' || c.digest || '|' || c.zone,
               E'\n' ORDER BY c.root)
    INTO v_calendar_identity
    FROM market_data.calendar_definition c
    WHERE c.dataset_id = p_dataset;
    IF v_calendar_identity IS NULL
        OR v_calendar_identity IS DISTINCT FROM p_evidence->>'calendar_identity'
        OR encode(sha256(convert_to(v_calendar_identity, 'UTF8')), 'hex')
            IS DISTINCT FROM p_evidence->>'calendar_digest' THEN
        RAISE EXCEPTION 'publication_evidence_invalid' USING ERRCODE = 'MD003';
    END IF;

    SELECT a.mapping_digest, a.parity_digest
    INTO v_agg_mapping, v_agg_parity
    FROM market_data.aggregate_attestation a
    WHERE a.dataset_id = p_dataset;
    IF NOT FOUND
        OR v_agg_mapping IS DISTINCT FROM p_evidence->>'mapping_digest'
        OR v_agg_parity IS DISTINCT FROM p_evidence->>'parity_digest' THEN
        RAISE EXCEPTION 'publication_evidence_invalid' USING ERRCODE = 'MD003';
    END IF;

    SELECT r.mapping_digest, r.policy_digest, r.roll_attestation_digest,
           r.projection_digest, r.closed_through
    INTO v_roll_mapping, v_roll_policy, v_roll_digest, v_roll_projection, v_roll_closed_through
    FROM market_data.roll_attestation r
    WHERE r.dataset_id = p_dataset;
    SELECT p.digest INTO v_roll_policy_row
    FROM market_data.roll_policy p
    WHERE p.dataset_id = p_dataset;
    IF NOT FOUND
        OR v_roll_mapping IS DISTINCT FROM p_evidence->>'mapping_digest'
        OR v_roll_policy IS DISTINCT FROM p_evidence->>'policy_digest'
        OR v_roll_policy_row IS DISTINCT FROM p_evidence->>'policy_digest'
        OR v_roll_digest IS DISTINCT FROM p_evidence->>'roll_attestation_digest'
        OR v_roll_projection IS DISTINCT FROM p_evidence->>'eligibility_digest'
        OR v_roll_closed_through IS DISTINCT FROM (
            SELECT a.closed_through FROM market_data.aggregate_attestation a
            WHERE a.dataset_id = p_dataset) THEN
        RAISE EXCEPTION 'publication_evidence_invalid' USING ERRCODE = 'MD003';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM market_data.bucket_definition b
        WHERE b.dataset_id = p_dataset AND b.frame <> 'M1')
        OR EXISTS (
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
                    AND b.bucket_start = s.bucket_start))
        OR NOT EXISTS (
            SELECT 1 FROM market_data.calendar_definition c WHERE c.dataset_id = p_dataset)
        OR EXISTS (
            SELECT 1 FROM market_data.bucket_definition b
            WHERE b.dataset_id = p_dataset
              AND NOT EXISTS (
                  SELECT 1 FROM market_data.calendar_definition c
                  WHERE c.dataset_id = b.dataset_id AND c.root = b.root)) THEN
        RAISE EXCEPTION 'publication_evidence_invalid' USING ERRCODE = 'MD003';
    END IF;

    INSERT INTO market_data.dataset_snapshot_evidence (
        dataset_id, profile_id, rights_reference, rights_source, rights_account,
        rights_valid_from, rights_valid_until, lineage_kind, plan_id, plan_fingerprint,
        archive_manifest_digest, receipt_id, receipt_digest, lineage_dataset_id,
        lineage_logical_digest, previous_plan_id, previous_dataset_id, previous_logical_digest,
        revision_id, revision_digest, approval_status, schedule_version, schedule_hash,
        calendar_identity, calendar_digest, mapping_digest, parity_digest, policy_digest,
        roll_attestation_digest, eligibility_digest, m1_logical_digest, m1_coverage,
        content_digest
    ) VALUES (
        p_dataset,
        p_profile,
        p_evidence->>'rights_reference',
        p_evidence->>'rights_source',
        p_evidence->>'rights_account',
        (p_evidence->>'rights_valid_from')::timestamptz,
        (p_evidence->>'rights_valid_until')::timestamptz,
        p_evidence->>'lineage_kind',
        p_evidence->>'plan_id',
        p_evidence->>'plan_fingerprint',
        p_evidence->>'archive_manifest_digest',
        p_evidence->>'receipt_id',
        p_evidence->>'receipt_digest',
        (p_evidence->>'lineage_dataset_id')::uuid,
        p_evidence->>'lineage_logical_digest',
        p_evidence->>'previous_plan_id',
        p_evidence->>'previous_dataset_id',
        p_evidence->>'previous_logical_digest',
        p_evidence->>'revision_id',
        p_evidence->>'revision_digest',
        p_evidence->>'approval_status',
        p_evidence->>'schedule_version',
        p_evidence->>'schedule_hash',
        p_evidence->>'calendar_identity',
        p_evidence->>'calendar_digest',
        p_evidence->>'mapping_digest',
        p_evidence->>'parity_digest',
        p_evidence->>'policy_digest',
        p_evidence->>'roll_attestation_digest',
        p_evidence->>'eligibility_digest',
        p_evidence->>'m1_logical_digest',
        p_evidence->'m1_coverage',
        p_evidence->>'content_digest'
    );

    UPDATE market_data.dataset_generation
    SET state = 'PUBLISHED'
    WHERE dataset_id = p_dataset AND state = 'STAGED';
    IF NOT FOUND THEN
        RAISE EXCEPTION 'publication_conflict' USING ERRCODE = 'MD001';
    END IF;
    INSERT INTO market_data.dataset_current (profile_id, dataset_id)
    VALUES (p_profile, p_dataset)
    ON CONFLICT (profile_id) DO UPDATE SET dataset_id = EXCLUDED.dataset_id;
END;
$$;

REVOKE ALL ON FUNCTION market_data.publication_status(text, uuid) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.publish_snapshot(text, uuid, uuid, jsonb) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION market_data.publication_status(text, uuid) TO market_data_writer;
GRANT EXECUTE ON FUNCTION market_data.publish_snapshot(text, uuid, uuid, jsonb)
    TO market_data_writer;

-- Published-only reader interface.
CREATE FUNCTION market_data.snapshot_assert_published(p_dataset uuid)
RETURNS void
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_state text;
    v_evidence market_data.dataset_snapshot_evidence%ROWTYPE;
BEGIN
    SELECT g.state INTO v_state
    FROM market_data.dataset_generation g
    WHERE g.dataset_id = p_dataset;
    IF NOT FOUND OR v_state <> 'PUBLISHED' THEN
        RAISE EXCEPTION 'snapshot_unavailable' USING ERRCODE = 'MD002';
    END IF;
    SELECT e.* INTO v_evidence
    FROM market_data.dataset_snapshot_evidence e
    WHERE e.dataset_id = p_dataset;
    IF NOT FOUND
        OR btrim(v_evidence.profile_id) = ''
        OR COALESCE(btrim(v_evidence.rights_reference), '') = ''
        OR COALESCE(btrim(v_evidence.rights_source), '') = ''
        OR COALESCE(btrim(v_evidence.rights_account), '') = ''
        OR v_evidence.rights_valid_from IS NULL
        OR v_evidence.rights_valid_until IS NULL
        OR COALESCE(btrim(v_evidence.plan_id), '') = ''
        OR COALESCE(btrim(v_evidence.plan_fingerprint), '') = ''
        OR COALESCE(btrim(v_evidence.archive_manifest_digest), '') = ''
        OR COALESCE(btrim(v_evidence.receipt_id), '') = ''
        OR COALESCE(btrim(v_evidence.receipt_digest), '') = ''
        OR COALESCE(btrim(v_evidence.calendar_digest), '') = ''
        OR COALESCE(btrim(v_evidence.mapping_digest), '') = ''
        OR COALESCE(btrim(v_evidence.parity_digest), '') = ''
        OR COALESCE(btrim(v_evidence.policy_digest), '') = ''
        OR COALESCE(btrim(v_evidence.roll_attestation_digest), '') = ''
        OR COALESCE(btrim(v_evidence.eligibility_digest), '') = ''
        OR COALESCE(btrim(v_evidence.m1_logical_digest), '') = ''
        OR COALESCE(btrim(v_evidence.content_digest), '') = ''
        OR v_evidence.lineage_dataset_id IS DISTINCT FROM p_dataset
        OR v_evidence.lineage_kind NOT IN ('DIRECT', 'REFRESH') THEN
        RAISE EXCEPTION 'snapshot_corrupt' USING ERRCODE = 'MD004';
    END IF;
    IF NOT EXISTS (
        SELECT 1
        FROM market_data.dataset_metadata m
        JOIN market_data.dataset_attestation a ON a.dataset_id = m.dataset_id
        WHERE m.dataset_id = p_dataset
          AND m.logical_digest = a.logical_digest
          AND m.coverage = a.coverage
          AND m.logical_digest = v_evidence.m1_logical_digest
          AND m.coverage = v_evidence.m1_coverage
          AND m.frozen_metadata->'schedule'->>'version' = v_evidence.schedule_version
          AND m.frozen_metadata->'manifestHashes'->>'schedule' = v_evidence.schedule_hash
    ) THEN
        RAISE EXCEPTION 'snapshot_corrupt' USING ERRCODE = 'MD004';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM market_data.aggregate_attestation a
        WHERE a.dataset_id = p_dataset
          AND a.mapping_digest = v_evidence.mapping_digest
          AND a.parity_digest = v_evidence.parity_digest
    ) THEN
        RAISE EXCEPTION 'snapshot_corrupt' USING ERRCODE = 'MD004';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM market_data.roll_attestation r
        WHERE r.dataset_id = p_dataset
          AND r.mapping_digest = v_evidence.mapping_digest
          AND r.policy_digest = v_evidence.policy_digest
          AND r.roll_attestation_digest = v_evidence.roll_attestation_digest
          AND r.projection_digest = v_evidence.eligibility_digest
    ) OR NOT EXISTS (
        SELECT 1 FROM market_data.roll_policy p
        WHERE p.dataset_id = p_dataset AND p.digest = v_evidence.policy_digest
    ) THEN
        RAISE EXCEPTION 'snapshot_corrupt' USING ERRCODE = 'MD004';
    END IF;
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
                    AND b.bucket_start = s.bucket_start))
        OR NOT EXISTS (
            SELECT 1 FROM market_data.calendar_definition c WHERE c.dataset_id = p_dataset)
        OR (
            SELECT string_agg(
                       c.root || '|' || c.version || '|' || c.digest || '|' || c.zone,
                       E'\n' ORDER BY c.root)
            FROM market_data.calendar_definition c
            WHERE c.dataset_id = p_dataset
        ) IS DISTINCT FROM v_evidence.calendar_identity
        OR encode(sha256(convert_to(v_evidence.calendar_identity, 'UTF8')), 'hex')
            IS DISTINCT FROM v_evidence.calendar_digest THEN
        RAISE EXCEPTION 'snapshot_corrupt' USING ERRCODE = 'MD004';
    END IF;
END;
$$;

CREATE FUNCTION market_data.current_snapshot_id(p_profile text)
RETURNS uuid
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
    SELECT dc.dataset_id
    FROM market_data.dataset_current dc
    JOIN market_data.dataset_generation dg
        ON dg.dataset_id = dc.dataset_id AND dg.state = 'PUBLISHED'
    JOIN market_data.dataset_snapshot_evidence e
        ON e.dataset_id = dc.dataset_id AND e.profile_id = dc.profile_id
    WHERE dc.profile_id = p_profile;
$$;

CREATE FUNCTION market_data.snapshot_metadata(p_dataset uuid)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_result jsonb;
BEGIN
    PERFORM market_data.snapshot_assert_published(p_dataset);
    SELECT jsonb_build_object(
        'profile_id', e.profile_id,
        'dataset_id', p_dataset::text,
        'source_identity', m.source_identity,
        'schedule_version', e.schedule_version,
        'schedule_hash', e.schedule_hash,
        'rights_reference', e.rights_reference,
        'calendar_identity', e.calendar_identity,
        'calendar_digest', e.calendar_digest,
        'mapping_digest', e.mapping_digest,
        'parity_digest', e.parity_digest,
        'policy_digest', e.policy_digest,
        'roll_attestation_digest', e.roll_attestation_digest,
        'eligibility_digest', e.eligibility_digest,
        'm1_logical_digest', e.m1_logical_digest,
        'm1_coverage', e.m1_coverage,
        'content_digest', e.content_digest,
        'rights_source', e.rights_source,
        'rights_account', e.rights_account,
        'rights_valid_from', e.rights_valid_from,
        'rights_valid_until', e.rights_valid_until,
        'lineage_kind', e.lineage_kind,
        'plan_id', e.plan_id,
        'plan_fingerprint', e.plan_fingerprint,
        'archive_manifest_digest', e.archive_manifest_digest,
        'receipt_id', e.receipt_id,
        'receipt_digest', e.receipt_digest,
        'previous_plan_id', e.previous_plan_id,
        'previous_dataset_id', e.previous_dataset_id,
        'previous_logical_digest', e.previous_logical_digest,
        'revision_id', e.revision_id,
        'revision_digest', e.revision_digest,
        'approval_status', e.approval_status,
        'contracts', COALESCE(m.frozen_metadata->'contracts', '[]'::jsonb),
        'calendars', COALESCE((
            SELECT jsonb_agg(
                jsonb_build_object(
                    'root', c.root, 'version', c.version, 'digest', c.digest, 'zone', c.zone)
                ORDER BY c.root)
            FROM market_data.calendar_definition c
            WHERE c.dataset_id = p_dataset), '[]'::jsonb),
        'definitions', COALESCE((
            SELECT jsonb_agg(
                to_jsonb(r)
                ORDER BY r.contract_id,
                    array_position(
                        ARRAY['M1','M5','M15','M30','H1','H4','D1','W1'], r.frame),
                    r.bucket_start)
            FROM market_data.aggregate_rows(p_dataset) r), '[]'::jsonb),
        'm1_definitions', COALESCE((
            SELECT jsonb_agg(
                jsonb_build_object(
                    'contract_id', bd.contract_id,
                    'frame', bd.frame,
                    'bucket_start', bd.bucket_start,
                    'root', bd.root,
                    'scheduled_start', bd.scheduled_start,
                    'scheduled_end', bd.scheduled_end,
                    'actual_end', bd.actual_end,
                    'trading_date', bd.trading_date,
                    'week_monday', bd.week_monday,
                    'partial_range', bd.partial_range,
                    'truncated', bd.truncated,
                    'has_candle', c.bar_start IS NOT NULL,
                    'expected_trading_minutes',
                        COALESCE(c.expected_trading_minutes, 1),
                    'observed_minutes', COALESCE(c.observed_minutes, 0),
                    'verified_no_trade_minutes',
                        COALESCE(c.verified_no_trade_minutes,
                            CASE WHEN bm.kind = 'VERIFIED_NO_TRADE' THEN 1 ELSE 0 END),
                    'scheduled_closure_minutes',
                        CASE WHEN c.bar_start IS NULL AND bm.kind = 'CLOSURE'
                            THEN 1 ELSE 0 END,
                    'unknown_minutes',
                        CASE WHEN c.bar_start IS NULL AND bm.kind = 'SCHEDULED_TRADING'
                            THEN 1 ELSE 0 END,
                    'quality',
                        COALESCE(c.quality,
                            CASE WHEN bm.kind = 'SCHEDULED_TRADING' THEN 'UNKNOWN_GAP'
                                 ELSE 'COMPLETE' END))
                ORDER BY bd.contract_id, bd.bucket_start)
            FROM market_data.bucket_definition bd
            LEFT JOIN market_data.candle_1m c
                ON c.dataset_id = bd.dataset_id
               AND c.contract_id = bd.contract_id
               AND c.bar_start = bd.bucket_start
               AND c.timeframe = '1m'
            LEFT JOIN market_data.bucket_membership bm
                ON bm.dataset_id = bd.dataset_id
               AND bm.contract_id = bd.contract_id
               AND bm.frame = 'M1'
               AND bm.bucket_start = bd.bucket_start
               AND bm.minute_start = bd.bucket_start
            WHERE bd.dataset_id = p_dataset AND bd.frame = 'M1'), '[]'::jsonb),
        'roll_decisions', COALESCE((
            SELECT jsonb_agg(
                jsonb_build_object(
                    'sequence', d.sequence,
                    'root', d.root,
                    'prior_contract_id', d.prior_contract_id,
                    'selected_contract_id', d.selected_contract_id,
                    'decision_time', d.decision_time,
                    'effective_time', d.effective_time,
                    'prior_volume', d.prior_volume,
                    'selected_volume', d.selected_volume,
                    'reason', d.reason,
                    'evidence_references', d.evidence_references,
                    'policy_digest', d.policy_digest,
                    'unavailable', d.unavailable)
                ORDER BY d.sequence)
            FROM market_data.roll_decision d
            WHERE d.dataset_id = p_dataset), '[]'::jsonb),
        'eligibility_projection', COALESCE((
            SELECT jsonb_agg(
                jsonb_build_object(
                    'contract_id', s.contract_id,
                    'frame', s.frame,
                    'bucket_start', s.bucket_start,
                    'root', s.root,
                    'eligible', s.eligible,
                    'reason', s.reason,
                    'decision_reference', s.decision_reference)
                ORDER BY s.contract_id, s.frame, s.bucket_start)
            FROM market_data.strict_eligibility s
            WHERE s.dataset_id = p_dataset), '[]'::jsonb)
    )
    INTO v_result
    FROM market_data.dataset_snapshot_evidence e
    JOIN market_data.dataset_metadata m ON m.dataset_id = e.dataset_id
    WHERE e.dataset_id = p_dataset;
    RETURN v_result;
END;
$$;

CREATE FUNCTION market_data.snapshot_bars(
    p_dataset uuid,
    p_contract text,
    p_frame text,
    p_start timestamptz,
    p_end timestamptz
)
RETURNS TABLE (
    contract_id text,
    frame text,
    bar_start timestamptz,
    actual_end timestamptz,
    availability timestamptz,
    open numeric,
    high numeric,
    low numeric,
    close numeric,
    volume bigint,
    dollar_volume numeric,
    trade_count bigint,
    trading_date date,
    week_monday date,
    expected_trading_minutes bigint,
    observed_minutes bigint,
    verified_no_trade_minutes bigint,
    scheduled_closure_minutes bigint,
    unknown_minutes bigint,
    quality text,
    root text,
    eligible boolean,
    eligibility_reason text,
    decision_reference text
)
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    IF p_contract IS NULL OR btrim(p_contract) = ''
        OR p_frame IS NULL
        OR p_frame NOT IN ('M1','M5','M15','M30','H1','H4','D1','W1')
        OR p_start IS NULL OR p_end IS NULL OR NOT (p_start < p_end) THEN
        RAISE EXCEPTION 'range_invalid' USING ERRCODE = 'MD005';
    END IF;
    PERFORM market_data.snapshot_assert_published(p_dataset);
    IF p_frame = 'M1' THEN
        RETURN QUERY
        SELECT c.contract_id,
            'M1'::text,
            c.bar_start,
            c.bar_end,
            c.bar_end,
            c.open,
            c.high,
            c.low,
            c.close,
            c.volume,
            c.dollar_volume,
            c.trade_count,
            bd.trading_date,
            bd.week_monday,
            c.expected_trading_minutes,
            c.observed_minutes,
            c.verified_no_trade_minutes,
            0::bigint,
            GREATEST(
                0::bigint,
                c.expected_trading_minutes - c.observed_minutes - c.verified_no_trade_minutes),
            c.quality,
            bd.root,
            CASE
                WHEN d.effective_time IS NULL THEN false
                WHEN d.unavailable THEN false
                WHEN d.selected_contract_id IS DISTINCT FROM c.contract_id THEN false
                WHEN c.quality <> 'COMPLETE' THEN false
                ELSE true
            END,
            CASE
                WHEN d.effective_time IS NULL THEN 'NO_ROLL_DECISION'
                WHEN d.unavailable THEN 'ROLL_UNAVAILABLE'
                WHEN d.selected_contract_id IS DISTINCT FROM c.contract_id THEN 'INACTIVE_CONTRACT'
                WHEN c.quality <> 'COMPLETE' THEN 'BUCKET_' || c.quality
                ELSE 'ACTIVE_CONTRACT'
            END,
            CASE
                WHEN d.effective_time IS NULL THEN NULL
                ELSE d.root || '@'
                    || to_char(d.effective_time AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"')
                    || '@' || COALESCE(d.selected_contract_id, 'UNAVAILABLE')
            END
        FROM market_data.candle_1m c
        JOIN market_data.bucket_definition bd
            ON bd.dataset_id = c.dataset_id
           AND bd.contract_id = c.contract_id
           AND bd.frame = 'M1'
           AND bd.bucket_start = c.bar_start
        LEFT JOIN LATERAL (
            SELECT rd.root, rd.selected_contract_id, rd.unavailable, rd.effective_time
            FROM market_data.roll_decision rd
            WHERE rd.dataset_id = p_dataset
              AND rd.root = bd.root
              AND rd.effective_time <= bd.bucket_start
            ORDER BY rd.effective_time DESC
            LIMIT 1
        ) d ON true
        WHERE c.dataset_id = p_dataset
          AND c.contract_id = p_contract
          AND c.timeframe = '1m'
          AND c.bar_start >= p_start
          AND c.bar_start < p_end
        ORDER BY c.contract_id, c.bar_start;
    ELSE
        RETURN QUERY
        SELECT ca.contract_id,
            ca.frame,
            ca.bar_start,
            ca.bar_end,
            ca.availability,
            ca.open,
            ca.high,
            ca.low,
            ca.close,
            ca.volume,
            ca.dollar_volume,
            ca.trade_count,
            ca.trading_date,
            ca.week_monday,
            ca.expected_trading_minutes,
            ca.observed_minutes,
            ca.verified_no_trade_minutes,
            ca.scheduled_closure_minutes,
            ca.unknown_minutes,
            ca.quality,
            se.root,
            se.eligible,
            se.reason,
            se.decision_reference
        FROM market_data.candle_aggregate ca
        JOIN market_data.strict_eligibility se
            ON se.dataset_id = ca.dataset_id
           AND se.contract_id = ca.contract_id
           AND se.frame = ca.frame
           AND se.bucket_start = ca.bar_start
        WHERE ca.dataset_id = p_dataset
          AND ca.contract_id = p_contract
          AND ca.frame = p_frame
          AND ca.bar_start >= p_start
          AND ca.bar_start < p_end
        ORDER BY ca.contract_id, ca.bar_start, ca.frame;
    END IF;
END;
$$;

REVOKE ALL ON FUNCTION market_data.snapshot_assert_published(uuid) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.current_snapshot_id(text) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.snapshot_metadata(uuid) FROM PUBLIC;
REVOKE ALL ON FUNCTION market_data.snapshot_bars(uuid, text, text, timestamptz, timestamptz)
    FROM PUBLIC;

GRANT EXECUTE ON FUNCTION market_data.current_snapshot_id(text) TO market_data_reader;
GRANT EXECUTE ON FUNCTION market_data.snapshot_metadata(uuid) TO market_data_reader;
GRANT EXECUTE ON FUNCTION market_data.snapshot_bars(
    uuid, text, text, timestamptz, timestamptz) TO market_data_reader;
