package com.melg.trading.app;

import javax.sql.DataSource;

/** Factory for the data source used by the selected database profile. */
@FunctionalInterface
interface DatabaseDataSourceFactory {
  DataSource create(DatabaseProfileProperties properties);
}
