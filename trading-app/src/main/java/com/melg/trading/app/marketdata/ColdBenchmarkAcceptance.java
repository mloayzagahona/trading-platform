package com.melg.trading.app.marketdata;

import static java.time.ZoneOffset.UTC;

import com.melg.trading.app.marketdata.ColdBenchmarkResult.Coverage;
import com.melg.trading.app.marketdata.ColdBenchmarkResult.Failure;
import com.melg.trading.core.marketdata.MarketFrame;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Pure acceptance rules for a cold benchmark outcome. */
final class ColdBenchmarkAcceptance {
  static final Duration TARGET = Duration.ofSeconds(600);
  private static final Duration SPACING = Duration.ofSeconds(15);
  private static final Duration WINDOW = Duration.ofSeconds(60);
  private static final Set<String> PRODUCTS = Set.of("NQ", "ES", "YM", "GC");
  private static final int EXPECTED_COVERAGE = PRODUCTS.size() * MarketFrame.values().length;
  private static final Pattern OPAQUE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,127}");

  private ColdBenchmarkAcceptance() {}

  static Failure classify(
      List<Coverage> coverage,
      Duration elapsed,
      boolean rateCompliant,
      boolean priorCacheUsed,
      boolean committed) {
    if (elapsed.compareTo(TARGET) >= 0) return Failure.TIME_TARGET_MISSED;
    if (!rateCompliant) return Failure.RATE_VIOLATION;
    if (priorCacheUsed) return Failure.PRIOR_CACHE_USED;
    if (!validCoverage(coverage)) return Failure.COVERAGE_INVALID;
    return committed ? Failure.NONE : Failure.COMMIT_UNCONFIRMED;
  }

  static boolean pacingCompliant(List<Instant> starts) {
    for (int index = 1; index < starts.size(); index++) {
      if (starts.get(index).isBefore(starts.get(index - 1).plus(SPACING))) {
        return false;
      }
    }
    for (int index = 4; index < starts.size(); index++) {
      if (starts.get(index).isBefore(starts.get(index - 4).plus(WINDOW))) {
        return false;
      }
    }
    return true;
  }

  static boolean validCoverage(List<Coverage> coverage) {
    if (coverage.size() != EXPECTED_COVERAGE) return false;
    var frames = new HashMap<String, EnumSet<MarketFrame>>();
    Instant start = Instant.MIN;
    Instant end = Instant.MAX;
    for (Coverage entry : coverage) {
      if (!entry.strict()
          || !PRODUCTS.contains(entry.product())
          || !frames
              .computeIfAbsent(entry.product(), unused -> EnumSet.noneOf(MarketFrame.class))
              .add(entry.frame())) {
        return false;
      }
      if (entry.startInclusive().isAfter(start)) start = entry.startInclusive();
      if (entry.endExclusive().isBefore(end)) end = entry.endExclusive();
    }
    try {
      return !end.isBefore(start.atOffset(UTC).plusMonths(2).toInstant());
    } catch (DateTimeException exception) {
      return false;
    }
  }

  static String safeProduct(String product) {
    return product != null && PRODUCTS.contains(product) ? product : "UNKNOWN";
  }

  static String opaqueId(String value) {
    return value != null && OPAQUE_ID.matcher(value).matches() ? value : null;
  }
}
