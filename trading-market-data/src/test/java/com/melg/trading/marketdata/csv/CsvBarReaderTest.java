package com.melg.trading.marketdata.csv;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.marketdata.MarketDataInputException;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CsvBarReaderTest {
  private static final BigDecimal TICK = new BigDecimal("0.25");
  private static final String HEADER = "timestamp,open,high,low,close,volume";

  @TempDir Path tempDir;

  @Test
  void readsKnownGoodRowsInOrderWithSourceSequence() throws IOException {
    Path file =
        write(
            HEADER
                + "\n"
                + "2026-01-15T14:30:00Z,100.25,100.50,100.00,100.25,1000\n"
                + "2026-01-15T14:31:00Z,100.25,100.75,100.00,100.50,2000\n");

    List<CsvBarRow> rows = CsvBarReader.readAll(file, TICK);

    assertEquals(2, rows.size());
    CsvBarRow first = rows.get(0);
    assertEquals(Instant.parse("2026-01-15T14:30:00Z"), first.barEndUtc());
    assertEquals(new BigDecimal("100.25"), first.open());
    assertEquals(new BigDecimal("100.50"), first.high());
    assertEquals(new BigDecimal("100.00"), first.low());
    assertEquals(new BigDecimal("100.25"), first.close());
    assertEquals(1000L, first.volume());
    assertEquals(1L, first.sourceSequence());
    assertEquals(2L, rows.get(1).sourceSequence());
  }

  @Test
  void acceptsOffsetBearingUtcTimestamp() throws IOException {
    Path file = write(HEADER + "\n2026-01-15T14:30:00+00:00,100.25,100.50,100.00,100.25,1\n");
    List<CsvBarRow> rows = CsvBarReader.readAll(file, TICK);
    assertEquals(Instant.parse("2026-01-15T14:30:00Z"), rows.get(0).barEndUtc());
  }

  @Test
  void rejectsANonUtcOffsetEvenWhenTheInstantIsMinuteAligned() throws IOException {
    Path file = write(HEADER + "\n2026-01-15T10:31:00-05:00,100.25,100.50,100.00,100.25,1\n");

    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, () -> CsvBarReader.readAll(file, TICK));

    assertEquals(file.toString(), failure.file());
    assertEquals(1, failure.row());
    assertTrue(failure.diagnostic().contains("UTC offset"));
  }

  @Test
  void failsWhenFileIsMissingOrUnreadable() {
    Path missing = tempDir.resolve("absent.csv");
    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, () -> CsvBarReader.readAll(missing, TICK));
    assertEquals(missing.toString(), failure.file());
    assertNull(failure.row());
    assertTrue(failure.diagnostic().contains("missing or unreadable"));
  }

  @Test
  void failsWhenFileIsEmpty() throws IOException {
    Path file = write("");
    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, () -> CsvBarReader.readAll(file, TICK));
    assertNull(failure.row());
    assertTrue(failure.diagnostic().contains("header"));
  }

  @Test
  void failsWhenHeaderDoesNotMatchSchema() throws IOException {
    Path file = write("time,open,high,low,close,volume\n2026-01-15T14:30:00Z,1,2,1,2,1\n");
    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, () -> CsvBarReader.readAll(file, TICK));
    assertNull(failure.row());
    assertTrue(failure.diagnostic().contains("timestamp"));
  }

  @Test
  void failsOnMalformedRowWithWrongFieldCount() throws IOException {
    Path file = write(HEADER + "\n2026-01-15T14:30:00Z,100.25,100.50,100.00\n");
    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, () -> CsvBarReader.readAll(file, TICK));
    assertEquals(1, failure.row());
    assertTrue(failure.diagnostic().contains("6 comma-separated fields"));
  }

  @Test
  void failsOnEmptyField() throws IOException {
    Path file = write(HEADER + "\n2026-01-15T14:30:00Z,100.25,,100.00,100.25,1\n");
    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, () -> CsvBarReader.readAll(file, TICK));
    assertEquals(1, failure.row());
    assertTrue(failure.diagnostic().contains("empty field"));
  }

  @Test
  void failsOnQuotedField() throws IOException {
    Path file = write(HEADER + "\n\"2026-01-15T14:30:00Z\",100.25,100.50,100.00,100.25,1\n");
    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, () -> CsvBarReader.readAll(file, TICK));
    assertEquals(1, failure.row());
    assertTrue(failure.diagnostic().contains("quoting"));
  }

  @Test
  void failsOnInvalidTimestamp() throws IOException {
    Path file = write(HEADER + "\nnot-a-timestamp,100.25,100.50,100.00,100.25,1\n");
    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, () -> CsvBarReader.readAll(file, TICK));
    assertEquals(1, failure.row());
    assertTrue(failure.diagnostic().contains("BAR_END_UTC timestamp"));
  }

  @Test
  void failsOnTimestampWithoutOffset() throws IOException {
    Path file = write(HEADER + "\n2026-01-15T14:30:00,100.25,100.50,100.00,100.25,1\n");
    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, () -> CsvBarReader.readAll(file, TICK));
    assertEquals(1, failure.row());
    assertTrue(failure.diagnostic().contains("BAR_END_UTC timestamp"));
  }

  @Test
  void failsOnNonMinuteAlignedTimestamp() throws IOException {
    Path file = write(HEADER + "\n2026-01-15T14:30:30Z,100.25,100.50,100.00,100.25,1\n");
    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, () -> CsvBarReader.readAll(file, TICK));
    assertEquals(1, failure.row());
    assertTrue(failure.diagnostic().contains("not minute-aligned"));
  }

  @Test
  void failsOnDuplicateTimestamp() throws IOException {
    Path file =
        write(
            HEADER
                + "\n"
                + "2026-01-15T14:30:00Z,100.25,100.50,100.00,100.25,1\n"
                + "2026-01-15T14:30:00Z,100.25,100.50,100.00,100.25,2\n");
    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, () -> CsvBarReader.readAll(file, TICK));
    assertEquals(2, failure.row());
    assertTrue(failure.diagnostic().contains("duplicate"));
  }

  @Test
  void failsOnOutOfOrderTimestamp() throws IOException {
    Path file =
        write(
            HEADER
                + "\n"
                + "2026-01-15T14:31:00Z,100.25,100.50,100.00,100.25,1\n"
                + "2026-01-15T14:30:00Z,100.25,100.50,100.00,100.25,2\n");
    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, () -> CsvBarReader.readAll(file, TICK));
    assertEquals(2, failure.row());
    assertTrue(failure.diagnostic().contains("out-of-order"));
  }

  @Test
  void failsOnOffTickPrice() throws IOException {
    Path file = write(HEADER + "\n2026-01-15T14:30:00Z,100.26,100.50,100.00,100.25,1\n");
    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, () -> CsvBarReader.readAll(file, TICK));
    assertEquals(1, failure.row());
    assertTrue(failure.diagnostic().contains("off-tick"));
    assertTrue(failure.diagnostic().contains("open"));
  }

  @Test
  void failsOnNonNumericPrice() throws IOException {
    Path file = write(HEADER + "\n2026-01-15T14:30:00Z,abc,100.50,100.00,100.25,1\n");
    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, () -> CsvBarReader.readAll(file, TICK));
    assertEquals(1, failure.row());
    assertTrue(failure.diagnostic().contains("open price"));
  }

  @Test
  void failsOnNegativeVolume() throws IOException {
    Path file = write(HEADER + "\n2026-01-15T14:30:00Z,100.25,100.50,100.00,100.25,-5\n");
    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, () -> CsvBarReader.readAll(file, TICK));
    assertEquals(1, failure.row());
    assertTrue(failure.diagnostic().contains("negative volume"));
  }

  @Test
  void failsOnNonIntegerVolume() throws IOException {
    Path file = write(HEADER + "\n2026-01-15T14:30:00Z,100.25,100.50,100.00,100.25,1.5\n");
    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, () -> CsvBarReader.readAll(file, TICK));
    assertEquals(1, failure.row());
    assertTrue(failure.diagnostic().contains("non-integer volume"));
  }

  @Test
  void failsWhenHighIsBelowOpen() throws IOException {
    Path file = write(HEADER + "\n2026-01-15T14:30:00Z,100.50,100.25,100.00,100.25,1\n");
    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, () -> CsvBarReader.readAll(file, TICK));
    assertEquals(1, failure.row());
    assertTrue(failure.diagnostic().contains("high is below"));
  }

  @Test
  void failsWhenLowIsAboveClose() throws IOException {
    Path file = write(HEADER + "\n2026-01-15T14:30:00Z,100.25,100.50,100.50,100.25,1\n");
    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, () -> CsvBarReader.readAll(file, TICK));
    assertEquals(1, failure.row());
    assertTrue(failure.diagnostic().contains("low is above"));
  }

  @Test
  void failsOnVolumeOutOfRange() throws IOException {
    Path file =
        write(
            HEADER
                + "\n2026-01-15T14:30:00Z,100.25,100.50,100.00,100.25,99999999999999999999999\n");
    MarketDataInputException failure =
        assertThrows(MarketDataInputException.class, () -> CsvBarReader.readAll(file, TICK));
    assertEquals(1, failure.row());
    assertTrue(failure.diagnostic().contains("volume out of range"));
  }

  @Test
  void rejectsNullTickSize() throws IOException {
    Path file = write(HEADER + "\n2026-01-15T14:30:00Z,100.25,100.50,100.00,100.25,1\n");
    assertThrows(NullPointerException.class, () -> CsvBarReader.readAll(file, null));
  }

  @Test
  void rejectsNonPositiveTickSize() throws IOException {
    Path file = write(HEADER + "\n2026-01-15T14:30:00Z,100.25,100.50,100.00,100.25,1\n");
    IllegalArgumentException failure =
        assertThrows(
            IllegalArgumentException.class, () -> CsvBarReader.readAll(file, BigDecimal.ZERO));
    assertNotNull(failure.getMessage());
  }

  private Path write(String content) throws IOException {
    Path file = Files.createTempFile(tempDir, "bars", ".csv");
    Files.writeString(file, content);
    return file;
  }
}
