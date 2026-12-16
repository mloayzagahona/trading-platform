package com.melg.trading.marketdata.aggregation;

import com.melg.trading.core.BarAggregation;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.Timeframe;
import com.melg.trading.marketdata.MarketDataInputException;
import com.melg.trading.marketdata.calendar.CalendarSession;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Calendar-driven aggregation stage. Bucket boundaries are derived solely from the calendar session
 * grid and restart at scheduled reopens, so a process restart cannot shift them. A bucket cut short
 * by a scheduled break is published at the break with the truncated flag; a cropped first aggregate
 * (warm-up rows unavailable) is withheld while base bars keep publishing; a forming bucket at
 * end-of-file is never finalized.
 */
public final class SessionBarAggregator implements BarAggregation {
  private final ReplayRange range;
  private final YamlExchangeCalendar calendar;
  private final String sourceFile;
  private final Map<Timeframe, BucketGrid> grids = new EnumMap<>(Timeframe.class);
  private final Map<BucketSpec, Forming> forming = new HashMap<>();
  private Instant lastMinute;

  public SessionBarAggregator(
      YamlExchangeCalendar calendar, Collection<Timeframe> timeframes, ReplayRange range) {
    this(calendar, timeframes, range, Path.of("<unknown CSV>"));
  }

  public SessionBarAggregator(
      YamlExchangeCalendar calendar,
      Collection<Timeframe> timeframes,
      ReplayRange range,
      Path sourceFile) {
    this.calendar = Objects.requireNonNull(calendar, "calendar");
    this.range = Objects.requireNonNull(range, "range");
    this.sourceFile = Objects.requireNonNull(sourceFile, "sourceFile").toString();
    Objects.requireNonNull(timeframes, "timeframes");
    for (Timeframe timeframe : timeframes) {
      if (timeframe != Timeframe.MINUTE_1) {
        grids.put(timeframe, BucketGrid.forTimeframe(calendar, timeframe));
      }
    }
  }

  @Override
  public List<CandleBar> accept(CandleBar baseBar) {
    Objects.requireNonNull(baseBar, "baseBar");
    if (baseBar.timeframe() != Timeframe.MINUTE_1) {
      throw new IllegalArgumentException("Aggregation accepts base 1m bars only: " + baseBar);
    }
    Instant minute = baseBar.end().minusSeconds(60);
    if (!minute.equals(baseBar.start())
        || minute.getEpochSecond() % 60 != 0
        || minute.getNano() != 0) {
      throw new IllegalArgumentException("Base bar must cover one aligned minute: " + baseBar);
    }
    CalendarSession session =
        calendar
            .sessionFor(minute)
            .orElseThrow(
                () -> new IllegalArgumentException("Unexpected trading minute: " + minute));
    requireChronologicalAndContiguous(minute);
    if (lastMinute == null) {
      requireNoMissingLeadingMinutes(minute);
    }
    // A bucket whose scheduled close was skipped outside the range cannot be completed.
    forming.keySet().removeIf(bucket -> bucket.lastMinute().isBefore(minute));
    List<CandleBar> closed = new ArrayList<>();
    boolean baseBarInRange = isWithinRange(baseBar.end());
    if (baseBarInRange) {
      closed.add(baseBar);
    }
    for (BucketGrid grid : grids.values()) {
      BucketSpec spec = grid.bucketFor(session.tradingDay(), minute);
      accumulate(closed, baseBarInRange, spec, minute, baseBar);
    }
    lastMinute = minute;
    return List.copyOf(closed);
  }

  /**
   * The first observed minute may not skip scheduled minutes that fall inside the run range: a
   * minute that closes after {@code start} and at or before {@code end} must have a row.
   */
  private void requireNoMissingLeadingMinutes(Instant firstMinute) {
    if (!firstMinute.isAfter(range.start())) {
      return;
    }
    for (Instant candidate = range.start();
        candidate.isBefore(firstMinute);
        candidate = candidate.plusSeconds(60)) {
      if (calendar.isTradingMinute(candidate)) {
        throw missingMinute(candidate);
      }
    }
  }

  private void requireChronologicalAndContiguous(Instant minute) {
    if (lastMinute == null) {
      return;
    }
    if (!minute.isAfter(lastMinute)) {
      throw new IllegalArgumentException("Trading minute is out of order: " + minute);
    }
    for (Instant candidate = lastMinute.plusSeconds(60);
        candidate.isBefore(minute);
        candidate = candidate.plusSeconds(60)) {
      if (calendar.isTradingMinute(candidate) && isWithinRunRange(candidate)) {
        throw missingMinute(candidate);
      }
    }
  }

  private boolean isWithinRunRange(Instant minute) {
    return !minute.isBefore(range.start()) && !minute.plusSeconds(60).isAfter(range.end());
  }

  private MarketDataInputException missingMinute(Instant minute) {
    return new MarketDataInputException(
        sourceFile, null, "Missing scheduled minute in run range: " + minute);
  }

  private void accumulate(
      List<CandleBar> closed,
      boolean baseBarInRange,
      BucketSpec spec,
      Instant minute,
      CandleBar baseBar) {
    Forming state = forming.computeIfAbsent(spec, Forming::new);
    state.accumulate(baseBar);
    if (minute.equals(spec.lastMinute())) {
      forming.remove(spec);
      if (baseBarInRange && state.observedCount == spec.expectedCount()) {
        closed.add(state.toBar(baseBar));
      }
    }
  }

  private boolean isWithinRange(Instant close) {
    return close.isAfter(range.start()) && !close.isAfter(range.end());
  }

  /**
   * End-of-stream completeness: every scheduled minute whose bar would close inside the run range
   * but after the last observed minute must have a row. Pre-{@code start} warm-up minutes are not
   * required, so the check never runs before {@code start}.
   */
  @Override
  public void finish() {
    Instant firstRequired = range.start();
    if (lastMinute != null && lastMinute.plusSeconds(60).isAfter(range.start())) {
      firstRequired = lastMinute.plusSeconds(60);
    }
    for (Instant candidate = firstRequired;
        candidate.isBefore(range.end());
        candidate = candidate.plusSeconds(60)) {
      if (calendar.isTradingMinute(candidate)) {
        throw missingMinute(candidate);
      }
    }
  }

  /** Mutable OHLCV accumulation for one bucket of one timeframe. */
  private static final class Forming {
    private final BucketSpec spec;
    private BigDecimal open;
    private BigDecimal high;
    private BigDecimal low;
    private BigDecimal close;
    private long volume;
    private int observedCount;
    private Instant availableAt;

    private Forming(BucketSpec spec) {
      this.spec = spec;
    }

    private void accumulate(CandleBar bar) {
      if (open == null) {
        open = bar.open();
        high = bar.high();
        low = bar.low();
        availableAt = bar.availableAt();
      } else {
        high = high.max(bar.high());
        low = low.min(bar.low());
        if (bar.availableAt().isAfter(availableAt)) {
          availableAt = bar.availableAt();
        }
      }
      close = bar.close();
      volume += bar.volume();
      observedCount++;
    }

    private CandleBar toBar(CandleBar trigger) {
      return new CandleBar(
          trigger.contractId(),
          spec.timeframe(),
          spec.firstMinute(),
          spec.closeAt(),
          availableAt,
          trigger.sourceSequence(),
          open,
          high,
          low,
          close,
          volume,
          spec.truncated());
    }
  }
}
