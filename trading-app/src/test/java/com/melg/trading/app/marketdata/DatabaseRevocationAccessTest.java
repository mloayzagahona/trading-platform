package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.RevocationCoordinator;
import com.melg.trading.core.marketdata.RevocationScope;
import com.melg.trading.core.marketdata.SnapshotException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.TimeZone;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

@Tag("db")
class DatabaseRevocationAccessTest {
  private static final D4DatabaseFixture DATABASE = new D4DatabaseFixture();
  private static final String CAN_LOGIN =
      "SELECT rolcanlogin::int FROM pg_roles WHERE rolname = 'market_data_reader'";
  private static TimeZone previousTimeZone;
  @TempDir Path root;

  @BeforeAll
  static void start() throws Exception {
    previousTimeZone = TimeZone.getDefault();
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    DATABASE.start();
  }

  @AfterAll
  static void stop() {
    DATABASE.stop();
    TimeZone.setDefault(previousTimeZone);
  }

  @Test
  void suspensionTerminatesAffectedDatabaseSession() throws Exception {
    var fixture = D5SyntheticSnapshots.create(DATABASE, root, "db-suspension");
    var access = new DatabaseRevocationAccess(DATABASE.writerSource());
    var scope = new RevocationScope(fixture.dbId());
    try (var pinned = fixture.dbRepository().open(fixture.dbId());
        var reader = DATABASE.readerSource().getConnection()) {
      assertEquals(fixture.dbId().value(), current(reader, fixture.profile()));
      access.suspend(scope, Instant.now().plusSeconds(600));
      assertEquals(fixture.dbId().value(), current(reader, fixture.profile()));
      access.suspend(scope, Instant.EPOCH);
      assertThrows(SQLException.class, () -> current(reader, fixture.profile()));
      assertEquals(
          "DATA_ACCESS_DENIED",
          assertThrows(
                  SnapshotException.class,
                  () -> fixture.dbRepository().openCurrent(fixture.profile()))
              .category());
      assertEquals(
          "DATA_ACCESS_DENIED",
          assertThrows(
                  SnapshotException.class,
                  () ->
                      pinned.find(
                          D5SyntheticSnapshots.ES_Z,
                          MarketFrame.M1,
                          D5SyntheticSnapshots.START,
                          D5SyntheticSnapshots.END))
              .category());
    }
    try (var reader = DATABASE.readerSource().getConnection()) {
      assertState("MD006", () -> metadata(reader, fixture.dbId()));
      assertState(
          "42501",
          () -> {
            try (var statement = reader.createStatement()) {
              statement.executeQuery("SELECT * FROM market_data.candle_1m");
            }
          });
    }
  }

  @Test
  void durableRevocationDeniesNewJavaCoordinatorWithoutLocalState() throws Exception {
    var fixture = D5SyntheticSnapshots.create(DATABASE, root, "durable-lookup");
    var access = new DatabaseRevocationAccess(DATABASE.writerSource());
    access.suspend(new RevocationScope(fixture.dbId()), Instant.EPOCH);
    var fresh =
        new RevocationCoordinator(
            Clock.systemUTC(), (scope, effectiveAt) -> {}, (scope, now) -> {}, access);
    assertThrows(DataAccessDeniedException.class, () -> fresh.requireActive(fixture.dbId()));
  }

