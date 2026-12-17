package com.melg.trading.backtesting.reporting;

import com.melg.trading.core.strategy.Direction;
import java.time.Instant;

/** Rejected intention with stage and stable reason. */
public record RejectedSignalRow(
    Instant watermark,
    String profileId,
    String contractId,
    String intentId,
    Direction direction,
    String stage,
    String reason,
    String riskDecisionId) {}
