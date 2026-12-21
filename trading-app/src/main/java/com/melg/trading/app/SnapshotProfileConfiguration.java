package com.melg.trading.app;

import com.melg.trading.app.marketdata.DatabaseRevocationAccess;
import com.melg.trading.app.marketdata.SnapshotAccess;
import com.melg.trading.app.marketdata.SnapshotComposition;
import com.melg.trading.app.marketdata.TimescaleAggregatePreparation;
import com.melg.trading.app.marketdata.TimescaleRollPreparation;
import com.melg.trading.app.marketdata.TimescaleSnapshotPublisher;
import com.melg.trading.app.marketdata.TimescaleSnapshotRepository;
import com.melg.trading.core.marketdata.RevocationCoordinator;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.core.marketdata.SnapshotPublisher;
import com.melg.trading.core.marketdata.SnapshotRepository;
import com.melg.trading.marketdata.acquisition.D4LineageVerifier;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Composes D4 snapshot adapters for the selected TimescaleDB operational role. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "trading.profile", havingValue = TradingProperties.TIMESCALEDB)
class SnapshotProfileConfiguration {
  @Bean
  SnapshotAccess snapshotAccess(ObjectProvider<SnapshotComposition> composition) {
    SnapshotComposition resolved = composition.getIfAvailable(SnapshotComposition::failClosed);
    return new SnapshotAccess(
        resolved.datasetScopes(), resolved.profileScopes(), resolved.gate(), resolved.clock());
  }

  @Bean
  RevocationGate revocationGate(
      DataSource source, ObjectProvider<SnapshotComposition> composition) {
    SnapshotComposition resolved = composition.getIfAvailable(SnapshotComposition::failClosed);
    var database = new DatabaseRevocationAccess(source);
    return new RevocationCoordinator(Clock.systemUTC(), database, resolved.gate(), database);
  }

  @Bean
  @ConditionalOnProperty(
      name = "trading.database.role",
      havingValue = DatabaseProfileProperties.READER)
  SnapshotRepository snapshotRepository(
      DataSource source, SnapshotAccess access, RevocationGate revocations) {
    return new TimescaleSnapshotRepository(source, access, revocations);
  }

  @Bean
  @ConditionalOnProperty(
      name = "trading.database.role",
      havingValue = DatabaseProfileProperties.WRITER)
  TimescaleAggregatePreparation snapshotAggregatePreparation(
      DataSource source, DatabaseReadiness readiness, SnapshotAccess access) {
    return new TimescaleAggregatePreparation(source, readiness, access);
  }

  @Bean
  @ConditionalOnProperty(
      name = "trading.database.role",
      havingValue = DatabaseProfileProperties.WRITER)
  TimescaleRollPreparation snapshotRollPreparation(
      DataSource source, DatabaseReadiness readiness, SnapshotAccess access) {
    return new TimescaleRollPreparation(source, readiness, access);
  }

  @Bean
  @ConditionalOnProperty(
      name = "trading.database.role",
      havingValue = DatabaseProfileProperties.WRITER)
  SnapshotPublisher snapshotPublisher(
      DataSource source,
      DatabaseReadiness readiness,
      SnapshotAccess access,
      RevocationGate revocations,
      ObjectProvider<SnapshotComposition> composition) {
    SnapshotComposition resolved = composition.getIfAvailable(SnapshotComposition::failClosed);
    return new TimescaleSnapshotPublisher(
        source,
        readiness,
        access,
        resolved.trustedPlans(),
        new D4LineageVerifier(resolved.acquisitionRoot(), revocations),
        resolved.rightsLookup(),
        resolved.clock());
  }
}
