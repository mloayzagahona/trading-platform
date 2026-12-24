package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.marketdata.acquisition.AcquisitionLifecycle;
import com.melg.trading.marketdata.acquisition.CollectionOutcome;
import com.melg.trading.marketdata.acquisition.TradingDateBounds;
import com.melg.trading.marketdata.calendar.CalendarLoader;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import com.melg.trading.marketdata.governance.EntitlementEvidence;
import com.melg.trading.marketdata.governance.EntitlementLookup;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import com.melg.trading.marketdata.governance.PurgeEvidence;
import com.melg.trading.marketdata.governance.PurgeEvidence.LocationResult;
import com.melg.trading.marketdata.governance.PurgeEvidence.Outcome;
import com.melg.trading.marketdata.governance.PurgeInventory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Regression pin for the statistics-blindness hang: after a single-dataset ANALYZE snapshot of
 * {@code bucket_membership}/{@code bucket_definition}, preparing a second dataset must stay bounded
 * and semantically correct (live capture 145733-tender_swanson: nested-loop materialization spun 19
 * minutes on rows≈1 estimates). Behavior-level only: outcome plus a wall-clock bound, never plan
 * text. Harness idioms mirror {@link TpM1AggregateParityIntegrationTest}.
 */
class TpM1AggregatePrepareStatsBlindnessTest {
  private static final String DATASET_A = "aaaa0000-0000-0000-0000-000000000a01";
  private static final String DATASET_B = "aaaa0000-0000-0000-0000-000000000b02";
  private static final D4DatabaseFixture DATABASE = new D4DatabaseFixture();
  private static TimeZone previousTimeZone;

  @TempDir Path dir;

  @BeforeAll
  static void provision() throws Exception {
    previousTimeZone = TimeZone.getDefault();
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    DATABASE.start();
  }

  @AfterAll
  static void stop() {
    DATABASE.stop();
    if (previousTimeZone != null) {
      TimeZone.setDefault(previousTimeZone);
    }
  }

  @Test
  void prepareStaysBoundedWhenStatisticsRecordOnlyTheFirstDataset() throws Exception {
    var shape =
        TpM1SyntheticFixtures.withRootId(
            TpM1SyntheticFixtures.h4GridMechanismWindow(), TpM1SyntheticFixtures.ROOT);
    var datasetA = new DatasetId(DATASET_A);
    var stagedA = collect(shape, datasetA, new TpM1AggregateGeneration(preparationFor(datasetA)));
    // OD-1: dataset A stages and prepares cleanly, then the two-arg host fail-closes publication.
    assertEquals(
        AcquisitionLifecycle.FAILED,
        stagedA.state(),
        "dataset A stages and prepares, then fail-closes at publication");
    assertEquals(TpM1PublicationEvidence.PUBLICATION_INVALID, stagedA.category());
    DATABASE.execute("ANALYZE market_data.bucket_membership");
    DATABASE.execute("ANALYZE market_data.bucket_definition");

    var datasetB = new DatasetId(DATASET_B);
    var stagedB = collect(shape, datasetB, null);
    assertEquals(
        AcquisitionLifecycle.FAILED,
        stagedB.state(),
        "the absent-generator seam fails closed after staging commits");
    Path calendarFile = dir.resolve(datasetB.value()).resolve("calendar.yaml");
    YamlExchangeCalendar calendar =
        CalendarLoader.loadPinned(calendarFile, TpM1SyntheticFixtures.sha256Hex(calendarFile));
    TradingDateBounds.Result bounds = TradingDateBounds.resolve(calendar, shape.tradingDates());
    var closedThrough = bounds.endExclusive();
    List<CalendarDefinition> calendars =
        TpM1AggregateGeneration.hullDefinitions(calendar, bounds.startInclusive(), closedThrough);
    // The cap stays under D4DatabaseFixture's 60s JDBC socketTimeout so the timeout signature
    // stays authoritative; honest prepares run seconds at fixture scale (replay trail E1).
    assertTimeoutPreemptively(
        Duration.ofSeconds(45),
        () ->
            assertNotNull(
                preparationFor(datasetB)
                    .prepare(stagedB.staging().staged(), calendars, Map.of(), closedThrough)));

    // prepare() runs AggregateParity.require over the SQL rows and the independent Java
    // reduction before it attests, so a returned digest proves semantic parity; the same
    // fixture window must yield the same aggregate cardinality across datasets.
    assertEquals(
        DATABASE.queryLong(
            "SELECT count(*) FROM market_data.candle_aggregate WHERE dataset_id = '"
                + DATASET_A
                + "'"),
        DATABASE.queryLong(
            "SELECT count(*) FROM market_data.candle_aggregate WHERE dataset_id = '"
                + DATASET_B
                + "'"));
  }

