package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.analysis.replay.ResearchAnalysis.Rule;
import com.melg.trading.analysis.replay.ResearchAnalysis.Sample;
import com.melg.trading.analysis.replay.ResearchAnalysis.Value;
import com.melg.trading.app.marketdata.ResearchRunTrace.Event;
import com.melg.trading.app.marketdata.ResearchRunTrace.Group;
import com.melg.trading.app.marketdata.ResearchRunTrace.RightsScope;
import com.melg.trading.app.marketdata.ResearchRunTrace.Roll;
import com.melg.trading.app.marketdata.ResearchRunTrace.RunIdentity;
import com.melg.trading.app.marketdata.ResearchRunTrace.Strict;
import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.marketdata.BucketBar;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.ResearchReplaySink.StrictInput;
import com.melg.trading.core.marketdata.ResearchSnapshot;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.SnapshotBar;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.StrictEligibility;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TimeZone;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@Tag("db")
class ResearchReplayParityTest {
  private static final D4DatabaseFixture DATABASE = new D4DatabaseFixture();
  private static TimeZone previousTimeZone;

  @TempDir Path base;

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

  private record Matched(
      D5SyntheticSnapshots fixture, ResearchReplayResult csv, ResearchReplayResult db) {}

  private static Matched matched(Path base) throws Exception {
    D5SyntheticSnapshots fixture =
        D5SyntheticSnapshots.create(DATABASE, base.resolve("csv"), D5SyntheticSnapshots.PROFILE);
    ResearchReplayRunner runner = fixture.runner();
    ReplayRange range =
        new ReplayRange(Instant.parse("2026-12-14T02:56:00Z"), D5SyntheticSnapshots.END);
    Map<MarketFrame, Rule> rules =
        Map.of(
            MarketFrame.M1, new Rule(1, 2),
            MarketFrame.M5, new Rule(0, 1),
            MarketFrame.H4, new Rule(0, 1));
    ResearchReplayRunner.Inspector inspector =
        new ResearchReplayRunner.Inspector() {
          @Override
          public void onRoll(RollDecision roll) {}

          @Override
          public void onSnapshot(ResearchSnapshot group) {}
        };
    ResearchReplayResult csv =
        runner.run(
            new ResearchReplayRunner.Request(
                ResearchReplayRunner.Store.CSV,
                new ResearchReplayRunner.Explicit(fixture.csvId()),
                range,
                D5SyntheticSnapshots.START,
                rules),
            inspector);
    ResearchReplayResult db =
        runner.run(
            new ResearchReplayRunner.Request(
                ResearchReplayRunner.Store.TIMESCALEDB,
                new ResearchReplayRunner.Current(fixture.profile()),
                range,
                D5SyntheticSnapshots.START,
                rules),
            inspector);
    return new Matched(fixture, csv, db);
  }

  @Test
  void csvAndDbMatchAtNormalEntryPoint() throws Exception {
    Matched matched = matched(base);
    D5SyntheticSnapshots fixture = matched.fixture();
    ResearchReplayResult csv = matched.csv();
    ResearchReplayResult db = matched.db();

    assertNotEquals(fixture.csvId(), fixture.dbId());
    assertEquals(csv.m1LogicalDigest(), db.m1LogicalDigest());
    assertDoesNotThrow(() -> ResearchReplayParity.requireMatch(csv, db));
    assertEquals(D5SyntheticSnapshots.T_EXPECTED_H4, firstH4End(csv));
    assertEquals(D5SyntheticSnapshots.T_EXPECTED_H4, firstH4End(db));
    assertTrue(
        csv.trace().events().stream()
            .filter(Roll.class::isInstance)
            .map(Roll.class::cast)
            .anyMatch(event ->
                event.roll().root().equals(D5SyntheticSnapshots.ROOT_ES)
                    && D5SyntheticSnapshots.ES_Z.equals(event.roll().selectedContractId())),
        () -> "ES roll selection missing: " + csv.trace().events());
    assertTrue(
        csv.trace().events().stream()
            .filter(Roll.class::isInstance)
            .map(Roll.class::cast)
            .anyMatch(event ->
                event.roll().root().equals(D5SyntheticSnapshots.ROOT_ES)
                    && D5SyntheticSnapshots.ES_U.equals(event.roll().priorContractId())
                    && D5SyntheticSnapshots.ES_Z.equals(event.roll().selectedContractId())
                    && "VOLUME_SWITCH".equals(event.roll().reason())),
        () -> "ES successor roll missing: " + csv.trace().events());
    assertTrue(csv.values().stream().anyMatch(value -> value.sample().isPresent()));
    assertTrue(
        csv.trace().finalizedEmptyBuckets().stream()
            .anyMatch(bucket ->
                bucket.key().frame() == MarketFrame.M5
                    && bucket.key().contractId().equals(D5SyntheticSnapshots.ES_Z)
                    && !bucket.hasCandle()));
  }

