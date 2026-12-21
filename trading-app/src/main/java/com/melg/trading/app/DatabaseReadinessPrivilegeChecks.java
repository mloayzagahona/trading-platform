package com.melg.trading.app;

/** Effective operational-role and controlled-interface privilege checks. */
final class DatabaseReadinessPrivilegeChecks {
  private DatabaseReadinessPrivilegeChecks() {}

  static final String OPERATIONAL_ROLE_CHECK =
      """
      SELECT current_user = session_user
             AND NOT (rolsuper OR rolcreaterole OR rolcreatedb OR rolreplication OR rolbypassrls)
             AND NOT pg_has_role(current_user, 'market_data_migrator', 'MEMBER')
             AND has_database_privilege(current_database(), 'CONNECT')
             AND NOT has_database_privilege(current_database(), 'CREATE')
             AND has_schema_privilege('market_data', 'USAGE')
             AND NOT has_schema_privilege('market_data', 'CREATE')
             AND NOT pg_has_role(nspowner, 'MEMBER')
             AND NOT EXISTS (SELECT 1 FROM pg_class
                             WHERE relnamespace = pg_namespace.oid
                               AND pg_has_role(relowner, 'MEMBER'))
      FROM pg_roles
      CROSS JOIN pg_namespace
      WHERE rolname = current_user AND nspname = 'market_data'
      """;
  static final String REVOCATION_AUTHORITY_CHECK =
      """
      SELECT EXISTS (
        SELECT 1 FROM pg_roles WHERE rolname = 'market_data_migrator' AND rolcreaterole
      ) AND EXISTS (
        SELECT 1 FROM pg_auth_members
        WHERE roleid = 'market_data_reader'::regrole
          AND member = 'market_data_migrator'::regrole
          AND admin_option
      ) AND pg_has_role('market_data_migrator', 'pg_signal_backend', 'USAGE')
        AND NOT pg_has_role('market_data_migrator', 'market_data_reader', 'USAGE')
        AND NOT pg_has_role('market_data_migrator', 'market_data_reader', 'SET')
      """;
  static final String HISTORY_ACCESS_CHECK =
      """
      SELECT has_table_privilege('market_data.flyway_schema_history', 'SELECT')
             AND NOT has_any_column_privilege('market_data.flyway_schema_history', 'INSERT, UPDATE')
             AND NOT has_table_privilege('market_data.flyway_schema_history', 'DELETE, TRUNCATE, TRIGGER, MAINTAIN')
      """;
  static final String BASE_RELATION_ACCESS_CHECK =
      """
      SELECT NOT EXISTS (
        SELECT 1 FROM unnest(ARRAY[
          'market_data.dataset_generation',
          'market_data.dataset_current',
          'market_data.candle_1m',
          'market_data.dataset_metadata',
          'market_data.dataset_attestation',
          'market_data.calendar_definition',
          'market_data.bucket_definition',
          'market_data.bucket_membership',
          'market_data.candle_aggregate',
          'market_data.aggregate_attestation',
          'market_data.roll_policy',
          'market_data.roll_decision',
          'market_data.strict_eligibility',
          'market_data.roll_attestation',
          'market_data.dataset_snapshot_evidence',
          'market_data.access_revocation'
        ]) AS relation
        WHERE has_table_privilege(current_user, relation,
                                  'SELECT, INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER, MAINTAIN')
           OR has_any_column_privilege(current_user, relation, 'SELECT')
           OR has_any_column_privilege(current_user, relation, 'INSERT')
           OR has_any_column_privilege(current_user, relation, 'UPDATE')
           OR has_any_column_privilege(current_user, relation, 'REFERENCES')
      )
      """;
  static final String WRITER_INTERFACE_ACCESS_CHECK =
      """
      SELECT bool_and(has_function_privilege(current_user, identity, 'EXECUTE'))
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
        ('market_data.dataset_suspended(uuid)'),
        ('market_data.revoke_access(uuid,timestamptz)'),
        ('market_data.restore_reader_access(uuid)')
      ) AS functions(identity)
      """;
  static final String READER_INTERFACE_DENIED_CHECK =
      """
      SELECT NOT bool_or(has_function_privilege(current_user, identity, 'EXECUTE'))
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
        ('market_data.snapshot_assert_active(uuid)'),
        ('market_data.scheduled_reader_drain(integer,jsonb)'),
        ('market_data.access_revoked(uuid,timestamptz)'),
        ('market_data.revoke_access(uuid,timestamptz)'),
        ('market_data.drain_revoked_readers(uuid)'),
        ('market_data.restore_reader_access(uuid)')
      ) AS functions(identity)
      """;
  static final String READER_READ_ACCESS_CHECK =
      """
      SELECT has_function_privilege(current_user,
                 'market_data.current_snapshot_id(text)', 'EXECUTE')
             AND has_function_privilege(current_user,
                 'market_data.snapshot_metadata(uuid)', 'EXECUTE')
             AND has_function_privilege(current_user,
                 'market_data.snapshot_bars(uuid,text,text,timestamptz,timestamptz)', 'EXECUTE')
             AND has_function_privilege(current_user,
                 'market_data.dataset_suspended(uuid)', 'EXECUTE')
      """;
  static final String WRITER_READ_DENIED_CHECK =
      """
      SELECT NOT bool_or(has_function_privilege(current_user, identity, 'EXECUTE'))
      FROM (VALUES
        ('market_data.snapshot_assert_published(uuid)'),
        ('market_data.snapshot_assert_integrity(uuid)'),
        ('market_data.snapshot_assert_active(uuid)'),
        ('market_data.scheduled_reader_drain(integer,jsonb)'),
        ('market_data.access_revoked(uuid,timestamptz)'),
        ('market_data.drain_revoked_readers(uuid)'),
        ('market_data.current_snapshot_id(text)'),
        ('market_data.snapshot_metadata(uuid)'),
        ('market_data.snapshot_bars(uuid,text,text,timestamptz,timestamptz)')
      ) AS functions(identity)
      """;
}
