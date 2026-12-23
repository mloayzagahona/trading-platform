-- Estimate-independent replacement of market_data.aggregate_prepare_unguarded (Shape A).
-- Root cause (live capture 145733-tender_swanson): autovacuum ANALYZE while bucket_membership /
-- bucket_definition held exactly one dataset records n_distinct=1 with a single-value MCV; the
-- next prepare for a DIFFERENT dataset falls off the MCV, the planner estimates rows~1 for real
-- volumes and lands on nested-loop materializations whose per-row probes scale with TRUE volume
-- (19-minute CPU spins). Every base-table access below is one dataset-scoped slice evaluated once
-- behind a MATERIALIZED barrier, so no plan shape can multiply per-outer-row probes anymore. The
-- tail ANALYZEs repair statistics for subsequent datasets' calls. Output semantics, join filters,
-- quality CASE logic, WHERE o.observed_count > 0 and the INSERT target columns are unchanged
-- from the V004 body they replace; guarded wrapper, signatures, grants and error codes untouched.

CREATE OR REPLACE FUNCTION market_data.aggregate_prepare_unguarded(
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

    WITH scheduled_minutes AS MATERIALIZED (
        SELECT bm.contract_id, bm.frame, bm.bucket_start, bm.minute_start
        FROM market_data.bucket_membership bm
        WHERE bm.dataset_id = p_dataset
            AND bm.frame <> 'M1'
            AND bm.kind = 'SCHEDULED_TRADING'
    ),
    defs AS MATERIALIZED (
        SELECT bd.*
        FROM market_data.bucket_definition bd
        WHERE bd.dataset_id = p_dataset AND bd.frame <> 'M1'
    ),
    member_counts AS MATERIALIZED (
        SELECT bm.contract_id, bm.frame, bm.bucket_start,
            count(*) AS expected,
            count(*) FILTER (WHERE bm.kind = 'SCHEDULED_TRADING') AS trading_scheduled,
            count(*) FILTER (WHERE bm.kind = 'VERIFIED_NO_TRADE') AS verified_no_trade,
            count(*) FILTER (WHERE bm.kind = 'CLOSURE') AS scheduled_closure
        FROM market_data.bucket_membership bm
        WHERE bm.dataset_id = p_dataset AND bm.frame <> 'M1'
        GROUP BY bm.contract_id, bm.frame, bm.bucket_start
    ),
    observed AS MATERIALIZED (
        SELECT sm.contract_id, sm.frame, sm.bucket_start,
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
        FROM scheduled_minutes sm
        JOIN market_data.candle_1m c
            ON c.dataset_id = p_dataset
           AND c.contract_id = sm.contract_id
           AND c.bar_start = sm.minute_start
           AND c.timeframe = '1m'
        GROUP BY sm.contract_id, sm.frame, sm.bucket_start
    )
    INSERT INTO market_data.candle_aggregate (
        dataset_id, contract_id, frame, bar_start, bar_end, availability, root,
        open, high, low, close, volume, dollar_volume, trade_count,
        expected_trading_minutes, observed_minutes, verified_no_trade_minutes,
        scheduled_closure_minutes, unknown_minutes, quality, trading_date, week_monday,
        partial_range, truncated
    )
    SELECT d.dataset_id, d.contract_id, d.frame, d.bucket_start, d.actual_end,
        d.actual_end, d.root, o.open, o.high, o.low, o.close,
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
            WHEN d.partial_range THEN 'PARTIAL_RANGE'
            WHEN d.truncated THEN 'TRUNCATED'
            ELSE 'COMPLETE'
        END,
        d.trading_date, d.week_monday, d.partial_range, d.truncated
    FROM defs d
    JOIN member_counts m
        ON m.contract_id = d.contract_id
       AND m.frame = d.frame
       AND m.bucket_start = d.bucket_start
    JOIN observed o
        ON o.contract_id = d.contract_id
       AND o.frame = d.frame
       AND o.bucket_start = d.bucket_start
    WHERE o.observed_count > 0;

    -- Repair statistics for subsequent datasets: without this, a single-dataset snapshot
    -- (n_distinct=1, MCV pinned to one uuid) keeps every later equality predicate off the MCV.
    ANALYZE market_data.bucket_membership;
    ANALYZE market_data.bucket_definition;
END;
$$;