  private static Instant firstH4End(ResearchReplayResult result) {
    return result.trace().events().stream()
        .filter(Group.class::isInstance)
        .map(Group.class::cast)
        .flatMap(event -> event.group().bars().stream())
        .filter(bar -> bar.frame() == MarketFrame.H4)
        .map(SnapshotBar::availability)
        .min(Instant::compareTo)
        .orElseThrow();
  }

  @Test
  void mutationRejectsParity() throws Exception {
    Matched matched = matched(base);
    ResearchReplayResult csv = matched.csv();
    ResearchReplayResult db = matched.db();
    List<ResearchReplayResult> mutations =
        List.of(
            withDigest(db, db.m1LogicalDigest() + "-changed"),
            mapEvents(db, events -> changeFirstH4End(events)),
            mapEvents(db, events -> changeFirstPrice(events)),
            mapEvents(db, events -> reverseMultiBarGroup(events)),
            withTrace(
                db,
                new ResearchRunTrace(
                    db.trace().identity(),
                    db.trace().events(),
                    db.trace()
                        .finalizedEmptyBuckets()
                        .subList(1, db.trace().finalizedEmptyBuckets().size()))),
            mapEvents(db, events -> changeFirstEligibility(events)),
            mapEvents(db, events -> removeFirstStrictBar(events)),
            mapEvents(db, events -> changeNullToZero(events)),
            mapValues(db, values -> changeFirstSample(values)));

    for (int index = 0; index < mutations.size(); index++) {
      ResearchReplayResult mutation = mutations.get(index);
      int mutationIndex = index;
      SnapshotException failure =
          assertThrows(
              SnapshotException.class,
              () -> ResearchReplayParity.requireMatch(csv, mutation),
              () -> "mutation index " + mutationIndex);
      assertEquals("MD_PARITY_MISMATCH", failure.category());
    }
  }