  @Test
  void revocationBlocksAllWriterControlledAlternatePaths() throws Exception {
    var fixture = D5SyntheticSnapshots.create(DATABASE, root, "gated-writer-paths");
    var access = new DatabaseRevocationAccess(DATABASE.writerSource());
    access.suspend(new RevocationScope(fixture.dbId()), Instant.EPOCH);
    String id = fixture.dbId().value();
    String profile = fixture.profile();
    for (String sql :
        List.of(
            "SELECT market_data.m1_state(?::uuid)",
            "SELECT * FROM market_data.m1_evidence(?::uuid)",
            "SELECT * FROM market_data.m1_rows(?::uuid)",
            "SELECT market_data.m1_begin(?::uuid)",
            "SELECT market_data.m1_apply(?::uuid, NULL::jsonb, NULL::jsonb)",
            "SELECT market_data.m1_quarantine(?::uuid)",
            "SELECT market_data.aggregate_prepare("
                + "?::uuid, NULL::jsonb, NULL::jsonb, NULL::jsonb, NULL::timestamptz)",
            "SELECT * FROM market_data.aggregate_rows(?::uuid)",
            "SELECT market_data.aggregate_attest("
                + "?::uuid, NULL::text, NULL::timestamptz, NULL::text, NULL::text)",
            "SELECT * FROM market_data.aggregate_attestation(?::uuid)",
            "SELECT * FROM market_data.roll_calendar(?::uuid)",
            "SELECT market_data.roll_prepare(?::uuid, NULL::jsonb, NULL::jsonb, NULL::jsonb)",
            "SELECT market_data.roll_attest("
                + "?::uuid, NULL::text, NULL::text, NULL::text, NULL::text, "
                + "NULL::timestamptz, NULL::text, NULL::text, NULL::text)",
            "SELECT * FROM market_data.roll_attestation_row(?::uuid)")) {
      assertSqlState("MD006", sql, id);
    }
    assertSqlState(
        "MD006", "SELECT * FROM market_data.publication_status(?, ?::uuid)", profile, id);
    assertSqlState(
        "MD006",
        "SELECT market_data.publish_snapshot(?, ?::uuid, NULL::uuid, NULL::jsonb)",
        profile,
        id);
  }

  @Test
  void revocationTombstoneSurvivesGenerationDeletion() throws Exception {
    String datasetId = UUID.randomUUID().toString();
    var access = new DatabaseRevocationAccess(DATABASE.writerSource());
    try {
      DATABASE.execute(
          "INSERT INTO market_data.dataset_generation (dataset_id, state) VALUES ('"
              + datasetId
              + "', 'STAGED')");
      access.suspend(new RevocationScope(new DatasetId(datasetId)), Instant.EPOCH);
      DATABASE.execute(
          "DELETE FROM market_data.dataset_generation WHERE dataset_id = '" + datasetId + "'");
      assertEquals(
          1L,
          DATABASE.queryLong(
              "SELECT count(*) FROM market_data.access_revocation WHERE dataset_id = '"
                  + datasetId
                  + "'"));
      assertEquals(
          1L,
          DATABASE.queryLong(
              "SELECT CASE WHEN market_data.dataset_suspended('"
                  + datasetId
                  + "'::uuid) THEN 1 ELSE 0 END"));
    } finally {
      DATABASE.execute(
          "DELETE FROM market_data.access_revocation WHERE dataset_id = '" + datasetId + "'");
      DATABASE.execute(
          "DELETE FROM market_data.dataset_generation WHERE dataset_id = '" + datasetId + "'");
    }
  }

  @Test
  void directWriterRevocationDrainsAtomicallyAndRejectsInternalDrainGrant() throws Exception {
    var fixture = D5SyntheticSnapshots.create(DATABASE, root, "atomic-drain");
    try (var reader = DATABASE.readerSource().getConnection();
        var writer = DATABASE.writerSource().getConnection()) {
      long pid = pid(reader);
      assertEquals(fixture.dbId().value(), current(reader, fixture.profile()));
      writer.setAutoCommit(false);
      try (var statement =
          writer.prepareStatement(
              "SELECT market_data.revoke_access(?::uuid, '-infinity'::timestamptz)")) {
        statement.setString(1, fixture.dbId().value());
        try (var result = statement.executeQuery()) {
          assertTrue(result.next());
          assertTrue(result.getBoolean(1));
        }
      }
      waitForSessionsGone(pid);
      writer.rollback();
    }
    assertEquals(
        0L,
        DATABASE.queryLong(
            "SELECT count(*) FROM market_data.access_revocation WHERE dataset_id = '"
                + fixture.dbId().value()
                + "'"));
    try (var reader = DATABASE.readerSource().getConnection();
        var writer = DATABASE.writerSource().getConnection()) {
      assertEquals(fixture.dbId().value(), current(reader, fixture.profile()));
      long pid = pid(reader);
      try (var statement =
          writer.prepareStatement(
              "SELECT market_data.revoke_access(?::uuid, '-infinity'::timestamptz)")) {
        statement.setString(1, fixture.dbId().value());
        try (var result = statement.executeQuery()) {
          assertTrue(result.next());
          assertTrue(result.getBoolean(1));
        }
      }
      waitForSessionsGone(pid);
      try (var drain =
          writer.prepareStatement("SELECT market_data.drain_revoked_readers(?::uuid)")) {
        drain.setString(1, fixture.dbId().value());
        var denied = assertThrows(SQLException.class, drain::execute);
        assertEquals("42501", denied.getSQLState());
      }
    }
    try (var reader = DATABASE.readerSource().getConnection()) {
      assertState("MD006", () -> metadata(reader, fixture.dbId()));
    }
  }

