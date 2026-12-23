package com.melg.trading.backtesting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.BucketBar;
import com.melg.trading.core.marketdata.BucketMapping.Key;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketDataMetadata.ContractTick;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.ResearchReplaySink;
import com.melg.trading.core.marketdata.ResearchReplaySink.RootSeed;
import com.melg.trading.core.marketdata.ResearchReplaySink.StrictInput;
import com.melg.trading.core.marketdata.ResearchSnapshot;
import com.melg.trading.core.marketdata.RevocationCoordinator;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotHandle;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import com.melg.trading.core.marketdata.SnapshotMetadata.BucketSummary;
import com.melg.trading.core.marketdata.StrictEligibility;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class PinnedSnapshotReplayTest {
  private static final Instant T1430 = Instant.parse("2026-12-18T14:30:00Z");
  private static final Instant T1431 = Instant.parse("2026-12-18T14:31:00Z");
  private static final Instant T1432 = Instant.parse("2026-12-18T14:32:00Z");
  private static final Instant T1433 = Instant.parse("2026-12-18T14:33:00Z");
  private static final Instant T1434 = Instant.parse("2026-12-18T14:34:00Z");
  private static final Instant T1435 = Instant.parse("2026-12-18T14:35:00Z");
  private static final Instant T1436 = Instant.parse("2026-12-18T14:36:00Z");
  private static final Instant T1439 = Instant.parse("2026-12-18T14:39:00Z");
  private static final Instant T1440 = Instant.parse("2026-12-18T14:40:00Z");
  private static final Instant PARTIAL_WEEK_END = Instant.parse("2026-12-18T21:00:00Z");
  private static final Instant NEXT_WEEK_END = Instant.parse("2026-12-24T21:00:00Z");
  private static final String POLICY = "p".repeat(64);
  private static final DatasetId DATASET = new DatasetId("synthetic-dataset");

  private static ContractTick tick(String root, String contract) {
    return new ContractTick(root, "CME", contract, contract, new BigDecimal("0.25"));
  }

  private static SnapshotBar bar(
      String root,
      String contract,
      MarketFrame frame,
      Instant start,
      Instant end,
      Quality quality,
      boolean eligible,
      String reason,
      String decisionReference) {
    Key key = new Key(contract, frame, start);
    BucketBar bucket =
        new BucketBar(
            key,
            end,
            new BigDecimal("100.00"),
            new BigDecimal("101.00"),
            new BigDecimal("99.00"),
            new BigDecimal("100.50"),
            10,
            new BigDecimal("1000.00"),
            2L);
    LocalDate date = start.atZone(java.time.ZoneOffset.UTC).toLocalDate();
    CoverageAssessment coverage = new CoverageAssessment(1, 1, 0, 0, 0, 0L);
    StrictEligibility eligibility =
        new StrictEligibility(key, root, eligible, reason, decisionReference);
    return new SnapshotBar(
        bucket,
        date,
        date.minusDays(date.getDayOfWeek().getValue() - 1),
        coverage,
        quality,
        eligibility);
  }

  private static SnapshotBar bar(
      String root, String contract, MarketFrame frame, Instant start, Instant end) {
    return bar(root, contract, frame, start, end, Quality.COMPLETE, true, "ACTIVE_CONTRACT", "ref");
  }

  private static BucketSummary summary(SnapshotBar bar) {
    Key key = bar.key();
    return new BucketSummary(
        key,
        bar.eligibility().root(),
        key.start(),
        bar.availability(),
        bar.availability(),
        bar.tradingDate(),
        bar.weekMonday(),
        false,
        false,
        true,
        bar.coverage(),
        bar.quality());
  }

  private static BucketSummary emptySummary(
      String root,
      String contract,
      MarketFrame frame,
      Instant start,
      Instant end,
      Quality quality) {
    Key key = new Key(contract, frame, start);
    LocalDate date = start.atZone(java.time.ZoneOffset.UTC).toLocalDate();
    return new BucketSummary(
        key,
        root,
        start,
        end,
        end,
        date,
        date.minusDays(date.getDayOfWeek().getValue() - 1),
        false,
        false,
        false,
        new CoverageAssessment(1, 0, 1, 0, 0, 0L),
        quality);
  }

  private static SnapshotMetadata metadata(
      List<BucketSummary> definitions,
      List<BucketSummary> m1Definitions,
      List<RollDecision> rolls,
      List<ContractTick> contracts) {
    return new SnapshotMetadata(
        "profile",
        DATASET,
        "synthetic-source",
        "2026.12",
        "hash",
        "rights",
        "synthetic-source",
        "account",
        Instant.parse("2026-12-01T00:00:00Z"),
        Instant.parse("2027-01-01T00:00:00Z"),
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        POLICY,
        null,
        null,
        null,
        new CoverageAssessment(0, 0, 0, 0, 0, 0L),
        contracts,
        List.of(),
        definitions,
        m1Definitions,
        rolls,
        List.of());
  }

  private static RollDecision roll(String root, String prior, String selected, Instant effective) {
    return new RollDecision(
        root, prior, selected, effective, effective, null, null, "SYNTHETIC", List.of(), POLICY);
  }

  private static final class FakeHandle implements SnapshotHandle {
    private final SnapshotMetadata metadata;
    private final List<SnapshotBar> bars;
    private final AtomicInteger openStreams = new AtomicInteger();
    private boolean closed;

    FakeHandle(SnapshotMetadata metadata, List<SnapshotBar> bars) {
      this.metadata = metadata;
      this.bars = List.copyOf(bars);
    }

    @Override
    public DatasetId id() {
      return DATASET;
    }

    @Override
    public SnapshotMetadata metadata() {
      return metadata;
    }

    @Override
    public Stream<SnapshotBar> find(
        String contractId, MarketFrame frame, Instant startInclusive, Instant endExclusive) {
      if (closed) {
        throw new SnapshotException("MD_RANGE_INVALID", "snapshot handle is closed");
      }
      openStreams.incrementAndGet();
      return bars.stream()
          .filter(bar -> bar.contractId().equals(contractId))
          .filter(bar -> bar.frame() == frame)
          .filter(bar -> !bar.start().isBefore(startInclusive))
          .filter(bar -> bar.start().isBefore(endExclusive))
          .onClose(openStreams::decrementAndGet);
    }

    @Override
    public void close() {
      closed = true;
    }
  }

  private static final class RecordingSink implements ResearchReplaySink {
    final Map<Instant, List<String>> callsByTime = new LinkedHashMap<>();
    final Map<Instant, List<StrictInput>> strictByTime = new LinkedHashMap<>();
    final List<RootSeed> seeds = new ArrayList<>();
    final List<Instant> rollTimes = new ArrayList<>();
    final List<Instant> closeTimes = new ArrayList<>();
    boolean throwOnFirstCall;

    private void record(Instant time, String call) {
      callsByTime.computeIfAbsent(time, unused -> new ArrayList<>()).add(call);
    }

    @Override
    public void onRoll(RollDecision roll) {
      if (throwOnFirstCall) {
        throw new IllegalStateException("sink failure");
      }
      rollTimes.add(roll.effectiveTime());
      record(roll.effectiveTime(), "roll:" + roll.root());
    }

    @Override
    public void onReset(RootSeed seed) {
      if (throwOnFirstCall) {
        throw new IllegalStateException("sink failure");
      }
      seeds.add(seed);
      record(seed.asOf(), "reset:" + seed.root());
    }

    @Override
    public void onSnapshot(ResearchSnapshot group) {
      if (throwOnFirstCall) {
        throw new IllegalStateException("sink failure");
      }
      closeTimes.add(group.watermark());
      String contracts =
          group.bars().stream()
              .map(SnapshotBar::contractId)
              .reduce((a, b) -> a + "," + b)
              .orElse("");
      record(group.watermark(), "group:" + contracts);
    }

    @Override
    public void onStrict(Instant asOf, List<StrictInput> inputs) {
      if (throwOnFirstCall) {
        throw new IllegalStateException("sink failure");
      }
      strictByTime.put(asOf, List.copyOf(inputs));
      record(asOf, "strict");
    }
  }

  private static void replay(
      SnapshotHandle handle,
      ReplayRange range,
      Instant warmupFrom,
      Map<MarketFrame, Integer> warmupBars,
      ResearchReplaySink sink) {
    new PinnedSnapshotReplay()
        .replay(
            handle, range, warmupFrom, warmupBars, new PlannedRange(warmupFrom, range.end()), sink);
  }

  private static Optional<SnapshotBar> strictInput(
      RecordingSink sink, Instant watermark, String root, MarketFrame frame) {
    return sink.strictByTime.getOrDefault(watermark, List.of()).stream()
        .filter(input -> input.root().equals(root) && input.frame() == frame)
        .findFirst()
        .orElseThrow()
        .bar();
  }

  @Test
  void groupsSameWatermark() {
    SnapshotBar es = bar("ES", "ESZ6", MarketFrame.M1, T1430, T1435);
    SnapshotBar nq = bar("NQ", "NQZ6", MarketFrame.M1, T1430, T1435);
    List<BucketSummary> m1 = List.of(summary(es), summary(nq));
    SnapshotMetadata metadata =
        metadata(
            List.of(),
            m1,
            List.of(roll("ES", null, "ESZ6", T1435), roll("NQ", null, "NQZ6", T1435)),
            List.of(tick("ES", "ESZ6"), tick("NQ", "NQZ6")));
    FakeHandle handle = new FakeHandle(metadata, List.of(nq, es));
    RecordingSink sink = new RecordingSink();

    replay(handle, new ReplayRange(T1430, T1436), T1430, Map.of(MarketFrame.M1, 0), sink);

    assertEquals(
        List.of("roll:ES", "reset:ES", "roll:NQ", "reset:NQ", "group:ESZ6,NQZ6", "strict"),
        sink.callsByTime.get(T1435));
  }

  @Test
  void revocationDuringResetStopsBeforeNextDelivery() {
    Instant now = T1431;
    SnapshotBar prior = bar("ES", "ESZ6", MarketFrame.M1, T1430, T1435);
    SnapshotMetadata metadata =
        metadata(
            List.of(summary(prior)),
            List.of(summary(prior)),
            List.of(roll("ES", null, "ESZ6", T1430)),
            List.of(tick("ES", "ESZ6")));
    FakeHandle handle = new FakeHandle(metadata, List.of(prior));
    var coordinator =
        new RevocationCoordinator(
            Clock.fixed(now, ZoneOffset.UTC), (scope, effectiveAt) -> {}, (scope, at) -> {});
    var authorization =
        new AccessScope(
            AccessScope.Operation.REPLAY,
            "replay",
            "synthetic-source",
            "synthetic-account",
            DATASET.value(),
            null);
    var resets = new AtomicInteger();
    var deliveries = new AtomicInteger();
    var sink =
        new ResearchReplaySink() {
          @Override
          public void onRoll(RollDecision roll) {
            deliveries.incrementAndGet();
          }

          @Override
          public void onReset(RootSeed seed) {
            resets.incrementAndGet();
            coordinator.suspend(authorization, now);
          }

          @Override
          public void onSnapshot(ResearchSnapshot group) {
            deliveries.incrementAndGet();
          }

          @Override
          public void onStrict(Instant asOf, List<StrictInput> inputs) {
            deliveries.incrementAndGet();
          }
        };
    SnapshotException denied =
        assertThrows(
            SnapshotException.class,
            () ->
                new PinnedSnapshotReplay(coordinator)
                    .replay(
                        handle,
                        new ReplayRange(now, T1436),
                        T1430,
                        Map.of(MarketFrame.M1, 1),
                        new PlannedRange(T1430, T1436),
                        sink));
    assertEquals("DATA_ACCESS_DENIED", denied.category());
    assertEquals(1, resets.get());
    assertEquals(0, deliveries.get());
  }

  @Test
  void respectsCloseBoundsAndBootstraps() {
    SnapshotBar closingAtStart = bar("ES", "ESZ6", MarketFrame.M1, T1430, T1431);
    SnapshotBar crossing = bar("ES", "ESZ6", MarketFrame.M5, T1430, T1435);
    SnapshotMetadata metadata =
        metadata(
            List.of(summary(crossing)),
            List.of(summary(closingAtStart)),
            List.of(
                roll("ES", null, "ESZ6", T1430),
                roll("ES", "ESZ6", "ESZ6", T1433),
                roll("ES", "ESZ6", "ESZ6", T1435)),
            List.of(tick("ES", "ESZ6")));
    FakeHandle handle = new FakeHandle(metadata, List.of(closingAtStart, crossing));
    RecordingSink sink = new RecordingSink();

    replay(handle, new ReplayRange(T1431, T1435), T1430, Map.of(MarketFrame.M1, 1), sink);

    assertEquals(List.of(T1435), sink.closeTimes);
    assertEquals(List.of(T1433, T1435), sink.rollTimes);
    RootSeed bootstrap =
        sink.seeds.stream().filter(item -> item.asOf().equals(T1431)).findFirst().orElseThrow();
    assertEquals("ESZ6", bootstrap.contractId().orElseThrow());
    assertEquals(List.of(T1430), bootstrap.bars().stream().map(SnapshotBar::start).toList());
    assertEquals(1, sink.seeds.size());
  }

  @Test
  void doesNotReusePriorFrameAfterEmptyBucket() {
    SnapshotBar priorM5 = bar("ES", "ESZ6", MarketFrame.M5, T1430, T1435);
    SnapshotBar currentM1 = bar("ES", "ESZ6", MarketFrame.M1, T1439, T1440);
    SnapshotMetadata metadata =
        metadata(
            List.of(
                summary(priorM5),
                emptySummary("ES", "ESZ6", MarketFrame.M5, T1435, T1440, Quality.COMPLETE)),
            List.of(summary(currentM1)),
            List.of(roll("ES", null, "ESZ6", T1430)),
            List.of(tick("ES", "ESZ6")));
    FakeHandle handle = new FakeHandle(metadata, List.of(priorM5, currentM1));
    RecordingSink sink = new RecordingSink();

    replay(handle, new ReplayRange(T1434, T1440), T1430, Map.of(MarketFrame.M5, 1), sink);

    assertTrue(strictInput(sink, T1440, "ES", MarketFrame.M5).isEmpty());
  }

  @Test
  void rollSeedsOnlyTheSuccessor() {
    SnapshotBar successorBeforeRoll =
        bar(
            "ES",
            "ESZ6",
            MarketFrame.M1,
            T1431,
            T1432,
            Quality.COMPLETE,
            false,
            "INACTIVE_CONTRACT",
            "policy");
    SnapshotBar oldContract = bar("ES", "ESU6", MarketFrame.M1, T1431, T1432);
    SnapshotBar partialWeek =
        bar(
            "ES",
            "ESZ6",
            MarketFrame.W1,
            T1435,
            PARTIAL_WEEK_END,
            Quality.COMPLETE,
            false,
            "ROLL_PARTIAL_WEEK",
            "roll");
    SnapshotBar completeWeek = bar("ES", "ESZ6", MarketFrame.W1, PARTIAL_WEEK_END, NEXT_WEEK_END);
    SnapshotMetadata metadata =
        metadata(
            List.of(summary(partialWeek), summary(completeWeek)),
            List.of(summary(successorBeforeRoll), summary(oldContract)),
            List.of(roll("ES", "ESU6", "ESZ6", T1433)),
            List.of(tick("ES", "ESZ6"), tick("ES", "ESU6")));
    FakeHandle handle =
        new FakeHandle(
            metadata, List.of(oldContract, successorBeforeRoll, partialWeek, completeWeek));
    RecordingSink sink = new RecordingSink();

    replay(
        handle,
        new ReplayRange(T1430, NEXT_WEEK_END),
        T1430,
        Map.of(MarketFrame.M1, 1, MarketFrame.W1, 1),
        sink);

    RootSeed seedAtRoll =
        sink.seeds.stream().filter(item -> item.asOf().equals(T1433)).findFirst().orElseThrow();
    assertEquals(List.of(successorBeforeRoll), seedAtRoll.bars());
    assertTrue(strictInput(sink, PARTIAL_WEEK_END, "ES", MarketFrame.W1).isEmpty());
    assertEquals(
        completeWeek, strictInput(sink, NEXT_WEEK_END, "ES", MarketFrame.W1).orElseThrow());
  }

  @Test
  void inspectsQualityWithoutPublishingIneligibleBars() {
    SnapshotBar complete = bar("A", "A1", MarketFrame.M1, T1430, T1431);
    SnapshotBar truncated =
        bar(
            "B",
            "B1",
            MarketFrame.M1,
            T1430,
            T1431,
            Quality.TRUNCATED,
            false,
            "BUCKET_TRUNCATED",
            "x");
    SnapshotBar partial =
        bar(
            "C",
            "C1",
            MarketFrame.M1,
            T1430,
            T1431,
            Quality.PARTIAL_RANGE,
            false,
            "BUCKET_PARTIAL_RANGE",
            "x");
    SnapshotBar unknown =
        bar(
            "D",
            "D1",
            MarketFrame.M1,
            T1430,
            T1431,
            Quality.UNKNOWN_GAP,
            false,
            "BUCKET_UNKNOWN_GAP",
            "x");
    SnapshotBar invalid =
        bar("E", "E1", MarketFrame.M1, T1430, T1431, Quality.INVALID, false, "BUCKET_INVALID", "x");
    SnapshotMetadata metadata =
        metadata(
            List.of(),
            List.of(
                summary(complete),
                summary(truncated),
                summary(partial),
                summary(unknown),
                summary(invalid)),
            List.of(
                roll("A", null, "A1", T1430),
                roll("B", null, "B1", T1430),
                roll("C", null, "C1", T1430),
                roll("D", null, "D1", T1430),
                roll("E", null, "E1", T1430)),
            List.of(
                tick("A", "A1"),
                tick("B", "B1"),
                tick("C", "C1"),
                tick("D", "D1"),
                tick("E", "E1")));
    FakeHandle handle =
        new FakeHandle(metadata, List.of(complete, truncated, partial, unknown, invalid));
    RecordingSink sink = new RecordingSink();

    replay(handle, new ReplayRange(T1430, T1432), T1430, Map.of(MarketFrame.M1, 0), sink);

    assertEquals(List.of(T1431), sink.closeTimes);
    assertTrue(
        sink.strictByTime.get(T1431).stream()
            .filter(input -> input.root().equals("A"))
            .findFirst()
            .orElseThrow()
            .bar()
            .isPresent());
    assertTrue(
        sink.strictByTime.get(T1431).stream()
            .filter(input -> input.root().equals("B"))
            .findFirst()
            .orElseThrow()
            .bar()
            .isEmpty());
    assertTrue(
        sink.strictByTime.get(T1431).stream()
            .filter(input -> input.root().equals("E"))
            .findFirst()
            .orElseThrow()
            .bar()
            .isEmpty());
    assertTrue(sink.callsByTime.get(T1431).contains("group:A1,B1,C1,D1,E1"));
  }

  @Test
  void unavailableRollAndFutureCloseDoNotLeak() {
    SnapshotBar before = bar("ES", "ESZ6", MarketFrame.M1, T1430, T1431);
    SnapshotBar afterRoll = bar("ES", "ESZ6", MarketFrame.M1, T1434, T1435);
    SnapshotBar afterEnd = bar("ES", "ESZ6", MarketFrame.M1, T1435, T1436);
    SnapshotBar futureM5 = bar("ES", "ESZ6", MarketFrame.M5, T1430, T1436);
    SnapshotMetadata metadata =
        metadata(
            List.of(summary(futureM5)),
            List.of(summary(before), summary(afterRoll), summary(afterEnd)),
            List.of(
                roll("ES", null, "ESZ6", T1430),
                roll("ES", "ESZ6", null, T1433),
                roll("ES", null, "ESZ6", T1436)),
            List.of(tick("ES", "ESZ6")));
    FakeHandle handle = new FakeHandle(metadata, List.of(before, afterRoll, afterEnd, futureM5));
    RecordingSink sink = new RecordingSink();

    replay(
        handle,
        new ReplayRange(T1430, T1435),
        T1430,
        Map.of(MarketFrame.M1, 0, MarketFrame.M5, 0),
        sink);

    assertFalse(sink.closeTimes.contains(T1436));
    assertEquals(List.of(T1433), sink.rollTimes);
    assertTrue(strictInput(sink, T1431, "ES", MarketFrame.M1).isPresent());
    assertTrue(strictInput(sink, T1431, "ES", MarketFrame.M5).isEmpty());
    assertTrue(strictInput(sink, T1435, "ES", MarketFrame.M1).isEmpty());
  }

  @Test
  void shortSeedDoesNotFabricateHistory() {
    SnapshotBar onlySeed =
        bar(
            "ES",
            "ESZ6",
            MarketFrame.M1,
            T1431,
            T1432,
            Quality.COMPLETE,
            false,
            "INACTIVE_CONTRACT",
            "policy");
    SnapshotMetadata metadata =
        metadata(
            List.of(),
            List.of(summary(onlySeed)),
            List.of(roll("ES", "ESU6", "ESZ6", T1433)),
            List.of(tick("ES", "ESZ6")));
    FakeHandle handle = new FakeHandle(metadata, List.of(onlySeed));
    RecordingSink sink = new RecordingSink();

    replay(handle, new ReplayRange(T1430, T1435), T1430, Map.of(MarketFrame.M1, 3), sink);

    RootSeed seedAtRoll =
        sink.seeds.stream().filter(item -> item.asOf().equals(T1433)).findFirst().orElseThrow();
    assertEquals(1, seedAtRoll.bars().size());
    assertEquals(List.of(onlySeed), seedAtRoll.bars());
  }

  @Test
  void throwingSinkClosesStreamsAndDoesNotOwnPin() {
    SnapshotBar bar = bar("ES", "ESZ6", MarketFrame.M1, T1430, T1431);
    SnapshotMetadata metadata =
        metadata(
            List.of(),
            List.of(summary(bar)),
            List.of(roll("ES", null, "ESZ6", T1430)),
            List.of(tick("ES", "ESZ6")));
    FakeHandle handle = new FakeHandle(metadata, List.of(bar));
    RecordingSink sink = new RecordingSink();
    sink.throwOnFirstCall = true;

    assertThrows(
        IllegalStateException.class,
        () ->
            replay(handle, new ReplayRange(T1430, T1432), T1430, Map.of(MarketFrame.M1, 0), sink));
    assertEquals(0, handle.openStreams.get());
    assertFalse(handle.closed);
  }
}
