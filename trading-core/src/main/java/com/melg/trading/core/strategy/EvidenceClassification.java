package com.melg.trading.core.strategy;

/** Strategy-side classification of an evidence capability at a watermark. */
public enum EvidenceClassification {
  INSUFFICIENT_HISTORY,
  NO_MATCH,
  MATCH
}
