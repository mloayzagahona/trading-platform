package com.melg.trading.strategies.jadecap;

import static com.melg.trading.strategies.jadecap.JadeCapProfileConfig.PROFILE_ID;

import com.melg.trading.core.analysis.CapabilityId;
import com.melg.trading.core.analysis.EvidenceResult;
import com.melg.trading.core.strategy.Direction;
import com.melg.trading.core.strategy.EvidenceClassification;
import com.melg.trading.core.strategy.StrategyEvidenceObservation;
import com.melg.trading.core.strategy.StrategyInput;
import com.melg.trading.core.strategy.TradeIntent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/** A closed-H1 formation and its causal location evidence, independent of trade state. */
record JadeCapSetup(EvidenceResult formation, Optional<EvidenceResult> location) {
  static Optional<JadeCapSetup> observe(
      StrategyInput input, String contractId, CapabilityId outside, CapabilityId location) {
    return evidence(input, contractId, outside)
        .map(formation ->
            new JadeCapSetup(
                formation,
                evidence(input, contractId, location)
                    .filter(item -> Objects.equals(item.parentId(), formation.parentId()))));
  }

  String id() {
    return formation.parentId();
  }

  String locationRejection() {
    return formation.attributes().getOrDefault("location", "LOCATION_EVIDENCE_UNAVAILABLE");
  }

  List<String> evidenceIds() {
    return evidence().map(EvidenceResult::evidenceId).toList();
  }

  JadeCapEntry entry(BigDecimal tick) {
    return JadeCapEntry.from(
        Direction.valueOf(formation.direction()),
        formation.sourceBars().getLast(),
        new BigDecimal(location.orElseThrow().attributes().get("eq")),
        tick);
  }

  TradeIntent intent(
      JadeCapProfileConfig config, JadeCapEntry prices, Instant now, Instant expiry) {
    return new TradeIntent(
        id() + ":entry",
        PROFILE_ID,
        config.contractId(),
        prices.direction(),
        "RESTING_LIMIT",
        prices.limit(),
        prices.stop(),
        prices.targetFrom(prices.limit()),
        config.quantity(),
        now,
        expiry,
        id(),
        evidenceIds());
  }

  List<StrategyEvidenceObservation> observations() {
    return evidence()
        .map(item ->
            new StrategyEvidenceObservation(
                item.capabilityId(),
                EvidenceClassification.MATCH,
                item.evidenceId(),
                item.availableAt(),
                item.sourceBars(),
                item.parentId(),
                item.generationId(),
                item.validUntil()))
        .toList();
  }

  private Stream<EvidenceResult> evidence() {
    return Stream.concat(Stream.of(formation), location.stream());
  }

  private static Optional<EvidenceResult> evidence(
      StrategyInput input, String contractId, CapabilityId capability) {
    return input.evidence().stream()
        .filter(item -> item.capabilityId().equals(capability))
        .filter(item ->
            item.watermark().equals(input.snapshot().watermark())
                && !item.availableAt().isAfter(input.snapshot().publishedAt()))
        .filter(item ->
            !item.sourceBars().isEmpty()
                && contractId.equals(item.sourceBars().getLast().contractId())
                && item.sourceBars().getLast().end().equals(input.snapshot().watermark()))
        .findFirst();
  }
}
