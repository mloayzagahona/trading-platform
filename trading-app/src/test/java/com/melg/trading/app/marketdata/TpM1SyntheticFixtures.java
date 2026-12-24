package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.Timeframe;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.marketdata.acquisition.CollectionOutcome;
import com.melg.trading.marketdata.dataset.CanonicalM1;
import com.melg.trading.marketdata.dataset.MinuteCoverage;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Test-scoped synthetic session-shape fixtures for the TP-M1 staging-parity integration tests. The
 * named factories and the {@link #sessionRange(LocalDate, int)} composer are a contractual API
 * consumed later by task 2.5; every value here is invented (tick-grid prices such as 5030.25 in
 * 0.25 steps) and no fixture carries real market data.
 *
 * <p>A {@link Shape} bundles everything needed to drive {@link TpM1Acquisition#collect} to a STAGED
 * outcome: the pinned calendar YAML, its trading dates, the per-minute stub-provider responses
 * installed through {@link Shape#serve(StubMarketDataServer)}, and an independently assessed {@link
 * CoverageAssessment} for parity assertions. The assertion helpers at the bottom are reused by the
 * staging-resume tests.
 */
final class TpM1SyntheticFixtures {
  static final String TICKER = "MNQZ6";
  static final String ROOT = "MNQ";
  static final String VENUE = "XCME";
  static final String SOURCE = "massive";
  static final String ACCOUNT = "acct-1";
  static final String CALENDAR_VERSION = "fixture";

  /** 2026 US daylight-saving fallback: offsets switch from EDT to EST on this date. */
  private static final LocalDate FALL_BACK = LocalDate.parse("2026-11-01");

  private static final LocalTime OPEN = LocalTime.of(9, 0);
  private static final LocalTime NORMAL_CLOSE = LocalTime.of(9, 5);
  private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");
  private static final int PAGE_SIZE = 512;

  /** Pins the public v0.1 21-column layout of {@code CanonicalM1.HEADER} (package-private). */
  private static final String[] HEADER = {
    "root",
    "venue",
    "contract_id",
    "ticker",
    "timeframe",
    "bar_start",
    "bar_end",
    "session_date",
    "open",
    "high",
    "low",
    "close",
    "volume",
    "dollar_volume",
    "trade_count",
    "source_bar_count",
    "expected_trading_minutes",
    "observed_minutes",
    "verified_no_trade_minutes",
    "quality",
    "source"
  };

  record Interval(LocalTime open, LocalTime close, String offset) {}

  record FixtureDay(LocalDate tradingDay, List<Interval> intervals) {}

  /**
   * A synthetic rights resolver preserving the pre-resolver self-consistent publication behavior:
   * any reference resolves to a real-window attestation under the synthetic source and the
   * request's account, so the staging-parity and wiring publications stay green while the seam
   * consumes an injected resolver instead of attesting its own rights (SPEC-M1-LCG-001). The window
   * runs from the request's metadata reference through 100 years, covering the database {@code
   * now()} used by V006 so CI is not date-dependent.
   */
  static Function<String, Optional<PublicationEvidence.Rights>> syntheticRightsResolver(
      TpM1Acquisition.Request request) {
    return reference ->
        Optional.of(
            new PublicationEvidence.Rights(
                reference,
                SOURCE,
                request.account(),
                request.metadataAsOf(),
                request.metadataAsOf().plus(Duration.ofDays(36_500))));
  }

  /**
   * One synthetic minute bar as served by the stub provider. {@code dollarVolume} is a plain
   * decimal token or null; {@code tradeCount} is nullable like the vendor {@code transactions}
   * field.
   */
  record SyntheticBar(
      Instant barStart,
      LocalDate sessionLabel,
      String open,
      String high,
      String low,
      String close,
      long volume,
      String dollarVolume,
      Long tradeCount) {}

  /** One database row read back from a staged generation. */
  record StagedRow(
      Instant barStart,
      Instant barEnd,
      LocalDate sessionDate,
      String root,
      String venue,
      String ticker,
      String contractId,
      String timeframe,
      BigDecimal open,
      BigDecimal high,
      BigDecimal low,
      BigDecimal close,
      long volume,
      BigDecimal dollarVolume,
      Long tradeCount,
      long sourceBarCount,
      long expectedTradingMinutes,
      long observedMinutes,
      long verifiedNoTradeMinutes,
      String quality,
      String source) {}

  /**
   * Everything one session shape needs to reach STAGED through the acquisition path, plus the
   * independently assessed coverage expectation.
   */
  record Shape(
      String calendarYaml,
      List<LocalDate> tradingDates,
      Instant windowStart,
      Instant windowEnd,
      List<SyntheticBar> bars) {

    Shape {
      tradingDates = List.copyOf(tradingDates);
      bars = List.copyOf(bars);
    }

    /**
     * Runs the real {@link MinuteCoverage#assess} over fixture-declared inputs: the hull window and
     * scheduled-closure evidence derived from the declared sessions, plus skeleton bars that carry
     * the fixture timestamps. assess reads only contractId and barStart per bar, so the placeholder
     * payloads keep the expectation independent of the staging pipeline while still exercising
     * production classification code.
     */
    CoverageAssessment assessedCoverage() {
      Set<Long> observed =
          bars.stream().map(bar -> bar.barStart().getEpochSecond()).collect(Collectors.toSet());
      List<MarketDataMetadata.NoTradeEvidence> closures = new ArrayList<>();
      for (Instant minute = windowStart;
          minute.isBefore(windowEnd);
          minute = minute.plusSeconds(60)) {
        if (!observed.contains(minute.getEpochSecond())) {
          closures.add(
              new MarketDataMetadata.NoTradeEvidence(
                  TICKER,
                  minute,
                  MarketDataMetadata.NoTradeEvidence.Kind.SCHEDULED_CLOSURE,
                  "Frozen schedule"));
        }
      }
      var metadata =
          new MarketDataMetadata(
              SOURCE,
              List.of(
                  new MarketDataMetadata.ContractTick(
                      ROOT, VENUE, TICKER, TICKER, new BigDecimal("0.25"))),
              List.of(new MarketDataMetadata.CoverageWindow(TICKER, windowStart, windowEnd)),
              new MarketDataMetadata.ScheduleVersion(CALENDAR_VERSION, windowStart, windowEnd),
              closures,
              Map.of(),
              new MarketDataMetadata.Rights("synthetic-parity", SOURCE, ACCOUNT),
              null);
      return MinuteCoverage.assess(metadata, skeletonBars().stream());
    }

    /** Timestamp-faithful placeholder bars for {@link MinuteCoverage#assess} input. */
    List<MinuteBar> skeletonBars() {
      return bars.stream()
          .map(bar ->
              new MinuteBar(
                  TICKER,
                  Timeframe.MINUTE_1,
                  bar.barStart(),
                  bar.barStart().plusSeconds(60),
                  BigDecimal.ZERO,
                  BigDecimal.ZERO,
                  BigDecimal.ZERO,
                  BigDecimal.ZERO,
                  1L,
                  null,
                  null,
                  1,
                  1,
                  1,
                  0,
                  Quality.COMPLETE,
                  SOURCE))
          .toList();
    }

    /** Installs the stub-provider responder serving this shape's contract facts and bars. */
    void serve(StubMarketDataServer stub) {
      stub.responder =
          request -> {
            String path = request.uri().getPath();
            if (path.endsWith("/contracts")) {
              return json(
                  """
                  {"status":"OK","results":[{"ticker":"MNQZ6","product_code":"MNQ",
                  "trading_venue":"XCME","trade_tick_size":0.25,"first_trade_date":"2025-09-19",
                  "last_trade_date":"2026-12-18","settlement_date":"2026-12-18","active":true}]}
                  """);
            }
            if (path.endsWith("/products")) {
              return json(
                  """
                  {"status":"OK","results":[{"product_code":"MNQ","type":"single",
                  "trading_venue":"XCME","trade_currency_code":"USD",
                  "unit_of_measure":"IPNT","unit_of_measure_qty":2.0}]}
                  """);
            }
            return aggregatePage(stub, request);
          };
    }

    private StubMarketDataServer.Response aggregatePage(
        StubMarketDataServer stub, StubMarketDataServer.Request request) {
      Map<String, String> params = queryParams(request.uri());
      long from = Long.parseLong(params.get("window_start.gte"));
      long until = Long.parseLong(params.get("window_start.lt"));
      int offset = Integer.parseInt(params.getOrDefault("cursor", "0"));
      List<SyntheticBar> inWindow =
          bars.stream()
              .filter(bar -> nanos(bar) >= from && nanos(bar) < until)
              .skip(offset)
              .limit(PAGE_SIZE)
              .toList();
      StringBuilder results = new StringBuilder();
      for (SyntheticBar bar : inWindow) {
        if (!results.isEmpty()) results.append(',');
        results.append(barJson(bar));
      }
      StringBuilder body =
          new StringBuilder()
              .append("{\"request_id\":\"p")
              .append(offset)
              .append("\",\"status\":\"OK\",\"results\":[")
              .append(results)
              .append(']');
      int next = offset + inWindow.size();
      if (!inWindow.isEmpty() && countInWindow(from, until) > next) {
        params.remove("cursor");
        params.put("cursor", Integer.toString(next));
        body.append(",\"next_url\":\"")
            .append(stub.origin())
            .append("/futures/v1/aggs/")
            .append(TICKER)
            .append('?')
            .append(
                String.join(
                    "&",
                    params.entrySet().stream()
                        .map(entry -> entry.getKey() + "=" + entry.getValue())
                        .toList()))
            .append('"');
      }
      return json(body.append('}').toString());
    }

    private long countInWindow(long from, long until) {
      return bars.stream().filter(bar -> nanos(bar) >= from && nanos(bar) < until).count();
    }

    private static long nanos(SyntheticBar bar) {
      return Math.multiplyExact(bar.barStart().getEpochSecond(), 1_000_000_000L);
    }
  }

  /** One regular full session on the given trading day (EDT before, EST from the fallback). */
  static Shape regularSession(LocalDate tradingDay) {
    return build(List.of(singleDay(tradingDay)));
  }

  /**
   * Spans the 2026-11-01 daylight-saving fallback: an EDT Friday, the Sunday whose repeated
   * 01:00–02:00 local hour appears twice (contiguous instants pinned with explicit -04:00 then
   * -05:00 offsets), and an EST Monday.
   */
  static Shape dstSwitchWindow() {
    return build(
        List.of(
            day(LocalDate.parse("2026-10-30"), new Interval(OPEN, NORMAL_CLOSE, "-04:00")),
            day(
                LocalDate.parse("2026-11-01"),
                new Interval(LocalTime.of(1, 0), LocalTime.of(2, 0), "-04:00"),
                new Interval(LocalTime.of(1, 0), LocalTime.of(2, 0), "-05:00")),
            day(LocalDate.parse("2026-11-02"), new Interval(OPEN, NORMAL_CLOSE, "-05:00"))));
  }

  /** Friday-to-Tuesday window leaving an unobserved weekend gap inside the contract hull. */
  static Shape weekendGapWindow() {
    return build(
        List.of(
            day(LocalDate.parse("2026-11-20"), new Interval(OPEN, NORMAL_CLOSE, "-05:00")),
            day(LocalDate.parse("2026-11-24"), new Interval(OPEN, NORMAL_CLOSE, "-05:00"))));
  }

  /**
   * Fully-observed Thanksgiving-shortened shape at synthetic scale: a normal Wednesday beside a
   * Thursday with a clearly shorter, entirely observed interval.
   */
  static Shape shortenedSessionWindow() {
    return build(
        List.of(
            day(LocalDate.parse("2026-11-25"), new Interval(OPEN, LocalTime.of(9, 10), "-05:00")),
            day(LocalDate.parse("2026-11-26"), new Interval(OPEN, LocalTime.of(9, 4), "-05:00"))));
  }

  /**
   * Composable multi-session builder: {@code tradingSessions} consecutive weekdays starting at
   * {@code firstTradingDay} (weekends skipped; a weekend start advances to the next Monday), each
   * with the standard short session and the EDT/EST offset rule around the fallback. Task 2.5
   * consumes this for windows of ten or more sessions spanning the DST switch, which the named
   * factories cannot express.
   */
  static Shape sessionRange(LocalDate firstTradingDay, int tradingSessions) {
    List<FixtureDay> days = new ArrayList<>();
    LocalDate cursor = firstTradingDay;
    while (days.size() < tradingSessions) {
      if (cursor.getDayOfWeek().getValue() < 6) days.add(singleDay(cursor));
      cursor = cursor.plusDays(1);
    }
    return build(days);
  }

  /**
   * Task 2.5 H4 grid-mechanism shape: an EDT Wednesday whose first interval fills the nominal
   * 06:00–10:00 H4 cell exactly — the only un-truncated, grid-edge-aligned bucket the micro-session
   * factories cannot express — beside a 14:00–16:00 interval clipped inside the 14:00–18:00 cell
   * (the master spec §4.4 trailing-bucket mechanism), then the proven 2026-11-01 repeated-hour day
   * so the stretched daylight-saving cell is exercised, and a normal/shortened EST weekday pair for
   * the shortened-session edge. Values come from the same tick-grid-conforming {@link #gridBar}
   * walk as every other factory; the total stays under one stub page.
   */
  static Shape h4GridMechanismWindow() {
    return build(
        List.of(
            day(
                LocalDate.parse("2026-10-28"),
                new Interval(LocalTime.of(6, 0), LocalTime.of(10, 0), "-04:00"),
                new Interval(LocalTime.of(14, 0), LocalTime.of(16, 0), "-04:00")),
            day(
                LocalDate.parse("2026-11-01"),
                new Interval(LocalTime.of(1, 0), LocalTime.of(2, 0), "-04:00"),
                new Interval(LocalTime.of(1, 0), LocalTime.of(2, 0), "-05:00")),
            day(LocalDate.parse("2026-11-25"), new Interval(OPEN, NORMAL_CLOSE, "-05:00")),
            day(LocalDate.parse("2026-11-26"), new Interval(OPEN, LocalTime.of(9, 4), "-05:00"))));
  }

  /** Returns a copy of {@code base} whose bars are rewritten by {@code mapper}. */
  static Shape remap(Shape base, Function<SyntheticBar, SyntheticBar> mapper) {
    return new Shape(
        base.calendarYaml(),
        base.tradingDates(),
        base.windowStart(),
        base.windowEnd(),
        base.bars().stream().map(mapper).toList());
  }

  /**
   * Returns a copy of {@code base} whose pinned calendar YAML carries {@code root} as its calendar
   * id, so bucket mapping resolves the definition under the contract root ({@link #ROOT}) instead
   * of the vendor exchange default rendered by {@code renderCalendar}. Additive helper for the task
   * 2.5 aggregate path; existing fixtures keep their original rendered calendar bytes.
   */
  static Shape withRootId(Shape base, String root) {
    String yaml = base.calendarYaml().replaceFirst("^id: [^\n]*", "id: " + root);
    return new Shape(yaml, base.tradingDates(), base.windowStart(), base.windowEnd(), base.bars());
  }

  /** Strips dollar-volume and trade-count from every bar (vendor nulls, never zeros). */
  static Shape withoutTotals(Shape base) {
    return remap(
        base,
        bar ->
            new SyntheticBar(
                bar.barStart(),
                bar.sessionLabel(),
                bar.open(),
                bar.high(),
                bar.low(),
                bar.close(),
                bar.volume(),
                null,
                null));
  }

  /** SHA-256 hex of a file, matching the pinned-calendar digest convention. */
  static String sha256Hex(Path file) {
    try {
      return HexFormat.of()
          .formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  static JsonNode readManifest(Path artifact) {
    try {
      return JsonMapper.builder()
          .build()
          .readTree(Files.readAllBytes(artifact.resolve(CanonicalM1.MANIFEST_NAME)));
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  /** BR-M1STP-01: manifest digest equals the collected digest and the staged digest. */
  static void assertArtifactDigestParity(CollectionOutcome outcome, Path artifact) {
    JsonNode manifest = readManifest(artifact);
    assertEquals(CanonicalM1.SCHEMA_VERSION, manifest.path("schemaVersion").asText());
    String logical = manifest.path("logicalDigest").asText();
    assertNotNull(outcome.staging(), "expected a staging result");
    assertNotNull(outcome.staging().staged(), "expected a staged dataset");
    assertEquals(logical, outcome.canonicalDigest(), "manifest vs collection digest (BR-M1STP-01)");
    assertEquals(logical, outcome.staging().staged().digest(), "manifest vs staged digest");
  }

  /** Asserts the fixed v0.1 artifact layout: schema, partition paths, hashes, rows, header. */
  static void assertCanonicalV01Layout(Path artifact) {
    JsonNode manifest = readManifest(artifact);
    assertEquals(CanonicalM1.SCHEMA_VERSION, manifest.path("schemaVersion").asText());
    JsonNode files = manifest.path("files");
    assertTrue(files.isArray() && !files.isEmpty(), "expected partition file records");
    try {
      for (JsonNode file : files) {
        String relative = file.path("path").asText();
        assertTrue(
            relative.matches("canonical/[A-Z0-9]+/[^/]+/1m/\\d{4}-\\d{2}\\.csv"),
            "unexpected partition path " + relative);
        Path partition = artifact.resolve(relative);
        assertTrue(Files.isRegularFile(partition), partition.toString());
        assertEquals(file.path("sha256").asText(), sha256Hex(partition), "partition hash");
        List<String> lines = Files.readAllLines(partition);
        assertEquals(String.join(",", HEADER), lines.getFirst(), "v0.1 header " + relative);
        assertEquals(file.path("rows").asLong(), lines.size() - 1L, "row count " + relative);
      }
    } catch (IOException e) {
      throw new AssertionError(e);
    }
  }

  /** Compares a staged coverage assessment against the independently assessed expectation. */
  static void assertCoverageParity(CoverageAssessment staged, Shape shape) {
    assertEquals(shape.assessedCoverage(), staged, "staged coverage vs independently assessed");
  }

  /** Reads every staged candle row for the dataset, ordered by bar start. */
  static List<StagedRow> readStagedRows(Connection connection, DatasetId datasetId)
      throws SQLException {
    String sql =
        "SELECT bar_start, bar_end, session_date, root, venue, ticker, contract_id, timeframe,"
            + " open, high, low, close, volume, dollar_volume, trade_count, source_bar_count,"
            + " expected_trading_minutes, observed_minutes, verified_no_trade_minutes, quality,"
            + " source FROM market_data.candle_1m WHERE dataset_id = ?::uuid ORDER BY bar_start";
    try (var statement = connection.prepareStatement(sql)) {
      statement.setString(1, datasetId.value());
      try (var rows = statement.executeQuery()) {
        List<StagedRow> out = new ArrayList<>();
        while (rows.next()) {
          out.add(
              new StagedRow(
                  rows.getObject("bar_start", OffsetDateTime.class).toInstant(),
                  rows.getObject("bar_end", OffsetDateTime.class).toInstant(),
                  rows.getObject("session_date", LocalDate.class),
                  rows.getString("root"),
                  rows.getString("venue"),
                  rows.getString("ticker"),
                  rows.getString("contract_id"),
                  rows.getString("timeframe"),
                  rows.getBigDecimal("open"),
                  rows.getBigDecimal("high"),
                  rows.getBigDecimal("low"),
                  rows.getBigDecimal("close"),
                  rows.getLong("volume"),
                  rows.getBigDecimal("dollar_volume"),
                  nullableLong(rows, "trade_count"),
                  rows.getLong("source_bar_count"),
                  rows.getLong("expected_trading_minutes"),
                  rows.getLong("observed_minutes"),
                  rows.getLong("verified_no_trade_minutes"),
                  rows.getString("quality"),
                  rows.getString("source")));
        }
        return out;
      }
    }
  }

  /** Generation state ('STAGED', 'PUBLISHED', 'QUARANTINED') or null when unknown. */
  static String generationState(Connection connection, DatasetId datasetId) throws SQLException {
    try (var statement =
        connection.prepareStatement(
            "SELECT state FROM market_data.dataset_generation WHERE dataset_id = ?::uuid")) {
      statement.setString(1, datasetId.value());
      try (var rows = statement.executeQuery()) {
        return rows.next() ? rows.getString(1) : null;
      }
    }
  }

  /** Number of reader-visible {@code dataset_current} pointers targeting the dataset. */
  static long currentPointers(Connection connection, DatasetId datasetId) throws SQLException {
    try (var statement =
        connection.prepareStatement(
            "SELECT count(*) FROM market_data.dataset_current WHERE dataset_id = ?::uuid")) {
      statement.setString(1, datasetId.value());
      try (var rows = statement.executeQuery()) {
        rows.next();
        return rows.getLong(1);
      }
    }
  }

  /** Persisted row count, digests, and coverage accounting match the parity expectation. */
  static void assertDatabaseCoverageParity(
      Connection connection, DatasetId datasetId, Shape shape, String digest) throws SQLException {
    try (var statement =
        connection.prepareStatement("SELECT * FROM market_data.m1_evidence(?::uuid)")) {
      statement.setString(1, datasetId.value());
      try (var rows = statement.executeQuery()) {
        assertTrue(rows.next(), "expected one evidence row for " + datasetId.value());
        assertEquals(shape.bars().size(), rows.getLong("row_count"));
        assertEquals(digest, rows.getString("metadata_logical_digest"));
        assertEquals(digest, rows.getString("attestation_logical_digest"));
        CoverageAssessment expected = shape.assessedCoverage();
        assertCoverageJson(rows.getString("metadata_coverage"), expected);
        assertCoverageJson(rows.getString("attestation_coverage"), expected);
      }
    }
  }

  private static void assertCoverageJson(String json, CoverageAssessment expected) {
    JsonNode node = JsonMapper.builder().build().readTree(json == null ? "{}" : json);
    assertEquals(expected.expectedTradingMinutes(), node.path("expected").asLong());
    assertEquals(expected.observedMinutes(), node.path("observed").asLong());
    assertEquals(expected.verifiedNoTradeMinutes(), node.path("verifiedNoTrade").asLong());
    assertEquals(expected.scheduledClosureMinutes(), node.path("scheduledClosure").asLong());
    assertEquals(expected.unknownMinutes(), node.path("unknown").asLong());
  }

  private static Long nullableLong(ResultSet rows, String column) throws SQLException {
    Object value = rows.getObject(column);
    return value == null ? null : ((Number) value).longValue();
  }

  private static FixtureDay singleDay(LocalDate tradingDay) {
    return day(tradingDay, new Interval(OPEN, NORMAL_CLOSE, offsetFor(tradingDay)));
  }

  private static FixtureDay day(LocalDate tradingDay, Interval... intervals) {
    return new FixtureDay(tradingDay, List.of(intervals));
  }

  private static String offsetFor(LocalDate tradingDay) {
    return tradingDay.isBefore(FALL_BACK) ? "-04:00" : "-05:00";
  }

  private static Shape build(List<FixtureDay> days) {
    List<SyntheticBar> bars = new ArrayList<>();
    int index = 0;
    for (FixtureDay day : days) {
      for (Interval interval : day.intervals()) {
        Instant open = instant(day.tradingDay(), interval.open(), interval.offset());
        Instant close = instant(day.tradingDay(), interval.close(), interval.offset());
        for (Instant minute = open; minute.isBefore(close); minute = minute.plusSeconds(60)) {
          bars.add(gridBar(index++, minute, day.tradingDay()));
        }
      }
    }
    bars.sort(Comparator.comparing(SyntheticBar::barStart));
    return new Shape(
        renderCalendar(days),
        days.stream().map(FixtureDay::tradingDay).toList(),
        bars.getFirst().barStart(),
        bars.getLast().barStart().plusSeconds(60),
        bars);
  }

  private static Instant instant(LocalDate day, LocalTime time, String offset) {
    return OffsetDateTime.parse(day + "T" + time.format(CLOCK) + offset).toInstant();
  }

  /** Invented tick-grid prices (0.25 steps from 5030.00), clearly non-real market data. */
  private static SyntheticBar gridBar(int index, Instant start, LocalDate label) {
    BigDecimal close =
        new BigDecimal("5030.00").add(BigDecimal.valueOf(index).multiply(new BigDecimal("0.50")));
    String plain = close.toPlainString();
    return new SyntheticBar(
        start,
        label,
        plain,
        close.add(new BigDecimal("0.25")).toPlainString(),
        close.subtract(new BigDecimal("0.25")).toPlainString(),
        plain,
        100L + index,
        String.format(Locale.ROOT, "%d.75", 5_000_000 + index * 3L),
        (long) index + 1);
  }

  private static String renderCalendar(List<FixtureDay> days) {
    StringBuilder yaml =
        new StringBuilder()
            .append("id: CME\n")
            .append("version: ")
            .append(CALENDAR_VERSION)
            .append("\nexchangeTimeZone: America/New_York\nsessions:\n");
    for (FixtureDay day : days) {
      yaml.append("  - tradingDay: ").append(day.tradingDay()).append("\n    intervals:\n");
      for (Interval interval : day.intervals()) {
        yaml.append("      - open: ")
            .append(day.tradingDay())
            .append('T')
            .append(interval.open().format(CLOCK))
            .append(interval.offset())
            .append("\n        close: ")
            .append(day.tradingDay())
            .append('T')
            .append(interval.close().format(CLOCK))
            .append(interval.offset())
            .append('\n');
      }
    }
    return yaml.toString();
  }

  private static String barJson(SyntheticBar bar) {
    return "{\"ticker\":\""
        + TICKER
        + "\",\"window_start\":"
        + Shape.nanos(bar)
        + ",\"session_end_date\":\""
        + bar.sessionLabel()
        + "\""
        + ",\"open\":\""
        + bar.open()
        + "\",\"high\":\""
        + bar.high()
        + "\",\"low\":\""
        + bar.low()
        + "\",\"close\":\""
        + bar.close()
        + "\""
        + ",\"volume\":"
        + bar.volume()
        + ",\"transactions\":"
        + (bar.tradeCount() == null ? "null" : bar.tradeCount())
        + ",\"dollar_volume\":"
        + (bar.dollarVolume() == null ? "null" : '"' + bar.dollarVolume() + '"')
        + "}";
  }

  private static StubMarketDataServer.Response json(String body) {
    return new StubMarketDataServer.Response(200, body);
  }

  private static Map<String, String> queryParams(java.net.URI uri) {
    Map<String, String> params = new LinkedHashMap<>();
    String query = uri.getRawQuery();
    if (query != null) {
      for (String part : query.split("&")) {
        int separator = part.indexOf('=');
        params.put(part.substring(0, separator), part.substring(separator + 1));
      }
    }
    return params;
  }
}
