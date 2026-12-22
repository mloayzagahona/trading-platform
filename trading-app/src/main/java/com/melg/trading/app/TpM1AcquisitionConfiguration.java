package com.melg.trading.app;

import com.melg.trading.app.marketdata.TpM1AcquisitionComposition;
import com.melg.trading.app.marketdata.TpM1AcquisitionHost;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Exposes the host-supplied acquisition composition seam in every profile. */
@Configuration(proxyBeanMethods = false)
public class TpM1AcquisitionConfiguration {
  @Bean
  TpM1AcquisitionHost tpM1AcquisitionHost(ObjectProvider<TpM1AcquisitionComposition> composition) {
    return new TpM1AcquisitionHost(composition.getIfUnique());
  }
}
