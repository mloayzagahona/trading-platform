package com.melg.trading.analysis.ttfm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.CandleBar;
import com.melg.trading.core.MarketSnapshot;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.analysis.CapabilityId;
import com.melg.trading.core.analysis.EvidenceResult;
import com.melg.trading.core.strategy.Direction;
import com.melg.trading.core.strategy.TradingSessionCalendar;
import com.melg.trading.core.strategy.TtfmCapabilities;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class TtfmDetectorProviderTest {
  private static final ZoneId UTC = ZoneId.of("UTC");

  @Test
  void dailyBiasInclusiveSwingMirrorAndEqBranches() {
    var calendar = calendarThrough(Instant.parse("2026-01-11T00:00:00Z"));
    var instance = new TtfmDetectorProvider.DetectorInstance(calendar);
    var evidence = feedBiasHistory(instance, false);
    var bias = only(evidence, TtfmCapabilities.BIAS);
    assertEquals("LONG", bias.direction());
    assertEquals(new BigDecimal("115.00000000"), new BigDecimal(bias.attributes().get("eq")));
    assertEquals("C2", bias.attributes().get("biasType"));
    assertEquals(
        Instant.parse("2026-01-08T00:00:00Z"),
        Instant.parse(bias.attributes().get("targetSessionStart")));

    var mirror = new TtfmDetectorProvider.DetectorInstance(calendar);
    var mirrored = feedBiasHistory(mirror, true);
    var shortBias = only(mirrored, TtfmCapabilities.BIAS);
    assertEquals("SHORT", shortBias.direction());
    assertEquals(new BigDecimal("115.00000000"), new BigDecimal(shortBias.attributes().get("eq")));

    var bar =
        bar(Timeframe.DAY_1, Instant.parse("2026-01-08T17:00:00Z"), "130", "135", "120", "128");
    assertEquals(
        0, new BigDecimal("127.5").compareTo(TtfmRules.equilibrium(Direction.LONG, bar, true)));
    assertEquals(
        0, new BigDecimal("124").compareTo(TtfmRules.equilibrium(Direction.LONG, bar, false)));
    assertEquals(
        0, new BigDecimal("131.5").compareTo(TtfmRules.equilibrium(Direction.SHORT, bar, false)));
  }

  @Test
  void dailyBiasRejectsEqualityConflictAndNoPoiAndPrefersC2() {
    var calendar = calendarThrough(Instant.parse("2026-01-11T00:00:00Z"));
    // Strict equality close == previous low does not reclaim.
    var equality = new TtfmDetectorProvider.DetectorInstance(calendar);
    var history = biasBars(false);
    history = history.subList(0, 6);
    history = new ArrayList<>(history);
    history.add(bar(Timeframe.DAY_1, dayEnd(7), "120", "125", "100", "110"));
    for (int i = 0; i < history.size(); i++) {
      feed(equality, snapshot(history.get(i).end(), history.get(i)));
    }
    assertTrue(
        find(
                feedEvidence(equality, snapshot(history.get(6).end(), history.get(6))),
                TtfmCapabilities.BIAS)
            .isEmpty());

    // Outside bar qualifies both directions -> conflict rejected.
    var conflict = new TtfmDetectorProvider.DetectorInstance(calendar);
    var conflictBars = new ArrayList<>(biasBars(false).subList(0, 6));
    conflictBars.add(bar(Timeframe.DAY_1, dayEnd(7), "115", "135", "95", "115"));
    for (int i = 0; i < conflictBars.size(); i++) {
      var snapshot = snapshot(conflictBars.get(i).end(), conflictBars.get(i));
      feed(conflict, snapshot);
      if (i == conflictBars.size() - 1) {
        assertTrue(find(feedEvidence(conflict, snapshot), TtfmCapabilities.BIAS).isEmpty());
      }
    }

    // No prior swing/FVG/fallback -> no bias.
    var noPoi = new TtfmDetectorProvider.DetectorInstance(calendar);
    var noPoiBars = new ArrayList<CandleBar>();
    for (int i = 0; i < 6; i++) {
      noPoiBars.add(bar(Timeframe.DAY_1, dayEnd(i + 1), "110", "120", "110", "115"));
    }
    noPoiBars.add(bar(Timeframe.DAY_1, dayEnd(7), "115", "130", "100", "116"));
    for (int i = 0; i < noPoiBars.size(); i++) {
      var snapshot = snapshot(noPoiBars.get(i).end(), noPoiBars.get(i));
      feed(noPoi, snapshot);
      if (i == noPoiBars.size() - 1) {
        assertTrue(find(feedEvidence(noPoi, snapshot), TtfmCapabilities.BIAS).isEmpty());
      }
    }

    // Same close satisfies both C2 and C3 in one direction -> C2 preferred.
    var preferC2 = new TtfmDetectorProvider.DetectorInstance(calendar);
    var c2c3 = new ArrayList<CandleBar>();
    for (int i = 0; i < 5; i++) {
      c2c3.add(bar(Timeframe.DAY_1, dayEnd(i + 1), "115", "120", i == 2 ? "100" : "110", "115"));
    }
    c2c3.add(bar(Timeframe.DAY_1, dayEnd(6), "112", "121", "105", "115"));
    c2c3.add(bar(Timeframe.DAY_1, dayEnd(7), "114", "116", "90", "95"));
    c2c3.add(bar(Timeframe.DAY_1, dayEnd(8), "100", "130", "85", "116"));
    var calendar8 = calendarThrough(Instant.parse("2026-01-12T00:00:00Z"));
    var prefer = new TtfmDetectorProvider.DetectorInstance(calendar8);
    for (int i = 0; i < c2c3.size(); i++) {
      var snapshot = snapshot(c2c3.get(i).end(), c2c3.get(i));
      feed(prefer, snapshot);
      if (i == c2c3.size() - 1) {
        var evidence = feedEvidence(prefer, snapshot);
        var bias = only(evidence, TtfmCapabilities.BIAS);
        assertEquals("LONG", bias.direction());
        assertEquals("C2", bias.attributes().get("biasType"));
      }
    }
  }

  @Test
  void wickConfirmationBoundaryCutoffEqInvalidationAndBreach() {
    var calendar = calendarThrough(Instant.parse("2026-01-11T00:00:00Z"));
    // Inclusive cutoff at 11:00 local.
    var inclusive = warmedInstance(calendar);
    feed(
        inclusive,
        snapshot(
            Instant.parse("2026-01-08T00:01:00Z"),
            m1("2026-01-08T00:01:00Z", "115", "115", "114", "115")));
    feed(
        inclusive,
        snapshot(
            Instant.parse("2026-01-08T07:00:00Z"),
            h4("2026-01-08T03:00:00Z", "2026-01-08T07:00:00Z", "116", "116.5", "114.5", "116")));
    var snapshot10 =
        snapshot(
            Instant.parse("2026-01-08T10:00:00Z"),
            h4("2026-01-08T07:00:00Z", "2026-01-08T10:00:00Z", "116", "116.5", "113", "116"));
    var evidence10 = feedEvidence(inclusive, snapshot10);
    var wick = only(evidence10, TtfmCapabilities.WICK);
    assertEquals("114", wick.attributes().get("extreme"));
    assertEquals(Instant.parse("2026-01-08T10:00:00Z"), wick.availableAt());

    // Breach after confirmation clears the generation.
    var breach =
        snapshot(
            Instant.parse("2026-01-08T10:01:00Z"),
            m1("2026-01-08T10:01:00Z", "115", "115", "113", "114"));
    var evidenceBreach = feedEvidence(inclusive, breach);
    assertTrue(find(evidenceBreach, TtfmCapabilities.WICK).isEmpty());

    // One instant after the cutoff is rejected.
    var late = warmedInstance(calendar);
    feed(
        late,
        snapshot(
            Instant.parse("2026-01-08T00:01:00Z"),
            m1("2026-01-08T00:01:00Z", "115", "115", "114", "115")));
    feed(
        late,
        snapshot(
            Instant.parse("2026-01-08T07:01:00Z"),
            h4("2026-01-08T03:01:00Z", "2026-01-08T07:01:00Z", "116", "116.5", "114.5", "116")));
    var evidenceLate =
        feedEvidence(
            late,
            snapshot(
                Instant.parse("2026-01-08T11:01:00Z"),
                h4("2026-01-08T07:01:00Z", "2026-01-08T11:01:00Z", "116", "116.5", "113", "116")));
    assertTrue(find(evidenceLate, TtfmCapabilities.WICK).isEmpty());

    // H1 equality keeps bias; strict through-EQ close voids it.
    var eqInstance = warmedInstance(calendar);
    var equalH1 =
        snapshot(
            Instant.parse("2026-01-08T01:00:00Z"),
            h1("2026-01-08T00:00:00Z", "2026-01-08T01:00:00Z", "115", "116", "114", "115"));
    assertTrue(!find(feedEvidence(eqInstance, equalH1), TtfmCapabilities.BIAS).isEmpty());
    var voidH1 =
        snapshot(
            Instant.parse("2026-01-08T02:00:00Z"),
            h1("2026-01-08T01:00:00Z", "2026-01-08T02:00:00Z", "115", "116", "114", "114.5"));
    assertTrue(find(feedEvidence(eqInstance, voidH1), TtfmCapabilities.BIAS).isEmpty());
  }

  @Test
  void m15CisdSweepEqualityAndInterleavingRules() {
    var calendar = calendarThrough(Instant.parse("2026-01-11T00:00:00Z"));
    var instance = warmedInstance(calendar);
    // M15 pivot low at 00:45 (99), then sweep at 01:30, then confirming close.
    feedM15(instance, "2026-01-08T00:15:00Z", "100", "100.5", "100", "100");
    feedM15(instance, "2026-01-08T00:30:00Z", "100", "100.5", "100", "100");
    feedM15(instance, "2026-01-08T00:45:00Z", "100", "100.5", "99", "100");
    feedM15(instance, "2026-01-08T01:00:00Z", "100", "100.5", "100", "100");
    feedM15(instance, "2026-01-08T01:15:00Z", "100", "100.5", "100", "100");
    feedM15(instance, "2026-01-08T01:30:00Z", "100", "100", "98", "98.5");
    // Equality at the CISD level does not confirm.
    var equal =
        feedEvidence(
            instance,
            snapshot(
                Instant.parse("2026-01-08T01:45:00Z"),
                m15("2026-01-08T01:30:00Z", "2026-01-08T01:45:00Z", "100", "100.5", "100", "100")));
    assertTrue(find(equal, TtfmCapabilities.CISD).isEmpty());
    // Next bar strictly through confirms.
    var confirmed =
        feedEvidence(
            instance,
            snapshot(
                Instant.parse("2026-01-08T02:00:00Z"),
                m15(
                    "2026-01-08T01:45:00Z",
                    "2026-01-08T02:00:00Z",
                    "100",
                    "100.5",
                    "100",
                    "100.25")));
    var cisd = only(confirmed, TtfmCapabilities.CISD);
    assertEquals("100", cisd.attributes().get("level"));
    assertEquals("100.5", cisd.attributes().get("confirmationHigh"));
    assertEquals("98", cisd.attributes().get("protectedExtreme"));
    var context = only(confirmed, TtfmCapabilities.CONTEXT);
    assertEquals("SWEEP", context.attributes().get("contextType"));
    assertEquals(Instant.parse("2026-01-08T02:00:00Z"), cisd.availableAt());

    // One half-body interleaving candle is tolerated; a larger body breaks the run and shifts
    // level.
    List<CandleBar> allowed = new ArrayList<>();
    allowed.add(m15("2026-01-08T00:00:00Z", "2026-01-08T00:15:00Z", "100", "100.5", "99", "100"));
    allowed.add(m15("2026-01-08T00:15:00Z", "2026-01-08T00:30:00Z", "100", "100", "98", "98"));
    allowed.add(m15("2026-01-08T00:30:00Z", "2026-01-08T00:45:00Z", "98", "99.5", "98", "99"));
    allowed.add(m15("2026-01-08T00:45:00Z", "2026-01-08T01:00:00Z", "99", "99", "96.5", "97"));
    var run = TtfmRules.opposingRun(allowed, Direction.LONG, 3, null);
    assertEquals(0, run.startIndex());
    assertEquals(new BigDecimal("100"), run.level());

    List<CandleBar> broken = new ArrayList<>(allowed);
    broken.set(2, m15("2026-01-08T00:30:00Z", "2026-01-08T00:45:00Z", "98", "100", "98", "99.5"));
    var brokenRun = TtfmRules.opposingRun(broken, Direction.LONG, 3, null);
    assertEquals(3, brokenRun.startIndex());
    assertEquals(new BigDecimal("99"), brokenRun.level());
  }

  @Test
  void sameBarSupersessionBlocksOldConfirmationAndLaterCloseUsesNewContext() {
    var calendar = calendarThrough(Instant.parse("2026-01-11T00:00:00Z"));
    var instance = warmedInstance(calendar);
    feedM15(instance, "2026-01-08T00:15:00Z", "100", "100.5", "100", "100");
    feedM15(instance, "2026-01-08T00:30:00Z", "100", "100.5", "100", "100");
    feedM15(instance, "2026-01-08T00:45:00Z", "100", "100.5", "97", "100"); // earlier pivot low
    feedM15(instance, "2026-01-08T01:00:00Z", "100", "100.5", "100", "100");
    feedM15(instance, "2026-01-08T01:15:00Z", "100", "100.5", "100", "100");
    feedM15(instance, "2026-01-08T01:30:00Z", "100", "100.5", "99", "100"); // later pivot low
    feedM15(instance, "2026-01-08T01:45:00Z", "100", "100.5", "100", "100");
    feedM15(instance, "2026-01-08T02:00:00Z", "100", "100.5", "100", "100");
    // Sweep of the later pivot starts the old unconfirmed candidate (level 100).
    feedM15(instance, "2026-01-08T02:15:00Z", "100", "100", "98.5", "98.75");
    // This bar establishes a newer context (sweeps the earlier pivot) and closes above old 100.
    var superseding =
        feedEvidence(
            instance,
            snapshot(
                Instant.parse("2026-01-08T02:30:00Z"),
                m15(
                    "2026-01-08T02:15:00Z",
                    "2026-01-08T02:30:00Z",
                    "98.75",
                    "100.5",
                    "96.9",
                    "100.25")));
    assertTrue(find(superseding, TtfmCapabilities.CISD).isEmpty());
    assertTrue(find(superseding, TtfmCapabilities.CONTEXT).isEmpty());
    // A later close confirms only the new candidate.
    var confirmed =
        feedEvidence(
            instance,
            snapshot(
                Instant.parse("2026-01-08T02:45:00Z"),
                m15(
                    "2026-01-08T02:30:00Z",
                    "2026-01-08T02:45:00Z",
                    "100.25",
                    "100.5",
                    "99.5",
                    "100.5")));
    var context = only(confirmed, TtfmCapabilities.CONTEXT);
    assertTrue(context.parentId().contains("00:45:00"), context.parentId());
    assertTrue(!context.parentId().contains("01:30:00"));
    var cisd = only(confirmed, TtfmCapabilities.CISD);
    assertEquals(context.evidenceId(), cisd.parentId());
  }

  @Test
  void emitsObjectiveEvidenceAndPreservesOriginalAvailability() {
    var calendar = calendarThrough(Instant.parse("2026-01-11T00:00:00Z"));
    var instance = new TtfmDetectorProvider.DetectorInstance(calendar);
    var history = biasBars(false);
    for (int i = 0; i < history.size(); i++) {
      var snapshot = snapshot(history.get(i).end(), history.get(i));
      feed(instance, snapshot);
      if (i == history.size() - 1) {
        feedEvidence(instance, snapshot);
      }
    }
    var m1 =
        snapshot(
            Instant.parse("2026-01-08T00:01:00Z"),
            m1("2026-01-08T00:01:00Z", "115", "115", "114", "115"));
    var ev1 = feedEvidence(instance, m1);
    var objectives =
        ev1.stream().filter(e -> e.capabilityId().equals(TtfmCapabilities.OBJECTIVE)).toList();
    assertTrue(
        objectives.stream()
            .anyMatch(
                o -> "LONG".equals(o.direction()) && "130".equals(o.attributes().get("price"))));
    var later =
        snapshot(
            Instant.parse("2026-01-08T00:02:00Z"),
            m1("2026-01-08T00:02:00Z", "115", "115", "114", "115"));
    var ev2 = feedEvidence(instance, later);
    var same = only(ev2, TtfmCapabilities.BIAS);
    assertEquals(ev1.getFirst().availableAt(), same.availableAt());
    assertEquals(ev1.getFirst().evidenceId(), same.evidenceId());
  }

  // ---------------------------------------------------------------- helpers

  private static TtfmDetectorProvider.DetectorInstance warmedInstance(TestCalendar calendar) {
    var instance = new TtfmDetectorProvider.DetectorInstance(calendar);
    feedBiasHistory(instance, false);
    return instance;
  }

  private static List<EvidenceResult> feedBiasHistory(
      TtfmDetectorProvider.DetectorInstance instance, boolean mirror) {
    var bars = biasBars(mirror);
    List<EvidenceResult> last = List.of();
    for (CandleBar bar : bars) {
      var snapshot = snapshot(bar.end(), bar);
      feed(instance, snapshot);
      last = feedEvidence(instance, snapshot);
    }
    return last;
  }

  private static List<CandleBar> biasBars(boolean mirror) {
    var bars = new ArrayList<CandleBar>();
    for (int i = 0; i < 7; i++) {
      String high = "120";
      String low = i == 2 ? "100" : "110";
      String open = "115";
      String close = "115";
      if (i == 5) {
        high = "125";
        low = "110";
      }
      if (i == 6) {
        high = "130";
        low = "100";
        open = "120";
        close = "125";
      }
      var bar = bar(Timeframe.DAY_1, dayEnd(i + 1), open, high, low, close);
      bars.add(mirror ? mirror(bar) : bar);
    }
    return bars;
  }

  private static CandleBar mirror(CandleBar bar) {
    return new CandleBar(
        bar.contractId(),
        bar.timeframe(),
        bar.start(),
        bar.end(),
        bar.end(),
        bar.sourceSequence(),
        new BigDecimal("230").subtract(bar.open()),
        new BigDecimal("230").subtract(bar.low()),
        new BigDecimal("230").subtract(bar.high()),
        new BigDecimal("230").subtract(bar.close()),
        bar.volume(),
        false);
  }

  private static Instant dayEnd(int day) {
    return Instant.parse(String.format("2026-01-%02dT17:00:00Z", day));
  }

  private static void feedM15(
      TtfmDetectorProvider.DetectorInstance instance,
      String end,
      String open,
      String high,
      String low,
      String close) {
    Instant endInstant = Instant.parse(end);
    var snapshot =
        snapshot(
            endInstant, m15(endInstant.minusSeconds(900).toString(), end, open, high, low, close));
    feed(instance, snapshot);
    feedEvidence(instance, snapshot);
  }

  private static void feed(
      TtfmDetectorProvider.DetectorInstance instance, MarketSnapshot snapshot) {
    instance.onSnapshot(snapshot, Map.of());
  }

  private static List<EvidenceResult> feedEvidence(
      TtfmDetectorProvider.DetectorInstance instance, MarketSnapshot snapshot) {
    return instance.evidenceOnSnapshot(snapshot, Map.of());
  }

  private static EvidenceResult only(List<EvidenceResult> evidence, CapabilityId id) {
    var matches = find(evidence, id);
    assertTrue(!matches.isEmpty(), "expected evidence for " + id.value());
    return matches.getFirst();
  }

  private static List<EvidenceResult> find(List<EvidenceResult> evidence, CapabilityId id) {
    return evidence.stream().filter(item -> item.capabilityId().equals(id)).toList();
  }

  private static MarketSnapshot snapshot(Instant watermark, CandleBar... bars) {
    var entries = new ArrayList<com.melg.trading.core.BarClosed>();
    for (CandleBar bar : bars) {
      entries.add(new com.melg.trading.core.BarClosed(bar));
    }
    return new MarketSnapshot(watermark, entries, watermark);
  }

  private static CandleBar bar(
      Timeframe timeframe, Instant end, String open, String high, String low, String close) {
    return new CandleBar(
        "MNQ",
        timeframe,
        end.minusSeconds(60),
        end,
        end,
        0,
        new BigDecimal(open),
        new BigDecimal(high),
        new BigDecimal(low),
        new BigDecimal(close),
        1,
        false);
  }

  private static CandleBar m1(String end, String open, String high, String low, String close) {
    Instant e = Instant.parse(end);
    return bar(Timeframe.MINUTE_1, e, open, high, low, close);
  }

  private static CandleBar m15(
      String start, String end, String open, String high, String low, String close) {
    Instant e = Instant.parse(end);
    return new CandleBar(
        "MNQ",
        Timeframe.MINUTE_15,
        Instant.parse(start),
        e,
        e,
        0,
        new BigDecimal(open),
        new BigDecimal(high),
        new BigDecimal(low),
        new BigDecimal(close),
        15,
        false);
  }

  private static CandleBar h1(
      String start, String end, String open, String high, String low, String close) {
    Instant e = Instant.parse(end);
    return new CandleBar(
        "MNQ",
        Timeframe.HOUR_1,
        Instant.parse(start),
        e,
        e,
        0,
        new BigDecimal(open),
        new BigDecimal(high),
        new BigDecimal(low),
        new BigDecimal(close),
        60,
        false);
  }

  private static CandleBar h4(
      String start, String end, String open, String high, String low, String close) {
    Instant e = Instant.parse(end);
    return new CandleBar(
        "MNQ",
        Timeframe.HOUR_4,
        Instant.parse(start),
        e,
        e,
        0,
        new BigDecimal(open),
        new BigDecimal(high),
        new BigDecimal(low),
        new BigDecimal(close),
        240,
        false);
  }

  private static TestCalendar calendarThrough(Instant end) {
    List<TradingSessionCalendar.SessionWindow> windows = new ArrayList<>();
    Instant start = Instant.parse("2026-01-01T00:00:00Z");
    while (start.isBefore(end)) {
      Instant next = start.plusSeconds(86400);
      windows.add(new TradingSessionCalendar.SessionWindow(start, next));
      start = next;
    }
    return new TestCalendar(windows);
  }

  private record TestCalendar(List<TradingSessionCalendar.SessionWindow> windows)
      implements TradingSessionCalendar {
    @Override
    public ZoneId zone() {
      return UTC;
    }

    @Override
    public Optional<SessionWindow> sessionFor(Instant instant) {
      return windows.stream()
          .filter(window -> !instant.isBefore(window.start()) && instant.isBefore(window.end()))
          .findFirst();
    }

    @Override
    public Optional<SessionWindow> nextSessionAfter(Instant instant) {
      return windows.stream()
          .filter(window -> window.start().isAfter(instant))
          .min(Comparator.comparing(SessionWindow::start));
    }
  }
}
