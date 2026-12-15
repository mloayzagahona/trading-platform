package com.melg.trading.marketdata.csv;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.core.CandleBar;
import com.melg.trading.core.Timeframe;
import com.melg.trading.marketdata.MarketDataInputException;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CsvBarSourceTest {
  private static final BigDecimal TICK = new BigDecimal("0.25");

  @TempDir Path tempDir;

  @Test
  void emitsValidatedBaseBarsWithReplayMetadata() throws IOException {
    Path file =
        write(
            "timestamp,open,high,low,close,volume\n"
                + "2026-01-15T14:30:00Z,100.25,100.50,100.00,100.25,1000\n"
                + "2026-01-15T14:31:00Z,100.25,100.75,100.00,100.50,2000\n");

    List<CandleBar> bars = new CsvBarSource(file, "MNQ-SYNTHETIC", TICK).open().toList();

    assertEquals(2, bars.size());
    CandleBar first = bars.get(0);
    assertEquals("MNQ-SYNTHETIC", first.contractId());
    assertEquals(Timeframe.MINUTE_1, first.timeframe());
    assertEquals(Instant.parse("2026-01-15T14:29:00Z"), first.start());
    assertEquals(Instant.parse("2026-01-15T14:30:00Z"), first.end());
    assertEquals(Instant.parse("2026-01-15T14:30:00Z"), first.availableAt());
    assertEquals(1L, first.sourceSequence());
    assertEquals(new BigDecimal("100.25"), first.open());
    assertEquals(new BigDecimal("100.50"), first.high());
    assertEquals(new BigDecimal("100.00"), first.low());
    assertEquals(new BigDecimal("100.25"), first.close());
    assertEquals(1000L, first.volume());
    assertFalse(first.truncated());
    assertEquals(2L, bars.get(1).sourceSequence());
  }

  @Test
  void emitsEveryValidatedRowIncludingWarmUpRows() throws IOException {
    // The source is range-agnostic: rows before the run range are emitted for warm-up.
    Path file = write("timestamp,open,high,low,close,volume\n2026-01-15T14:30:00Z,1,1,1,1,1\n");

    assertEquals(1, new CsvBarSource(file, "MNQ-SYNTHETIC", TICK).open().count());
  }

  @Test
  void rejectsBlankContractId() throws IOException {
    Path file = write("timestamp,open,high,low,close,volume\n");

    assertThrows(
        IllegalArgumentException.class, () -> new CsvBarSource(file, "  ", TICK).open().toList());
  }

  @Test
  void rejectsNonPositiveTickSize() throws IOException {
    Path file = write("timestamp,open,high,low,close,volume\n");

    assertThrows(
        IllegalArgumentException.class,
        () -> new CsvBarSource(file, "MNQ-SYNTHETIC", BigDecimal.ZERO).open().toList());
  }

  @Test
  void propagatesReaderDiagnosticsForInvalidRows() throws IOException {
    Path file =
        write(
            "timestamp,open,high,low,close,volume\n"
                + "2026-01-15T14:30:00Z,100.25,100.50,100.00,100.25,1000\n"
                + "2026-01-15T14:30:00Z,100.25,100.50,100.00,100.25,1\n");

    MarketDataInputException failure =
        assertThrows(
            MarketDataInputException.class,
            () -> new CsvBarSource(file, "MNQ-SYNTHETIC", TICK).open().toList());

    assertTrue(failure.diagnostic().contains("row=2"), failure.diagnostic());
    assertTrue(failure.diagnostic().contains("repeats the previous row"), failure.diagnostic());
  }

  private Path write(String content) throws IOException {
    Path file = Files.createTempFile(tempDir, "bars-", ".csv");
    Files.writeString(file, content);
    return file;
  }
}
