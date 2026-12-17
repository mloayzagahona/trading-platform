package com.melg.trading.backtesting;

import static com.melg.trading.backtesting.BacktestingFixtures.T0;
import static com.melg.trading.backtesting.BacktestingFixtures.request;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.backtesting.reporting.CanonicalHasher;
import com.melg.trading.backtesting.reporting.CsvReportRenderer;
import com.melg.trading.backtesting.reporting.CsvSupport;
import com.melg.trading.backtesting.reporting.EventRenderer;
import com.melg.trading.backtesting.reporting.JsonSupport;
import com.melg.trading.backtesting.reporting.ManifestRenderer;
import com.melg.trading.backtesting.reporting.ReportData;
import com.melg.trading.backtesting.reporting.ReportPublisher;
import com.melg.trading.backtesting.reporting.ReportRenderer;
import com.melg.trading.backtesting.reporting.RunDirectoryAllocator;
import com.melg.trading.core.backtesting.BacktestMetrics;
import com.melg.trading.core.backtesting.EquityPoint;
import com.melg.trading.core.backtesting.Fill;
import com.melg.trading.core.backtesting.JournalEvent;
import com.melg.trading.core.backtesting.OpenPosition;
import com.melg.trading.core.backtesting.OrderRole;
import com.melg.trading.core.backtesting.OrderStatus;
import com.melg.trading.core.backtesting.OrderType;
import com.melg.trading.core.backtesting.SimulatedOrder;
import com.melg.trading.core.backtesting.TradeRecord;
import com.melg.trading.core.strategy.Direction;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReportingTest {
  @Test
  void jsonAndCsvEscapingAreDeterministic() {
    var map = new LinkedHashMap<String, Object>();
    map.put("quoted", "a\"b\\c\n\t\u0001");
    map.put("null", null);
    map.put("number", new BigDecimal("1.50"));
    map.put("bool", true);
    map.put("list", List.of("a", 1));
    assertEquals(
        "{\"quoted\":\"a\\\"b\\\\c\\n\\t\\u0001\",\"null\":null,\"number\":1.50,\"bool\":true,\"list\":[\"a\",1]}",
        JsonSupport.write(map));
    assertThrows(IllegalArgumentException.class, () -> JsonSupport.write(new Object()));
    byte[] csv =
        CsvSupport.render(
            List.of("a", "b"), List.of(List.of("x,y", "q\"r"), List.of("plain", "ok")));
    assertEquals("a,b\n\"x,y\",\"q\"\"r\"\nplain,ok\n", new String(csv, StandardCharsets.UTF_8));
    assertThrows(
        IllegalArgumentException.class,
        () -> CsvSupport.render(List.of("a"), List.of(List.of("x", "y"))));
  }

  @Test
  void manifestAndArtifactsIncludeAllRequiredSchemasAndFields() {
    var request = request(Path.of("results"));
    String manifest = ManifestRenderer.successJson(request);
    assertTrue(manifest.contains("\"status\":\"COMPLETED\""));
    assertTrue(manifest.contains("\"csvSha256\""));
    assertTrue(manifest.contains("\"configurationSha256\""));
    assertTrue(manifest.contains("\"artifactSchemaVersions\""));
    assertTrue(manifest.contains("\"costModelVersion\":\"TRADE_PRICE_PROXY_V1\""));
    assertFalse(manifest.contains("results/run-"));
    String failed = ManifestRenderer.failedJson(request, "boom");
    assertTrue(failed.contains("\"status\":\"FAILED\""));
    assertTrue(failed.contains("\"diagnostic\":\"boom\""));
    var emptyData =
        data(
            request,
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            null,
            List.of(),
            List.of(),
            metrics(null));
    String hash = ReportRenderer.canonicalHash(emptyData);
    assertTrue(hash.matches("[0-9a-f]{64}"));
    var artifacts = ReportRenderer.successArtifacts(emptyData, hash);
    assertEquals(9, artifacts.size());
    for (String name :
        List.of(
            "run-manifest.json",
            "signals.csv",
            "rejected-signals.csv",
            "orders.csv",
            "fills.csv",
            "trades.csv",
            "equity-curve.csv",
            "events.jsonl",
            "backtest-results.json")) {
      assertNotNull(artifacts.get(name), name);
      if (!name.equals("events.jsonl")) {
        assertTrue(artifacts.get(name).length > 0, name);
      }
    }
    String signals = new String(artifacts.get("signals.csv"), StandardCharsets.UTF_8);
    assertTrue(signals.startsWith("schema_version,watermark_utc,profile_id"));
    String results = new String(artifacts.get("backtest-results.json"), StandardCharsets.UTF_8);
    assertTrue(results.contains("\"canonicalHash\":\"" + hash + "\""));
    assertTrue(results.contains("\"netExpectancyR\":null"));
    assertTrue(results.contains("\"netExpectancyNullReason\":\"NO_CLOSED_TRADES\""));
    assertTrue(results.contains("\"openPosition\":null"));
    assertEquals(results, ReportRenderer.resultsJson(emptyData, hash));
    String summary = ReportRenderer.resultsSummaryJson(emptyData);
    assertFalse(summary.contains("canonicalHash"));
  }

  @Test
  void populatedArtifactsRenderOrdersTradesEquityEventsAndOpenPosition() {
    var request = request(Path.of("results"));
    var order =
        new SimulatedOrder(
            "order:entry:i1",
            "i1",
            "risk:1",
            BacktestingFixtures.PROFILE,
            BacktestingFixtures.CONTRACT,
            Direction.LONG,
            OrderRole.ENTRY,
            OrderType.MARKET,
            1,
            new BigDecimal("20000.00"),
            T0,
            T0,
            T0.plusSeconds(60),
            null,
            OrderStatus.FILLED,
            T0.plusSeconds(60),
            "MARKET",
            List.of("ev1", "ev2"),
            new BigDecimal("22.30"));
    var fill =
        new Fill(
            "f1",
            "order:entry:i1",
            "i1",
            "risk:1",
            BacktestingFixtures.PROFILE,
            BacktestingFixtures.CONTRACT,
            Direction.LONG,
            OrderRole.ENTRY,
            1,
            new BigDecimal("20000.25"),
            new BigDecimal("20000.00"),
            new BigDecimal("0.50"),
            new BigDecimal("0.40"),
            new BigDecimal("0.25"),
            T0.plusSeconds(60),
            T0,
            T0.plusSeconds(60),
            "MARKET");
    var trade =
        new TradeRecord(
            "trade:i1",
            "i1",
            "risk:1",
            BacktestingFixtures.PROFILE,
            BacktestingFixtures.CONTRACT,
            Direction.LONG,
            1,
            "f1",
            "f2",
            T0.plusSeconds(60),
            T0.plusSeconds(120),
            new BigDecimal("20000.25"),
            new BigDecimal("19989.75"),
            new BigDecimal("22.30"),
            new BigDecimal("-21.00"),
            new BigDecimal("0.80"),
            new BigDecimal("0.50"),
            new BigDecimal("1.00"),
            new BigDecimal("-22.30"),
            "STOP_EXIT",
            null);
    var open =
        new OpenPosition(
            "i2",
            "risk:2",
            BacktestingFixtures.PROFILE,
            BacktestingFixtures.CONTRACT,
            Direction.LONG,
            1,
            T0,
            new BigDecimal("20000.00"),
            new BigDecimal("22.30"),
            new BigDecimal("19990.00"),
            new BigDecimal("20020.00"),
            T0,
            new BigDecimal("20001.00"),
            new BigDecimal("2.00"),
            new BigDecimal("0.65"),
            "order:entry:i2",
            "f3",
            List.of("ev1"));
    var point =
        new EquityPoint(
            T0,
            new BigDecimal("9999.35"),
            BigDecimal.ZERO.setScale(2),
            new BigDecimal("2.00"),
            new BigDecimal("0.40"),
            new BigDecimal("0.25"),
            new BigDecimal("10001.35"),
            new BigDecimal("10001.35"),
            BigDecimal.ZERO.setScale(2),
            BigDecimal.ZERO.setScale(4),
            1);
    var event = new JournalEvent(1, T0, 2, "ENTRY_FILLED", "p", "c", "i1", "o1", "detail");
    var metrics =
        new BacktestMetrics(
            1,
            new BigDecimal("-21.00"),
            new BigDecimal("-22.30"),
            BigDecimal.ZERO.setScale(6),
            null,
            new BigDecimal("0.00"),
            null,
            new BigDecimal("-1.000000"),
            null,
            new BigDecimal("22.30"),
            new BigDecimal("0.2230"),
            new BigDecimal("0.80"),
            new BigDecimal("0.50"),
            new BigDecimal("1.00"),
            new BigDecimal("9977.70"),
            new BigDecimal("9977.70"),
            open);
    var data =
        data(
            request,
            List.of(),
            List.of(),
            List.of(order),
            List.of(fill),
            open,
            List.of(trade),
            List.of(point),
            List.of(event),
            metrics);
    var artifacts = ReportRenderer.successArtifacts(data, ReportRenderer.canonicalHash(data));
    assertEquals(9, artifacts.size());
    String orders = new String(artifacts.get("orders.csv"), StandardCharsets.UTF_8);
    assertTrue(orders.contains("order:entry:i1"));
    assertTrue(orders.contains("ev1|ev2"));
    String fills = new String(artifacts.get("fills.csv"), StandardCharsets.UTF_8);
    assertTrue(
        fills.startsWith(
            "schema_version,fill_id,order_id,intent_id,risk_decision_id,profile_id,contract_id,"
                + "direction,role,quantity,fill_price,modeled_price,slippage_amount,fee,spread_cost,"
                + "watermark_utc,interval_start_utc,interval_end_utc,reason"));
    assertTrue(fills.contains("f1,order:entry:i1,i1,risk:1"));
    assertTrue(fills.contains("20000.25,20000.00,0.50,0.40,0.25"));
    String trades = new String(artifacts.get("trades.csv"), StandardCharsets.UTF_8);
    assertTrue(trades.contains("STOP_EXIT"));
    String equity = new String(artifacts.get("equity-curve.csv"), StandardCharsets.UTF_8);
    assertTrue(equity.contains("open_positions"));
    String events = new String(artifacts.get("events.jsonl"), StandardCharsets.UTF_8);
    assertTrue(events.startsWith("{\"schemaVersion\":\"1\",\"sequence\":1"));
    String results = new String(artifacts.get("backtest-results.json"), StandardCharsets.UTF_8);
    assertTrue(results.contains("\"openPosition\":{"));
    assertTrue(results.contains("\"entryOrderId\":\"order:entry:i2\""));
    assertEquals(
        events, new String(EventRenderer.jsonLines(List.of(event)), StandardCharsets.UTF_8));
    assertEquals(
        new String(artifacts.get("rejected-signals.csv"), StandardCharsets.UTF_8),
        new String(CsvReportRenderer.rejectedSignals(List.of()), StandardCharsets.UTF_8));
  }

  @Test
  void canonicalHashExcludesOperationalMetadataAndPaths() {
    var dataA =
        data(
            request(Path.of("a")),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            null,
            List.of(),
            List.of(),
            metrics(null));
    var dataB =
        data(
            request(Path.of("b")),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            null,
            List.of(),
            List.of(),
            metrics(null));
    assertEquals(ReportRenderer.canonicalHash(dataA), ReportRenderer.canonicalHash(dataB));
    assertEquals(CanonicalHasher.sha256("x"), CanonicalHasher.sha256("x"));
    assertThrows(
        IllegalArgumentException.class, () -> new CanonicalHasher.NamedBytes(" ", new byte[1]));
    assertThrows(IllegalArgumentException.class, () -> new CanonicalHasher.NamedBytes("x", null));
  }

  @Test
  void canonicalHashIncludesFillDetailsAndRendererFailsClosed() {
    var request = request(Path.of("results"));
    Fill first =
        new Fill(
            "fill:1",
            "order:1",
            "i1",
            "risk:1",
            BacktestingFixtures.PROFILE,
            BacktestingFixtures.CONTRACT,
            Direction.LONG,
            OrderRole.ENTRY,
            1,
            new BigDecimal("20000.25"),
            new BigDecimal("20000.00"),
            new BigDecimal("0.50"),
            new BigDecimal("0.40"),
            new BigDecimal("0.25"),
            T0.plusSeconds(60),
            T0,
            T0.plusSeconds(60),
            "MARKET");
    Fill changed =
        new Fill(
            "fill:1",
            "order:1",
            "i1",
            "risk:1",
            BacktestingFixtures.PROFILE,
            BacktestingFixtures.CONTRACT,
            Direction.LONG,
            OrderRole.ENTRY,
            1,
            new BigDecimal("20000.25"),
            new BigDecimal("20000.00"),
            new BigDecimal("0.50"),
            new BigDecimal("0.41"),
            new BigDecimal("0.25"),
            T0.plusSeconds(60),
            T0,
            T0.plusSeconds(60),
            "MARKET");
    var dataA =
        data(
            request,
            List.of(),
            List.of(),
            List.of(),
            List.of(first),
            null,
            List.of(),
            List.of(),
            metrics(null));
    var dataB =
        data(
            request,
            List.of(),
            List.of(),
            List.of(),
            List.of(changed),
            null,
            List.of(),
            List.of(),
            metrics(null));
    assertNotEquals(ReportRenderer.canonicalHash(dataA), ReportRenderer.canonicalHash(dataB));
    var bad =
        new ReportData(
            request, List.of(), List.of(), List.of(), List.of(), List.of(), null, List.of(),
            List.of(), null);
    assertThrows(RuntimeException.class, () -> ReportRenderer.canonicalHash(bad));
  }

  @Test
  void runDirectoryAllocatorReservesAndPublisherPublishesAtomically(@TempDir Path parent)
      throws Exception {
    var publisher = new ReportPublisher();
    RunDirectoryAllocator.Reservation first = RunDirectoryAllocator.reserve(parent);
    assertEquals("run-0001", first.directory().getFileName().toString());
    assertTrue(first.isHeld());
    try (RunDirectoryAllocator.Reservation second = RunDirectoryAllocator.reserve(parent)) {
      assertEquals("run-0002", second.directory().getFileName().toString());
      Path published =
          publisher.publishSuccess(
              second, Map.of("run-manifest.json", "{}".getBytes(StandardCharsets.UTF_8)));
      assertEquals(second.directory(), published);
      assertTrue(Files.exists(published.resolve("run-manifest.json")));
      assertThrows(
          IllegalStateException.class,
          () -> publisher.publishSuccess(second, Map.of("x", new byte[1])));
    }
    assertFalse(Files.exists(parent.resolve(".run-0002.reserve")));
    assertTrue(first.isHeld());
    publisher.publishSuccess(
        first, Map.of("run-manifest.json", "{}".getBytes(StandardCharsets.UTF_8)));
    first.close();
    assertFalse(first.isHeld());
    assertFalse(Files.exists(parent.resolve(".run-0001.reserve")));
    try (RunDirectoryAllocator.Reservation third = RunDirectoryAllocator.reserve(parent)) {
      assertEquals("run-0003", third.directory().getFileName().toString());
    }
    try (RunDirectoryAllocator.Reservation failed = RunDirectoryAllocator.reserve(parent)) {
      Path failedDir = failed.directory();
      publisher.publishFailure(failed, "{\"status\":\"FAILED\"}".getBytes(StandardCharsets.UTF_8));
      assertEquals(
          List.of("run-manifest.json"),
          Files.list(failedDir).map(p -> p.getFileName().toString()).toList());
    }
    assertThrows(
        IllegalArgumentException.class,
        () -> RunDirectoryAllocator.reserve(parent.resolve("missing")));
  }

  @Test
  void publisherOwnsOnlyItsUniqueStagingAndNeverDeletesForeignTemp(@TempDir Path parent)
      throws Exception {
    var publisher = new ReportPublisher();
    Path foreignTemp = Files.createDirectory(parent.resolve(".run-0001.tmp"));
    try (RunDirectoryAllocator.Reservation reservation = RunDirectoryAllocator.reserve(parent)) {
      assertThrows(
          IllegalStateException.class,
          () -> publisher.publishSuccess(reservation, Map.of("", new byte[1])));
      assertTrue(Files.isDirectory(foreignTemp));
      assertFalse(Files.exists(reservation.directory()));
      assertTrue(reservation.isHeld());
      publisher.publishFailure(
          reservation, "{\"status\":\"FAILED\"}".getBytes(StandardCharsets.UTF_8));
      assertTrue(Files.exists(reservation.directory().resolve("run-manifest.json")));
      assertEquals(1, Files.list(reservation.directory()).count());
    }
    assertFalse(Files.exists(parent.resolve(".run-0001.reserve")));
  }

  @Test
  void concurrentReservationsAndPublishesGetDistinctDirectories(@TempDir Path parent)
      throws Exception {
    int workers = 12;
    var pool = java.util.concurrent.Executors.newFixedThreadPool(workers);
    var start = new java.util.concurrent.CountDownLatch(1);
    var publisher = new ReportPublisher();
    try {
      List<java.util.concurrent.Future<Path>> futures = new java.util.ArrayList<>();
      for (int i = 0; i < workers; i++) {
        int index = i;
        futures.add(
            pool.submit(() -> {
              start.await();
              try (RunDirectoryAllocator.Reservation reservation =
                  RunDirectoryAllocator.reserve(parent)) {
                return publisher.publishSuccess(
                    reservation,
                    Map.of("run-manifest.json", ("{}" + index).getBytes(StandardCharsets.UTF_8)));
              }
            }));
      }
      start.countDown();
      var directories = new java.util.LinkedHashSet<Path>();
      for (var future : futures) {
        directories.add(future.get(30, java.util.concurrent.TimeUnit.SECONDS));
      }
      assertEquals(workers, directories.size());
      for (Path directory : directories) {
        assertTrue(directory.getFileName().toString().matches("run-\\d{4,}"));
        assertEquals(1, Files.list(directory).count());
      }
    } finally {
      pool.shutdownNow();
    }
    List<String> names;
    try (var entries = Files.list(parent)) {
      names = entries.map(p -> p.getFileName().toString()).toList();
    }
    assertTrue(names.stream().allMatch(name -> name.matches("run-\\d{4,}")), names.toString());
    assertEquals(workers, names.size());
  }

  private static ReportData data(
      com.melg.trading.core.backtesting.BacktestRequest request,
      List<com.melg.trading.backtesting.reporting.SignalRow> signals,
      List<com.melg.trading.backtesting.reporting.RejectedSignalRow> rejected,
      List<SimulatedOrder> orders,
      List<Fill> fills,
      OpenPosition open,
      List<TradeRecord> trades,
      List<EquityPoint> equity,
      BacktestMetrics metrics) {
    return data(
        request, signals, rejected, orders, fills, open, trades, equity, List.of(), metrics);
  }

  private static ReportData data(
      com.melg.trading.core.backtesting.BacktestRequest request,
      List<com.melg.trading.backtesting.reporting.SignalRow> signals,
      List<com.melg.trading.backtesting.reporting.RejectedSignalRow> rejected,
      List<SimulatedOrder> orders,
      List<Fill> fills,
      OpenPosition open,
      List<TradeRecord> trades,
      List<EquityPoint> equity,
      List<JournalEvent> events,
      BacktestMetrics metrics) {
    return new ReportData(
        request, signals, rejected, orders, fills, trades, open, equity, events, metrics);
  }

  private static BacktestMetrics metrics(OpenPosition open) {
    return new BacktestMetrics(
        0,
        BigDecimal.ZERO.setScale(2),
        BigDecimal.ZERO.setScale(2),
        null,
        "NO_CLOSED_TRADES",
        null,
        "NO_CLOSED_TRADES",
        null,
        "NO_CLOSED_TRADES",
        BigDecimal.ZERO.setScale(2),
        BigDecimal.ZERO.setScale(4),
        BigDecimal.ZERO.setScale(2),
        BigDecimal.ZERO.setScale(2),
        BigDecimal.ZERO.setScale(2),
        new BigDecimal("10000.00"),
        new BigDecimal("10000.00"),
        open);
  }
}
