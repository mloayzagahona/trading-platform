package com.melg.trading.app;

/** Constraint, ownership, function-security, and maintenance catalog checks. */
final class DatabaseReadinessConstraintChecks {
  private DatabaseReadinessConstraintChecks() {}

  static final String NO_D4_MAINTENANCE_CHECK =
      """
      SELECT (SELECT count(*) FROM timescaledb_information.compression_settings
              WHERE hypertable_schema = 'market_data'
                AND hypertable_name IN ('candle_1m', 'candle_aggregate')) = 0
             AND (SELECT count(*) FROM timescaledb_information.jobs
                  WHERE hypertable_schema = 'market_data'
                    AND hypertable_name IN ('candle_1m', 'candle_aggregate')) = 0
             AND (SELECT count(*) FROM timescaledb_information.continuous_aggregates
                  WHERE hypertable_schema = 'market_data'
                    AND hypertable_name IN ('candle_1m', 'candle_aggregate')) = 0
      """;
  static final String V006_CONSTRAINT_CHECK =
      """
      SELECT EXISTS (
                 SELECT 1 FROM pg_constraint c
                 JOIN pg_class t ON t.oid = c.conrelid
                 JOIN pg_namespace n ON n.oid = t.relnamespace
                 WHERE n.nspname = 'market_data'
                   AND t.relname = 'dataset_current'
                   AND c.conname = 'dataset_current_profile_nonblank'
                   AND c.contype = 'c'
                   AND c.convalidated)
             AND EXISTS (
                 SELECT 1 FROM pg_constraint c
                 JOIN pg_class t ON t.oid = c.conrelid
                 JOIN pg_namespace n ON n.oid = t.relnamespace
                 WHERE n.nspname = 'market_data'
                   AND t.relname = 'dataset_current'
                   AND c.conname = 'dataset_current_evidence_fk'
                   AND c.contype = 'f'
                   AND c.convalidated)
             AND EXISTS (
                 SELECT 1 FROM pg_constraint c
                 JOIN pg_class t ON t.oid = c.conrelid
                 JOIN pg_namespace n ON n.oid = t.relnamespace
                 WHERE n.nspname = 'market_data'
                   AND t.relname = 'dataset_snapshot_evidence'
                   AND c.contype = 'c'
                   AND pg_get_constraintdef(c.oid) LIKE '%profile_id%'
                   AND pg_get_constraintdef(c.oid) LIKE '%btrim%'
                   AND c.convalidated)
      """;
  static final String V007_CONSTRAINT_CHECK =
      """
      SELECT count(*) = 2
      FROM pg_constraint
      WHERE conrelid = 'market_data.access_revocation'::regclass AND convalidated
        AND ((conname = 'access_revocation_pkey' AND contype = 'p'
              AND pg_get_constraintdef(oid) = 'PRIMARY KEY (dataset_id)')
             OR (conname = 'access_revocation_dataset_id_fkey' AND contype = 'f'
                 AND confrelid = 'market_data.dataset_generation'::regclass
                 AND pg_get_constraintdef(oid) LIKE 'FOREIGN KEY (dataset_id)%'))
      """;
  static final String CONTROLLED_FUNCTION_SECURITY_CHECK =
      """
      SELECT bool_and(
        p.oid IS NOT NULL
        AND p.proowner = 'market_data_migrator'::regrole
        AND p.prosecdef
        AND EXISTS (
            SELECT 1 FROM unnest(COALESCE(p.proconfig, ARRAY[]::text[])) AS setting
            WHERE setting LIKE 'search_path=%'
              AND setting LIKE '%pg_catalog%'
              AND setting LIKE '%pg_temp%')
        AND NOT EXISTS (
            SELECT 1 FROM aclexplode(
                COALESCE(p.proacl, acldefault('f', p.proowner))) AS acl
            WHERE acl.grantee = 0 AND acl.privilege_type = 'EXECUTE'))
      FROM (VALUES
        ('market_data.m1_state(uuid)'),
        ('market_data.m1_evidence(uuid)'),
        ('market_data.m1_rows(uuid)'),
        ('market_data.m1_begin(uuid)'),
        ('market_data.m1_apply(uuid,jsonb,jsonb)'),
        ('market_data.m1_quarantine(uuid)'),
        ('market_data.aggregate_prepare(uuid,jsonb,jsonb,jsonb,timestamptz)'),
        ('market_data.aggregate_rows(uuid)'),
        ('market_data.aggregate_attest(uuid,text,timestamptz,text,text)'),
        ('market_data.aggregate_attestation(uuid)'),
        ('market_data.roll_calendar(uuid)'),
        ('market_data.roll_prepare(uuid,jsonb,jsonb,jsonb)'),
        ('market_data.roll_attest(uuid,text,text,text,text,timestamptz,text,text,text)'),
        ('market_data.roll_attestation_row(uuid)'),
        ('market_data.publication_status(text,uuid)'),
        ('market_data.publish_snapshot(text,uuid,uuid,jsonb)'),
        ('market_data.snapshot_assert_published(uuid)'),
        ('market_data.snapshot_assert_integrity(uuid)'),
        ('market_data.access_revoked(uuid,timestamptz)'),
        ('market_data.revoke_access(uuid,timestamptz)'),
        ('market_data.drain_revoked_readers(uuid)'),
        ('market_data.scheduled_reader_drain(integer,jsonb)'),
        ('market_data.snapshot_assert_active(uuid)'),
        ('market_data.restore_reader_access(uuid)'),
        ('market_data.current_snapshot_id(text)'),
        ('market_data.snapshot_metadata(uuid)'),
        ('market_data.snapshot_bars(uuid,text,text,timestamptz,timestamptz)')
      ) AS functions(identity)
      LEFT JOIN pg_proc p ON p.oid = to_regprocedure(functions.identity)
      """;
  static final String RELATION_OWNER_CHECK =
      """
      SELECT NOT EXISTS (
        SELECT 1 FROM pg_class c
        JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'market_data'
          AND c.relkind IN ('r', 'p')
          AND pg_get_userbyid(c.relowner) <> 'market_data_migrator')
      """;
}
