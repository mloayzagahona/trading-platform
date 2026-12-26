package com.melg.trading.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.marketdata.SnapshotAccess;
import com.melg.trading.app.marketdata.SnapshotComposition;
import com.melg.trading.app.marketdata.TimescaleSnapshotRepository;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;

class TimescaleReplayCompositionTest {
  private static final String DATASET_ID = "11111111-1111-1111-1111-111111111111";
  private static final String PROFILE = "tp-m1";
  private static final String CONTRACT = "MNQ-SYNTHETIC";
  private static final String START = "2026-01-15T14:30:00Z";
  private static final String END = "2026-01-15T14:32:00Z";
  private static final String CONTENT_DIGEST = "a".repeat(64);
  private static final String M1_LOGICAL_DIGEST = "c".repeat(64);

  @Test
  void productionCompositionAuthorizesOnlyPinnedDatasetAndProfileScope() {
    TimescaleReplayProperties properties = properties();
    SnapshotComposition composition = TimescaleReplayInstall.composition(properties);
    SnapshotAccess access =
        new SnapshotAccess(
            composition.datasetScopes(),
            composition.profileScopes(),
            composition.gate(),
            composition.clock());

    AccessScope dataset = access.requireDataset(Operation.REPLAY, new DatasetId(DATASET_ID));
    assertEquals(Operation.REPLAY, dataset.operation());
    assertEquals(DATASET_ID, dataset.datasetId());
    assertEquals(PROFILE, dataset.inputReference());
    assertEquals("synthetic-source", dataset.source());
    assertEquals("synthetic-account", dataset.account());
    assertNull(dataset.plannedRange());

    assertThrows(
        DataAccessDeniedException.class,
        () ->
            access.requireDataset(
                Operation.REPLAY, new DatasetId("22222222-2222-2222-2222-222222222222")));

    AccessScope profile = access.requireProfile(PROFILE);
    assertEquals(Operation.REPLAY, profile.operation());
    assertEquals(PROFILE, profile.inputReference());
    assertNull(profile.datasetId());
    assertEquals(
        new PlannedRange(Instant.parse(START), Instant.parse(END)), profile.plannedRange());

    assertThrows(DataAccessDeniedException.class, () -> access.requireProfile("other-profile"));
  }

  @Test
  void semanticConfigurationIncludesPinnedIdentityAndSnapshotDigests() {
    TimescaleReplayProperties properties = properties();
    SnapshotMetadata metadata = metadata(PROFILE, CONTENT_DIGEST, M1_LOGICAL_DIGEST);

    String semantic = TimescaleReplayRunner.semanticConfiguration(properties, metadata);

    assertTrue(semantic.contains("datasetId=" + DATASET_ID), semantic);
    assertTrue(semantic.contains("profileId=" + PROFILE), semantic);
    assertTrue(semantic.contains("snapshot.contentDigest=" + CONTENT_DIGEST), semantic);
    assertTrue(semantic.contains("snapshot.m1LogicalDigest=" + M1_LOGICAL_DIGEST), semantic);
    assertEquals(semantic, TimescaleReplayRunner.semanticConfiguration(properties(), metadata));
    assertFalse(semantic.contains("results"));
  }

  @Test
  void missingTrustedCompositionFailsClosed() {
    SnapshotComposition failClosed = SnapshotComposition.failClosed();
    SnapshotAccess access =
        new SnapshotAccess(
            failClosed.datasetScopes(),
            failClosed.profileScopes(),
            failClosed.gate(),
            failClosed.clock());
    DatasetId pinned = new DatasetId(DATASET_ID);

    assertThrows(
        DataAccessDeniedException.class, () -> access.requireDataset(Operation.REPLAY, pinned));

    PGSimpleDataSource source =
        new PGSimpleDataSource() {
          @Override
          public Connection getConnection() throws SQLException {
            throw new AssertionError("must not connect");
          }

          @Override
          public Connection getConnection(String user, String password) throws SQLException {
            throw new AssertionError("must not connect");
          }
        };
    TimescaleSnapshotRepository repository = new TimescaleSnapshotRepository(source, access);

    SnapshotException failure =
        assertThrows(SnapshotException.class, () -> repository.open(pinned));
    assertEquals("DATA_ACCESS_DENIED", failure.category());
  }

  private static TimescaleReplayProperties properties() {
    Path fixture = Path.of("..", "data", "synthetic", "valid-session");
    return new TimescaleReplayProperties(
        DATASET_ID,
        PROFILE,
        CONTRACT,
        START,
        END,
        List.of("1m", "15m", "1h", "4h", "1d"),
        "results",
        fixture.resolve("instruments.yaml").toString(),
        fixture.resolve("calendar.yaml").toString(),
        "2026-01",
        "synthetic-source",
        "synthetic-account");
  }

  private static SnapshotMetadata metadata(
      String profile, String contentDigest, String m1LogicalDigest) {
    return new SnapshotMetadata(
        profile,
        new DatasetId(DATASET_ID),
        "source",
        "2026.01",
        null,
        "rights",
        "synthetic-source",
        "synthetic-account",
        null,
        null,
        contentDigest,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        "b".repeat(64),
        null,
        null,
        null,
        null,
        null,
        m1LogicalDigest,
        new CoverageAssessment(1, 1, 0, 0, 0, 0L),
        List.of(
            new MarketDataMetadata.ContractTick(
                "MNQ", "NQ", CONTRACT, CONTRACT, new BigDecimal("0.25"))),
        List.of(
            new SnapshotMetadata.CalendarInfo(
                "MNQ", "2026-01", "b".repeat(64), "America/New_York")),
        List.of(),
        List.of(),
        List.of(),
        List.of());
  }
}