  @Test
  void eachFrozenIdentitySettingRejectsParityIndependently() throws Exception {
    Matched matched = matched(base);
    ResearchReplayResult csv = matched.csv();
    ResearchReplayResult db = matched.db();
    RunIdentity original = db.trace().identity();
    RightsScope rights = original.rights();
    List<RunIdentity> identities =
        List.of(
            new RunIdentity(
                new ReplayRange(original.range().start().plusSeconds(60), original.range().end()),
                original.warmupFrom(),
                original.rules(),
                original.sourceIdentity(),
                rights,
                original.calendars(),
                original.rollPolicyDigest(),
                original.numericPolicy()),
            new RunIdentity(
                original.range(),
                original.warmupFrom().plusSeconds(60),
                original.rules(),
                original.sourceIdentity(),
                rights,
                original.calendars(),
                original.rollPolicyDigest(),
                original.numericPolicy()),
            new RunIdentity(
                original.range(),
                original.warmupFrom(),
                Map.of(MarketFrame.M1, new Rule(0, 1)),
                original.sourceIdentity(),
                rights,
                original.calendars(),
                original.rollPolicyDigest(),
                original.numericPolicy()),
            new RunIdentity(
                original.range(),
                original.warmupFrom(),
                original.rules(),
                original.sourceIdentity() + "-changed",
                rights,
                original.calendars(),
                original.rollPolicyDigest(),
                original.numericPolicy()),
            new RunIdentity(
                original.range(),
                original.warmupFrom(),
                original.rules(),
                original.sourceIdentity(),
                new RightsScope(
                    rights.reference(),
                    rights.source(),
                    rights.account() + "-changed",
                    rights.validFrom(),
                    rights.validUntil()),
                original.calendars(),
                original.rollPolicyDigest(),
                original.numericPolicy()),
            new RunIdentity(
                original.range(),
                original.warmupFrom(),
                original.rules(),
                original.sourceIdentity(),
                rights,
                List.of(),
                original.rollPolicyDigest(),
                original.numericPolicy()),
            new RunIdentity(
                original.range(),
                original.warmupFrom(),
                original.rules(),
                original.sourceIdentity(),
                rights,
                original.calendars(),
                original.rollPolicyDigest() + "-changed",
                original.numericPolicy()),
            new RunIdentity(
                original.range(),
                original.warmupFrom(),
                original.rules(),
                original.sourceIdentity(),
                rights,
                original.calendars(),
                original.rollPolicyDigest(),
                original.numericPolicy() + "-changed"));

    for (int index = 0; index < identities.size(); index++) {
      RunIdentity changed = identities.get(index);
      ResearchReplayResult mutation =
          withTrace(
              db,
              new ResearchRunTrace(
                  changed, db.trace().events(), db.trace().finalizedEmptyBuckets()));
      int setting = index;
      SnapshotException failure =
          assertThrows(
              SnapshotException.class,
              () -> ResearchReplayParity.requireMatch(csv, mutation),
              () -> "identity setting " + setting);
      assertEquals("MD_PARITY_MISMATCH", failure.category());
    }
  }

  @Test
  void equivalentDecimalScalesAndDifferentPhysicalIdsPass() throws Exception {
    Matched matched = matched(base);
    ResearchReplayResult csv = matched.csv();
    ResearchReplayResult db = matched.db();
    ResearchReplayResult withScaledBar = mapEvents(db, events -> scaleFirstBar(events));
    ResearchReplayResult scaled = mapValues(withScaledBar, values -> scaleFirstSample(values));

    assertDoesNotThrow(() -> ResearchReplayParity.requireMatch(csv, scaled));
  }

  @Test
  void appendedRowsPreserveFinalizedPrefix() throws Exception {
    Path root = base.resolve("csv");
    D5SyntheticSnapshots earlierFixture =
        D5SyntheticSnapshots.create(DATABASE, root, D5SyntheticSnapshots.PROFILE);
    ReplayRange range =
        new ReplayRange(Instant.parse("2026-12-14T02:56:00Z"), D5SyntheticSnapshots.END);
    Map<MarketFrame, Rule> rules =
        Map.of(
            MarketFrame.M1, new Rule(1, 2),
            MarketFrame.M5, new Rule(0, 1),
            MarketFrame.H4, new Rule(0, 1));
    ResearchReplayResult earlier = runCsv(earlierFixture, range, rules);
    D5SyntheticSnapshots appendedFixture =
        D5SyntheticSnapshots.create(
            DATABASE,
            root,
            D5SyntheticSnapshots.PROFILE,
            D5SyntheticSnapshots.END.plusSeconds(300));
    ResearchReplayResult appended = runCsv(appendedFixture, range, rules);

    assertNotEquals(earlier.m1LogicalDigest(), appended.m1LogicalDigest());
    assertDoesNotThrow(() -> ResearchReplayParity.requireSameFinalizedPrefix(earlier, appended));
  }

  private static ResearchReplayResult runCsv(
      D5SyntheticSnapshots fixture, ReplayRange range, Map<MarketFrame, Rule> rules) {
    return fixture
        .runner()
        .run(
            new ResearchReplayRunner.Request(
                ResearchReplayRunner.Store.CSV,
                new ResearchReplayRunner.Explicit(fixture.csvId()),
                range,
                D5SyntheticSnapshots.START,
                rules),
            new ResearchReplayRunner.Inspector() {
              @Override
              public void onRoll(RollDecision roll) {}

              @Override
              public void onSnapshot(ResearchSnapshot group) {}
            });
  }

