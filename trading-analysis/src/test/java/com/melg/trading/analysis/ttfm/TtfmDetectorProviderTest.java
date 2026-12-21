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
    assertEquals("bias:LONG:2026-01-07T17:00:00Z", bias.evidenceId());
    assertEquals(Instant.parse("2026-01-07T17:00:00Z"), bias.availableAt());
    assertEquals(new BigDecimal("115.00000000"), new BigDecimal(bias.attributes().get("eq")));
    assertEquals("30", bias.attributes().get("range"));
    assertEquals("SWING", bias.attributes().get("poiKind"));
    assertEquals("C2", bias.attributes().get("biasType"));
    assertEquals(
        Instant.parse("2026-01-08T00:00:00Z"),
        Instant.parse(bias.attributes().get("targetSessionStart")));
    assertEquals(
        Instant.parse("2026-01-09T00:00:00Z"),
        Instant.parse(bias.attributes().get("targetSessionEnd")));

    var mirror = new TtfmDetectorProvider.DetectorInstance(calendar);
    var mirrored = feedBiasHistory(mirror, true);
    var shortBias = only(mirrored, TtfmCapabilities.BIAS);
    assertEquals("SHORT", shortBias.direction());
    assertEquals("bias:SHORT:2026-01-07T17:00:00Z", shortBias.evidenceId());
    assertEquals("SWING", shortBias.attributes().get("poiKind"));
    assertEquals("C2", shortBias.attributes().get("biasType"));
    assertEquals(
        Instant.parse("2026-01-08T00:00:00Z"),
        Instant.parse(shortBias.attributes().get("targetSessionStart")));
    assertEquals(
        Instant.parse("2026-01-09T00:00:00Z"),
        Instant.parse(shortBias.attributes().get("targetSessionEnd")));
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
  void dailyC3BiasMirrorsAndUsesFullRangeEqForNextSession() {
    var calendar = calendarThrough(Instant.parse("2026-01-12T00:00:00Z"));
    var bars = c3Bars();
    var longBias = feedDailySequence(calendar, bars);
    assertEquals("LONG", longBias.direction());
    assertEquals("bias:LONG:2026-01-08T17:00:00Z", longBias.evidenceId());
    assertEquals(Instant.parse("2026-01-08T17:00:00Z"), longBias.availableAt());
    assertEquals("C3", longBias.attributes().get("biasType"));
    assertEquals("SWING", longBias.attributes().get("poiKind"));
    assertEquals(new BigDecimal("110.50000000"), new BigDecimal(longBias.attributes().get("eq")));
    assertEquals(new BigDecimal("19"), new BigDecimal(longBias.attributes().get("range")));
    assertEquals(
        Instant.parse("2026-01-09T00:00:00Z"),
        Instant.parse(longBias.attributes().get("targetSessionStart")));
    assertEquals(
        Instant.parse("2026-01-10T00:00:00Z"),
        Instant.parse(longBias.attributes().get("targetSessionEnd")));

    List<CandleBar> mirrored = bars.stream().map(TtfmDetectorProviderTest::mirror).toList();
    var shortBias = feedDailySequence(calendar, mirrored);
    assertEquals("SHORT", shortBias.direction());
    assertEquals("bias:SHORT:2026-01-08T17:00:00Z", shortBias.evidenceId());
    assertEquals(Instant.parse("2026-01-08T17:00:00Z"), shortBias.availableAt());
    assertEquals("C3", shortBias.attributes().get("biasType"));
    assertEquals("SWING", shortBias.attributes().get("poiKind"));
    assertEquals(new BigDecimal("119.50000000"), new BigDecimal(shortBias.attributes().get("eq")));
    assertEquals(new BigDecimal("19"), new BigDecimal(shortBias.attributes().get("range")));
    assertEquals(
        Instant.parse("2026-01-09T00:00:00Z"),
        Instant.parse(shortBias.attributes().get("targetSessionStart")));
    assertEquals(
        Instant.parse("2026-01-10T00:00:00Z"),
        Instant.parse(shortBias.attributes().get("targetSessionEnd")));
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
  void wickConfirmsFromH4FvgAndEqBranchesWithStrictEqRejection() {
    var calendar = calendarThrough(Instant.parse("2026-01-11T00:00:00Z"));
    var fvg = warmedLongSession(calendar);
    feedH4(
        fvg,
        List.of(
            h4("2026-01-08T00:00:00Z", "2026-01-08T01:00:00Z", "113", "114", "112", "113"),
            h4("2026-01-08T01:00:00Z", "2026-01-08T02:00:00Z", "113", "113.5", "112.5", "113"),
            h4("2026-01-08T02:00:00Z", "2026-01-08T03:00:00Z", "115", "117", "115", "116")));
    var fvgEvidence =
        feedH4(
            fvg,
            List.of(
                h4(
                    "2026-01-08T03:00:00Z",
                    "2026-01-08T07:00:00Z",
                    "115.5",
                    "120",
                    "114.5",
                    "115.5")));
    var fvgWick = only(fvgEvidence, TtfmCapabilities.WICK);
    assertEquals("wick:gen-2026-01-08T00:00:00Z-1", fvgWick.evidenceId());
    assertEquals("gen-2026-01-08T00:00:00Z-1", fvgWick.generationId());
    assertEquals("bias:LONG:2026-01-07T17:00:00Z", fvgWick.parentId());
    assertEquals("LONG", fvgWick.direction());
    assertEquals(Instant.parse("2026-01-08T07:00:00Z"), fvgWick.availableAt());
    assertEquals(Instant.parse("2026-01-09T00:00:00Z"), fvgWick.validUntil());
    assertEquals("114", fvgWick.attributes().get("extreme"));
    assertEquals("0.03333333", fvgWick.attributes().get("wickFraction"));
    assertEquals("2026-01-08T07:00:00Z", fvgWick.attributes().get("confirmedH4End"));

    var eq = warmedLongSession(calendar);
    feedH4(
        eq,
        List.of(
            h4("2026-01-08T00:00:00Z", "2026-01-08T01:00:00Z", "116", "118", "112", "117"),
            h4("2026-01-08T01:00:00Z", "2026-01-08T02:00:00Z", "117", "117.5", "113", "116"),
            h4("2026-01-08T02:00:00Z", "2026-01-08T03:00:00Z", "117", "118", "115", "117")));
    var eqEvidence =
        feedH4(
            eq,
            List.of(
                h4("2026-01-08T03:00:00Z", "2026-01-08T07:00:00Z", "117", "118", "114", "117.5")));
    var eqWick = only(eqEvidence, TtfmCapabilities.WICK);
    assertEquals("2026-01-08T07:00:00Z", eqWick.attributes().get("confirmedH4End"));
    assertEquals("114", eqWick.attributes().get("extreme"));
    assertEquals("0.03333333", eqWick.attributes().get("wickFraction"));

    var equality = warmedLongSession(calendar);
    feedH4(
        equality,
        List.of(
            h4("2026-01-08T00:00:00Z", "2026-01-08T01:00:00Z", "118", "120", "110", "118"),
            h4("2026-01-08T01:00:00Z", "2026-01-08T02:00:00Z", "118", "119", "112", "117"),
            h4("2026-01-08T02:00:00Z", "2026-01-08T03:00:00Z", "117", "119", "114", "118")));
    var equalityEvidence =
        feedH4(
            equality,
            List.of(
                h4("2026-01-08T03:00:00Z", "2026-01-08T07:00:00Z", "115", "120", "110", "115")));
    assertTrue(find(equalityEvidence, TtfmCapabilities.WICK).isEmpty());
  }

  @Test
  void oversizedWickBoundaryAndRejection() {
    var calendar = calendarThrough(Instant.parse("2026-01-11T00:00:00Z"));
    List<CandleBar> h4Bars =
        List.of(
            h4("2026-01-08T00:00:00Z", "2026-01-08T01:00:00Z", "125", "130", "110", "128"),
            h4("2026-01-08T01:00:00Z", "2026-01-08T02:00:00Z", "128", "129", "115", "127"),
            h4("2026-01-08T02:00:00Z", "2026-01-08T03:00:00Z", "127", "129", "115", "126"));

    var boundary = warmedInstance(calendar);
    feed(
        boundary,
        snapshot(
            Instant.parse("2026-01-08T00:01:00Z"),
            m1("2026-01-08T00:01:00Z", "115", "115", "107.5", "115")));
    feedH4(boundary, h4Bars);
    var boundaryEvidence =
        feedH4(
            boundary,
            List.of(
                h4("2026-01-08T03:00:00Z", "2026-01-08T07:00:00Z", "125", "130", "107", "125")));
    var wick = only(boundaryEvidence, TtfmCapabilities.WICK);
    assertEquals("107.5", wick.attributes().get("extreme"));
    assertEquals("0.25000000", wick.attributes().get("wickFraction"));

    var oversized = warmedInstance(calendar);
    feed(
        oversized,
        snapshot(
            Instant.parse("2026-01-08T00:01:00Z"),
            m1("2026-01-08T00:01:00Z", "115", "115", "107.25", "115")));
    feedH4(oversized, h4Bars);
    var oversizedEvidence =
        feedH4(
            oversized,
            List.of(
                h4("2026-01-08T03:00:00Z", "2026-01-08T07:00:00Z", "125", "130", "107", "125")));
    assertTrue(find(oversizedEvidence, TtfmCapabilities.WICK).isEmpty());
  }

  @Test
  void hourlyOnlyConfirmationCannotPassAndEqBreachInvalidatesWick() {
    var calendar = calendarThrough(Instant.parse("2026-01-11T00:00:00Z"));
    var hourlyOnly = warmedLongSession(calendar);
    feedH1(
        hourlyOnly,
        List.of(
            h1("2026-01-08T00:00:00Z", "2026-01-08T01:00:00Z", "115", "117", "115", "116"),
            h1("2026-01-08T01:00:00Z", "2026-01-08T02:00:00Z", "116", "118", "114", "117"),
            h1("2026-01-08T02:00:00Z", "2026-01-08T03:00:00Z", "117", "119", "113", "118")));
    var hourlyEvidence =
        feedAndEvidence(
            hourlyOnly,
            snapshot(
                Instant.parse("2026-01-08T04:00:00Z"),
                h1("2026-01-08T03:00:00Z", "2026-01-08T04:00:00Z", "118", "119", "114", "118")));
    assertTrue(find(hourlyEvidence, TtfmCapabilities.WICK).isEmpty());
    feedH4(
        hourlyOnly,
        List.of(h4("2026-01-08T04:00:00Z", "2026-01-08T05:00:00Z", "117", "118", "115", "117")));
    var confirmed =
        feedH4(
            hourlyOnly,
            List.of(
                h4("2026-01-08T05:00:00Z", "2026-01-08T08:00:00Z", "117", "118", "114", "117.5")));
    only(confirmed, TtfmCapabilities.WICK);

    var eqBreach = warmedLongSession(calendar);
    feedH4(
        eqBreach,
        List.of(
            h4("2026-01-08T00:00:00Z", "2026-01-08T01:00:00Z", "116", "118", "112", "117"),
            h4("2026-01-08T01:00:00Z", "2026-01-08T02:00:00Z", "117", "117.5", "113", "116"),
            h4("2026-01-08T02:00:00Z", "2026-01-08T03:00:00Z", "117", "118", "115", "117")));
    var confirmedEvidence =
        feedH4(
            eqBreach,
            List.of(
                h4("2026-01-08T03:00:00Z", "2026-01-08T07:00:00Z", "117", "118", "114", "117.5")));
    only(confirmedEvidence, TtfmCapabilities.WICK);
    var equality =
        feedAndEvidence(
            eqBreach,
            snapshot(
                Instant.parse("2026-01-08T08:00:00Z"),
                h1("2026-01-08T07:00:00Z", "2026-01-08T08:00:00Z", "116", "117", "114", "115")));
    only(equality, TtfmCapabilities.BIAS);
    only(equality, TtfmCapabilities.WICK);
    var voided =
        feedAndEvidence(
            eqBreach,
            snapshot(
                Instant.parse("2026-01-08T09:00:00Z"),
                h1("2026-01-08T08:00:00Z", "2026-01-08T09:00:00Z", "115", "116", "114", "114.5")));
    assertTrue(find(voided, TtfmCapabilities.BIAS).isEmpty());
    assertTrue(find(voided, TtfmCapabilities.WICK).isEmpty());
  }

  @Test
  void staleWickGenerationIsInvalidatedAndNewExtremeCreatesFreshGeneration() {
    var calendar = calendarThrough(Instant.parse("2026-01-11T00:00:00Z"));
    var instance = warmedLongSession(calendar);
    feedH4(
        instance,
        List.of(h4("2026-01-08T02:00:00Z", "2026-01-08T03:00:00Z", "116", "118", "115", "117")));
    var firstEvidence =
        feedH4(
            instance,
            List.of(
                h4("2026-01-08T03:00:00Z", "2026-01-08T06:00:00Z", "117", "118", "114", "117.5")));
    var firstWick = only(firstEvidence, TtfmCapabilities.WICK);
    assertEquals("wick:gen-2026-01-08T00:00:00Z-1", firstWick.evidenceId());
    assertEquals("gen-2026-01-08T00:00:00Z-1", firstWick.generationId());

    var breachEvidence =
        feedAndEvidence(
            instance,
            snapshot(
                Instant.parse("2026-01-08T06:01:00Z"),
                m1("2026-01-08T06:01:00Z", "115", "115", "113.75", "114")));
    assertTrue(find(breachEvidence, TtfmCapabilities.WICK).isEmpty());
    only(breachEvidence, TtfmCapabilities.BIAS);

    var newExtremeEvidence =
        feedAndEvidence(
            instance,
            snapshot(
                Instant.parse("2026-01-08T06:02:00Z"),
                m1("2026-01-08T06:02:00Z", "114", "114.5", "113.5", "114")));
    assertTrue(find(newExtremeEvidence, TtfmCapabilities.WICK).isEmpty());

    var freshEvidence =
        feedH4(
            instance,
            List.of(
                h4("2026-01-08T06:00:00Z", "2026-01-08T09:00:00Z", "114", "117", "113.5", "116")));
    var freshWick = only(freshEvidence, TtfmCapabilities.WICK);
    assertEquals("wick:gen-2026-01-08T00:00:00Z-2", freshWick.evidenceId());
    assertEquals("gen-2026-01-08T00:00:00Z-2", freshWick.generationId());
    assertEquals("113.5", freshWick.attributes().get("extreme"));
    assertEquals("0.05000000", freshWick.attributes().get("wickFraction"));
    assertTrue(!firstWick.evidenceId().equals(freshWick.evidenceId()));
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

  private static TtfmDetectorProvider.DetectorInstance warmedLongSession(TestCalendar calendar) {
    var instance = warmedInstance(calendar);
    feed(
        instance,
        snapshot(
            Instant.parse("2026-01-08T00:01:00Z"),
            m1("2026-01-08T00:01:00Z", "115", "115", "114", "115")));
    return instance;
  }

  private static List<EvidenceResult> feedH4(
      TtfmDetectorProvider.DetectorInstance instance, List<CandleBar> bars) {
    List<EvidenceResult> last = List.of();
    for (CandleBar bar : bars) {
      var snapshot = snapshot(bar.end(), bar);
      feed(instance, snapshot);
      last = feedEvidence(instance, snapshot);
    }
    return last;
  }

  private static List<EvidenceResult> feedH1(
      TtfmDetectorProvider.DetectorInstance instance, List<CandleBar> bars) {
    List<EvidenceResult> last = List.of();
    for (CandleBar bar : bars) {
      var snapshot = snapshot(bar.end(), bar);
      feed(instance, snapshot);
      last = feedEvidence(instance, snapshot);
    }
    return last;
  }

  private static EvidenceResult feedDailySequence(TestCalendar calendar, List<CandleBar> bars) {
    var instance = new TtfmDetectorProvider.DetectorInstance(calendar);
    List<EvidenceResult> last = List.of();
    for (CandleBar bar : bars) {
      var snapshot = snapshot(bar.end(), bar);
      feed(instance, snapshot);
      last = feedEvidence(instance, snapshot);
    }
    return only(last, TtfmCapabilities.BIAS);
  }

  private static List<CandleBar> c3Bars() {
    return List.of(
        bar(Timeframe.DAY_1, dayEnd(1), "115", "120", "110", "115"),
        bar(Timeframe.DAY_1, dayEnd(2), "115", "120", "110", "115"),
        bar(Timeframe.DAY_1, dayEnd(3), "115", "120", "101", "115"),
        bar(Timeframe.DAY_1, dayEnd(4), "115", "120", "110", "115"),
        bar(Timeframe.DAY_1, dayEnd(5), "115", "120", "110", "115"),
        bar(Timeframe.DAY_1, dayEnd(6), "116", "118", "114", "117"),
        bar(Timeframe.DAY_1, dayEnd(7), "112", "115", "101", "108"),
        bar(Timeframe.DAY_1, dayEnd(8), "108", "120", "101", "116"));
  }

  private static List<EvidenceResult> feedAndEvidence(
      TtfmDetectorProvider.DetectorInstance instance, MarketSnapshot snapshot) {
    instance.onSnapshot(snapshot, Map.of());
    return instance.evidenceOnSnapshot(snapshot, Map.of());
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
