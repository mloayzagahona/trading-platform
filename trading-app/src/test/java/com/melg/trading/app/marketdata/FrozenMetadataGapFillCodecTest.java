package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.marketdata.dataset.CanonicalM1;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Pins the frozen-metadata gap-fill lineage round-trip between the stager writer ({@code
 * TimescaleM1Stager.frozenMetadataJson}) and the parity-seam reader ({@code
 * AggregateFrozenPayloads.metadataFromFrozen}).
 *
 * <p>Regression: the 2026-12-25 G2 licensed run failed every gap-filled dataset with {@code
 * MD_AGGREGATE_INVALID: frozen M1 digest mismatch} — the reader rebuilt {@code MarketDataMetadata}
 * through the seven-argument constructor, dropping the {@code gapFill} block the writer emits and
 * {@code CanonicalM1.metadataDigest} includes. The aggregate-parity seam recomputes the canonical
 * digest from the decoded metadata, so a dropped lineage made parity unreachable for gap-filled
 * datasets. {@code frozenMetadataJson} is a private pure function reached in production only
 * through container-backed transaction flows; invoking it reflectively keeps this pin hermetic and
 * unit-fast (same technique as {@code CoverageAssessmentCodecCompatTest}).
 */
class FrozenMetadataGapFillCodecTest {

  private static final String SOURCE = "gap-fill-codec";
  private static final Instant START = Instant.parse("2026-10-29T22:00:00Z");
  private static final Instant END = Instant.parse("2026-11-30T22:00:00Z");

  @Test
  void gapFillLineageSurvivesFrozenRoundTripAndDigest() throws Exception {
    MarketDataMetadata.GapFill gapFill = gapFill();
    MarketDataMetadata metadata = metadata(gapFill);

    String frozen = frozenMetadataJson(metadata);
    assertTrue(
        JsonMapper.builder().build().readTree(frozen).has("gapFill"),
        "the stager writer must emit the gap-fill lineage block");

    MarketDataMetadata decoded = AggregateFrozenPayloads.metadataFromFrozen(frozen);

    assertAll(
        () -> assertEquals(gapFill, decoded.gapFill(), "decoded lineage must equal the original"),
        () ->
            assertEquals(
                CanonicalM1.metadataDigest(metadata),
                CanonicalM1.metadataDigest(decoded),
                "canonical metadata digest must round-trip through the frozen payload"));
  }

  @Test
  void absentGapFillKeyDecodesToNullLineage() throws Exception {
    MarketDataMetadata metadata = metadata(null);

    String frozen = frozenMetadataJson(metadata);
    assertTrue(
        !JsonMapper.builder().build().readTree(frozen).has("gapFill"),
        "a gap-fill-free writer must not emit the lineage block");

    MarketDataMetadata decoded = AggregateFrozenPayloads.metadataFromFrozen(frozen);

    assertAll(
        () -> assertNull(decoded.gapFill(), "absent lineage must decode to null, not fabricate"),
        () ->
            assertEquals(
                CanonicalM1.metadataDigest(metadata),
                CanonicalM1.metadataDigest(decoded),
                "canonical metadata digest must round-trip without lineage"));
  }

  private static String frozenMetadataJson(MarketDataMetadata metadata) throws Exception {
    TimescaleM1Stager stager = codecStager(metadata);
    Method writer = TimescaleM1Stager.class.getDeclaredMethod("frozenMetadataJson");
    writer.setAccessible(true);
    return (String) writer.invoke(stager);
  }

  /** Builds a stager whose collaborators are never touched: the codec functions are pure. */
  private static TimescaleM1Stager codecStager(MarketDataMetadata metadata) {
    DataSource untouched =
        (DataSource)
            Proxy.newProxyInstance(
                DataSource.class.getClassLoader(),
                new Class<?>[] {DataSource.class},
                (proxy, method, args) -> {
                  throw new UnsupportedOperationException("codec pin must not touch a DB");
                });
    return new TimescaleM1Stager(
        metadata, untouched, (scope, now) -> {}, new DatabaseReadiness(untouched, "writer-role"));
  }

  private static MarketDataMetadata metadata(MarketDataMetadata.GapFill gapFill) {
    return new MarketDataMetadata(
        SOURCE,
        List.of(
            new MarketDataMetadata.ContractTick(
                "MNQ", "XCME", "MNQZ6", "MNQZ6", new BigDecimal("0.25"))),
        List.of(new MarketDataMetadata.CoverageWindow("MNQZ6", START, END)),
        new MarketDataMetadata.ScheduleVersion("CME-MNQ-2026-12-21", START, END),
        List.of(),
        Map.of(),
        new MarketDataMetadata.Rights(
            "MASSIVE-TOS-2026-11-24/2026-11-03", "massive", "codec-account"),
        gapFill);
  }

  private static MarketDataMetadata.GapFill gapFill() {
    return new MarketDataMetadata.GapFill(
        "certified-generation-merge",
        "databento",
        "mnqz6-m1-2026-10-30_2026-11-databento-fill",
        "databento.bars",
        "MNQZ6",
        "44919234",
        "a".repeat(64),
        "b".repeat(64),
        180,
        Map.of("raw/bars.dbn.zst", "c".repeat(64)),
        List.of(
            new MarketDataMetadata.GapFill.CoveredRange(
                Instant.parse("2026-11-11T14:30:00Z"), Instant.parse("2026-11-11T16:30:00Z"))),
        180,
        "primary",
        "MASSIVE-TOS-2026-11-24/2026-11-03");
  }
}
