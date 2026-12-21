package com.melg.trading.marketdata.dataset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.Timeframe;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.CalendarDefinition.Day;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DataAccessDeniedException.Reason;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MarketDataMetadata.ContractTick;
import com.melg.trading.core.marketdata.MarketDataMetadata.CoverageWindow;
import com.melg.trading.core.marketdata.MarketDataMetadata.NoTradeEvidence;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.PublicationEvidence.Rights;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.core.marketdata.RollPolicy;
import com.melg.trading.core.marketdata.RollPolicy.Candidate;
import com.melg.trading.core.marketdata.RollPolicy.CutoffKind;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotHandle;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import com.melg.trading.marketdata.dataset.CanonicalCsvSnapshotRepository.DbBinding;
import com.melg.trading.marketdata.dataset.CanonicalCsvSnapshotRepository.Inputs;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CanonicalCsvSnapshotRepositoryTest {
  private static final String PROFILE = "synthetic-profile";
  private static final String ROOT = "ES";
  private static final String CONTRACT = "ESZ6";
  private static final String TICKER = "ESZ6";
  private static final String SOURCE = "synthetic-source";
  private static final String ACCOUNT = "synthetic-account";
  private static final String RIGHTS_REFERENCE = "synthetic-rights-reference";
  private static final String POLICY_DIGEST = "c".repeat(64);
  private static final Instant START = Instant.parse("2026-12-18T14:30:00Z");
  private static final Instant END = Instant.parse("2026-12-18T14:33:00Z");
  private static final Instant T1430 = START;
  private static final Instant T1431 = Instant.parse("2026-12-18T14:31:00Z");
  private static final Instant T1432 = Instant.parse("2026-12-18T14:32:00Z");
  private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

  @TempDir Path base;

  private static MinuteBar minute(Instant start, String close) {
    return minute(start, close, new BigDecimal("2000000.00"), 10L);
  }

  private static MinuteBar minute(
      Instant start, String close, BigDecimal dollarVolume, Long tradeCount) {
    return new MinuteBar(
        CONTRACT,
        Timeframe.MINUTE_1,
        start,
        start.plusSeconds(60),
        new BigDecimal("20000.00"),
        new BigDecimal("20001.00"),
        new BigDecimal("19999.75"),
        new BigDecimal(close),
        100,
        dollarVolume,
        tradeCount,
        1,
        1,
        1,
        0,
        Quality.COMPLETE,
        "synthetic");
  }

  private static MarketDataMetadata metadata(Instant start, Instant end) {
    return metadata(start, end, List.of());
  }

  private static MarketDataMetadata metadata(
      Instant start, Instant end, List<NoTradeEvidence> evidence) {
    return new MarketDataMetadata(
        SOURCE,
        List.of(new ContractTick(ROOT, "CME", TICKER, CONTRACT, new BigDecimal("0.25"))),
        List.of(new CoverageWindow(CONTRACT, start, end)),
        new MarketDataMetadata.ScheduleVersion("2026.12", start, end),
        evidence,
        Map.of("schedule", "synthetic-schedule"),
        new MarketDataMetadata.Rights("rights-ref-1", "synthetic-source", "acct-1"));
  }

  private static CalendarDefinition calendar(Instant start, Instant end) {
    List<Day> days =
        List.of(
            new Day(
                LocalDate.parse("2026-12-18"), List.of(new PlannedRange(start, end)), List.of()));
    String digest = CalendarDefinition.computeDigest(ROOT, "2026.12", NEW_YORK, days);
    return new CalendarDefinition(ROOT, "2026.12", digest, NEW_YORK, days);
  }

  private static RollPolicy policy(Instant start, Instant end) {
    return new RollPolicy(
        "roll-v1",
        POLICY_DIGEST,
        1,
        List.of(
            new Candidate(
                ROOT,
                CONTRACT,
                LocalDate.parse("2027-03-19"),
                new PlannedRange(start.minusSeconds(86400), end.plusSeconds(86400)),
                Instant.parse("2026-12-20T00:00:00Z"),
                "approved-cutoff",
                CutoffKind.OTHER_APPROVED)));
  }

  private static Rights rights() {
    return new Rights(
        RIGHTS_REFERENCE,
        SOURCE,
        ACCOUNT,
        Instant.parse("2026-12-01T00:00:00Z"),
        Instant.parse("2027-12-31T00:00:00Z"));
  }

  private static String manifestDigest(Path root, DatasetId id) throws Exception {
    return CanonicalM1.hex(
        CanonicalM1.sha256(
            Files.readAllBytes(
                root.resolve("snapshots").resolve(id.value()).resolve("snapshot.json"))));
  }

  private static Path writeGeneration(
      Path root,
      DatasetId id,
      String profile,
      List<MinuteBar> bars,
      CalendarDefinition calendar,
      MarketDataMetadata metadata,
      Instant start,
      Instant end,
      Optional<DbBinding> database)
      throws Exception {
    Path m1 = root.resolve("snapshots").resolve(id.value()).resolve("m1");
    String logical = CanonicalM1.write(m1, bars.stream(), metadata);
    byte[] canonicalManifest = Files.readAllBytes(m1.resolve("manifest.json"));
    CsvSnapshotManifest manifest =
        new CsvSnapshotManifest(
            1,
            profile,
            id,
            CanonicalM1.hex(CanonicalM1.sha256(canonicalManifest)),
            logical,
            CanonicalM1.metadataDigest(metadata),
            Map.of(ROOT, calendar.digest()),
            POLICY_DIGEST,
            RIGHTS_REFERENCE,
            start,
            end,
            end,
            database.map(item ->
                new CsvSnapshotManifest.DatabaseBinding(item.datasetId(), item.contentDigest())));
    byte[] manifestBytes = CsvSnapshotManifest.manifestBytes(manifest);
    Files.write(
        root.resolve("snapshots").resolve(id.value()).resolve("snapshot.json"), manifestBytes);
    return root.resolve("snapshots").resolve(id.value()).resolve("snapshot.json");
  }

  private static Path writeGeneration(
      Path root,
      DatasetId id,
      String profile,
      List<MinuteBar> bars,
      CalendarDefinition calendar,
      Instant start,
      Instant end,
      Optional<DbBinding> database)
      throws Exception {
    return writeGeneration(
        root, id, profile, bars, calendar, metadata(start, end), start, end, database);
  }

  private static void writePointer(Path root, String profile, DatasetId id) throws Exception {
    Path pointer = root.resolve("profiles").resolve(profile).resolve("current.json");
    Files.createDirectories(pointer.getParent());
    Files.write(pointer, CsvSnapshotPointerCodec.bytes(id, manifestDigest(root, id)));
  }

  private static Inputs inputs(
      String profile, Instant start, Instant end, List<CalendarDefinition> calendars) {
    return inputs(profile, start, end, calendars, metadata(start, end));
  }

  private static Inputs inputs(
      String profile,
      Instant start,
      Instant end,
      List<CalendarDefinition> calendars,
      MarketDataMetadata metadata) {
    return new Inputs(
        profile,
        metadata,
        calendars,
        policy(start, end),
        end,
        new PlannedRange(start, end),
        rights());
  }

  private static List<Instant> starts(Stream<SnapshotBar> bars) {
    try (bars) {
      return bars.map(SnapshotBar::start).toList();
    }
  }

  private static void deleteRecursively(Path path) throws Exception {
    if (!Files.exists(path)) {
      return;
    }
    try (var walk = Files.walk(path)) {
      for (Path entry : walk.sorted((left, right) -> right.compareTo(left)).toList()) {
        Files.deleteIfExists(entry);
      }
    }
  }

  private Path partition(DatasetId id) {
    return base.resolve("snapshots")
        .resolve(id.value())
        .resolve("m1")
        .resolve("canonical")
        .resolve(ROOT)
        .resolve(CONTRACT)
        .resolve("1m")
        .resolve("2026-12.csv");
  }

  @Test
  void pinsAcrossPointerMove() throws Exception {
    CalendarDefinition calendar = calendar(START, END);
    DatasetId firstId = new DatasetId("first-generation");
    DatasetId secondId = new DatasetId("second-generation");
    List<MinuteBar> bars =
        List.of(minute(T1430, "20000.25"), minute(T1431, "20000.50"), minute(T1432, "20000.75"));
    writeGeneration(base, firstId, PROFILE, bars, calendar, START, END, Optional.empty());
    writeGeneration(base, secondId, PROFILE, bars, calendar, START, END, Optional.empty());
    writePointer(base, PROFILE, firstId);
    Map<DatasetId, Inputs> authorized =
        Map.of(
            firstId, inputs(PROFILE, START, END, List.of(calendar)),
            secondId, inputs(PROFILE, START, END, List.of(calendar)));
    AtomicBoolean profileAsked = new AtomicBoolean();
    CanonicalCsvSnapshotRepository repository =
        new CanonicalCsvSnapshotRepository(
            base,
            profile -> {
              profileAsked.set(true);
              assertEquals(PROFILE, profile);
            },
            authorized::get);

    SnapshotHandle old = repository.openCurrent(PROFILE);
    try {
      assertEquals(firstId, old.id());
      writePointer(base, PROFILE, secondId);
      try (SnapshotHandle current = repository.openCurrent(PROFILE)) {
        assertEquals(secondId, current.id());
      }
      try (SnapshotHandle explicit = repository.open(firstId)) {
        assertEquals(firstId, explicit.id());
      }
      assertEquals(firstId, old.id());
    } finally {
      old.close();
    }
    assertTrue(profileAsked.get());
  }

  @Test
  void forgedPointerDigestRejectsCurrentButNotExplicitGeneration() throws Exception {
    DatasetId id = new DatasetId("valid-generation");
    CalendarDefinition calendar = calendar(START, END);
    writeGeneration(
        base,
        id,
        PROFILE,
        List.of(minute(T1430, "20000.25"), minute(T1431, "20000.50"), minute(T1432, "20000.75")),
        calendar,
        START,
        END,
        Optional.empty());
    writePointer(base, PROFILE, id);
    Path pointer = base.resolve("profiles").resolve(PROFILE).resolve("current.json");
    Files.write(pointer, CsvSnapshotPointerCodec.bytes(id, "f".repeat(64)));
    CanonicalCsvSnapshotRepository repository =
        new CanonicalCsvSnapshotRepository(
            base, profile -> {}, ignored -> inputs(PROFILE, START, END, List.of(calendar)));

    SnapshotException failure =
        assertThrows(SnapshotException.class, () -> repository.openCurrent(PROFILE));
    assertEquals("MD_SNAPSHOT_CORRUPT", failure.category());
    try (SnapshotHandle pin = repository.open(id)) {
      assertEquals(id, pin.id());
      assertEquals(3, starts(pin.find(CONTRACT, MarketFrame.M1, START, END)).size());
    }
  }

  @Test
  void crossProfilePointerRejectsEvenWithBothGrants() throws Exception {
    String otherProfile = "other-profile";
    DatasetId id = new DatasetId("other-generation");
    CalendarDefinition calendar = calendar(START, END);
    writeGeneration(
        base,
        id,
        otherProfile,
        List.of(minute(T1430, "20000.25"), minute(T1431, "20000.50"), minute(T1432, "20000.75")),
        calendar,
        START,
        END,
        Optional.empty());
    writePointer(base, PROFILE, id);
    Map<DatasetId, Inputs> grants = Map.of(id, inputs(otherProfile, START, END, List.of(calendar)));
    CanonicalCsvSnapshotRepository repository =
        new CanonicalCsvSnapshotRepository(base, profile -> {}, grants::get);

    SnapshotException mismatch =
        assertThrows(SnapshotException.class, () -> repository.openCurrent(PROFILE));
    assertEquals("MD_SNAPSHOT_CORRUPT", mismatch.category());
    try (SnapshotHandle explicit = repository.open(id)) {
      assertEquals(id, explicit.id());
      assertEquals(otherProfile, explicit.metadata().profileId());
    }
  }

  @Test
  void readsStartInclusiveEndExclusive() throws Exception {
    CalendarDefinition calendar = calendar(START, END);
    DatasetId id = new DatasetId("first-generation");
    writeGeneration(
        base,
        id,
        PROFILE,
        List.of(minute(T1430, "20000.25"), minute(T1431, "20000.50"), minute(T1432, "20000.75")),
        calendar,
        START,
        END,
        Optional.empty());
    Inputs inputs = inputs(PROFILE, START, END, List.of(calendar));
    CanonicalCsvSnapshotRepository repository =
        new CanonicalCsvSnapshotRepository(base, profile -> {}, ignored -> inputs);
    try (SnapshotHandle pin = repository.open(id)) {
      assertEquals(List.of(T1430, T1431), starts(pin.find(CONTRACT, MarketFrame.M1, T1430, T1432)));
      try (Stream<SnapshotBar> stream = pin.find(CONTRACT, MarketFrame.M1, T1430, T1432)) {
        SnapshotBar first = stream.findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("20000.25").compareTo(first.close()));
      }
      assertEquals(
          List.of(T1430, T1431, T1432), starts(pin.find(CONTRACT, MarketFrame.M1, T1430, END)));
    }
  }

  @Test
  void readsMaterializedFramesAndEvidence() throws Exception {
    NoTradeEvidence noTrade =
        new NoTradeEvidence(CONTRACT, T1431, NoTradeEvidence.Kind.NO_TRADE, "proven no trade");
    MarketDataMetadata metadata = metadata(START, END, List.of(noTrade));
    CalendarDefinition calendar = calendar(START, END);
    DatasetId id = new DatasetId("evidence-generation");
    List<MinuteBar> bars =
        List.of(
            minute(T1430, "20000.25", null, null), minute(T1432, "20000.75", BigDecimal.ZERO, 0L));
    writeGeneration(base, id, PROFILE, bars, calendar, metadata, START, END, Optional.empty());
    Inputs inputs = inputs(PROFILE, START, END, List.of(calendar), metadata);
    CanonicalCsvSnapshotRepository repository =
        new CanonicalCsvSnapshotRepository(base, profile -> {}, ignored -> inputs);
    try (SnapshotHandle pin = repository.open(id)) {
      EnumSet<MarketFrame> frames = EnumSet.noneOf(MarketFrame.class);
      pin.metadata().definitions().forEach(item -> frames.add(item.key().frame()));
      pin.metadata().m1Definitions().forEach(item -> frames.add(item.key().frame()));
      assertEquals(EnumSet.allOf(MarketFrame.class), frames);
      assertEquals(POLICY_DIGEST, pin.metadata().policyDigest());
      assertEquals(RIGHTS_REFERENCE, pin.metadata().rightsReference());
      assertEquals(SOURCE, pin.metadata().sourceIdentity());
      assertNull(pin.metadata().contentDigest());
      assertNull(pin.metadata().lineageKind());
      SnapshotMetadata.BucketSummary empty =
          pin.metadata().m1Definitions().stream()
              .filter(item -> item.key().start().equals(T1431))
              .findFirst()
              .orElseThrow();
      assertFalse(empty.hasCandle());
      assertEquals(Quality.COMPLETE, empty.quality());
      assertEquals(1, empty.coverage().verifiedNoTradeMinutes());
      assertEquals(2, starts(pin.find(CONTRACT, MarketFrame.M1, START, END)).size());
      assertTrue(starts(pin.find(CONTRACT, MarketFrame.M1, T1431, T1432)).isEmpty());
      SnapshotBar aggregate =
          pin.find(CONTRACT, MarketFrame.M5, START, END).findFirst().orElseThrow();
      assertEquals(0, new BigDecimal("20000.00").compareTo(aggregate.open()));
      assertEquals(0, new BigDecimal("20001.00").compareTo(aggregate.high()));
      assertEquals(0, new BigDecimal("19999.75").compareTo(aggregate.low()));
      assertEquals(0, new BigDecimal("20000.75").compareTo(aggregate.close()));
      assertEquals(200L, aggregate.volume());
      SnapshotBar first =
          pin.find(CONTRACT, MarketFrame.M1, T1430, T1431).findFirst().orElseThrow();
      assertNull(first.dollarVolume());
      assertNull(first.tradeCount());
      assertThrows(UnsupportedOperationException.class, () -> pin.metadata().contracts().clear());
    }
  }

  @Test
  void rejectsTamperedPartitionBeforeOpen() throws Exception {
    CalendarDefinition calendar = calendar(START, END);
    DatasetId id = new DatasetId("tampered-generation");
    writeGeneration(
        base,
        id,
        PROFILE,
        List.of(minute(T1430, "20000.25"), minute(T1431, "20000.50"), minute(T1432, "20000.75")),
        calendar,
        START,
        END,
        Optional.empty());
    Path partition = partition(id);
    Files.writeString(partition, Files.readString(partition) + "\n", StandardCharsets.UTF_8);
    Inputs inputs = inputs(PROFILE, START, END, List.of(calendar));
    CanonicalCsvSnapshotRepository repository =
        new CanonicalCsvSnapshotRepository(base, profile -> {}, ignored -> inputs);
    SnapshotException exception = assertThrows(SnapshotException.class, () -> repository.open(id));
    assertEquals("MD_SNAPSHOT_CORRUPT", exception.category());
  }

  @Test
  void rejectsSymlinkedPartition() throws Exception {
    CalendarDefinition calendar = calendar(START, END);
    DatasetId id = new DatasetId("symlink-generation");
    writeGeneration(
        base,
        id,
        PROFILE,
        List.of(minute(T1430, "20000.25"), minute(T1431, "20000.50"), minute(T1432, "20000.75")),
        calendar,
        START,
        END,
        Optional.empty());
    Path partition = partition(id);
    Path external = base.resolve("external.csv");
    Files.copy(partition, external);
    Files.delete(partition);
    Files.createSymbolicLink(partition, external);
    Inputs inputs = inputs(PROFILE, START, END, List.of(calendar));
    CanonicalCsvSnapshotRepository repository =
        new CanonicalCsvSnapshotRepository(base, profile -> {}, ignored -> inputs);
    SnapshotException exception = assertThrows(SnapshotException.class, () -> repository.open(id));
    assertEquals("MD_SNAPSHOT_CORRUPT", exception.category());
  }

  @Test
  void rejectsUnsafePointerDatasetBeforeAuthorizationOrOpen() throws Exception {
    Path pointer = base.resolve("profiles").resolve(PROFILE).resolve("current.json");
    Files.createDirectories(pointer.getParent());
    Files.write(
        pointer, CsvSnapshotPointerCodec.bytes(new DatasetId("nested/generation"), "a".repeat(64)));
    AtomicBoolean datasetAsked = new AtomicBoolean();
    CanonicalCsvSnapshotRepository repository =
        new CanonicalCsvSnapshotRepository(
            base,
            profile -> {},
            ignored -> {
              datasetAsked.set(true);
              throw new AssertionError("dataset callback must not run for an unsafe pointer");
            });

    SnapshotException exception =
        assertThrows(SnapshotException.class, () -> repository.openCurrent(PROFILE));

    assertEquals("MD_SNAPSHOT_CORRUPT", exception.category());
    assertFalse(datasetAsked.get());
  }

  @Test
  void rejectsDeniedScopeBeforeFileAccess() {
    CanonicalCsvSnapshotRepository profileDenied =
        new CanonicalCsvSnapshotRepository(
            base,
            profile -> {
              throw new DataAccessDeniedException(Reason.UNCOVERED_SCOPE);
            },
            ignored -> {
              throw new AssertionError("dataset callback must not run without profile authority");
            });
    SnapshotException profileException =
        assertThrows(SnapshotException.class, () -> profileDenied.openCurrent(PROFILE));
    assertEquals("DATA_ACCESS_DENIED", profileException.category());
    CanonicalCsvSnapshotRepository datasetDenied =
        new CanonicalCsvSnapshotRepository(
            base,
            profile -> {},
            ignored -> {
              throw new DataAccessDeniedException(Reason.UNCOVERED_SCOPE);
            });
    SnapshotException datasetException =
        assertThrows(SnapshotException.class, () -> datasetDenied.open(new DatasetId("missing")));
    assertEquals("DATA_ACCESS_DENIED", datasetException.category());
  }

  @Test
  void unexpectedProfileCallbackFailureIsSanitizedBeforePointerRead() {
    CanonicalCsvSnapshotRepository repository =
        new CanonicalCsvSnapshotRepository(
            base,
            profile -> {
              throw new IllegalStateException("protected-profile-sentinel");
            },
            ignored -> {
              throw new AssertionError("dataset grant must follow the profile grant");
            });

    SnapshotException failure =
        assertThrows(SnapshotException.class, () -> repository.openCurrent(PROFILE));

    assertEquals("DATA_ACCESS_DENIED", failure.category());
    assertFalse(failure.getMessage().contains("protected-profile-sentinel"));
    assertNull(failure.getCause());
  }

  @Test
  void revokedDatasetIsDeniedBeforeHostCallback() throws Exception {
    CalendarDefinition calendar = calendar(START, END);
    DatasetId id = new DatasetId("revoked-generation");
    writeGeneration(
        base,
        id,
        PROFILE,
        List.of(minute(T1430, "20000.25"), minute(T1431, "20000.50"), minute(T1432, "20000.75")),
        calendar,
        START,
        END,
        Optional.empty());
    Inputs inputs = inputs(PROFILE, START, END, List.of(calendar));
    AtomicBoolean callback = new AtomicBoolean();
    RevocationGate revoked =
        dataset -> {
          throw new DataAccessDeniedException(Reason.REVOKED);
        };
    CanonicalCsvSnapshotRepository repository =
        new CanonicalCsvSnapshotRepository(
            base,
            profile -> {},
            ignored -> {
              callback.set(true);
              return inputs;
            },
            revoked);

    SnapshotException failure = assertThrows(SnapshotException.class, () -> repository.open(id));

    assertEquals("DATA_ACCESS_DENIED", failure.category());
    assertFalse(callback.get());
  }

  @Test
  void unexpectedDatasetCallbackFailureIsSanitizedBeforeGenerationRead() {
    CanonicalCsvSnapshotRepository repository =
        new CanonicalCsvSnapshotRepository(
            base,
            profile -> {},
            ignored -> {
              throw new IllegalStateException("protected-dataset-sentinel");
            });

    SnapshotException failure =
        assertThrows(SnapshotException.class, () -> repository.open(new DatasetId("missing")));

    assertEquals("DATA_ACCESS_DENIED", failure.category());
    assertFalse(failure.getMessage().contains("protected-dataset-sentinel"));
    assertNull(failure.getCause());
  }

  @Test
  void openPinDoesNotRereadFilesAndCloseRejectsRanges() throws Exception {
    CalendarDefinition calendar = calendar(START, END);
    DatasetId id = new DatasetId("pinned-generation");
    writeGeneration(
        base,
        id,
        PROFILE,
        List.of(minute(T1430, "20000.25"), minute(T1431, "20000.50"), minute(T1432, "20000.75")),
        calendar,
        START,
        END,
        Optional.empty());
    Inputs inputs = inputs(PROFILE, START, END, List.of(calendar));
    CanonicalCsvSnapshotRepository repository =
        new CanonicalCsvSnapshotRepository(base, profile -> {}, ignored -> inputs);
    SnapshotHandle pin = repository.open(id);
    deleteRecursively(base.resolve("snapshots").resolve(id.value()));
    assertEquals(3, starts(pin.find(CONTRACT, MarketFrame.M1, START, END)).size());
    pin.close();
    SnapshotException exception =
        assertThrows(SnapshotException.class, () -> pin.find(CONTRACT, MarketFrame.M1, START, END));
    assertEquals("MD_RANGE_INVALID", exception.category());
  }

  @Test
  void openVerifiedReturnsManifestAndDatabaseBinding() throws Exception {
    CalendarDefinition calendar = calendar(START, END);
    DatasetId id = new DatasetId("verified-generation");
    DbBinding binding = new DbBinding(new DatasetId("db-generation"), "d".repeat(64));
    writeGeneration(
        base,
        id,
        PROFILE,
        List.of(minute(T1430, "20000.25"), minute(T1431, "20000.50"), minute(T1432, "20000.75")),
        calendar,
        START,
        END,
        Optional.of(binding));
    Inputs inputs = inputs(PROFILE, START, END, List.of(calendar));
    CanonicalCsvSnapshotRepository repository =
        new CanonicalCsvSnapshotRepository(base, profile -> {}, ignored -> inputs);
    try (CanonicalCsvSnapshotRepository.VerifiedGeneration verified = repository.openVerified(id)) {
      assertEquals(manifestDigest(base, id), verified.manifestDigest());
      assertEquals(Optional.of(binding), verified.database());
      assertEquals(id, verified.handle().id());
    }
  }
}
