package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.*;
import static java.time.ZoneOffset.UTC;

import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionException.Category;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.DataAccessGate;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.DiscoveryQuery;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.ScheduleQuery;
import com.melg.trading.core.marketdata.MarketDataMetadataProvider;
import com.melg.trading.core.marketdata.RawPage;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Freezes the common four-product window before any minute request can be made. */
public final class AcquisitionPlanner {
  private static final List<String> ROOTS = List.of("NQ", "ES", "YM", "GC");
  private static final Duration EMBARGO = Duration.ofHours(8).plusMinutes(15);
  private static final int MAX_PLANNING_ATTEMPTS = 16;
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private final DataAccessGate gate;
  private final Clock clock;
  private final Instant deadline;
  private final String source;
  private final String account;
  private final String rightsReference;
  private final YamlExchangeCalendar calendar;

  public AcquisitionPlanner(
      DataAccessGate gate,
      Clock clock,
      Instant deadline,
      String source,
      String account,
      String rightsReference,
      YamlExchangeCalendar calendar) {
    this.gate = gate;
    this.clock = clock;
    this.deadline = deadline;
    this.source = source;
    this.account = account;
    this.rightsReference = rightsReference;
    this.calendar = Objects.requireNonNull(calendar, "calendar");
  }

  public AcquisitionPlan freeze(
      Instant asOf, Duration warmup, MarketDataMetadataProvider provider) {
    if (warmup == null || warmup.isNegative()) {
      throw new AcquisitionException(MD_PLAN_INVALID, "Warmup must be nonnegative");
    }
    Instant cutoff = asOf.minus(EMBARGO);
    Instant searchStart = cutoff.atOffset(UTC).minusMonths(2).minusWeeks(1).toInstant();
    var scope =
        new AccessScope(
            AccessScope.Operation.ACQUIRE,
            "freeze-" + asOf,
            source,
            account,
            null,
            new PlannedRange(searchStart, cutoff));
    gate.require(scope, clock.instant());
    int[] planningAttempts = {0};
    Runnable beforeAttempt =
        () -> {
          gate.require(scope, clock.instant());
          if (planningAttempts[0] >= MAX_PLANNING_ATTEMPTS) {
            throw new AcquisitionException(MD_BUDGET_DENIED, "Planning attempt budget exhausted");
          }
          planningAttempts[0]++;
        };
    RawPage discovery =
        provider.discover(new DiscoveryQuery(source, ROOTS, asOf, deadline), beforeAttempt);
    List<ScheduleDocument.Schedule> schedules = new ArrayList<>(ROOTS.size());
    for (String root : ROOTS) {
      schedules.add(
          ScheduleDocument.parse(
              root,
              read(
                  provider.schedules(
                      new ScheduleQuery(source, List.of(root), searchStart, cutoff, deadline),
                      beforeAttempt))));
    }
    ScheduleDocument.Window frozen = ScheduleRules.window(schedules, searchStart, cutoff);
    PlannedRange actual = calendarWindow(frozen);
    String approvedHash = fingerprint(calendar.sessions());
    var approvedSchedules =
        schedules.stream()
            .map(schedule ->
                new ScheduleDocument.Schedule(
                    schedule.root(), calendar.version(), approvedHash, calendar.sessions()))
            .toList();
    var approved = approvedSchedules.getFirst();
    var schedulesByRoot =
        approvedSchedules.stream()
            .collect(Collectors.toMap(ScheduleDocument.Schedule::root, Function.identity()));
    List<ContractCandidate> candidates =
        candidates(read(discovery)).stream()
            .filter(candidate ->
                ScheduleRules.contractRange(
                        candidate, schedulesByRoot.get(candidate.root()), actual)
                    != null)
            .toList();
    if (candidates.stream().map(ContractCandidate::root).distinct().count() != ROOTS.size()) {
      throw new AcquisitionException(
          MD_METADATA_UNKNOWN, "A requested root has no dated contract in the frozen window");
    }
    for (var schedule : approvedSchedules) {
      ScheduleRules.requireCandidateCoverage(schedule, candidates, actual);
    }
    Instant start = actual.startInclusive();
    Instant end = actual.endExclusive();
    Instant requestedStart =
        TradingDateBounds.firstOpenOnOrAfter(calendar, frozen.startTradingDate().minusMonths(2));
    if (!requestedStart.isBefore(cutoff)) {
      throw new AcquisitionException(MD_SCHEDULE_UNKNOWN, "Calendar lookback has no coverage");
    }
    int providerPages = ScheduleRules.pageBudget(candidates, schedules, actual);
    var productSessions = new TreeMap<String, List<AcquisitionPlan.OpenSession>>();
    for (var schedule : approvedSchedules) {
      productSessions.put(schedule.root(), ScheduleRules.openSessions(schedule, actual));
    }
    String fingerprint =
        fingerprint(
            List.of(
                source,
                account,
                rightsReference,
                start.toString(),
                end.toString(),
                candidates,
                approved.version(),
                approved.hash(),
                productSessions));
    int pages =
        Math.max(providerPages, ScheduleRules.pageBudget(candidates, approvedSchedules, actual));
    int budget = Math.addExact(planningAttempts[0], Math.multiplyExact(pages, 2));
    return new AcquisitionPlan(
        "plan-" + fingerprint.substring(0, 16),
        asOf,
        start,
        end,
        warmup,
        new PlannedRange(requestedStart, cutoff),
        actual,
        candidates,
        approved.version(),
        approved.hash(),
        budget,
        fingerprint,
        source,
        account,
        productSessions.get(approved.root()),
        planningAttempts[0],
        productSessions,
        rightsReference);
  }

