package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.DataAccessGate;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.core.marketdata.StagingResult;
import com.melg.trading.core.marketdata.StagingResult.Status;
import com.melg.trading.marketdata.dataset.CanonicalM1;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import com.melg.trading.marketdata.governance.OriginRevocationGate;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.postgresql.ds.PGSimpleDataSource;

class TimescaleM1StagerAccessTest {
  private static final Instant NOW = Instant.parse("2026-12-18T14:30:00Z");
  private static final Instant END = Instant.parse("2026-12-18T14:33:00Z");
  private static final String CONTRACT = "ESM1";
  private static final String VALID_ID = "aaaa0000-0000-0000-0000-000000000001";
  private static final String NON_UUID_ID = "not-a-uuid";
  private static final String WRITER = "market_data_writer";

  @TempDir Path base;

  @Test
  void stageAuthorizesStoreScopeWithMetadataRightsAndInjectedClock() {
    MarketDataMetadata metadata = metadata("rights-ref-1", "massive", "acct-1");
    Path artifact = base.resolve("zero-row");
    CanonicalM1.write(artifact, List.<MinuteBar>of().stream(), metadata);
    AtomicReference<AccessScope> capturedScope = new AtomicReference<>();
    AtomicReference<Instant> capturedInstant = new AtomicReference<>();
    OriginRevocationGate delegate =
        new OriginRevocationGate(scope -> Origin.UNKNOWN, RevocationGate.NONE);
    DataAccessGate gate =
        (scope, now) -> {
          capturedScope.set(scope);
          capturedInstant.set(now);
          delegate.require(scope, now);
        };
    Clock fixed = Clock.fixed(NOW, ZoneOffset.UTC);
    TimescaleM1Stager stager =
        new TimescaleM1Stager(
            metadata,
            new PGSimpleDataSource(),
            gate,
            new DatabaseReadiness(new PGSimpleDataSource(), WRITER),
            fixed);

    StagingResult result = stager.stage(new DatasetId(VALID_ID), artifact);

    assertEquals(Status.REJECTED, result.status(), () -> String.valueOf(result));
    assertEquals("DATA_ACCESS_DENIED", result.category());
    AccessScope scope = capturedScope.get();
    assertEquals(AccessScope.Operation.STORE, scope.operation());
    assertEquals("massive", scope.source());
    assertEquals("acct-1", scope.account());
    assertEquals(NOW, capturedInstant.get());
  }

  @Test
  void nonUuidOrAbbreviatedDatasetIdRejectedBeforeArtifactOrGateOnStageAndReconcile() {
    AtomicInteger gateCalls = new AtomicInteger();
    OriginRevocationGate gate =
        new OriginRevocationGate(
            scope -> {
              gateCalls.incrementAndGet();
              return Origin.LICENSED;
            },
            RevocationGate.NONE);
    TimescaleM1Stager stager =
        new TimescaleM1Stager(
            metadata("rights-ref-1", "massive", "acct-1"),
            new PGSimpleDataSource(),
            gate,
            new DatabaseReadiness(new PGSimpleDataSource(), WRITER),
            Clock.fixed(NOW, ZoneOffset.UTC));
    Path missing = base.resolve("missing-artifact");

    for (String value : List.of(NON_UUID_ID, "1-1-1-1-1")) {
      DatasetId id = new DatasetId(value);
      StagingResult staged = stager.stage(id, missing);
      assertEquals(Status.REJECTED, staged.status(), () -> String.valueOf(staged));
      assertEquals("M1_INPUT_INVALID", staged.category());

      StagingResult reconciled = stager.reconcile(id, missing);
      assertEquals(Status.REJECTED, reconciled.status(), () -> String.valueOf(reconciled));
      assertEquals("M1_INPUT_INVALID", reconciled.category());
    }
    for (StagingResult result :
        List.of(stager.stage(null, missing), stager.reconcile(null, missing))) {
      assertEquals(Status.REJECTED, result.status(), () -> String.valueOf(result));
      assertEquals("M1_INPUT_INVALID", result.category());
    }
    assertEquals(0, gateCalls.get());
  }

  @Test
  void metadataRightsMismatchRejectedWithoutCallingGate() {
    MarketDataMetadata written = metadata("rights-ref-1", "massive", "acct-1");
    Path artifact = base.resolve("zero-row");
    CanonicalM1.write(artifact, List.<MinuteBar>of().stream(), written);
    AtomicInteger gateCalls = new AtomicInteger();
    OriginRevocationGate gate =
        new OriginRevocationGate(
            scope -> {
              gateCalls.incrementAndGet();
              return Origin.LICENSED;
            },
            RevocationGate.NONE);
    TimescaleM1Stager stager =
        new TimescaleM1Stager(
            metadata("rights-ref-1", "massive", "acct-2"),
            new PGSimpleDataSource(),
            gate,
            new DatabaseReadiness(new PGSimpleDataSource(), WRITER),
            Clock.fixed(NOW, ZoneOffset.UTC));

    StagingResult result = stager.stage(new DatasetId(VALID_ID), artifact);

    assertEquals(Status.REJECTED, result.status(), () -> String.valueOf(result));
    assertEquals("M1_ARTIFACT_INVALID", result.category());

    StagingResult reconciled = stager.reconcile(new DatasetId(VALID_ID), artifact);
    assertEquals(Status.REJECTED, reconciled.status(), () -> String.valueOf(reconciled));
    assertEquals("M1_ARTIFACT_INVALID", reconciled.category());
    assertEquals(0, gateCalls.get());
  }

  private static MarketDataMetadata metadata(
      String rightsReference, String rightsSource, String rightsAccount) {
    return new MarketDataMetadata(
        "synthetic-source",
        List.of(
            new MarketDataMetadata.ContractTick(
                "ES", "CME", "ES", CONTRACT, new BigDecimal("0.25"))),
        List.of(new MarketDataMetadata.CoverageWindow(CONTRACT, NOW, END)),
        new MarketDataMetadata.ScheduleVersion("2026.12", NOW, END),
        List.of(
            new MarketDataMetadata.NoTradeEvidence(
                CONTRACT,
                NOW,
                MarketDataMetadata.NoTradeEvidence.Kind.SCHEDULED_CLOSURE,
                "session close"),
            new MarketDataMetadata.NoTradeEvidence(
                CONTRACT,
                NOW.plusSeconds(60),
                MarketDataMetadata.NoTradeEvidence.Kind.NO_TRADE,
                "proven no trade"),
            new MarketDataMetadata.NoTradeEvidence(
                CONTRACT,
                NOW.plusSeconds(120),
                MarketDataMetadata.NoTradeEvidence.Kind.SCHEDULED_CLOSURE,
                "session close")),
        Map.of("rawEvidence", "sha256-of-raw-fixture"),
        new MarketDataMetadata.Rights(rightsReference, rightsSource, rightsAccount));
  }
}