  @Test
  void suspensionDrainsAllSharedRoleSessionsAndUnaffectedAccessRequiresReconnect()
      throws Exception {
    var affected = D5SyntheticSnapshots.create(DATABASE, root, "global-drain");
    var unaffected = D5SyntheticSnapshots.create(DATABASE, root, "global-drain-unaffected");
    var access = new DatabaseRevocationAccess(DATABASE.writerSource());
    long affectedPid;
    long unaffectedPid;
    try (var affectedReader = DATABASE.readerSource().getConnection();
        var unaffectedReader = DATABASE.readerSource().getConnection()) {
      affectedPid = pid(affectedReader);
      unaffectedPid = pid(unaffectedReader);
      assertEquals(affected.dbId().value(), current(affectedReader, affected.profile()));
      assertEquals(unaffected.dbId().value(), current(unaffectedReader, unaffected.profile()));
      access.suspend(new RevocationScope(affected.dbId()), Instant.EPOCH);
      waitForSessionsGone(affectedPid, unaffectedPid);
    }
    try (var reader = DATABASE.readerSource().getConnection()) {
      assertEquals(unaffected.dbId().value(), current(reader, unaffected.profile()));
      assertState("MD006", () -> metadata(reader, affected.dbId()));
    }
  }

  @Test
  void snapshotGuardsRequireReadCommittedIsolation() throws Exception {
    var fixture = D5SyntheticSnapshots.create(DATABASE, root, "isolation-contract");
    try (var reader = DATABASE.readerSource().getConnection()) {
      assertEquals(fixture.dbId().value(), current(reader, fixture.profile()));
      reader.setTransactionIsolation(Connection.TRANSACTION_READ_UNCOMMITTED);
      assertEquals(fixture.dbId().value(), current(reader, fixture.profile()));
      reader.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
      var repeatable = assertThrows(SQLException.class, () -> metadata(reader, fixture.dbId()));
      assertEquals("MD007", repeatable.getSQLState());
      var failure = ControlledSnapshotSql.readFailure(repeatable, "fallback");
      assertEquals("MD_SNAPSHOT_UNAVAILABLE", failure.category());
      assertTrue(failure.getMessage().contains("require read committed isolation"));
      assertFalse(failure.getMessage().contains("access suspended"));
      reader.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
      assertEquals(
          "MD007",
          assertThrows(SQLException.class, () -> metadata(reader, fixture.dbId())).getSQLState());
    }
  }

  @Test
  void scheduledSuspensionDrainsExistingReaderWithoutAnotherOperatorCall() throws Exception {
    var fixture = D5SyntheticSnapshots.create(DATABASE, root, "scheduled-suspension");
    var access = new DatabaseRevocationAccess(DATABASE.writerSource());
    try (var reader = DATABASE.readerSource().getConnection()) {
      long pid;
      try (var statement = reader.createStatement();
          var result = statement.executeQuery("SELECT pg_backend_pid()")) {
        assertTrue(result.next());
        pid = result.getLong(1);
      }
      access.suspend(new RevocationScope(fixture.dbId()), Instant.now().plusSeconds(3));
      assertEquals(fixture.dbId().value(), current(reader, fixture.profile()));
      assertTimeoutPreemptively(
          Duration.ofSeconds(15),
          () -> {
            while (DATABASE.queryLong("SELECT count(*) FROM pg_stat_activity WHERE pid = " + pid)
                != 0) {
              Thread.sleep(50);
            }
          });
      assertThrows(SQLException.class, () -> current(reader, fixture.profile()));
    }
    try (var reader = DATABASE.readerSource().getConnection()) {
      assertState("MD006", () -> metadata(reader, fixture.dbId()));
    }
  }

