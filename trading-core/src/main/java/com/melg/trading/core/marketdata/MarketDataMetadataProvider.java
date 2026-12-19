package com.melg.trading.core.marketdata;

import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.DiscoveryQuery;
import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.ScheduleQuery;

/** Consumer-specific port for dated contract discovery and product schedule resolution. */
public interface MarketDataMetadataProvider {

  RawPage discover(DiscoveryQuery query);

  RawPage schedules(ScheduleQuery query);

  default RawPage discover(DiscoveryQuery query, Runnable beforeAttempt) {
    beforeAttempt.run();
    return discover(query);
  }

  default RawPage schedules(ScheduleQuery query, Runnable beforeAttempt) {
    beforeAttempt.run();
    return schedules(query);
  }
}