  private static ResearchReplayResult withDigest(ResearchReplayResult result, String digest) {
    return new ResearchReplayResult(digest, result.trace(), result.values());
  }

  private static ResearchReplayResult withTrace(
      ResearchReplayResult result, ResearchRunTrace trace) {
    return new ResearchReplayResult(result.m1LogicalDigest(), trace, result.values());
  }

  private static ResearchReplayResult mapEvents(
      ResearchReplayResult result, UnaryOperator<List<Event>> mapper) {
    ResearchRunTrace trace = result.trace();
    return new ResearchReplayResult(
        result.m1LogicalDigest(),
        new ResearchRunTrace(
            trace.identity(), mapper.apply(trace.events()), trace.finalizedEmptyBuckets()),
        result.values());
  }

  private static ResearchReplayResult mapValues(
      ResearchReplayResult result, UnaryOperator<List<Value>> mapper) {
    return new ResearchReplayResult(
        result.m1LogicalDigest(), result.trace(), mapper.apply(result.values()));
  }

  private static List<Event> changeFirstH4End(List<Event> events) {
    List<Event> changed = new ArrayList<>();
    boolean done = false;
    for (Event event : events) {
      if (!done && event instanceof Group group) {
        List<SnapshotBar> bars = new ArrayList<>();
        for (SnapshotBar bar : group.group().bars()) {
          if (!done && bar.frame() == MarketFrame.H4) {
            bars.add(
                withBar(
                    bar,
                    bar.availability().plusSeconds(60),
                    bar.close(),
                    bar.eligibility(),
                    bar.dollarVolume()));
            done = true;
          } else {
            bars.add(bar);
          }
        }
        changed.add(
            new Group(new ResearchSnapshot(group.group().watermark(), group.group().asOf(), bars)));
      } else {
        changed.add(event);
      }
    }
    return changed;
  }

  private static List<Event> changeFirstPrice(List<Event> events) {
    List<Event> changed = new ArrayList<>();
    boolean done = false;
    for (Event event : events) {
      if (!done && event instanceof Group group) {
        List<SnapshotBar> bars = new ArrayList<>();
        for (SnapshotBar bar : group.group().bars()) {
          if (!done && bar.frame() == MarketFrame.M1) {
            bars.add(
                withBar(
                    bar,
                    bar.availability(),
                    bar.close().add(new BigDecimal("0.25")),
                    bar.eligibility(),
                    bar.dollarVolume()));
            done = true;
          } else {
            bars.add(bar);
          }
        }
        changed.add(
            new Group(new ResearchSnapshot(group.group().watermark(), group.group().asOf(), bars)));
      } else {
        changed.add(event);
      }
    }
    return changed;
  }

  private static List<Event> reverseMultiBarGroup(List<Event> events) {
    List<Event> changed = new ArrayList<>();
    boolean done = false;
    for (Event event : events) {
      if (!done && event instanceof Group group && group.group().bars().size() > 1) {
        List<SnapshotBar> bars = new ArrayList<>(group.group().bars());
        Collections.reverse(bars);
        changed.add(
            new Group(new ResearchSnapshot(group.group().watermark(), group.group().asOf(), bars)));
        done = true;
      } else {
        changed.add(event);
      }
    }
    return changed;
  }

  private static List<Event> changeFirstEligibility(List<Event> events) {
    List<Event> changed = new ArrayList<>();
    boolean done = false;
    for (Event event : events) {
      if (!done && event instanceof Group group) {
        List<SnapshotBar> bars = new ArrayList<>();
        for (SnapshotBar bar : group.group().bars()) {
          if (!done) {
            StrictEligibility old = bar.eligibility();
            StrictEligibility flipped =
                new StrictEligibility(
                    old.bucket(),
                    old.root(),
                    !old.eligible(),
                    old.reason() + "-changed",
                    old.decisionReference());
            bars.add(
                new SnapshotBar(
                    bar.bar(),
                    bar.tradingDate(),
                    bar.weekMonday(),
                    bar.coverage(),
                    bar.quality(),
                    flipped));
            done = true;
          } else {
            bars.add(bar);
          }
        }
        changed.add(
            new Group(new ResearchSnapshot(group.group().watermark(), group.group().asOf(), bars)));
      } else {
        changed.add(event);
      }
    }
    return changed;
  }

