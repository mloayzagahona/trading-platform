package com.melg.trading.core.strategy;

/** Protective requests a strategy may issue; they are not competing entries. */
public enum ProtectiveAction {
  CANCEL_ENTRY,
  EXIT_POSITION
}
