package com.melg.trading.app.marketdata;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_ARCHIVE_INVALID;
import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_DEADLINE;
import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_PLAN_INVALID;

import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DataAccessGate;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.marketdata.MarketDataInputException;
import com.melg.trading.marketdata.acquisition.AcquisitionLifecycle;
import com.melg.trading.marketdata.acquisition.CollectionOutcome;
import com.melg.trading.marketdata.acquisition.TradingDateBounds;
import com.melg.trading.marketdata.calendar.CalendarLoader;
import com.melg.trading.marketdata.calendar.YamlExchangeCalendar;
import com.melg.trading.marketdata.governance.EntitlementGate;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import com.melg.trading.marketdata.governance.LicensedAccessGate;
import com.melg.trading.marketdata.governance.PurgeEvidence;
import com.melg.trading.marketdata.governance.RealDataReadiness;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.util.regex.Pattern;

/**
 * Fail-closed host boundary for {@link TpM1AcquisitionComposition}. Validates collaborators,
 * credentials, request inputs, roots, governance evidence, the pinned calendar, and date bounds
 * before constructing a provider or invoking {@link TpM1Acquisition}; every failure is returned as
 * a sanitized outcome. After staging reports STAGED, the aggregate-parity seam attaches the
 * seven-frame parity digest or fails closed under {@code AGGREGATE_PARITY_INVALID}; the publication
 * seam then publishes through the writer composition or fails closed under {@code
 * PUBLICATION_INVALID}, so an un-published STAGED outcome can never escape silently.
 */