  @Test
  void sharedRoleIsDisabledWhenAffectedReadersCannotBeIsolated() throws Exception {
    var fixture = D5SyntheticSnapshots.create(DATABASE, root, "fallback-suspension");
    var unaffected = D5SyntheticSnapshots.create(DATABASE, root, "unaffected-snapshot");
    var access = new DatabaseRevocationAccess(DATABASE.writerSource());
    var scope = new RevocationScope(fixture.dbId());
    DATABASE.execute("REVOKE pg_signal_backend FROM market_data_migrator");
    try {
      try (var reader = DATABASE.readerSource().getConnection()) {
        assertNotNull(current(reader, fixture.profile()));
        assertEquals(
            "DATA_ACCESS_DENIED",
            assertThrows(SnapshotException.class, () -> access.suspend(scope, Instant.EPOCH))
                .category());
        assertEquals(0L, DATABASE.queryLong(CAN_LOGIN));
        assertThrows(
            SQLException.class,
            () -> {
              try (var ignored = DATABASE.readerSource().getConnection()) {
                assertNotNull(ignored);
              }
            });
        assertState("MD006", () -> metadata(reader, fixture.dbId()));
        assertFalse(access.restoreUnaffectedAccess(scope));
      }
      assertFalse(access.restoreUnaffectedAccess(new RevocationScope(unaffected.dbId())));
      assertTrue(access.restoreUnaffectedAccess(scope));
      try (var reader = DATABASE.readerSource().getConnection()) {
        assertEquals(unaffected.dbId().value(), current(reader, unaffected.profile()));
        assertState("MD006", () -> metadata(reader, fixture.dbId()));
      }
    } finally {
      DATABASE.execute("GRANT pg_signal_backend TO market_data_migrator");
      DATABASE.execute("ALTER ROLE market_data_reader LOGIN");
    }
  }

  private static String current(Connection reader, String profile) throws SQLException {
    return new ControlledSnapshotSql().currentSnapshotId(reader, profile);
  }

  private static long pid(Connection connection) throws SQLException {
    try (var statement = connection.createStatement();
        var result = statement.executeQuery("SELECT pg_backend_pid()")) {
      assertTrue(result.next());
      return result.getLong(1);
    }
  }

  private static void waitForSessionsGone(long... pids) {
    assertTimeoutPreemptively(
        Duration.ofSeconds(15),
        () -> {
          for (long pid : pids) {
            while (DATABASE.queryLong("SELECT count(*) FROM pg_stat_activity WHERE pid = " + pid)
                != 0) {
              Thread.sleep(50);
            }
          }
        });
  }

  private static void metadata(Connection reader, DatasetId id) throws SQLException {
    new ControlledSnapshotSql().metadataJson(reader, id.value());
  }

  private static void assertState(String state, Executable query) {
    var failure = assertThrows(SQLException.class, query);
    assertEquals(state, failure.getSQLState());
    assertFalse(failure.getMessage().contains(D4DatabaseFixture.PASSWORD));
  }

  private static void assertSqlState(String state, String sql, String... values) {
    try (var writer = DATABASE.writerSource().getConnection();
        var statement = writer.prepareStatement(sql)) {
      for (int index = 0; index < values.length; index++) {
        statement.setString(index + 1, values[index]);
      }
      var failure = assertThrows(SQLException.class, () -> statement.execute());
      assertEquals(state, failure.getSQLState());
      assertFalse(failure.getMessage().contains(D4DatabaseFixture.PASSWORD));
    } catch (SQLException exception) {
      throw new AssertionError(exception);
    }
  }
}
