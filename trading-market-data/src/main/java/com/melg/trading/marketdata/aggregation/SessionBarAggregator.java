package com.melg.trading.marketdata.aggregation;

import com.melg.trading.core.BarAggregation;
import com.melg.trading.core.CandleBar;
import com.melg.trading.core.ReplayRange;
import com.melg.trading.core.Timeframe;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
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
  private final Map<Timeframe, BucketGrid> grids = new EnumMap<>(Timeframe.class);
  private final Map<Timeframe, Forming> forming = new EnumMap<>(Timeframe.class);
  private Instant firstObservedMinute;
  private Instant lastMinute;

  public SessionBarAggregator(
      YamlExchangeCalendar calendar, Collection<Timeframe> timeframes, ReplayRange range) {
    this.calendar = Objects.requireNonNull(calendar, "calendar");
    this.range = Objects.requireNonNull(range, "range");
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
    if (!calendar.isTradingMinute(minute)) {
      throw new IllegalArgumentException("Unexpected trading minute: " + minute);
    }
    requireChronologicalAndContiguous(minute);
    if (firstObservedMinute == null) {
      requireNoMissingLeadingMinutes(minute);
      firstObservedMinute = minute;
    }
    List<CandleBar> closed = new ArrayList<>();
    boolean baseBarInRange = isWithinRange(baseBar.end());
    if (baseBarInRange) {
      closed.add(baseBar);
    }
    grids.forEach(
        (timeframe, grid) -> accumulate(closed, baseBarInRange, timeframe, grid, minute, baseBar));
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
        throw new IllegalArgumentException("Missing scheduled minute in run range: " + candidate);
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
        throw new IllegalArgumentException("Missing scheduled minute in run range: " + candidate);
      }
    }
  }

  private boolean isWithinRunRange(Instant minute) {
    return !minute.isBefore(range.start()) && !minute.plusSeconds(60).isAfter(range.end());
  }

  private void accumulate(
      List<CandleBar> closed,
      boolean baseBarInRange,
      Timeframe timeframe,
      BucketGrid grid,
      Instant minute,
      CandleBar baseBar) {
    BucketSpec spec = grid.bucketFor(minute);
    Forming state = forming.get(timeframe);
    if (state != null && !state.spec.equals(spec)) {
      // The previous bucket's last scheduled minute was skipped across a break outside the run
      // range: its aggregate is cropped. Withhold it and restart accumulation for this bucket.
      forming.remove(timeframe);
      state = null;
    }
    if (state == null) {
      state = new Forming(spec);
      forming.put(timeframe, state);
    }
    state.accumulate(baseBar);
    if (minute.equals(spec.lastMinute())) {
      forming.remove(timeframe);
      boolean fullyObserved = !spec.firstMinute().isBefore(firstObservedMinute);
      if (baseBarInRange && fullyObserved) {
        closed.add(state.toBar(timeframe, baseBar));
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
        throw new IllegalArgumentException("Missing scheduled minute in run range: " + candidate);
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

    private Forming(BucketSpec spec) {
      this.spec = spec;
    }

    private void accumulate(CandleBar bar) {
      if (open == null) {
        open = bar.open();
        high = bar.high();
        low = bar.low();
        close = bar.close();
      } else {
        high = high.max(bar.high());
        low = low.min(bar.low());
        close = bar.close();
      }
      volume += bar.volume();
    }

    private CandleBar toBar(Timeframe timeframe, CandleBar trigger) {
      return new CandleBar(
          trigger.contractId(),
          timeframe,
          spec.firstMinute(),
          spec.closeAt(),
          trigger.availableAt(),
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
