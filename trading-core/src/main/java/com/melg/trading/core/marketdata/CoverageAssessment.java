package com.melg.trading.core.marketdata;

/**
 * Strict classification of every declared minute as observed, no-trade, closure, documented halt,
 * or unknown.
 */
public record CoverageAssessment(
    long expectedTradingMinutes,
    long observedMinutes,
    long verifiedNoTradeMinutes,
    long scheduledClosureMinutes,
    long unknownMinutes,
    long documentedHaltMinutes) {}
