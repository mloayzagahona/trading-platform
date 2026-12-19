package com.melg.trading.core.marketdata;

import com.melg.trading.core.marketdata.HistoricalMarketDataProvider.MinuteQuery;

/** Consumer-specific port for fetching ordered one-minute pages. */
public interface MarketDataPageProvider {

  RawPage fetch(MinuteQuery query);

  default RawPage fetch(MinuteQuery query, Runnable beforeAttempt) {
    beforeAttempt.run();
    return fetch(query);
  }
}
