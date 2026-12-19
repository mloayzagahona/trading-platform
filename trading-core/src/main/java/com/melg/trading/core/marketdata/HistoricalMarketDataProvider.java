package com.melg.trading.core.marketdata;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/** Composite market-data provider SPI combining metadata discovery and page fetching. */
public interface HistoricalMarketDataProvider
    extends MarketDataMetadataProvider, MarketDataPageProvider {

  record DiscoveryQuery(String source, List<String> roots, Instant asOf, Instant deadline) {
    public DiscoveryQuery {
      requireNonBlank(source, "source");
      Objects.requireNonNull(roots, "roots");
      Objects.requireNonNull(asOf, "asOf");
      requirePresent(deadline, "deadline");
    }
  }

  record ScheduleQuery(
      String source, List<String> roots, Instant start, Instant end, Instant deadline) {
    public ScheduleQuery {
      requireNonBlank(source, "source");
      Objects.requireNonNull(roots, "roots");
      Objects.requireNonNull(start, "start");
      Objects.requireNonNull(end, "end");
      requirePresent(deadline, "deadline");
    }
  }

  record MinuteQuery(
      String source,
      String contractId,
      String ticker,
      Instant start,
      Instant end,
      String cursor,
      Instant deadline) {
    public MinuteQuery {
      requireNonBlank(source, "source");
      requireNonBlank(contractId, "contractId");
      requireNonBlank(ticker, "ticker");
      Objects.requireNonNull(start, "start");
      Objects.requireNonNull(end, "end");
      requirePresent(deadline, "deadline");
      if (!start.isBefore(end)) {
        throw new IllegalArgumentException("minute range must have positive duration");
      }
    }

    /** Stable, safe identity for the exact requested range and page position. */
    public String requestIdentity() {
      try {
        var digest = MessageDigest.getInstance("SHA-256");
        for (String field :
            List.of(
                source,
                contractId,
                ticker,
                start.toString(),
                end.toString(),
                cursor == null ? "first" : "next:" + cursor)) {
          byte[] bytes = field.getBytes(StandardCharsets.UTF_8);
          digest.update(Integer.toString(bytes.length).getBytes(StandardCharsets.US_ASCII));
          digest.update((byte) ':');
          digest.update(bytes);
        }
        return HexFormat.of().formatHex(digest.digest());
      } catch (NoSuchAlgorithmException e) {
        throw new AssertionError(e);
      }
    }
  }

  private static void requireNonBlank(String value, String name) {
    Objects.requireNonNull(value, name);
    if (value.isBlank()) {
      throw new IllegalArgumentException(name + " must not be blank");
    }
  }

  private static <T> void requirePresent(T value, String name) {
    if (value == null) {
      throw new IllegalArgumentException(name + " must not be null");
    }
  }
}
