package com.melg.trading.app.marketdata;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_BUDGET_DENIED;
import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_PLAN_INVALID;

import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.DatasetStager;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.marketdata.MarketDataInputException;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint;
import com.melg.trading.marketdata.acquisition.AcquisitionLifecycle;
import com.melg.trading.marketdata.acquisition.AcquisitionRunner;
import com.melg.trading.marketdata.acquisition.CollectionOutcome;
import com.melg.trading.marketdata.acquisition.RawPageArchive;
import com.melg.trading.marketdata.acquisition.SingleContractPlanner;
import com.melg.trading.marketdata.acquisition.TradingDateBounds;
import com.melg.trading.marketdata.calendar.CalendarLoader;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import com.melg.trading.marketdata.governance.EntitlementGate;
import com.melg.trading.marketdata.governance.LicensedAccessGate;
import com.melg.trading.marketdata.governance.PurgeEvidence;
import com.melg.trading.marketdata.governance.RealDataReadiness;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Explicit local host entry point for the approved MNQZ6 acquisition. */
public final class TpM1Acquisition {
  private static final String SOURCE = "massive";
  private static final String TICKER = "MNQZ6";
  private static final Pattern UUID_PATTERN =
      Pattern.compile(
          "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
  private final MassiveHistoricalProvider provider;
  private final LicensedAccessGate entitlement;
  private final RealDataReadiness readiness;
  private final Function<MarketDataMetadata, DatasetStager> stagers;
  private final Path root;
  private final Clock clock;
  private final TpM1AcquisitionPolicy policy;

  public record Request(
      DatasetId datasetId,
      String account,
      Path calendarFile,
      String calendarDigest,
      List<LocalDate> tradingDates,
      Instant metadataAsOf,
      Instant deadline,
      int maxAttempts,
      String rightsReference,
      Path gapFillSnapshotDirectory) {
    public Request(
        DatasetId datasetId,
        String account,
        Path calendarFile,
        String calendarDigest,
        List<LocalDate> tradingDates,
        Instant metadataAsOf,
        Instant deadline,
        int maxAttempts,
        String rightsReference) {
      this(
          datasetId,
          account,
          calendarFile,
          calendarDigest,
          tradingDates,
          metadataAsOf,
          deadline,
          maxAttempts,
          rightsReference,
          null);
    }

    public Request {
      Objects.requireNonNull(datasetId);
      Objects.requireNonNull(account);
      Objects.requireNonNull(calendarFile);
      Objects.requireNonNull(calendarDigest);
      tradingDates = List.copyOf(tradingDates);
      Objects.requireNonNull(metadataAsOf);
      Objects.requireNonNull(deadline);
      if (maxAttempts < 3) throw new IllegalArgumentException("Approved attempt limit is too low");
      Objects.requireNonNull(rightsReference);
      if (rightsReference.isBlank()) {
        throw new IllegalArgumentException("rightsReference must not be blank");
      }
    }
  }

  public TpM1Acquisition(
      MassiveHistoricalProvider provider,
      EntitlementGate entitlement,
      Function<MarketDataMetadata, DatasetStager> stagers,
      Path acquisitionRoot,
      Clock clock) {
    this(
        provider,
        (LicensedAccessGate) entitlement,
        stagers,
        acquisitionRoot,
        clock,
        TpM1AcquisitionPolicy.STRICT);
  }

  public TpM1Acquisition(
      MassiveHistoricalProvider provider,
      LicensedAccessGate entitlement,
      Function<MarketDataMetadata, DatasetStager> stagers,
      Path acquisitionRoot,
      Clock clock,
      TpM1AcquisitionPolicy policy) {
    this.provider = Objects.requireNonNull(provider);
    this.entitlement = Objects.requireNonNull(entitlement);
    this.readiness = new RealDataReadiness(entitlement);
    this.stagers = Objects.requireNonNull(stagers);
    this.root = Objects.requireNonNull(acquisitionRoot);
    this.clock = Objects.requireNonNull(clock);
    this.policy = Objects.requireNonNull(policy);
  }

  /** A collection outcome plus the frozen plan when planning reached the acquisition runner. */
  public record Collected(CollectionOutcome outcome, AcquisitionPlan plan) {}

  public CollectionOutcome collect(Request request, PurgeEvidence purge) throws IOException {
    return collectWithPlan(request, purge).outcome();
  }

  /**
   * Collects and returns the frozen {@link AcquisitionPlan} alongside the outcome, so a
   * post-staging seam can verify lineage against the actual plan the runner used. The plan is null
   * when planning failed before the freeze.
   */
  public Collected collectWithPlan(Request request, PurgeEvidence purge) throws IOException {
    try {
      return collectAuthorized(request, purge);
    } catch (DataAccessDeniedException e) {
      return new Collected(
          new CollectionOutcome(
              AcquisitionLifecycle.AUTH_BLOCKED,
              "DATA_ACCESS_DENIED",
              "Acquisition entitlement denied",
              null,
              null,
              null,
              null,
              null),
          null);
    } catch (AcquisitionException e) {
      return new Collected(
          new CollectionOutcome(
              AcquisitionLifecycle.FAILED,
              e.category().name(),
              "Acquisition planning rejected",
              null,
              null,
              null,
              null,
              null),
          null);
    }
  }

  private Collected collectAuthorized(Request request, PurgeEvidence purge) throws IOException {
    if (!validRequest(request) || !validRoot(root)) {
      throw new AcquisitionException(MD_PLAN_INVALID, "Acquisition request rejected");
    }
    boolean poc = policy == TpM1AcquisitionPolicy.POC_UNLICENSED;
    if (!poc && request.gapFillSnapshotDirectory() != null) {
      throw new AcquisitionException(MD_PLAN_INVALID, "Gap-fill requires POC policy");
    }
    var store = storeScope(request);
    if (!poc) {
      readiness.require(store, purge, clock.instant());
    }
    YamlExchangeCalendar calendar;
    try {
      calendar = CalendarLoader.loadPinned(request.calendarFile(), request.calendarDigest());
    } catch (IOException | MarketDataInputException e) {
      return new Collected(
          new CollectionOutcome(
              AcquisitionLifecycle.FAILED,
              MD_PLAN_INVALID.name(),
              "Pinned calendar rejected",
              null,
              null,
              null,
              null,
              null),
          null);
    }
    var bounds = TradingDateBounds.resolve(calendar, request.tradingDates());
    if (bounds.endExclusive().isAfter(clock.instant())
        || request.metadataAsOf().isAfter(clock.instant())) {
      throw new AcquisitionException(MD_PLAN_INVALID, "Acquisition dates must be historical");
    }
    var download =
        new AccessScope(
            Operation.ACQUIRE,
            TICKER,
            SOURCE,
            request.account(),
            null,
            new PlannedRange(bounds.startInclusive(), bounds.endExclusive()));
    var datasetDownload =
        new AccessScope(
            Operation.ACQUIRE,
            TICKER,
            SOURCE,
            request.account(),
            request.datasetId().value(),
            null);
    Runnable authorized =
        poc
            ? () -> {}
            : () -> {
              Instant now = clock.instant();
              entitlement.requireLicensed(download, now);
              entitlement.requireLicensed(datasetDownload, now);
              readiness.require(store, purge, now);
            };
    authorized.run();
    int[] planningAttempts = {0};
    var contract =
        provider.resolveTpM1Contract(
            request.metadataAsOf(),
            request.deadline(),
            () -> {
              authorized.run();
              if (planningAttempts[0] >= request.maxAttempts()) {
                throw new AcquisitionException(MD_BUDGET_DENIED, "Planning attempt limit reached");
              }
              planningAttempts[0]++;
            });
    var plan =
        SingleContractPlanner.freeze(
            request.datasetId(),
            contract.candidate(),
            calendar,
            request.calendarDigest(),
            request.tradingDates(),
            request.metadataAsOf(),
            SOURCE,
            request.account(),
            request.rightsReference(),
            planningAttempts[0],
            request.maxAttempts());
    var runner =
        new AcquisitionRunner(
            (ignored, now) -> authorized.run(),
            provider,
            new RawPageArchive(root),
            new AcquisitionCheckpoint(root),
            stagers,
            root,
            request.deadline(),
            clock,
            poc ? request.gapFillSnapshotDirectory() : null);
    return new Collected(runner.collect(plan, request.datasetId()), plan);
  }

  static AccessScope storeScope(Request request) {
    return new AccessScope(
        Operation.STORE,
        request.datasetId().value(),
        SOURCE,
        request.account(),
        request.datasetId().value(),
        null);
  }

  private static boolean validRequest(Request request) {
    return !request.account().isBlank()
        && UUID_PATTERN.matcher(request.datasetId().value()).matches()
        && !request.tradingDates().isEmpty();
  }

  private static boolean validRoot(Path root) {
    if (!root.isAbsolute() || !root.normalize().equals(root)) return false;
    for (Path component = root; component != null; component = component.getParent()) {
      if (Files.isSymbolicLink(component)) return false;
    }
    return true;
  }
}
