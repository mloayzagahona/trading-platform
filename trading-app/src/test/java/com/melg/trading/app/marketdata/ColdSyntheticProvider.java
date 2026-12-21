package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.CalendarDefinition.Day;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider;
import com.melg.trading.core.marketdata.RawPage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

final class ColdSyntheticProvider implements HistoricalMarketDataProvider {
  static final List<String> ROOTS = List.of("NQ", "ES", "YM", "GC");
  static final String VERSION = "cold-v1";
  static final ZoneId NY = ZoneId.of("America/New_York");
  static final LocalDate FIRST = LocalDate.parse("2026-10-05");
  static final LocalDate WARMUP = LocalDate.parse("2026-10-01");
  static final LocalDate LAST = LocalDate.parse("2026-12-07");
  static final LocalDate EXPIRY = LocalDate.parse("2026-12-31");
  static final Instant END = range(LAST).endExclusive();
  static final Instant AS_OF = END.plus(Duration.ofHours(9));
  private static final List<LocalDate> DATES = List.of(WARMUP, FIRST, FIRST.plusWeeks(5), LAST);
  private final PacedRequests paced;
  private final Time time;
  private final List<Instant> attempts = new ArrayList<>();

  ColdSyntheticProvider(Path root, Time time) {
    this.time = time;
    paced = new PacedRequests(root, time, time::advanceMillis, time::nanoTime);
  }

  List<Instant> attempts() {
    return List.copyOf(attempts);
  }

  static PlannedRange range(LocalDate date) {
    var open = date.atTime(10, 0).atZone(NY);
    return new PlannedRange(open.toInstant(), open.plusHours(4).toInstant());
  }

  static List<CalendarDefinition> calendars() {
    var days = WARMUP.datesUntil(LAST.plusDays(7)).map(ColdSyntheticProvider::day).toList();
    return ROOTS.stream()
        .map(root ->
            new CalendarDefinition(
                root, VERSION, CalendarDefinition.computeDigest(root, VERSION, NY, days), NY, days))
        .toList();
  }

  private static Day day(LocalDate date) {
    Instant midnight = date.atStartOfDay(NY).toInstant();
    Instant next = date.plusDays(1).atStartOfDay(NY).toInstant();
    if (!DATES.contains(date)) {
      return new Day(date, List.of(), List.of(new PlannedRange(midnight, next)));
    }
    var open = range(date);
    return new Day(
        date,
        List.of(open),
        List.of(
            new PlannedRange(midnight, open.startInclusive()),
            new PlannedRange(open.endExclusive(), next)));
  }

  @Override
  public RawPage discover(DiscoveryQuery query) {
    return paced.execute(
        query.deadline(),
        () -> {
          var contracts =
              ROOTS.stream()
                  .map(root ->
                      """
                      {"root":"%1$s","venue":"CME","ticker":"%1$sZ6","contractId":"%1$sZ6",
                       "expiry":"%2$s","tickSize":"0.25","currency":"USD","multiplier":"%3$s",
                       "tradeDates":["%4$s","%5$s"],"spread":false}
                      """
                          .formatted(root, EXPIRY, multiplier(root), WARMUP, LAST))
                  .collect(Collectors.joining(","));
          return metadata("{\"contracts\":[" + contracts + "]}");
        });
  }

  @Override
  public RawPage schedules(ScheduleQuery query) {
    return paced.execute(
        query.deadline(),
        () -> {
          String sessions =
              DATES.stream()
                  .map(date -> {
                    var range = range(date);
                    return "{\"tradingDate\":\"%s\",\"start\":\"%s\",\"end\":\"%s\",\"status\":\"OPEN\"}"
                        .formatted(date, range.startInclusive(), range.endExclusive());
                  })
                  .collect(Collectors.joining(","));
          return metadata(
              """
              {"version":"%s","hash":"%s","products":[{"root":"%s","sessions":[%s]}]}
              """
                  .formatted(VERSION, "a".repeat(64), query.roots().getFirst(), sessions));
        });
  }

  @Override
  public RawPage fetch(MinuteQuery query) {
    return paced.execute(
        query.deadline(),
        () -> {
          attempts.add(time.instant());
          var rows = new ArrayList<String>();
          for (LocalDate date : DATES) {
            var session = range(date);
            for (Instant minute = session.startInclusive();
                minute.isBefore(session.endExclusive());
                minute = minute.plusSeconds(60)) {
              if (!minute.isBefore(query.start()) && minute.isBefore(query.end())) {
                rows.add(
                    """
                    {"t":%d,"o":"100","h":"101","l":"99","c":"100","v":1,"dv":null,"n":null,"bc":1}
                    """
                        .formatted(minute.getEpochSecond() * 1_000_000_000L));
              }
            }
          }
          var body =
              "{\"ticker\":\"%s\",\"start\":\"%s\",\"end\":\"%s\",\"cursor\":null,\"rows\":[%s]}"
                  .formatted(query.ticker(), query.start(), query.end(), String.join(",", rows));
          return new RawPage(
              RawPage.Status.OK,
              body.getBytes(StandardCharsets.UTF_8),
              query.requestIdentity(),
              query.ticker(),
              query.start(),
              query.end(),
              null);
        });
  }

  private RawPage metadata(String json) {
    attempts.add(time.instant());
    return new RawPage(
        RawPage.Status.OK,
        json.getBytes(StandardCharsets.UTF_8),
        "cold-metadata",
        null,
        null,
        null,
        null);
  }

  private static String multiplier(String root) {
    return switch (root) {
      case "NQ" -> "20";
      case "ES" -> "50";
      case "YM" -> "5";
      case "GC" -> "100";
      default -> throw new IllegalArgumentException("Unexpected root: " + root);
    };
  }

  static final class Time extends Clock {
    private final long start = System.nanoTime();
    private long millis;

    @Override
    public Instant instant() {
      return AS_OF.plusNanos(nanoTime());
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return Clock.fixed(instant(), zone);
    }

    long nanoTime() {
      return System.nanoTime() - start + Duration.ofMillis(millis).toNanos();
    }

    void advanceMillis(long increment) {
      millis += increment;
    }
  }
}
