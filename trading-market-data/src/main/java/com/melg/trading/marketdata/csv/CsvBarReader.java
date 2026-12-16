package com.melg.trading.marketdata.csv;

import com.melg.trading.marketdata.MarketDataInputException;
import java.io.BufferedReader;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Strict reader for the fixed one-minute CSV schema {@code timestamp,open,high,low,close,volume}.
 * The format has no embedded commas and no quoting, so this parser rejects anything unexpected
 * instead of tolerating it. Every row is validated for schema, a minute-aligned {@code BAR_END_UTC}
 * timestamp, strict chronological sequence, OHLC relationships, tick alignment, and nonnegative
 * integer volume before it is accepted. The first invalid row fails the run with a single
 * structured diagnostic carrying the file, the row, and the reason.
 */
public final class CsvBarReader {
  private static final List<String> SCHEMA =
      List.of("timestamp", "open", "high", "low", "close", "volume");

  private CsvBarReader() {}

  /**
   * Reads and validates every data row, in file order. The header row must match the fixed schema
   * exactly. Returns the validated rows; the caller decides how to replay them.
   *
   * @param file the CSV file to read
   * @param tickSize the contract tick size used to validate price alignment; must be positive
   * @return the validated rows in chronological order
   */
  public static List<CsvBarRow> readAll(Path file, BigDecimal tickSize) {
    Objects.requireNonNull(file, "file");
    Objects.requireNonNull(tickSize, "tickSize");
    if (tickSize.signum() <= 0) {
      throw new IllegalArgumentException("tickSize must be positive: " + tickSize);
    }
    if (!Files.isReadable(file)) {
      throw new MarketDataInputException(file.toString(), null, "file is missing or unreadable");
    }
    List<CsvBarRow> rows = new ArrayList<>();
    try (BufferedReader reader = Files.newBufferedReader(file)) {
      String header = reader.readLine();
      if (header == null) {
        throw new MarketDataInputException(
            file.toString(), null, "file is empty; a schema header row is required");
      }
      validateHeader(file, header);
      String line;
      long sequence = 0;
      Instant previousEnd = null;
      while ((line = reader.readLine()) != null) {
        sequence++;
        CsvBarRow row = parseRow(file, line, sequence, tickSize);
        if (previousEnd != null) {
          requireChronological(file, sequence, row.barEndUtc(), previousEnd);
        }
        previousEnd = row.barEndUtc();
        rows.add(row);
      }
    } catch (IOException e) {
      throw new MarketDataInputException(file.toString(), null, describe(e));
    }
    return List.copyOf(rows);
  }

  private static void validateHeader(Path file, String header) {
    String[] fields = header.split(",", -1);
    if (fields.length != SCHEMA.size()) {
      throw new MarketDataInputException(
          file.toString(),
          null,
          "unexpected schema header: expected "
              + String.join(",", SCHEMA)
              + " but found '"
              + header
              + "'");
    }
    for (int i = 0; i < fields.length; i++) {
      if (!fields[i].trim().equals(SCHEMA.get(i))) {
        throw new MarketDataInputException(
            file.toString(),
            null,
            "unexpected schema header column "
                + (i + 1)
                + ": expected '"
                + SCHEMA.get(i)
                + "' but found '"
                + fields[i].trim()
                + "'");
      }
    }
  }

  private static CsvBarRow parseRow(Path file, String line, long sequence, BigDecimal tickSize) {
    String[] fields = line.split(",", -1);
    if (fields.length != SCHEMA.size()) {
      throw malformed(
          file, sequence, "expected 6 comma-separated fields but found " + fields.length);
    }
    for (int i = 0; i < fields.length; i++) {
      fields[i] = fields[i].trim();
      if (fields[i].isEmpty()) {
        throw malformed(file, sequence, "row contains an empty field");
      }
      if (fields[i].indexOf('"') >= 0) {
        throw malformed(file, sequence, "quoting is not supported: field contains a double quote");
      }
    }
    Instant barEnd = parseTimestamp(file, sequence, fields[0]);
    BigDecimal open = parsePrice(file, sequence, fields[1], "open", tickSize);
    BigDecimal high = parsePrice(file, sequence, fields[2], "high", tickSize);
    BigDecimal low = parsePrice(file, sequence, fields[3], "low", tickSize);
    BigDecimal close = parsePrice(file, sequence, fields[4], "close", tickSize);
    long volume = parseVolume(file, sequence, fields[5]);
    validateOhlc(file, sequence, open, high, low, close);
    return new CsvBarRow(barEnd, open, high, low, close, volume, sequence);
  }

