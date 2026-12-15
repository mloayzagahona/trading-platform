package com.melg.trading.core;

/** Consumes market snapshots synchronously, in replay order. */
@FunctionalInterface
public interface MarketSnapshotListener {
  void onSnapshot(MarketSnapshot snapshot);
}
