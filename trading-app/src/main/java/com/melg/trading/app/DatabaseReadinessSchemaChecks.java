package com.melg.trading.app;

/** Catalog existence checks for the market-data schema. */
final class DatabaseReadinessSchemaChecks {
  private DatabaseReadinessSchemaChecks() {}

  static final String VERSION_CHECK =
      """
      SELECT current_setting('server_version_num')::integer / 10000 = 17
             AND EXISTS (SELECT 1 FROM pg_extension
                         WHERE extname = 'timescaledb' AND extversion = '2.23.1')
      """;
  static final String STAGING_RELATIONS_CHECK =
      """
      SELECT to_regclass('market_data.candle_1m') IS NOT NULL
             AND to_regclass('market_data.dataset_metadata') IS NOT NULL
             AND to_regclass('market_data.dataset_attestation') IS NOT NULL
      """;
  static final String V003_FUNCTIONS_CHECK =
      """
      SELECT to_regprocedure('market_data.m1_state(uuid)') IS NOT NULL
             AND to_regprocedure('market_data.m1_evidence(uuid)') IS NOT NULL
             AND to_regprocedure('market_data.m1_rows(uuid)') IS NOT NULL
             AND to_regprocedure('market_data.m1_begin(uuid)') IS NOT NULL
             AND to_regprocedure('market_data.m1_apply(uuid,jsonb,jsonb)') IS NOT NULL
             AND to_regprocedure('market_data.m1_quarantine(uuid)') IS NOT NULL
      """;
  static final String V004_RELATIONS_CHECK =
      """
      SELECT to_regclass('market_data.calendar_definition') IS NOT NULL
             AND to_regclass('market_data.bucket_definition') IS NOT NULL
             AND to_regclass('market_data.bucket_membership') IS NOT NULL
             AND to_regclass('market_data.candle_aggregate') IS NOT NULL
             AND to_regclass('market_data.aggregate_attestation') IS NOT NULL
      """;
  static final String V004_FUNCTIONS_CHECK =
      """
      SELECT to_regprocedure('market_data.aggregate_prepare(uuid,jsonb,jsonb,jsonb,timestamptz)')
                 IS NOT NULL
             AND to_regprocedure('market_data.aggregate_rows(uuid)') IS NOT NULL
             AND to_regprocedure(
                 'market_data.aggregate_attest(uuid,text,timestamptz,text,text)') IS NOT NULL
             AND to_regprocedure('market_data.aggregate_attestation(uuid)') IS NOT NULL
      """;
  static final String V005_RELATIONS_CHECK =
      """
      SELECT to_regclass('market_data.roll_policy') IS NOT NULL
             AND to_regclass('market_data.roll_decision') IS NOT NULL
             AND to_regclass('market_data.strict_eligibility') IS NOT NULL
             AND to_regclass('market_data.roll_attestation') IS NOT NULL
      """;
  static final String V005_FUNCTIONS_CHECK =
      """
      SELECT to_regprocedure('market_data.roll_calendar(uuid)') IS NOT NULL
             AND to_regprocedure('market_data.roll_prepare(uuid,jsonb,jsonb,jsonb)') IS NOT NULL
             AND to_regprocedure(
                 'market_data.roll_attest(uuid,text,text,text,text,timestamptz,text,text,text)')
                 IS NOT NULL
             AND to_regprocedure('market_data.roll_attestation_row(uuid)') IS NOT NULL
      """;
  static final String V006_RELATIONS_CHECK =
      """
      SELECT to_regclass('market_data.dataset_snapshot_evidence') IS NOT NULL
      """;
  static final String V006_FUNCTIONS_CHECK =
      """
      SELECT to_regprocedure('market_data.publication_status(text,uuid)') IS NOT NULL
             AND to_regprocedure('market_data.publish_snapshot(text,uuid,uuid,jsonb)')
                 IS NOT NULL
             AND to_regprocedure('market_data.snapshot_assert_published(uuid)') IS NOT NULL
             AND to_regprocedure('market_data.current_snapshot_id(text)') IS NOT NULL
             AND to_regprocedure('market_data.snapshot_metadata(uuid)') IS NOT NULL
             AND to_regprocedure(
                 'market_data.snapshot_bars(uuid,text,text,timestamptz,timestamptz)')
                 IS NOT NULL
      """;
  static final String V007_SCHEMA_CHECK =
      """
      SELECT to_regclass('market_data.access_revocation') IS NOT NULL
             AND to_regprocedure('market_data.access_revoked(uuid,timestamptz)') IS NOT NULL
             AND to_regprocedure('market_data.dataset_suspended(uuid)') IS NOT NULL
             AND to_regprocedure('market_data.revoke_access(uuid,timestamptz)') IS NOT NULL
             AND to_regprocedure('market_data.drain_revoked_readers(uuid)') IS NOT NULL
             AND to_regprocedure('market_data.scheduled_reader_drain(integer,jsonb)') IS NOT NULL
             AND to_regprocedure('market_data.snapshot_assert_active(uuid)') IS NOT NULL
             AND to_regprocedure('market_data.restore_reader_access(uuid)') IS NOT NULL
             AND to_regprocedure('market_data.snapshot_assert_integrity(uuid)') IS NOT NULL
             AND (SELECT count(*)
                  FROM pg_attribute a
                  JOIN pg_class c ON c.oid = a.attrelid
                  JOIN pg_namespace n ON n.oid = c.relnamespace
                  WHERE n.nspname = 'market_data'
                    AND c.relname = 'access_revocation'
                    AND a.attnum > 0
                    AND NOT a.attisdropped
                    AND ((a.attname = 'dataset_id'
                          AND a.atttypid = 'uuid'::regtype
                          AND a.attnotnull)
                         OR (a.attname = 'effective_at'
                             AND a.atttypid = 'timestamptz'::regtype
                             AND a.attnotnull)
                         OR (a.attname = 'recorded_at'
                             AND a.atttypid = 'timestamptz'::regtype
                             AND a.attnotnull)
                         OR (a.attname = 'drain_job'
                             AND a.atttypid = 'int4'::regtype
                             AND NOT a.attnotnull)
                         OR (a.attname = 'reader_blocked'
                             AND a.atttypid = 'bool'::regtype
                             AND a.attnotnull))) = 5
      """;
}
