package com.melg.trading.app;

import com.melg.trading.app.marketdata.TpM1AcquisitionComposition;
import com.melg.trading.app.marketdata.TpM1AcquisitionHost;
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
      ObjectProvider<TpM1AcquisitionComposition> composition) {
    boolean writer =
        TradingProperties.TIMESCALEDB.equals(environment.getProperty("trading.profile"))
            && DatabaseProfileProperties.WRITER.equals(
                environment.getProperty("trading.database.role"))
            && source.getIfUnique() != null;
    DatabaseReadiness writerReadiness = writer ? readiness.getIfUnique() : null;
    return new TpM1AcquisitionHost(
        writerReadiness != null && writerReadiness.writerRole() ? composition.getIfUnique() : null);
  }
}
