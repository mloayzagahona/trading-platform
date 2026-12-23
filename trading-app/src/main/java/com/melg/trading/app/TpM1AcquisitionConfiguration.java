package com.melg.trading.app;

import com.melg.trading.app.marketdata.SnapshotAccess;
import com.melg.trading.app.marketdata.TimescaleAggregatePreparation;
import com.melg.trading.app.marketdata.TpM1AcquisitionComposition;
import com.melg.trading.app.marketdata.TpM1AcquisitionHost;
import com.melg.trading.app.marketdata.TpM1AggregateGeneration;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/** Exposes the host seam in every profile; only a TimescaleDB writer context enables it. */
@Configuration(proxyBeanMethods = false)
public class TpM1AcquisitionConfiguration {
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
    TpM1AggregateGeneration generation = null;
    if (writerReadiness != null && writerReadiness.writerRole() && writerAccess != null) {
      generation =
          new TpM1AggregateGeneration(
              new TimescaleAggregatePreparation(writerSource, writerReadiness, writerAccess));
    }
    return new TpM1AcquisitionHost(
        writerReadiness != null && writerReadiness.writerRole() ? composition.getIfUnique() : null,
        generation);
  }
}
