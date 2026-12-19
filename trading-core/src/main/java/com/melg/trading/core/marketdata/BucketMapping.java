package com.melg.trading.core.marketdata;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/** Versioned calendar-derived bucket definitions and minute memberships for one generation. */
public record BucketMapping(List<Definition> definitions, List<Membership> memberships) {
  public BucketMapping {
    definitions = List.copyOf(Objects.requireNonNull(definitions, "definitions"));
    memberships = List.copyOf(Objects.requireNonNull(memberships, "memberships"));
  }

  public enum MinuteKind {
    SCHEDULED_TRADING,
    VERIFIED_NO_TRADE,
    CLOSURE
  }

  public record Key(String contractId, MarketFrame frame, Instant start) {
    public Key {
      Objects.requireNonNull(contractId, "contractId");
      Objects.requireNonNull(frame, "frame");
      Objects.requireNonNull(start, "start");
    }
  }

  public record Definition(
      Key key,
      String root,
      Instant scheduledStart,
      Instant scheduledEnd,
      Instant actualEnd,
      LocalDate tradingDate,
      LocalDate weekMonday,
      boolean partialRange,
      boolean truncated) {
    public Definition {
      Objects.requireNonNull(key, "key");
      Objects.requireNonNull(root, "root");
      Objects.requireNonNull(scheduledStart, "scheduledStart");
      Objects.requireNonNull(scheduledEnd, "scheduledEnd");
      Objects.requireNonNull(actualEnd, "actualEnd");
      Objects.requireNonNull(tradingDate, "tradingDate");
      Objects.requireNonNull(weekMonday, "weekMonday");
    }
  }

  public record Membership(Key bucket, Instant minuteStart, MinuteKind kind) {
    public Membership {
      Objects.requireNonNull(bucket, "bucket");
      Objects.requireNonNull(minuteStart, "minuteStart");
      Objects.requireNonNull(kind, "kind");
    }
  }
}