  /**
   * Stages one fixture dataset through the production host; a null generation skips aggregation.
   */
  private CollectionOutcome collect(
      TpM1SyntheticFixtures.Shape shape, DatasetId dataset, TpM1AggregateGeneration generation)
      throws Exception {
    Path base = dir.resolve(dataset.value());
    Files.createDirectories(base);
    Path calendarFile = base.resolve("calendar.yaml");
    Files.writeString(calendarFile, shape.calendarYaml());
    var clock = new PacedRequestsTest.VirtualClock();
    var monotonic = new AtomicLong();
    EntitlementLookup lookup =
        (scope, now) ->
            Optional.of(
                new EntitlementEvidence(
                    "rights-ref-stats-blindness",
                    TpM1SyntheticFixtures.ACCOUNT,
                    TpM1SyntheticFixtures.SOURCE,
                    Set.of(Operation.ACQUIRE, Operation.STORE),
                    Set.of(dataset.value()),
                    new AccessScope.PlannedRange(shape.windowStart(), shape.windowEnd()),
                    shape.windowStart(),
                    clock.instant().plusSeconds(3_000_000),
                    true));
    try (var stub = new StubMarketDataServer()) {
      shape.serve(stub);
      var composition =
          new TpM1AcquisitionComposition(
              base.resolve("acquisition"),
              base.resolve("pacing"),
              scope -> Origin.LICENSED,
              lookup,
              id -> {},
              (metadata, gate, stagerClock) ->
                  new TimescaleM1Stager(
                      metadata,
                      DATABASE.writerSource(),
                      gate,
                      new DatabaseReadiness(DATABASE.writerSource(), D4DatabaseFixture.WRITER),
                      stagerClock),
              clock,
              (apiKey, pacingDirectory) ->
                  new MassiveHistoricalProvider(
                      stub.origin(),
                      apiKey,
                      new PacedRequests(
                          pacingDirectory,
                          clock,
                          millis -> {
                            clock.advance(millis);
                            monotonic.addAndGet(millis * 1_000_000L);
                          },
                          monotonic::get)),
              name ->
                  switch (name) {
                    case "MASSIVE_API_KEY" -> "secret-key-sentinel";
                    case "MARKET_DATA_DB_PASSWORD" -> "db-password-sentinel";
                    default -> null;
                  });
      var request =
          new TpM1Acquisition.Request(
              dataset,
              TpM1SyntheticFixtures.ACCOUNT,
              calendarFile,
              TpM1SyntheticFixtures.sha256Hex(calendarFile),
              shape.tradingDates(),
              shape.windowEnd().plusSeconds(600),
              clock.instant().plusSeconds(600),
              8,
              "rights-ref-stats-blindness");
      var purge =
          new PurgeEvidence(
              dataset,
              clock.instant(),
              Arrays.stream(PurgeInventory.Kind.values())
                  .map(kind -> new LocationResult(kind.name(), kind, Outcome.REMOVED, null))
                  .toList());
      return new TpM1AcquisitionHost(composition, generation).collect(request, purge);
    }
  }

  private static TimescaleAggregatePreparation preparationFor(DatasetId dataset) {
    SnapshotAccess access =
        new SnapshotAccess(
            id ->
                new AccessScope(
                    Operation.STORE,
                    id.value(),
                    TpM1SyntheticFixtures.SOURCE,
                    TpM1SyntheticFixtures.ACCOUNT,
                    dataset.value(),
                    null),
            (scope, decision) -> {},
            Clock.systemUTC());
    return new TimescaleAggregatePreparation(
        DATABASE.writerSource(),
        new DatabaseReadiness(DATABASE.writerSource(), D4DatabaseFixture.WRITER),
        access);
  }
}
