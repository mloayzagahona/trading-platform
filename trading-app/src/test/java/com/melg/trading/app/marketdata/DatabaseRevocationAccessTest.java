package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.RevocationScope;
import com.melg.trading.core.marketdata.SnapshotException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.TimeZone;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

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
  void revocationIsPublishedBeforeReaderSessionsAreDrained() throws Exception {
    var fixture = D5SyntheticSnapshots.create(DATABASE, root, "commit-before-drain");
    try (var reader = DATABASE.readerSource().getConnection();
        var writer = DATABASE.writerSource().getConnection()) {
      writer.setAutoCommit(false);
      try (var statement =
          writer.prepareStatement(
              "SELECT market_data.revoke_access(?::uuid, '-infinity'::timestamptz)")) {
        statement.setString(1, fixture.dbId().value());
        statement.execute();
      }
      assertEquals(fixture.dbId().value(), current(reader, fixture.profile()));
      writer.rollback();
      assertEquals(fixture.dbId().value(), current(reader, fixture.profile()));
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

  private static void metadata(Connection reader, DatasetId id) throws SQLException {
    new ControlledSnapshotSql().metadataJson(reader, id.value());
  }

  private static void assertState(String state, Executable query) {
    var failure = assertThrows(SQLException.class, query);
    assertEquals(state, failure.getSQLState());
    assertFalse(failure.getMessage().contains(D4DatabaseFixture.PASSWORD));
  }
}
