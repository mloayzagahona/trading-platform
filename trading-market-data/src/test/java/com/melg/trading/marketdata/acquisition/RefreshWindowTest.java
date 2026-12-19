package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.marketdata.acquisition.AcquisitionRunnerTest.START;
import static com.melg.trading.marketdata.acquisition.AcquisitionRunnerTest.plan;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class RefreshWindowTest {
  @Test
  void computesDeterministicRanges() {
    var day = Duration.ofDays(1);
    var start = START.plus(day);
    var previousEnd = START.plus(day.multipliedBy(8));
    var nextEnd = previousEnd.plus(day);
    var previous = plan("plan-1", "fp-1", START, previousEnd);
    var next = plan("plan-2", "fp-2", start, nextEnd);
    var overlap = day.multipliedBy(3);
    var window = RefreshWindow.forPlan(next, previous, overlap);
    assertEquals(window, RefreshWindow.forPlan(next, previous, overlap));
    assertEquals(
        List.of(
            new PlannedRange(start, start.plus(overlap)), new PlannedRange(previousEnd, nextEnd)),
        window.refetchRanges());
    assertEquals(List.of(new PlannedRange(start.plus(overlap), previousEnd)), window.reuseRanges());
  }

  @Test
  void nonOverlappingPreviousCoverageIsNeverReused() {
    var previous = plan("plan-1", "fp-1", START, START.plusSeconds(60));
    var next = plan("plan-2", "fp-2", START.plusSeconds(60), START.plusSeconds(120));
    var result = RefreshWindow.forPlan(next, previous, Duration.ofDays(3));
    assertEquals(List.of(next.actualCoverage()), result.refetchRanges());
    assertEquals(List.of(), result.reuseRanges());
  }
}