public final class TpM1AcquisitionHost {
  private static final String SOURCE = "massive";
  private static final String TICKER = "MNQZ6";
  private static final String API_KEY_ENV = "MASSIVE_API_KEY";
  private static final String DB_PASSWORD_ENV = "MARKET_DATA_DB_PASSWORD";
  private static final Pattern UUID_PATTERN =
      Pattern.compile(
          "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
  private final TpM1AcquisitionComposition composition;
  private final TpM1AggregateParitySeam aggregateParity;
  private final TpM1PublicationEvidence publication;

  /**
   * Accepts an absent composition and fails closed when {@link #collect} is invoked. The aggregate
   * generator may be absent (non-writer wiring); STAGED outcomes then fail closed at the parity
   * seam instead of escaping silently without an aggregate parity digest.
   */
  public TpM1AcquisitionHost(
      TpM1AcquisitionComposition composition, TpM1AggregateGeneration generation) {
    this(composition, generation, null);
  }

  /**
   * Accepts an absent publication seam; STAGED outcomes carrying a parity digest then fail closed
   * under {@code PUBLICATION_INVALID} instead of escaping silently without publication.
   */
  public TpM1AcquisitionHost(
      TpM1AcquisitionComposition composition,
      TpM1AggregateGeneration generation,
      TpM1PublicationEvidence publication) {
    this.composition = composition;
    this.aggregateParity = new TpM1AggregateParitySeam(generation);
    this.publication = publication;
  }

  public CollectionOutcome collect(TpM1Acquisition.Request request, PurgeEvidence purge) {
    try {
      return collectChecked(request, purge);
    } catch (DataAccessDeniedException e) {
      return denied();
    } catch (AcquisitionException e) {
      return failed(e.category().name(), "Acquisition planning rejected");
    } catch (MarketDataInputException e) {
      return failed(MD_PLAN_INVALID.name(), "Market data input rejected");
    } catch (UncheckedIOException e) {
      return failed(MD_ARCHIVE_INVALID.name(), "Acquisition archive unavailable");
    } catch (IOException e) {
      return failed(MD_ARCHIVE_INVALID.name(), "Acquisition archive unavailable");
    }
  }

  private CollectionOutcome collectChecked(TpM1Acquisition.Request request, PurgeEvidence purge)
      throws IOException {
    if (!complete(composition)) return denied();
    TpM1AcquisitionPolicy policy = composition.policy();
    boolean poc = policy == TpM1AcquisitionPolicy.POC_UNLICENSED;
    if (!poc && composition.revocationGate() == RevocationGate.NONE) return denied();
    String apiKey = apiKey(composition.environment());
    if (apiKey == null) return denied();
    Instant now = composition.clock().instant();
    if (request == null
        || !validRequest(request, now)
        || !validRoot(composition.acquisitionRoot())
        || !validRoot(composition.pacingDirectory())) {
      return failed(MD_PLAN_INVALID.name(), "Acquisition request rejected");
    }
    if (!poc && request.gapFillSnapshotDirectory() != null) {
      return failed(MD_PLAN_INVALID.name(), "Gap-fill requires POC policy");
    }
    if (!poc) {
      var store = TpM1Acquisition.storeScope(request);
      RealDataReadiness.requirePurge(store.datasetId(), purge, now);
    }
    if (!Files.isRegularFile(request.calendarFile())) {
      return failed(MD_PLAN_INVALID.name(), "Pinned calendar rejected");
    }
    YamlExchangeCalendar calendar;
    try {
      calendar = CalendarLoader.loadPinned(request.calendarFile(), request.calendarDigest());
    } catch (IOException | MarketDataInputException e) {
      return failed(MD_PLAN_INVALID.name(), "Pinned calendar rejected");
    }
    var bounds = TradingDateBounds.resolve(calendar, request.tradingDates());
    if (bounds.endExclusive().isAfter(now)) {
      return failed(MD_PLAN_INVALID.name(), "Acquisition dates must be historical");
    }
    LicensedAccessGate licensedGate;
    DataAccessGate storeGate;
    if (poc) {
      licensedGate = (scope, decision) -> {};
      storeGate = (scope, decision) -> {};
    } else {
      EntitlementGate gate =
          new EntitlementGate(
              scope ->
                  composition.originVerifier().verify(scope) == Origin.LICENSED
                      ? Origin.LICENSED
                      : Origin.UNKNOWN,
              composition.entitlementLookup(),
              composition.revocationGate());
      var store = TpM1Acquisition.storeScope(request);
      RealDataReadiness readiness = new RealDataReadiness(gate);
      AccessScope download =
          new AccessScope(
              Operation.ACQUIRE,
              TICKER,
              SOURCE,
              request.account(),
              null,
              new PlannedRange(bounds.startInclusive(), bounds.endExclusive()));
      AccessScope datasetDownload =
          new AccessScope(
              Operation.ACQUIRE,
              TICKER,
              SOURCE,
              request.account(),
              request.datasetId().value(),
              null);
      Instant decision = composition.clock().instant();
      readiness.require(store, purge, decision);
      gate.requireLicensed(download, decision);
      gate.requireLicensed(datasetDownload, decision);
      licensedGate = gate;
      storeGate = gate;
    }
    if (!request.deadline().isAfter(composition.clock().instant())) {
      return new CollectionOutcome(
          AcquisitionLifecycle.DEADLINE,
          MD_DEADLINE.name(),
          "Collection deadline reached",
          null,
          null,
          null,
          null,
          null);
    }
    var provider = composition.providerFactory().create(apiKey, composition.pacingDirectory());
    if (provider == null) return failed(MD_PLAN_INVALID.name(), "Acquisition provider unavailable");
    var acquisition =
        new TpM1Acquisition(
            provider,
            licensedGate,
            metadata ->
                composition.stagerFactory().create(metadata, storeGate, composition.clock()),
            composition.acquisitionRoot(),
            composition.clock(),
            policy);
    var collected = acquisition.collectWithPlan(request, purge);
    CollectionOutcome result = collected.outcome();
    if ("DATA_ACCESS_DENIED".equals(result.category())) return denied();
    CollectionOutcome sanitized = TpM1StagingOutcome.sanitized(result);
    if (sanitized.state() != AcquisitionLifecycle.STAGED) return sanitized;
    CollectionOutcome parity = aggregateParity.applyStaged(request, sanitized);
    if (parity.state() != AcquisitionLifecycle.STAGED) return parity;
    return publication == null
        ? TpM1PublicationEvidence.publicationFailed(parity)
        : publication.applyStaged(request, parity, collected.plan());
  }

  private static boolean complete(TpM1AcquisitionComposition composition) {
    if (composition == null
        || composition.policy() == null
        || composition.acquisitionRoot() == null
        || composition.pacingDirectory() == null
        || composition.stagerFactory() == null
        || composition.clock() == null
        || composition.providerFactory() == null
        || composition.environment() == null) {
      return false;
    }
    if (composition.policy() == TpM1AcquisitionPolicy.POC_UNLICENSED) {
      return true;
    }
    return composition.originVerifier() != null
        && composition.entitlementLookup() != null
        && composition.revocationGate() != null;
  }

  private static String apiKey(TpM1AcquisitionComposition.Environment environment) {
    String key = environment.get(API_KEY_ENV);
    if (key == null || key.isBlank()) return null;
    String password = environment.get(DB_PASSWORD_ENV);
    if (password == null || password.isBlank()) return null;
    return key;
  }

  private static boolean validRequest(TpM1Acquisition.Request request, Instant now) {
    return !request.account().isBlank()
        && isUuid(request.datasetId().value())
        && !request.calendarFile().toString().isBlank()
        && !request.calendarDigest().isBlank()
        && !request.tradingDates().isEmpty()
        && !request.metadataAsOf().isAfter(now)
        && request.deadline().isAfter(now);
  }

  private static boolean isUuid(String value) {
    return value != null && UUID_PATTERN.matcher(value).matches();
  }

  private static boolean validRoot(Path path) {
    if (path.toString().isBlank()) return false;
    Path absolute = path.toAbsolutePath();
    for (Path component = absolute; component != null; component = component.getParent()) {
      if (Files.isSymbolicLink(component)) return false;
    }
    Path existing = absolute;
    while (existing != null && !Files.exists(existing, LinkOption.NOFOLLOW_LINKS)) {
      existing = existing.getParent();
    }
    return existing != null
        && Files.isDirectory(existing, LinkOption.NOFOLLOW_LINKS)
        && Files.isWritable(existing)
        && Files.isExecutable(existing);
  }

  private static CollectionOutcome denied() {
    return new CollectionOutcome(
        AcquisitionLifecycle.AUTH_BLOCKED,
        "DATA_ACCESS_DENIED",
        "Acquisition entitlement denied",
        null,
        null,
        null,
        null,
        null);
  }

  private static CollectionOutcome failed(String category, String reason) {
    return new CollectionOutcome(
        AcquisitionLifecycle.FAILED, category, reason, null, null, null, null, null);
  }
}