  private PlannedRange calendarWindow(ScheduleDocument.Window frozen) {
    List<LocalDate> dates =
        frozen.startTradingDate().equals(frozen.endTradingDate())
            ? List.of(frozen.startTradingDate())
            : List.of(frozen.startTradingDate(), frozen.endTradingDate());
    TradingDateBounds.Result resolved = TradingDateBounds.resolve(calendar, dates);
    if (!resolved.startInclusive().equals(frozen.range().startInclusive())
        || !resolved.endExclusive().equals(frozen.range().endExclusive())) {
      throw new AcquisitionException(
          MD_SCHEDULE_UNKNOWN, "Provider schedule window does not match the approved calendar");
    }
    return frozen.range();
  }

  private static List<ContractCandidate> candidates(JsonNode response) {
    var candidates = new ArrayList<ContractCandidate>();
    var ids = new HashSet<String>();
    var roots = new HashSet<String>();
    for (JsonNode node : array(response, "contracts", MD_METADATA_UNKNOWN)) {
      if (node.path("spread").asBoolean(false)) {
        continue;
      }
      try {
        String root = text(node, "root", MD_METADATA_UNKNOWN);
        String id = text(node, "contractId", MD_METADATA_UNKNOWN);
        if (!ROOTS.contains(root) || !ids.add(id)) {
          throw new AcquisitionException(
              MD_METADATA_UNKNOWN, "Unexpected root or duplicate contract ID");
        }
        List<LocalDate> dates = new ArrayList<>();
        for (JsonNode date : array(node, "tradeDates", MD_METADATA_UNKNOWN)) {
          dates.add(LocalDate.parse(date.asText("")));
        }
        String currency = text(node, "currency", MD_METADATA_UNKNOWN);
        if (!"USD".equals(currency)) {
          throw new AcquisitionException(MD_METADATA_UNKNOWN, "Unsupported contract currency");
        }
        BigDecimal tick = new BigDecimal(text(node, "tickSize", MD_METADATA_UNKNOWN));
        BigDecimal multiplier = new BigDecimal(text(node, "multiplier", MD_METADATA_UNKNOWN));
        if (dates.isEmpty() || tick.signum() <= 0 || multiplier.signum() <= 0) {
          throw new AcquisitionException(
              MD_METADATA_UNKNOWN, "Missing trade dates or invalid tick size or multiplier");
        }
        roots.add(root);
        candidates.add(
            new ContractCandidate(
                root,
                text(node, "venue", MD_METADATA_UNKNOWN),
                id,
                text(node, "ticker", MD_METADATA_UNKNOWN),
                LocalDate.parse(text(node, "expiry", MD_METADATA_UNKNOWN)),
                tick,
                List.copyOf(dates),
                currency,
                multiplier));
      } catch (DateTimeException | NumberFormatException e) {
        throw new AcquisitionException(
            MD_METADATA_UNKNOWN, "Invalid contract date, tick size, or multiplier");
      }
    }
    if (roots.size() != ROOTS.size()) {
      throw new AcquisitionException(
          MD_METADATA_UNKNOWN, "Missing outright candidates for a requested root");
    }
    return List.copyOf(candidates);
  }

  private static JsonNode read(RawPage page) {
    if (page.status() != RawPage.Status.OK) {
      throw new AcquisitionException(MD_RESPONSE_INVALID, "Unexpected response status");
    }
    try {
      return JSON.readTree(page.body());
    } catch (JacksonException e) {
      throw new AcquisitionException(MD_RESPONSE_INVALID, "Invalid response JSON");
    }
  }

  static String text(JsonNode node, String field, Category category) {
    JsonNode value = node.path(field);
    if (!value.isString() || value.asText().isBlank()) {
      throw new AcquisitionException(category, "Missing or invalid field: " + field);
    }
    return value.asText();
  }

  static JsonNode array(JsonNode node, String field, Category category) {
    JsonNode value = node.path(field);
    if (!value.isArray()) {
      throw new AcquisitionException(category, "Missing or invalid array: " + field);
    }
    return value;
  }

  static String fingerprint(List<?> fields) {
    try {
      return HexFormat.of()
          .formatHex(MessageDigest.getInstance("SHA-256").digest(JSON.writeValueAsBytes(fields)));
    } catch (NoSuchAlgorithmException e) {
      throw new AssertionError(e);
    }
  }
}
