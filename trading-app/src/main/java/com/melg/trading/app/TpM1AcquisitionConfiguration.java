package com.melg.trading.app;

import com.melg.trading.app.marketdata.ManifestRightsResolver;
import com.melg.trading.app.marketdata.RightsManifestLoader;
import com.melg.trading.app.marketdata.SnapshotAccess;
import com.melg.trading.app.marketdata.TimescaleAggregatePreparation;
import com.melg.trading.app.marketdata.TpM1AcquisitionComposition;
import com.melg.trading.app.marketdata.TpM1AcquisitionHost;
import com.melg.trading.app.marketdata.TpM1AggregateGeneration;
import com.melg.trading.app.marketdata.TpM1PublicationEvidence;
import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.core.marketdata.RevocationGate;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/** Exposes the host seam in every profile; only a TimescaleDB writer context enables it. */
@Configuration(proxyBeanMethods = false)
public class TpM1AcquisitionConfiguration {
  static final String TP_M1_PREFIX = "trading.tp-m1";
  public static final String RIGHTS_MANIFEST_PROPERTY = "trading.tp-m1.rights-manifest";
  static final List<String> TP_M1_KNOWN_KEYS = List.of("rights-manifest");

  @Bean
  TpM1AcquisitionHost tpM1AcquisitionHost(
      Environment environment,
      ObjectProvider<DataSource> source,
      ObjectProvider<DatabaseReadiness> readiness,
      ObjectProvider<TpM1AcquisitionComposition> composition,
      ObjectProvider<SnapshotAccess> access) {
    DataSource writerSource = source.getIfUnique();
    boolean writer =
        TradingProperties.TIMESCALEDB.equals(environment.getProperty("trading.profile"))
            && DatabaseProfileProperties.WRITER.equals(
                environment.getProperty("trading.database.role"))
            && writerSource != null;
    DatabaseReadiness writerReadiness = writer ? readiness.getIfUnique() : null;
    SnapshotAccess writerAccess = writer ? access.getIfUnique() : null;
    TpM1AcquisitionComposition hostComposition =
        writerReadiness != null && writerReadiness.writerRole() ? composition.getIfUnique() : null;
    TpM1AggregateGeneration generation = null;
    TpM1PublicationEvidence publication = null;
    if (hostComposition != null && writerAccess != null) {
      generation =
          new TpM1AggregateGeneration(
              new TimescaleAggregatePreparation(writerSource, writerReadiness, writerAccess));
      publication =
          new TpM1PublicationEvidence(
              writerSource,
              writerReadiness,
              hostComposition.revocationGate() == null
                  ? RevocationGate.NONE
                  : hostComposition.revocationGate(),
              hostComposition.acquisitionRoot(),
              hostComposition.clock(),
              rightsResolver(environment));
    }
    return new TpM1AcquisitionHost(hostComposition, generation, publication);
  }

  /**
   * The authoritative rights resolver for the writer composition. The manifest path is an
   * operator-supplied property ({@value #RIGHTS_MANIFEST_PROPERTY}); an unreadable or malformed
   * manifest fails the context loudly rather than publishing without rights evidence. With no
   * manifest configured the resolver fails closed — every reference resolves empty and the
   * validator rejects publication — so a generation can never self-attest its rights. Digest
   * pinning ({@link RightsManifestLoader#loadPinned}) is available for provenance but is not yet
   * wired here (REQ-M1LCG-007, Proposed). The manifest is loaded once when the writer host bean is
   * constructed, so edits require a process restart.
   */
  static Function<String, Optional<PublicationEvidence.Rights>> rightsResolver(
      Environment environment) {
    String manifestPath = environment.getProperty(RIGHTS_MANIFEST_PROPERTY);
    if (manifestPath == null || manifestPath.isBlank()) {
      return reference -> Optional.empty();
    }
    try {
      return new ManifestRightsResolver(RightsManifestLoader.load(Path.of(manifestPath)))::resolve;
    } catch (RuntimeException exception) {
      throw new IllegalStateException("Rights manifest could not be loaded", exception);
    }
  }
}
