package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.DatasetStager;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.marketdata.governance.EntitlementGate;
import com.melg.trading.marketdata.governance.EntitlementLookup;
import com.melg.trading.marketdata.governance.InputOriginVerifier;
import java.nio.file.Path;
import java.time.Clock;

/**
 * Host-supplied collaborators for the production acquisition composition. Absent or incomplete
 * instances are accepted here and fail closed at the host boundary; the nine-argument canonical
 * constructor is the host/test provider-injection seam.
 *
 * <p>Hosts that share one Massive account must use the same {@code pacingDirectory} so all requests
 * count against one durable budget.
 */
public record TpM1AcquisitionComposition(
    Path acquisitionRoot,
    Path pacingDirectory,
    InputOriginVerifier originVerifier,
    EntitlementLookup entitlementLookup,
    RevocationGate revocationGate,
    StagerFactory stagerFactory,
    Clock clock,
    ProviderFactory providerFactory,
    Environment environment) {

  /** Production composition seam with the fixed Massive origin and process environment. */
  public TpM1AcquisitionComposition(
      Path acquisitionRoot,
      Path pacingDirectory,
      InputOriginVerifier originVerifier,
      EntitlementLookup entitlementLookup,
      RevocationGate revocationGate,
      StagerFactory stagerFactory,
      Clock clock) {
    this(
        acquisitionRoot,
        pacingDirectory,
        originVerifier,
        entitlementLookup,
        revocationGate,
        stagerFactory,
        clock,
        (apiKey, directory) -> new MassiveHistoricalProvider(apiKey, directory, clock),
        System::getenv);
  }

  /** Creates the side-effecting provider only after host preflight succeeds. */
  @FunctionalInterface
  public interface ProviderFactory {
    MassiveHistoricalProvider create(String apiKey, Path pacingDirectory);
  }

  /** Creates the staging adapter with the licensed gate and host clock when staging occurs. */
  @FunctionalInterface
  public interface StagerFactory {
    DatasetStager create(MarketDataMetadata metadata, EntitlementGate gate, Clock clock);
  }

  /** Reads approved environment credentials without exposing them in diagnostics. */
  @FunctionalInterface
  public interface Environment {
    String get(String name);
  }
}