  private static List<Event> removeFirstStrictBar(List<Event> events) {
    List<Event> changed = new ArrayList<>();
    boolean done = false;
    for (Event event : events) {
      if (!done && event instanceof Strict strict) {
        List<StrictInput> inputs = new ArrayList<>();
        for (StrictInput input : strict.inputs()) {
          if (!done && input.bar().isPresent()) {
            inputs.add(new StrictInput(input.root(), input.frame(), Optional.empty()));
            done = true;
          } else {
            inputs.add(input);
          }
        }
        changed.add(new Strict(strict.asOf(), inputs));
      } else {
        changed.add(event);
      }
    }
    return changed;
  }

  private static List<Event> changeNullToZero(List<Event> events) {
    List<Event> changed = new ArrayList<>();
    boolean done = false;
    for (Event event : events) {
      if (!done && event instanceof Group group) {
        List<SnapshotBar> bars = new ArrayList<>();
        for (SnapshotBar bar : group.group().bars()) {
          if (!done && bar.dollarVolume() == null) {
            bars.add(
                withBar(bar, bar.availability(), bar.close(), bar.eligibility(), BigDecimal.ZERO));
            done = true;
          } else {
            bars.add(bar);
          }
        }
        changed.add(
            new Group(new ResearchSnapshot(group.group().watermark(), group.group().asOf(), bars)));
      } else {
        changed.add(event);
      }
    }
    return changed;
  }

  private static List<Event> scaleFirstBar(List<Event> events) {
    List<Event> changed = new ArrayList<>();
    boolean done = false;
    for (Event event : events) {
      if (!done && event instanceof Group group) {
        List<SnapshotBar> bars = new ArrayList<>();
        for (SnapshotBar bar : group.group().bars()) {
          if (!done) {
            BigDecimal scaled = new BigDecimal(bar.close().toPlainString() + "0");
            bars.add(
                withBar(bar, bar.availability(), scaled, bar.eligibility(), bar.dollarVolume()));
            done = true;
          } else {
            bars.add(bar);
          }
        }
        changed.add(
            new Group(new ResearchSnapshot(group.group().watermark(), group.group().asOf(), bars)));
      } else {
        changed.add(event);
      }
    }
    return changed;
  }

  private static List<Value> changeFirstSample(List<Value> values) {
    List<Value> changed = new ArrayList<>();
    boolean done = false;
    for (Value value : values) {
      if (!done && value.sample().isPresent()) {
        Sample old = value.sample().get();
        changed.add(
            new Value(
                value.root(),
                value.contractId(),
                value.frame(),
                value.asOf(),
                Optional.of(new Sample(old.index(), old.sma().add(new BigDecimal("0.25"))))));
        done = true;
      } else {
        changed.add(value);
      }
    }
    return changed;
  }

  private static List<Value> scaleFirstSample(List<Value> values) {
    List<Value> changed = new ArrayList<>();
    boolean done = false;
    for (Value value : values) {
      if (!done && value.sample().isPresent()) {
        Sample old = value.sample().get();
        changed.add(
            new Value(
                value.root(),
                value.contractId(),
                value.frame(),
                value.asOf(),
                Optional.of(
                    new Sample(old.index(), new BigDecimal(old.sma().toPlainString() + "0")))));
        done = true;
      } else {
        changed.add(value);
      }
    }
    return changed;
  }

  private static SnapshotBar withBar(
      SnapshotBar bar,
      Instant actualEnd,
      BigDecimal close,
      StrictEligibility eligibility,
      BigDecimal dollarVolume) {
    BucketBar bucket =
        new BucketBar(
            bar.key(),
            actualEnd,
            bar.open(),
            bar.high(),
            bar.low(),
            close,
            bar.volume(),
            dollarVolume,
            bar.tradeCount());
    return new SnapshotBar(
        bucket, bar.tradingDate(), bar.weekMonday(), bar.coverage(), bar.quality(), eligibility);
  }
}
