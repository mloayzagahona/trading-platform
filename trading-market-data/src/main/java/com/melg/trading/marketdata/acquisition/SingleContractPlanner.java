package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_PLAN_INVALID;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

/** Freezes an explicit cohort without the four-product D3 common-window policy. */
public final class SingleContractPlanner {
  private SingleContractPlanner() {}

  public static AcquisitionPlan freeze(
      DatasetId datasetId,
      ContractCandidate contract,
      YamlExchangeCalendar calendar,
      String calendarDigest,
      Collection<LocalDate> selectedDates,
      Instant asOf,
      String source,
      String account,
      String rightsReference,
      int planningAttempts,
      int attemptLimit) {
    var dates = selectedDates.stream().distinct().sorted().toList();
    var bounds = TradingDateBounds.resolve(calendar, dates);
    var range = new PlannedRange(bounds.startInclusive(), bounds.endExclusive());
    if (contract.currency() == null || !calendarDigest.matches("[0-9a-f]{64}")) {
      throw new AcquisitionException(MD_PLAN_INVALID, "Unverified contract, calendar, or range");
    }
    var schedule =
        new ScheduleDocument.Schedule(
            contract.root(),
            calendar.version(),
            calendarDigest,
            calendar.sessions().stream()
                .filter(session -> dates.contains(session.tradingDay()))
                .toList());
    var sessions = ScheduleRules.openSessions(schedule, range);
    if (!range.equals(ScheduleRules.contractRange(contract, sessions, range))) {
      throw new AcquisitionException(MD_PLAN_INVALID, "Contract does not cover the approved dates");
    }
    int pages = ScheduleRules.pageBudget(List.of(contract), List.of(schedule), range);
    int budget = Math.addExact(planningAttempts, Math.multiplyExact(pages, 2));
    if (budget > attemptLimit) {
      throw new AcquisitionException(
          MD_PLAN_INVALID, "Approved attempt limit cannot cover the plan");
    }
    String fingerprint =
        AcquisitionPlanner.fingerprint(
            List.of(
                "single-contract-v1",
                datasetId.value(),
                source,
                account,
                rightsReference,
                asOf,
                contract,
                calendar.version(),
                calendarDigest,
                sessions));
    return new AcquisitionPlan(
        "plan-" + fingerprint.substring(0, 16),
        asOf,
        range.startInclusive(),
        range.endExclusive(),
        Duration.ZERO,
        range,
        range,
        List.of(contract),
        calendar.version(),
        calendarDigest,
        budget,
        fingerprint,
        source,
        account,
        sessions,
        planningAttempts,
        rightsReference);
  }
}