  private static Instant parseTimestamp(Path file, long sequence, String value) {
    OffsetDateTime parsed;
    try {
      parsed = OffsetDateTime.parse(value);
    } catch (DateTimeParseException e) {
      throw new MarketDataInputException(
          file.toString(),
          (int) sequence,
          "invalid BAR_END_UTC timestamp: '"
              + value
              + "' is not an offset-bearing ISO-8601 instant");
    }
    if (!ZoneOffset.UTC.equals(parsed.getOffset())) {
      throw malformed(
          file, sequence, "BAR_END_UTC timestamp must use a UTC offset: '" + value + "'");
    }
    Instant instant = parsed.toInstant();
    if (instant.getEpochSecond() % 60 != 0 || instant.getNano() != 0) {
      throw new MarketDataInputException(
          file.toString(), (int) sequence, "timestamp is not minute-aligned: '" + value + "'");
    }
    return instant;
  }

  private static BigDecimal parsePrice(
      Path file, long sequence, String value, String field, BigDecimal tickSize) {
    BigDecimal price;
    try {
      price = new BigDecimal(value);
    } catch (NumberFormatException e) {
      throw new MarketDataInputException(
          file.toString(), (int) sequence, "invalid " + field + " price: '" + value + "'");
    }
    if (price.remainder(tickSize).signum() != 0) {
      throw new MarketDataInputException(
          file.toString(),
          (int) sequence,
          field
              + " price is off-tick: '"
              + value
              + "' is not a multiple of tick size "
              + tickSize.toPlainString());
    }
    return price;
  }

  private static long parseVolume(Path file, long sequence, String value) {
    BigDecimal volume;
    try {
      volume = new BigDecimal(value);
    } catch (NumberFormatException e) {
      throw new MarketDataInputException(
          file.toString(), (int) sequence, "invalid volume: '" + value + "'");
    }
    if (volume.signum() < 0) {
      throw new MarketDataInputException(
          file.toString(), (int) sequence, "negative volume: '" + value + "'");
    }
    if (volume.stripTrailingZeros().scale() > 0) {
      throw new MarketDataInputException(
          file.toString(), (int) sequence, "non-integer volume: '" + value + "'");
    }
    try {
      return volume.longValueExact();
    } catch (ArithmeticException e) {
      throw new MarketDataInputException(
          file.toString(), (int) sequence, "volume out of range: '" + value + "'");
    }
  }

  private static void validateOhlc(
      Path file,
      long sequence,
      BigDecimal open,
      BigDecimal high,
      BigDecimal low,
      BigDecimal close) {
    if (high.compareTo(open) < 0 || high.compareTo(close) < 0) {
      throw new MarketDataInputException(
          file.toString(), (int) sequence, "invalid OHLC: high is below the open or the close");
    }
    if (low.compareTo(open) > 0 || low.compareTo(close) > 0) {
      throw new MarketDataInputException(
          file.toString(), (int) sequence, "invalid OHLC: low is above the open or the close");
    }
  }

  private static void requireChronological(
      Path file, long sequence, Instant end, Instant previousEnd) {
    if (end.isBefore(previousEnd)) {
      throw new MarketDataInputException(
          file.toString(),
          (int) sequence,
          "out-of-order row: timestamp '" + end + "' is not after the previous row");
    }
    if (end.equals(previousEnd)) {
      throw new MarketDataInputException(
          file.toString(),
          (int) sequence,
          "duplicate row: timestamp '" + end + "' repeats the previous row");
    }
  }

  private static MarketDataInputException malformed(Path file, long sequence, String reason) {
    return new MarketDataInputException(file.toString(), (int) sequence, reason);
  }

  private static String describe(Exception e) {
    String message = e.getMessage();
    return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
  }
}
