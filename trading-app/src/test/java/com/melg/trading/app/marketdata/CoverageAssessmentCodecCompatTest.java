package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Pins codec compatibility across the documented-halt generation boundary (master spec §4.5: prior
 * immutable generations stay readable). A pre-halt frozen payload carries exactly the five legacy
 * keys {@code expected, observed, verifiedNoTrade, scheduledClosure, unknown}; both tolerant
 * decoders must default the absent {@code documentedHalt} to zero, and re-encoding must write all
 * six keys.
 *
 * <p>{@code AggregateFrozenPayloads.coverageFromJson} is package-private and called directly.
 * {@code TimescaleM1Stager.readCoverage}/{@code coverageJson} are private pure functions reached in
 * production only through container-backed transaction flows; invoking them reflectively keeps this
 * pin hermetic and unit-fast. Restaging a tampered generation instead would pin re-stage
 * byte-identity, which legitimately differs once the encoder embeds the sixth key — the wrong thing
 * to pin for reader tolerance.
 */
class CoverageAssessmentCodecCompatTest {

  /** Shape emitted by the pre-halt encoders; values partition {@code expected} exactly. */
  private static final String LEGACY_FIVE_KEY_COVERAGE =
      """
      {"expected":7,"observed":3,"verifiedNoTrade":2,"scheduledClosure":1,"unknown":1}\
      """;

  @Test
  void legacyFiveKeyCoveragePayloadDecodesWithZeroHaltMinutes() throws Exception {
    TimescaleM1Stager stager = codecStager();
    CoverageAssessment stagerDecoded = readCoverageViaStager(stager, LEGACY_FIVE_KEY_COVERAGE);

    assertAll(
        () -> assertLegacyPreserved(stagerDecoded),
        () ->
            assertLegacyPreserved(
                AggregateFrozenPayloads.coverageFromJson(LEGACY_FIVE_KEY_COVERAGE)));

    // Round-trip forward compatibility: re-encoding the decoded legacy assessment emits six keys.
    String reEncoded = coverageJsonViaStager(stager, stagerDecoded);
    JsonNode node = JsonMapper.builder().build().readTree(reEncoded);
    assertEquals(6, node.size());
    assertEquals(0L, node.path("documentedHalt").asLong());
    assertEquals(7L, node.path("expected").asLong());
    assertEquals(3L, node.path("observed").asLong());
    assertEquals(2L, node.path("verifiedNoTrade").asLong());
    assertEquals(1L, node.path("scheduledClosure").asLong());
    assertEquals(1L, node.path("unknown").asLong());
  }

  private static void assertLegacyPreserved(CoverageAssessment coverage) {
    assertNotNull(coverage, "legacy five-key payload must decode, not drop to null");
    assertEquals(7L, coverage.expectedTradingMinutes());
    assertEquals(3L, coverage.observedMinutes());
    assertEquals(2L, coverage.verifiedNoTradeMinutes());
    assertEquals(1L, coverage.scheduledClosureMinutes());
    assertEquals(1L, coverage.unknownMinutes());
    assertEquals(0L, coverage.documentedHaltMinutes());
  }

  private static CoverageAssessment readCoverageViaStager(TimescaleM1Stager stager, String json)
      throws Exception {
    Method decoder = TimescaleM1Stager.class.getDeclaredMethod("readCoverage", String.class);
    decoder.setAccessible(true);
    return (CoverageAssessment) decoder.invoke(stager, json);
  }

  private static String coverageJsonViaStager(TimescaleM1Stager stager, CoverageAssessment coverage)
      throws Exception {
    Method encoder =
        TimescaleM1Stager.class.getDeclaredMethod("coverageJson", CoverageAssessment.class);
    encoder.setAccessible(true);
    return (String) encoder.invoke(stager, coverage);
  }

  /** Builds a stager whose collaborators are never touched: the codec functions are pure. */
  private static TimescaleM1Stager codecStager() {
    DataSource untouched =
        (DataSource)
            Proxy.newProxyInstance(
                DataSource.class.getClassLoader(),
                new Class<?>[] {DataSource.class},
                (proxy, method, args) -> {
                  throw new UnsupportedOperationException("codec compat pin must not touch a DB");
                });
    Instant start = Instant.parse("2026-12-18T14:30:00Z");
    Instant end = Instant.parse("2026-12-18T14:33:00Z");
    MarketDataMetadata metadata =
        new MarketDataMetadata(
            "codec-compat-source",
            List.of(
                new MarketDataMetadata.ContractTick(
                    "ES", "CME", "ES", "ESM1", new BigDecimal("0.25"))),
            List.of(new MarketDataMetadata.CoverageWindow("ESM1", start, end)),
            new MarketDataMetadata.ScheduleVersion("2026.12", start, end),
            List.of(),
            Map.of(),
            new MarketDataMetadata.Rights("codec-compat", "synthetic", "synthetic-account"));
    return new TimescaleM1Stager(
        metadata, untouched, (scope, now) -> {}, new DatabaseReadiness(untouched, "writer-role"));
  }
}
