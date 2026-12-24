package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.AccessScope.Operation;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.AcquisitionPlan.ContractCandidate;
import com.melg.trading.core.marketdata.AcquisitionPlan.OpenSession;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.CalendarDefinition.Day;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.core.marketdata.RawPage;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.core.marketdata.RollPolicy;
import com.melg.trading.core.marketdata.RollPolicy.Candidate;
import com.melg.trading.core.marketdata.RollPolicy.CutoffKind;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.core.marketdata.StagingResult;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint;
import com.melg.trading.marketdata.acquisition.AcquisitionLifecycle;
import com.melg.trading.marketdata.acquisition.AcquisitionRunner;
import com.melg.trading.marketdata.acquisition.CollectionOutcome;
import com.melg.trading.marketdata.acquisition.D4LineageVerifier;
import com.melg.trading.marketdata.acquisition.RawPageArchive;
import com.melg.trading.marketdata.governance.EntitlementEvidence;
import com.melg.trading.marketdata.governance.EntitlementGate;
import com.melg.trading.marketdata.governance.EntitlementLookup;
import com.melg.trading.marketdata.governance.InputOriginVerifier.Origin;
import com.melg.trading.marketdata.governance.PurgeEvidence;
import com.melg.trading.marketdata.governance.PurgeEvidence.LocationResult;
import com.melg.trading.marketdata.governance.PurgeEvidence.Outcome;
import com.melg.trading.marketdata.governance.PurgeInventory;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Integration proof of the task 2.7 TP-M1 publication path: a synthetic window driven through the
 * host {@code collect} seam reaches a pinned {@code PUBLISHED} generation whose evidence JSON
 * round-trips through {@link SnapshotMetadataCodec} with halt-faithful coverage, whose attestation
 * digests match the persisted rows, and whose {@code coverage-map.json} sibling artifact was
 * written. Mirrors the harness of {@link TpM1PublicationWiringTest}; every value is synthetic.
 */
class TpM1PublicationIntegrationTest {
  private static final String IMAGE =
      "timescale/timescaledb:2.23.1-pg17@sha256:a6581100f2f1cd1e03a29a94a49c488a174de65e57301c04de255804645e5a31";
  private static final String PASSWORD = "synthetic-database-test";
  private static final String WRITER = "market_data_writer";
  private static final String DATABASE = "market_data";
  private static final String SECRET = "secret-key-sentinel";
  private static final String DB_PASSWORD = "db-password-sentinel";

  private static final RevocationGate ALLOW_REVOCATIONS = datasetId -> {};

  private static final PostgreSQLContainer DATABASE_SERVICE =
      new PostgreSQLContainer(DockerImageName.parse(IMAGE).asCompatibleSubstituteFor("postgres"))
          .withDatabaseName(DATABASE)
          .withPassword(PASSWORD)
          .withCommand("postgres", "-c", "timezone=UTC");

  @TempDir Path dir;
  private static TimeZone previousTimeZone;

  @BeforeAll
  static void provision() throws SQLException {
    previousTimeZone = TimeZone.getDefault();
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    DATABASE_SERVICE.start();
    execute(
        """
        CREATE EXTENSION IF NOT EXISTS timescaledb;
        CREATE ROLE market_data_migrator LOGIN CREATEROLE PASSWORD 'synthetic-database-test';
        CREATE ROLE market_data_writer LOGIN PASSWORD 'synthetic-database-test';
        CREATE ROLE market_data_reader LOGIN PASSWORD 'synthetic-database-test';
        GRANT market_data_reader TO market_data_migrator WITH ADMIN TRUE, INHERIT FALSE, SET FALSE;
        GRANT pg_signal_backend TO market_data_migrator;
        CREATE SCHEMA market_data AUTHORIZATION market_data_migrator;
        GRANT USAGE ON SCHEMA market_data TO market_data_writer, market_data_reader;
        """);
    migration().load().migrate();
  }

  @AfterAll
  static void stop() {
    DATABASE_SERVICE.stop();
    if (previousTimeZone != null) {
      TimeZone.setDefault(previousTimeZone);
    }
  }

  /**
   * The full-path synthetic proof (REQ-M1PUB-001/002/004/014, AC-M1PUB-001/010/017): a synthetic
   * window published through the host seam lands a pinned PUBLISHED generation whose evidence
   * round-trips halt-faithfully and whose coverage-map sibling artifact exists.
   */
  @Test
  void syntheticGenerationPublishesToPinnedPublishedState() throws Exception {
    var shape =
        TpM1SyntheticFixtures.withRootId(
            TpM1SyntheticFixtures.sessionRange(LocalDate.parse("2026-10-26"), 10),
            TpM1SyntheticFixtures.ROOT);
    var dataset = new DatasetId("bbbb0000-0000-0000-0000-000000000b01");
    String rightsReference = "rights-ref-integration-published";
    var outcome =
        collect(shape, dataset, rightsReference, generationFor(dataset), ALLOW_REVOCATIONS, true);

    // Lifecycle + published identity.
    assertEquals(
        AcquisitionLifecycle.PUBLISHED,
        outcome.state(),
        () -> outcome.category() + " " + outcome.reason());
    assertEquals(dataset, outcome.publishedDatasetId(), "the published dataset id must be carried");
    assertNotNull(outcome.staging(), "the staging result must survive publication");
    assertEquals(
        StagingResult.Status.STAGED,
        outcome.staging().status(),
        () -> outcome.staging().category() + " " + outcome.staging().reason());
    var stagedCoverage = outcome.staging().staged().coverage();

    try (Connection connection = adminConnection()) {
      assertEquals(
          "PUBLISHED",
          TpM1SyntheticFixtures.generationState(connection, dataset),
          "the generation row must be PUBLISHED");
      assertEquals(
          1L,
          TpM1SyntheticFixtures.currentPointers(connection, dataset),
          "exactly one dataset_current pointer must target the dataset");
      assertEquals(
          dataset.value(),
          currentPointerForProfile(connection, TpM1PublicationEvidence.PROFILE_ID),
          "the tp-m1 pointer must target the published dataset");
      assertEquals(
          1L,
          count(
              "SELECT count(*) FROM market_data.dataset_snapshot_evidence WHERE dataset_id = '"
                  + dataset.value()
                  + "'::uuid"),
          "the publisher must be invoked exactly once");
    }

    // Evidence JSON round-trip through the codec (halt-faithful per Task 2).
    String json;
    try (Connection connection = adminConnection()) {
      json = new ControlledSnapshotSql().metadataJson(connection, dataset.value());
    }
    assertNotNull(json, "the published evidence JSON must be readable");
    SnapshotMetadata decoded = SnapshotMetadataCodec.decode(json);
    assertEquals(TpM1PublicationEvidence.PROFILE_ID, decoded.profileId());
    assertEquals(dataset, decoded.datasetId());
    assertEquals(rightsReference, decoded.rightsReference(), "rights reference round-trips");
    assertEquals("massive", decoded.rightsSource(), "rights source round-trips");
    assertEquals(
        TpM1SyntheticFixtures.ACCOUNT, decoded.rightsAccount(), "rights account round-trips");
    assertFalse(decoded.contentDigest().isBlank(), "content digest round-trips");
    assertFalse(decoded.calendarIdentity().isBlank(), "calendar identity round-trips");
    assertFalse(decoded.calendarDigest().isBlank(), "calendar digest round-trips");
    assertTrue(
        decoded.lineageKind().equals("DIRECT") || decoded.lineageKind().equals("REFRESH"),
        "lineage kind round-trips: " + decoded.lineageKind());
    assertFalse(decoded.planId().isBlank(), "lineage plan id round-trips");
    assertFalse(decoded.planFingerprint().isBlank(), "lineage plan fingerprint round-trips");
    assertFalse(decoded.receiptId().isBlank(), "lineage receipt id round-trips");
    assertFalse(decoded.receiptDigest().isBlank(), "lineage receipt digest round-trips");

    // Attestation rows exist and fed the evidence digests.
    assertEquals(
        scalar(
            "SELECT parity_digest FROM market_data.aggregate_attestation WHERE dataset_id = '"
                + dataset.value()
                + "'"),
        decoded.parityDigest(),
        "parity digest must equal the persisted aggregate attestation");
    assertEquals(
        scalar(
            "SELECT mapping_digest FROM market_data.aggregate_attestation WHERE dataset_id = '"
                + dataset.value()
                + "'"),
        decoded.mappingDigest(),
        "mapping digest must equal the persisted aggregate attestation");
    assertEquals(
        scalar(
            "SELECT roll_attestation_digest FROM market_data.roll_attestation WHERE dataset_id = '"
                + dataset.value()
                + "'"),
        decoded.rollAttestationDigest(),
        "roll attestation digest must equal the persisted roll attestation");
    assertEquals(
        scalar(
            "SELECT projection_digest FROM market_data.roll_attestation WHERE dataset_id = '"
                + dataset.value()
                + "'"),
        decoded.eligibilityDigest(),
        "eligibility digest must equal the persisted roll attestation projection");

    // Decoded coverage is halt-faithful (Task 2 round-trip) across all six components.
    assertEquals(
        stagedCoverage,
        decoded.m1Coverage(),
        "decoded coverage must round-trip halt-faithfully (documentedHaltMinutes == staged)");

    // coverage-map.json sibling artifact (2.6).
    assertEquals(
        1,
        filesNamedUnder(dir, "coverage-map.json").size(),
        "coverage-map.json must exist as the sibling artifact");
  }

  /** AF-MDP-05 mirror: re-publishing the same dataset with matching evidence is idempotent. */
  @Test
  void republishSameDatasetIsIdempotent() throws Exception {
    Path acquisitionRoot = dir.resolve("acquisition-idempotent");
    Prepared item = prepared(acquisitionRoot, "idempotent");
    String profile = "tp-m1-idempotent";
    TimescaleSnapshotPublisher publisher = publisher(acquisitionRoot, plans(item));

    DatasetId committed = publisher.publish(profile, item.staged(), item.evidence());
    assertEquals(item.id(), committed);
    assertEquals("PUBLISHED", state(item.id().value()));
    assertEquals(item.id().value(), currentPointer(profile));
    assertEquals(
        1,
        count(
            "SELECT count(*) FROM market_data.dataset_snapshot_evidence WHERE dataset_id = '"
                + item.id().value()
                + "'::uuid"),
        "exactly one evidence row after the first publish");

    DatasetId retry = publisher.publish(profile, item.staged(), item.evidence());
    assertEquals(item.id(), retry, "re-publish returns the committed id unchanged");
    assertEquals(
        1,
        count(
            "SELECT count(*) FROM market_data.dataset_snapshot_evidence WHERE dataset_id = '"
                + item.id().value()
                + "'::uuid"),
        "no duplicate evidence row on re-publish");
    assertEquals(
        1,
        count(
            "SELECT count(*) FROM market_data.aggregate_attestation WHERE dataset_id = '"
                + item.id().value()
                + "'"),
        "no new attestation on re-publish");
  }

  /** BR-MDP-009 mirror: a stale retry after supersede is rejected without pointer regression. */
  @Test
  void staleRetryAfterSupersedeDoesNotRegressPointer() throws Exception {
    Path acquisitionRoot = dir.resolve("acquisition-stale-retry");
    Prepared first = prepared(acquisitionRoot, "stale-first");
    Prepared second = prepared(acquisitionRoot, "stale-second");
    String profile = "tp-m1-supersede";
    TimescaleSnapshotPublisher publisher = publisher(acquisitionRoot, plans(first, second));

    assertEquals(first.id(), publisher.publish(profile, first.staged(), first.evidence()));
    assertEquals(second.id(), publisher.publish(profile, second.staged(), second.evidence()));
    SnapshotException conflict =
        assertThrows(
            SnapshotException.class,
            () -> publisher.publish(profile, first.staged(), first.evidence()));
    expectCategory(conflict, "MD_PUBLICATION_CONFLICT");
    assertEquals(
        second.id().value(),
        currentPointer(profile),
        "the pointer stays on the superseding generation");
    assertEquals(
        1,
        count(
            "SELECT count(*) FROM market_data.dataset_snapshot_evidence WHERE dataset_id = '"
                + first.id().value()
                + "'::uuid"));
    assertEquals(
        1,
        count(
            "SELECT count(*) FROM market_data.dataset_snapshot_evidence WHERE dataset_id = '"
                + second.id().value()
                + "'::uuid"));
  }

  /**
   * REQ-M1PUB-015 / master §4.5: a correction generates a new dataset id; nothing mutates in place.
   */
  @Test
  void correctionGeneratesNewDatasetIdAndRerunsPins() throws Exception {
    Path acquisitionRoot = dir.resolve("acquisition-correction");
    Prepared original = prepared(acquisitionRoot, "correction-original");
    Prepared correction = prepared(acquisitionRoot, "correction-new");
    String profile = "tp-m1-correction";
    TimescaleSnapshotPublisher publisher = publisher(acquisitionRoot, plans(original, correction));

    DatasetId firstCommitted = publisher.publish(profile, original.staged(), original.evidence());
    assertEquals(original.id(), firstCommitted);
    String originalContentDigest =
        scalar(
            "SELECT content_digest FROM market_data.dataset_snapshot_evidence WHERE dataset_id = '"
                + original.id().value()
                + "'");
    String originalParity =
        scalar(
            "SELECT parity_digest FROM market_data.aggregate_attestation WHERE dataset_id = '"
                + original.id().value()
                + "'");

    DatasetId corrected = publisher.publish(profile, correction.staged(), correction.evidence());
    assertEquals(correction.id(), corrected, "a correction generates a new dataset id");
    assertFalse(corrected.equals(firstCommitted), "the correction id differs from the original");
    assertEquals(
        correction.id().value(), currentPointer(profile), "the pointer moves to the correction");
    assertEquals(
        "PUBLISHED",
        state(original.id().value()),
        "the original generation is not mutated in place");
    assertEquals(
        originalContentDigest,
        scalar(
            "SELECT content_digest FROM market_data.dataset_snapshot_evidence WHERE dataset_id = '"
                + original.id().value()
                + "'"),
        "the original evidence digest is not mutated in place");
    assertEquals(
        originalParity,
        scalar(
            "SELECT parity_digest FROM market_data.aggregate_attestation WHERE dataset_id = '"
                + original.id().value()
                + "'"),
        "the original attestation digest is not mutated in place");
  }

  // --- Task 6 gate-adjacency pins (REQ-M1PUB-006/007/008, AC-M1PUB-005/006) -------------------

  /** Stable sanitized failure vocabulary raised by the 2.6 coverage gate (AcquisitionRunner). */
  private static final String BLOCKED_CATEGORY = "MD_COVERAGE_UNRESOLVED";

  private static final String BLOCKED_REASON = "Eligible minutes remain unresolved";

  /**
   * Fixture gap minute for the 2.6 pin: inside the Tuesday session of {@link
   * TpM1SyntheticFixtures#weekendGapWindow()}, the same hole the coverage-gate integration test
   * leaves uncorroborated.
   */
  private static final Instant UNRESOLVED_MINUTE = Instant.parse("2026-11-24T14:02:00Z");

  /**
   * REQ-M1PUB-007 / AC-M1PUB-006 pin (2.1 interaction): evidence whose calendar digest does not
   * match the persisted calendar rows rejects publication with {@code MD_SNAPSHOT_INVALID}
   * "calendar digest mismatch" — zero mutation and the prior pointer intact. Mirrors the D4 {@code
   * publishSqlRejectsCalendarDigestThatDoesNotMatchStoredIdentity} tamper at the TP-M1 publisher
   * seam.
   */
  @Test
  void tamperedCalendarDigestRejectsPublicationWithoutMutation() throws Exception {
    Path acquisitionRoot = dir.resolve("acquisition-calendar-digest");
    Prepared control = prepared(acquisitionRoot, "calendar-control");
    Prepared target = prepared(acquisitionRoot, "calendar-target");
    String profile = "tp-m1-calendar-digest";
    TimescaleSnapshotPublisher publisher = publisher(acquisitionRoot, plans(control, target));
    assertEquals(control.id(), publisher.publish(profile, control.staged(), control.evidence()));

    PublicationEvidence original = target.evidence();
    PublicationEvidence tampered =
        new PublicationEvidence(
            original.rightsReference(),
            original.lineage(),
            original.scheduleVersion(),
            original.scheduleHash(),
            "0".repeat(64),
            original.mappingDigest(),
            original.parityDigest(),
            original.policyDigest(),
            original.rollAttestationDigest(),
            original.eligibilityDigest());
    SnapshotException failure =
        assertThrows(
            SnapshotException.class, () -> publisher.publish(profile, target.staged(), tampered));
    expectCategory(failure, "MD_SNAPSHOT_INVALID");
    assertTrue(failure.getMessage().contains("calendar digest mismatch"), failure.getMessage());
    assertEquals("STAGED", state(target.id().value()), "the dataset must stay STAGED");
    assertEquals(
        control.id().value(), currentPointer(profile), "the prior pointer must stay intact");
    assertEquals(
        0,
        count(
            "SELECT count(*) FROM market_data.dataset_snapshot_evidence WHERE dataset_id = '"
                + target.id().value()
                + "'::uuid"),
        "no evidence row may be written");
  }

  /**
   * REQ-M1PUB-006 / AC-M1PUB-005 upstream pin (2.5 interaction): a perturbed aggregate-parity
   * readback fires the parity seam under {@code AGGREGATE_PARITY_INVALID} and the run never
   * attempts publication — zero evidence rows, no pointer, the committed staging retained.
   * Host-level pin: the perturbation rides the package-visible readback corruptor through the full
   * host {@code collect} seam, mirroring {@code
   * TpM1AggregateParityIntegrationTest.parityMismatchRollsBackEveryPreparationRow} and {@code
   * TpM1AcquisitionHostAggregateWiringTest}.
   */
  @Test
  void parityMismatchNeverReachesPublication() throws Exception {
    var shape =
        TpM1SyntheticFixtures.withRootId(
            TpM1SyntheticFixtures.sessionRange(LocalDate.parse("2026-10-26"), 10),
            TpM1SyntheticFixtures.ROOT);
    var dataset = new DatasetId("bbbb0000-0000-0000-0000-000000000b02");
    var outcome =
        collect(
            shape,
            dataset,
            "rights-ref-integration-parity",
            perturbedGenerationFor(dataset),
            ALLOW_REVOCATIONS,
            true);

    assertEquals(
        AcquisitionLifecycle.FAILED,
        outcome.state(),
        () -> outcome.category() + " " + outcome.reason());
    assertEquals(TpM1AggregateParitySeam.AGGREGATE_PARITY_INVALID, outcome.category());
    assertEquals(TpM1AggregateParitySeam.SANITIZED_REASON, outcome.reason());
    assertNull(
        outcome.aggregateParityDigest(), "a rejected preparation must not fabricate a digest");
    assertNotNull(outcome.staging(), "the fail-closed rejection must retain staging evidence");
    assertEquals(
        StagingResult.Status.STAGED,
        outcome.staging().status(),
        () -> outcome.staging().category() + " " + outcome.staging().reason());

    try (Connection connection = adminConnection()) {
      assertEquals(
          "STAGED",
          TpM1SyntheticFixtures.generationState(connection, dataset),
          "the committed M1 staging survives the parity failure");
      assertEquals(
          0L,
          TpM1SyntheticFixtures.currentPointers(connection, dataset),
          "a parity-blocked run must not move any pointer");
      assertEquals(
          0,
          count(
              "SELECT count(*) FROM market_data.dataset_snapshot_evidence WHERE dataset_id = '"
                  + dataset.value()
                  + "'::uuid"),
          "publication must never be attempted");
    }
  }

  /**
   * REQ-M1LCG-002 / Review Focus #1 pin: an unresolvable rights reference fails closed through the
   * injected resolver — the validator rejects with {@code "rights evidence missing"} and the seam
   * returns {@code PUBLICATION_INVALID} while the committed staging and parity evidence survive, so
   * a generation can never self-attest rights it cannot resolve.
   */
  @Test
  void unknownRightsReferenceFailsClosedWithoutPublication() throws Exception {
    var shape =
        TpM1SyntheticFixtures.withRootId(
            TpM1SyntheticFixtures.sessionRange(LocalDate.parse("2026-10-26"), 10),
            TpM1SyntheticFixtures.ROOT);
    var dataset = new DatasetId("bbbb0000-0000-0000-0000-000000000b04");
    var resolverCalls = new AtomicInteger();
    var outcome =
        collect(
            shape,
            dataset,
            "rights-ref-integration-unresolved",
            generationFor(dataset),
            ALLOW_REVOCATIONS,
            true,
            reference -> {
              resolverCalls.incrementAndGet();
              return Optional.empty();
            });

    assertEquals(1, resolverCalls.get(), "the injected resolver must be invoked exactly once");
    assertEquals(
        AcquisitionLifecycle.FAILED,
        outcome.state(),
        () -> outcome.category() + " " + outcome.reason());
    assertEquals(TpM1PublicationEvidence.PUBLICATION_INVALID, outcome.category());
    assertEquals(TpM1PublicationEvidence.SANITIZED_REASON, outcome.reason());
    assertNull(outcome.publishedDatasetId(), "a fail-closed rights leg must not publish");
    assertNotNull(outcome.staging(), "the committed staging must survive the rights failure");
    assertEquals(
        StagingResult.Status.STAGED,
        outcome.staging().status(),
        () -> outcome.staging().category() + " " + outcome.staging().reason());
    assertNotNull(outcome.aggregateParityDigest(), "the parity seam ran before the rights check");

    try (Connection connection = adminConnection()) {
      assertEquals(
          "STAGED",
          TpM1SyntheticFixtures.generationState(connection, dataset),
          "the committed staging survives a rights fail-closed");
      assertEquals(
          0L,
          TpM1SyntheticFixtures.currentPointers(connection, dataset),
          "a fail-closed rights leg must not move the pointer");
      assertEquals(
          0,
          count(
              "SELECT count(*) FROM market_data.dataset_snapshot_evidence WHERE dataset_id = '"
                  + dataset.value()
                  + "'::uuid"),
          "a fail-closed rights leg must not write evidence");
    }
  }

  /**
   * REQ-M1LCG-004 / Review Focus #3 pin: a resolver that throws fails closed through the
   * validator's {@code "rights evidence unavailable"} branch — the seam returns {@code
   * PUBLICATION_INVALID} with the sanitized fixed reason and writes no publication, never leaking
   * the resolver's failure or self-attesting rights.
   */
  @Test
  void resolverFailureFailsClosedWithoutPublication() throws Exception {
    var shape =
        TpM1SyntheticFixtures.withRootId(
            TpM1SyntheticFixtures.sessionRange(LocalDate.parse("2026-10-26"), 10),
            TpM1SyntheticFixtures.ROOT);
    var dataset = new DatasetId("bbbb0000-0000-0000-0000-000000000b05");
    var resolverCalls = new AtomicInteger();
    var outcome =
        collect(
            shape,
            dataset,
            "rights-ref-integration-throwing",
            generationFor(dataset),
            ALLOW_REVOCATIONS,
            true,
            reference -> {
              resolverCalls.incrementAndGet();
              throw new IllegalStateException("resolver-failure-sentinel");
            });

    assertEquals(1, resolverCalls.get(), "the injected resolver must be invoked exactly once");
    assertEquals(
        AcquisitionLifecycle.FAILED,
        outcome.state(),
        () -> outcome.category() + " " + outcome.reason());
    assertEquals(TpM1PublicationEvidence.PUBLICATION_INVALID, outcome.category());
    assertEquals(TpM1PublicationEvidence.SANITIZED_REASON, outcome.reason());
    assertFalse(
        outcome.reason().contains("resolver-failure-sentinel"),
        "the resolver failure must not leak into the sanitized reason");
    assertNull(outcome.publishedDatasetId(), "a throwing resolver must not publish");
    assertNotNull(outcome.staging(), "the committed staging must survive the resolver failure");

    try (Connection connection = adminConnection()) {
      assertEquals(
          "STAGED",
          TpM1SyntheticFixtures.generationState(connection, dataset),
          "the committed staging survives a resolver fail-closed");
      assertEquals(
          0L,
          TpM1SyntheticFixtures.currentPointers(connection, dataset),
          "a throwing resolver must not move the pointer");
      assertEquals(
          0,
          count(
              "SELECT count(*) FROM market_data.dataset_snapshot_evidence WHERE dataset_id = '"
                  + dataset.value()
                  + "'::uuid"),
          "a throwing resolver must not write evidence");
    }
  }

  /**
   * A manifest-backed resolver whose entry is expired still fails closed: the publication validator
   * rejects the out-of-window rights with {@code PUBLICATION_INVALID} and no publication state is
   * written.
   */
  @Test
  void manifestBackedExpiredRightsFailsClosedWithoutPublication() throws Exception {
    Path manifest = dir.resolve("manifest-expired-rights.yaml");
    Files.writeString(
        manifest,
        """
        rights:
          - reference: "manifest-expired-rights"
            source: "%s"
            account: "%s"
            validFrom: "2020-01-01T00:00:00Z"
            validUntil: "2021-01-01T00:00:00Z"
        """
            .formatted(TpM1SyntheticFixtures.SOURCE, TpM1SyntheticFixtures.ACCOUNT));
    var loaded = RightsManifestLoader.load(manifest);
    var shape =
        TpM1SyntheticFixtures.withRootId(
            TpM1SyntheticFixtures.sessionRange(LocalDate.parse("2026-10-26"), 10),
            TpM1SyntheticFixtures.ROOT);
    var dataset = new DatasetId("bbbb0000-0000-0000-0000-000000000b06");
    var resolverCalls = new AtomicInteger();
    var resolver = new ManifestRightsResolver(loaded);
    var outcome =
        collect(
            shape,
            dataset,
            "manifest-expired-rights",
            generationFor(dataset),
            ALLOW_REVOCATIONS,
            true,
            reference -> {
              resolverCalls.incrementAndGet();
              return resolver.resolve(reference);
            });

    assertEquals(1, resolverCalls.get(), "the manifest resolver must be invoked exactly once");
    assertEquals(
        AcquisitionLifecycle.FAILED,
        outcome.state(),
        () -> outcome.category() + " " + outcome.reason());
    assertEquals(TpM1PublicationEvidence.PUBLICATION_INVALID, outcome.category());
    assertEquals(TpM1PublicationEvidence.SANITIZED_REASON, outcome.reason());
    assertNull(outcome.publishedDatasetId(), "an expired manifest right must not publish");
    assertNotNull(outcome.staging(), "the committed staging must survive the rights failure");
    assertEquals(
        StagingResult.Status.STAGED,
        outcome.staging().status(),
        () -> outcome.staging().category() + " " + outcome.staging().reason());
    assertNotNull(outcome.aggregateParityDigest(), "the parity seam ran before the rights check");

    try (Connection connection = adminConnection()) {
      assertEquals(
          "STAGED",
          TpM1SyntheticFixtures.generationState(connection, dataset),
          "the committed staging survives an expired rights fail-closed");
      assertEquals(
          0L,
          TpM1SyntheticFixtures.currentPointers(connection, dataset),
          "an expired rights fail-closed must not move the pointer");
      assertEquals(
          0,
          count(
              "SELECT count(*) FROM market_data.dataset_snapshot_evidence WHERE dataset_id = '"
                  + dataset.value()
                  + "'::uuid"),
          "an expired rights fail-closed must not write evidence");
    }
  }

  /**
   * REQ-M1LCG-001 / AC-M1LCG-001 pin: a valid rights manifest entry loaded through the
   * manifest-backed resolver publishes through the host seam to a pinned PUBLISHED generation whose
   * evidence carries the manifest's real rights window.
   */
  @Test
  void manifestBackedValidRightsPublishesToPinnedPublishedState() throws Exception {
    Path manifest = dir.resolve("manifest-valid-rights.yaml");
    Files.writeString(
        manifest,
        """
        rights:
          - reference: "manifest-valid-rights"
            source: "%s"
            account: "%s"
            validFrom: "2020-01-01T00:00:00Z"
            validUntil: "2126-12-31T00:00:00Z"
        """
            .formatted(TpM1SyntheticFixtures.SOURCE, TpM1SyntheticFixtures.ACCOUNT));
    var loaded = RightsManifestLoader.load(manifest);
    var shape =
        TpM1SyntheticFixtures.withRootId(
            TpM1SyntheticFixtures.sessionRange(LocalDate.parse("2026-10-26"), 10),
            TpM1SyntheticFixtures.ROOT);
    var dataset = new DatasetId("bbbb0000-0000-0000-0000-000000000b07");
    var outcome =
        collect(
            shape,
            dataset,
            "manifest-valid-rights",
            generationFor(dataset),
            ALLOW_REVOCATIONS,
            true,
            new ManifestRightsResolver(loaded)::resolve);

    assertEquals(
        AcquisitionLifecycle.PUBLISHED,
        outcome.state(),
        () -> outcome.category() + " " + outcome.reason());
    assertEquals(dataset, outcome.publishedDatasetId());

    try (Connection connection = adminConnection()) {
      assertEquals(
          "PUBLISHED",
          TpM1SyntheticFixtures.generationState(connection, dataset),
          "the generation row must be PUBLISHED");
      assertEquals(
          1L,
          TpM1SyntheticFixtures.currentPointers(connection, dataset),
          "exactly one dataset_current pointer must target the dataset");
      String json = new ControlledSnapshotSql().metadataJson(connection, dataset.value());
      assertNotNull(json, "the published evidence JSON must be readable");
      SnapshotMetadata decoded = SnapshotMetadataCodec.decode(json);
      assertEquals("manifest-valid-rights", decoded.rightsReference());
      assertEquals(TpM1SyntheticFixtures.SOURCE, decoded.rightsSource());
      assertEquals(TpM1SyntheticFixtures.ACCOUNT, decoded.rightsAccount());
      assertEquals(Instant.parse("2020-01-01T00:00:00Z"), decoded.rightsValidFrom());
      assertEquals(Instant.parse("2126-12-31T00:00:00Z"), decoded.rightsValidUntil());
    }
  }

  /**
   * REQ-M1PUB-006 / AC-M1PUB-005 upstream pin (2.6 interaction): unresolved eligible coverage
   * blocks the run under {@code MD_COVERAGE_UNRESOLVED} before canonicalization — no artifact, no
   * stage, no publication attempt. Host-level pin mirroring {@code
   * TpM1CoverageGateIntegrationTest.blockedRunLeavesNoArtifactNoStageAndTouchesNoPointer}.
   */
  @Test
  void unresolvedCoverageNeverReachesPublication() throws Exception {
    var shape =
        TpM1SyntheticFixtures.withRootId(
            withoutMinute(TpM1SyntheticFixtures.weekendGapWindow(), UNRESOLVED_MINUTE),
            TpM1SyntheticFixtures.ROOT);
    var dataset = new DatasetId("bbbb0000-0000-0000-0000-000000000b03");
    var outcome =
        collect(
            shape,
            dataset,
            "rights-ref-integration-coverage-blocked",
            generationFor(dataset),
            ALLOW_REVOCATIONS,
            true);

    assertEquals(
        AcquisitionLifecycle.QUALITY_BLOCKED,
        outcome.state(),
        () -> outcome.category() + " " + outcome.reason());
    assertEquals(BLOCKED_CATEGORY, outcome.category());
    assertEquals(BLOCKED_REASON, outcome.reason());
    assertNull(outcome.staging(), "a blocked run must not stage");

    List<Path> files = filesUnder(dir.resolve(dataset.value()).resolve("acquisition"));
    assertTrue(
        files.stream().noneMatch(path -> "manifest.json".equals(path.getFileName().toString())),
        "no canonical manifest anywhere under the acquisition root");
    assertTrue(
        files.stream().noneMatch(path -> "coverage-map.json".equals(path.getFileName().toString())),
        "no coverage map anywhere under the acquisition root");
    assertTrue(
        files.stream().noneMatch(path -> path.getFileName().toString().endsWith(".csv")),
        "no canonical CSV partition anywhere under the acquisition root");

    try (Connection connection = adminConnection()) {
      assertNull(
          TpM1SyntheticFixtures.generationState(connection, dataset),
          "a blocked run must leave no dataset_generation row");
      assertEquals(
          0L,
          TpM1SyntheticFixtures.currentPointers(connection, dataset),
          "dataset_current must stay untouched by a blocked run");
      assertEquals(
          0,
          count(
              "SELECT count(*) FROM market_data.dataset_snapshot_evidence WHERE dataset_id = '"
                  + dataset.value()
                  + "'::uuid"),
          "publication must never be attempted");
    }
  }

  static Stream<Arguments> incompleteEvidenceCases() {
    return Stream.of(
        Arguments.of("missing lineage", "lineage", "lineage evidence mismatch"),
        Arguments.of("missing attestation", "attestation", "publication evidence invalid"),
        Arguments.of("unresolved rights", "unresolved-rights", "rights evidence missing"),
        Arguments.of("out-of-window rights", "out-of-window-rights", "rights evidence invalid"),
        Arguments.of("not-yet-valid rights", "not-yet-valid-rights", "rights evidence invalid"),
        Arguments.of("throwing rights resolver", "throwing-rights", "rights evidence unavailable"));
  }

  /**
   * REQ-M1PUB-006/008 / AC-M1PUB-005 pin: defective validator-category evidence on the TP-M1
   * assembly rejects publication with {@code MD_SNAPSHOT_INVALID} and zero mutation. The lineage
   * and rights defects reject pre-transaction inside {@link PublicationRequestValidator} (the exact
   * sanitized reasons are asserted); the attestation defect rejects through the V006 {@code
   * publish_snapshot} stored-vs-evidence equality (rolled back, zero mutation) — the enforcement
   * point the D4 matrix pins. Mirrors {@code
   * TimescaleSnapshotPublicationTest.rejectsIncompleteEvidenceWithoutMutation}.
   */
  @ParameterizedTest(name = "{0}")
  @MethodSource("incompleteEvidenceCases")
  void incompleteEvidenceRejectsBeforeTransaction(String name, String mutation, String reason)
      throws Exception {
    Path acquisitionRoot = dir.resolve("acquisition-validator-" + mutation);
    Prepared control = prepared(acquisitionRoot, "control-" + mutation);
    Prepared candidate = prepared(acquisitionRoot, "candidate-" + mutation);
    String profile = "tp-m1-validator-" + mutation;
    TimescaleSnapshotPublisher publisher =
        switch (mutation) {
          case "out-of-window-rights" ->
              publisher(acquisitionRoot, plans(control, candidate), expiredRightsLookup());
          case "not-yet-valid-rights" ->
              publisher(acquisitionRoot, plans(control, candidate), notYetValidRightsLookup());
          case "throwing-rights" ->
              publisher(acquisitionRoot, plans(control, candidate), throwingRightsLookup());
          default -> publisher(acquisitionRoot, plans(control, candidate));
        };
    assertEquals(control.id(), publisher.publish(profile, control.staged(), control.evidence()));

    PublicationEvidence original = candidate.evidence();
    PublicationEvidence evidence =
        switch (mutation) {
          case "lineage" ->
              new PublicationEvidence(
                  original.rightsReference(),
                  new PublicationEvidence.Lineage(
                      original.lineage().kind(),
                      "wrong-plan",
                      original.lineage().planFingerprint(),
                      original.lineage().archiveManifestDigest(),
                      original.lineage().receiptId(),
                      original.lineage().receiptDigest(),
                      original.lineage().datasetId(),
                      original.lineage().logicalDigest(),
                      original.lineage().previousPlanId(),
                      original.lineage().previousDatasetId(),
                      original.lineage().previousLogicalDigest(),
                      original.lineage().revisionId(),
                      original.lineage().revisionDigest(),
                      original.lineage().approvalStatus()),
                  original.scheduleVersion(),
                  original.scheduleHash(),
                  original.calendarDigest(),
                  original.mappingDigest(),
                  original.parityDigest(),
                  original.policyDigest(),
                  original.rollAttestationDigest(),
                  original.eligibilityDigest());
          case "attestation" ->
              new PublicationEvidence(
                  original.rightsReference(),
                  original.lineage(),
                  original.scheduleVersion(),
                  original.scheduleHash(),
                  original.calendarDigest(),
                  original.mappingDigest(),
                  "0".repeat(64),
                  original.policyDigest(),
                  original.rollAttestationDigest(),
                  original.eligibilityDigest());
          case "unresolved-rights" -> withRightsReference(original, "unknown-rights-reference");
          case "out-of-window-rights" -> withRightsReference(original, "tp-m1-expired-rights");
          case "not-yet-valid-rights" -> withRightsReference(original, "tp-m1-future-rights");
          case "throwing-rights" -> withRightsReference(original, "tp-m1-throwing-rights");
          default -> throw new AssertionError(mutation);
        };
    SnapshotException failure =
        assertThrows(
            SnapshotException.class,
            () -> publisher.publish(profile, candidate.staged(), evidence));
    expectCategory(failure, "MD_SNAPSHOT_INVALID");
    assertTrue(failure.getMessage().contains(reason), failure.getMessage());
    assertEquals(
        control.id().value(), currentPointer(profile), "the prior pointer must stay intact");
    assertEquals("STAGED", state(candidate.id().value()), "the candidate must stay STAGED");
    assertEquals(
        0,
        count(
            "SELECT count(*) FROM market_data.dataset_snapshot_evidence WHERE dataset_id = '"
                + candidate.id().value()
                + "'::uuid"),
        "no evidence row may be written");
  }

  /** Drops one served minute from the shape; the pinned calendar and window bounds stay put. */
  private static TpM1SyntheticFixtures.Shape withoutMinute(
      TpM1SyntheticFixtures.Shape shape, Instant minute) {
    return new TpM1SyntheticFixtures.Shape(
        shape.calendarYaml(),
        shape.tradingDates(),
        shape.windowStart(),
        shape.windowEnd(),
        shape.bars().stream().filter(bar -> !bar.barStart().equals(minute)).toList());
  }

  /** The 2.5 perturbation seam: a readback corruptor forcing the SQL-to-Java parity mismatch. */
  private static TpM1AggregateGeneration perturbedGenerationFor(DatasetId dataset) {
    UnaryOperator<List<ControlledAggregateSql.Row>> observedMinutesCorruptor =
        rows -> {
          List<ControlledAggregateSql.Row> changed = new ArrayList<>(rows);
          ControlledAggregateSql.Row row = new ControlledAggregateSql.Row(changed.getFirst());
          row.observedMinutes = row.observedMinutes + 1;
          changed.set(0, row);
          return changed;
        };
    return new TpM1AggregateGeneration(
        new TimescaleAggregatePreparation(
            writerSource(),
            new DatabaseReadiness(writerSource(), WRITER),
            datasetAccess(dataset),
            observedMinutesCorruptor));
  }

  /** Every regular file under {@code root} (empty when the root does not exist). */
  private static List<Path> filesUnder(Path root) {
    if (root == null || !Files.exists(root)) {
      return List.of();
    }
    try (var stream = Files.walk(root)) {
      return stream.filter(Files::isRegularFile).toList();
    } catch (IOException exception) {
      throw new AssertionError(exception);
    }
  }

  /** Copies {@code original} with a different rights reference (all other components intact). */
  private static PublicationEvidence withRightsReference(
      PublicationEvidence original, String rightsReference) {
    return new PublicationEvidence(
        rightsReference,
        original.lineage(),
        original.scheduleVersion(),
        original.scheduleHash(),
        original.calendarDigest(),
        original.mappingDigest(),
        original.parityDigest(),
        original.policyDigest(),
        original.rollAttestationDigest(),
        original.eligibilityDigest());
  }

  /**
   * A rights lookup whose {@code tp-m1-expired-rights} entry carries a window that closed before
   * the pinned clock — the out-of-window validator branch; the valid entry keeps the control
   * publication working.
   */
  private Function<String, Optional<PublicationEvidence.Rights>> expiredRightsLookup() {
    PublicationEvidence.Rights valid = controlRights();
    PublicationEvidence.Rights expired =
        new PublicationEvidence.Rights(
            "tp-m1-expired-rights",
            SOURCE,
            ACCOUNT,
            NOW.minusSeconds(86_400),
            NOW.minusSeconds(3_600));
    return reference -> {
      if (reference.equals(RIGHTS_REFERENCE)) {
        return Optional.of(valid);
      }
      if (reference.equals("tp-m1-expired-rights")) {
        return Optional.of(expired);
      }
      return Optional.empty();
    };
  }

  /**
   * A rights lookup whose {@code tp-m1-future-rights} entry opens after the pinned clock — the
   * not-yet-valid validator branch; the control entry keeps the control publication working.
   */
  private Function<String, Optional<PublicationEvidence.Rights>> notYetValidRightsLookup() {
    PublicationEvidence.Rights valid = controlRights();
    PublicationEvidence.Rights future =
        new PublicationEvidence.Rights(
            "tp-m1-future-rights",
            SOURCE,
            ACCOUNT,
            NOW.plusSeconds(86_400),
            NOW.plusSeconds(172_800));
    return reference -> {
      if (reference.equals(RIGHTS_REFERENCE)) {
        return Optional.of(valid);
      }
      if (reference.equals("tp-m1-future-rights")) {
        return Optional.of(future);
      }
      return Optional.empty();
    };
  }

  /**
   * A rights lookup that throws for {@code tp-m1-throwing-rights} — the unavailable rights
   * validator branch; the control entry keeps the control publication working.
   */
  private Function<String, Optional<PublicationEvidence.Rights>> throwingRightsLookup() {
    PublicationEvidence.Rights valid = controlRights();
    return reference -> {
      if (reference.equals(RIGHTS_REFERENCE)) {
        return Optional.of(valid);
      }
      if (reference.equals("tp-m1-throwing-rights")) {
        throw new IllegalStateException("resolver failure sentinel");
      }
      return Optional.empty();
    };
  }

  /** Control rights window far enough in the future to outlive the database {@code now()}. */
  private static PublicationEvidence.Rights controlRights() {
    return new PublicationEvidence.Rights(
        RIGHTS_REFERENCE,
        SOURCE,
        ACCOUNT,
        Instant.parse("2020-01-01T00:00:00Z"),
        Instant.parse("2126-12-31T00:00:00Z"));
  }

  /** The publisher harness with an injected rights lookup (the out-of-window matrix leg). */
  private TimescaleSnapshotPublisher publisher(
      Path acquisitionRoot,
      Map<DatasetId, AcquisitionPlan> plans,
      Function<String, Optional<PublicationEvidence.Rights>> rights) {
    return new TimescaleSnapshotPublisher(
        writerSource(),
        new DatabaseReadiness(writerSource(), WRITER),
        new SnapshotAccess(
            datasetId ->
                new AccessScope(
                    Operation.STORE, datasetId.value(), SOURCE, ACCOUNT, datasetId.value(), null),
            syntheticGate(),
            Clock.fixed(NOW, ZoneOffset.UTC)),
        plans::get,
        new D4LineageVerifier(acquisitionRoot),
        rights,
        Clock.fixed(NOW, ZoneOffset.UTC));
  }

  private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
  private static final Instant START = Instant.parse("2026-12-18T14:30:00Z");
  private static final Instant END = START.plusSeconds(120);
  private static final Instant AS_OF = START.plusSeconds(3600);
  private static final Instant NOW = Instant.parse("2026-12-18T16:00:00Z");
  private static final String ROOT = "ES";
  private static final String CONTRACT = "ESM1";
  private static final String TICKER = "ESZ6";
  private static final String SOURCE = "synthetic-source";
  private static final String ACCOUNT = "synthetic-account";
  private static final String RIGHTS_REFERENCE = "synthetic-rights-reference";
  private static final String POLICY_DIGEST = "c".repeat(64);
  private static final String SENTINEL = "credential-sentinel-secret-url-row-value";

  private record Prepared(
      DatasetId id, AcquisitionPlan plan, StagedDataset staged, PublicationEvidence evidence) {}

  private static final class StubProvider
      implements com.melg.trading.core.marketdata.MarketDataPageProvider {
    @Override
    public RawPage fetch(
        com.melg.trading.core.marketdata.HistoricalMarketDataProvider.MinuteQuery query) {
      long minutes = Duration.between(query.start(), query.end()).toMinutes();
      String rows =
          IntStream.range(0, Math.toIntExact(minutes))
              .mapToObj(index -> {
                Instant minute = query.start().plusSeconds(index * 60L);
                return """
                {"t":%d,"o":"100.00","h":"100.25","l":"99.75","c":"100.00","v":5,"dv":"500","n":2,"bc":1}
                """
                    .formatted(minute.getEpochSecond() * 1_000_000_000L);
              })
              .collect(Collectors.joining(","));
      String body =
          """
          {"ticker":"%s","start":"%s","end":"%s","cursor":null,"rows":[%s]}
          """
              .formatted(query.ticker(), query.start(), query.end(), rows);
      return new RawPage(
          RawPage.Status.OK,
          body.getBytes(StandardCharsets.UTF_8),
          query.requestIdentity(),
          query.ticker(),
          query.start(),
          query.end(),
          null);
    }
  }

  private static EntitlementGate syntheticGate() {
    return new EntitlementGate(scope -> Origin.SYNTHETIC, (scope, now) -> Optional.empty());
  }

  private static SnapshotAccess accessFor(String id) {
    return new SnapshotAccess(
        datasetId -> new AccessScope(Operation.STORE, id, SOURCE, ACCOUNT, id, null),
        syntheticGate(),
        Clock.fixed(NOW, ZoneOffset.UTC));
  }

  private static CalendarDefinition calendar() {
    List<Day> days =
        List.of(
            new Day(
                LocalDate.parse("2026-12-18"), List.of(new PlannedRange(START, END)), List.of()));
    String digest = CalendarDefinition.computeDigest(ROOT, "2026.12", NEW_YORK, days);
    return new CalendarDefinition(ROOT, "2026.12", digest, NEW_YORK, days);
  }

  private static AcquisitionPlan plan(String planId, String fingerprint, String contract) {
    return new AcquisitionPlan(
        planId,
        AS_OF,
        START,
        END,
        Duration.ZERO,
        new PlannedRange(START, END),
        new PlannedRange(START, END),
        List.of(
            new ContractCandidate(
                ROOT,
                "CME",
                contract,
                TICKER,
                LocalDate.parse("2026-12-31"),
                new BigDecimal("0.25"),
                List.of(LocalDate.parse("2026-12-18")))),
        "2026.12",
        "a".repeat(64),
        10,
        fingerprint,
        SOURCE,
        ACCOUNT,
        List.of(new OpenSession(LocalDate.parse("2026-12-18"), new PlannedRange(START, END))),
        5,
        RIGHTS_REFERENCE);
  }

  private Prepared prepared(Path acquisitionRoot, String suffix) throws Exception {
    AcquisitionPlan plan = plan("plan-" + suffix, "fp-" + suffix, CONTRACT);
    String idValue = UUID.randomUUID().toString();
    DatasetId id = new DatasetId(idValue);
    AcquisitionRunner runner =
        new AcquisitionRunner(
            (scope, at) -> {},
            new StubProvider(),
            new RawPageArchive(acquisitionRoot),
            new AcquisitionCheckpoint(acquisitionRoot),
            metadata ->
                new TimescaleM1Stager(
                    metadata,
                    writerSource(),
                    syntheticGate(),
                    new DatabaseReadiness(writerSource(), WRITER)),
            acquisitionRoot,
            NOW.plusSeconds(3600),
            Clock.fixed(NOW, ZoneOffset.UTC));
    CollectionOutcome outcome = runner.collect(plan, id);
    assertEquals(AcquisitionLifecycle.STAGED, outcome.state(), () -> String.valueOf(outcome));
    StagedDataset staged = outcome.staging().staged();
    CalendarDefinition calendar = calendar();
    String parity =
        new TimescaleAggregatePreparation(
                writerSource(), new DatabaseReadiness(writerSource(), WRITER), accessFor(idValue))
            .prepare(staged, List.of(calendar), Map.of(), END);
    RollPolicy policy =
        new RollPolicy(
            "roll-v1",
            POLICY_DIGEST,
            1,
            List.of(
                new Candidate(
                    ROOT,
                    CONTRACT,
                    LocalDate.parse("2026-12-18"),
                    new PlannedRange(START.minusSeconds(86400), END.plusSeconds(86400)),
                    NOW.plusSeconds(86400),
                    "approved-cutoff",
                    CutoffKind.OTHER_APPROVED)));
    String rollDigest =
        new TimescaleRollPreparation(
                writerSource(), new DatabaseReadiness(writerSource(), WRITER), accessFor(idValue))
            .prepare(staged, policy);
    String mappingDigest =
        scalar(
            "SELECT mapping_digest FROM market_data.aggregate_attestation WHERE dataset_id = '"
                + idValue
                + "'");
    String rollAttestationDigest =
        scalar(
            "SELECT roll_attestation_digest FROM market_data.roll_attestation WHERE dataset_id = '"
                + idValue
                + "'");
    String eligibilityDigest =
        scalar(
            "SELECT projection_digest FROM market_data.roll_attestation WHERE dataset_id = '"
                + idValue
                + "'");
    D4LineageVerifier verifier = new D4LineageVerifier(acquisitionRoot);
    PublicationEvidence.Lineage lineage = verifier.verify(plan, staged);
    String calendarDigest =
        PublicationPayloads.calendarDigest(
            ROOT
                + "|"
                + calendar.version()
                + "|"
                + calendar.digest()
                + "|"
                + calendar.zone().getId());
    PublicationEvidence evidence =
        new PublicationEvidence(
            RIGHTS_REFERENCE,
            lineage,
            plan.scheduleVersion(),
            plan.scheduleHash(),
            calendarDigest,
            mappingDigest,
            parity,
            POLICY_DIGEST,
            rollDigest,
            eligibilityDigest);
    return new Prepared(id, plan, staged, evidence);
  }

  private Map<DatasetId, AcquisitionPlan> plans(Prepared... prepared) {
    Map<DatasetId, AcquisitionPlan> plans = new LinkedHashMap<>();
    for (Prepared item : prepared) {
      plans.put(item.id(), item.plan());
    }
    return plans;
  }

  private Function<String, Optional<PublicationEvidence.Rights>> rightsLookup() {
    PublicationEvidence.Rights rights = controlRights();
    return reference -> reference.equals(RIGHTS_REFERENCE) ? Optional.of(rights) : Optional.empty();
  }

  private TimescaleSnapshotPublisher publisher(
      Path acquisitionRoot, Map<DatasetId, AcquisitionPlan> plans) {
    return new TimescaleSnapshotPublisher(
        writerSource(),
        new DatabaseReadiness(writerSource(), WRITER),
        new SnapshotAccess(
            datasetId ->
                new AccessScope(
                    Operation.STORE, datasetId.value(), SOURCE, ACCOUNT, datasetId.value(), null),
            syntheticGate(),
            Clock.fixed(NOW, ZoneOffset.UTC)),
        plans::get,
        new D4LineageVerifier(acquisitionRoot),
        rightsLookup(),
        Clock.fixed(NOW, ZoneOffset.UTC));
  }

  private static String currentPointer(String profile) throws SQLException {
    try (Connection connection = adminConnection()) {
      return currentPointerForProfile(connection, profile);
    }
  }

  private static String state(String id) throws SQLException {
    return scalar(
        "SELECT state FROM market_data.dataset_generation WHERE dataset_id = '" + id + "'");
  }

  private static SnapshotException expectCategory(RuntimeException error, String category) {
    SnapshotException failure =
        org.junit.jupiter.api.Assertions.assertInstanceOf(SnapshotException.class, error);
    assertEquals(category, failure.category(), failure.getMessage());
    assertFalse(failure.getMessage().contains(SENTINEL), failure.getMessage());
    return failure;
  }

  /** Composes host, stub provider, real stager, generation, and publication over the container. */
  private CollectionOutcome collect(
      TpM1SyntheticFixtures.Shape shape,
      DatasetId dataset,
      String rightsReference,
      TpM1AggregateGeneration generation,
      RevocationGate revocations,
      boolean withPublication)
      throws Exception {
    return collect(shape, dataset, rightsReference, generation, revocations, withPublication, null);
  }

  /**
   * The seven-arg form lets a fail-closed leg inject a custom rights resolver; a null resolver
   * selects the synthetic self-consistent one built from the request.
   */
  private CollectionOutcome collect(
      TpM1SyntheticFixtures.Shape shape,
      DatasetId dataset,
      String rightsReference,
      TpM1AggregateGeneration generation,
      RevocationGate revocations,
      boolean withPublication,
      Function<String, Optional<PublicationEvidence.Rights>> rightsResolver)
      throws Exception {
    Path base = dir.resolve(dataset.value());
    Path root = base.resolve("acquisition");
    Path pacing = base.resolve("pacing");
    Files.createDirectories(base);
    Path calendarFile = base.resolve("calendar.yaml");
    Files.writeString(calendarFile, shape.calendarYaml());
    var clock = new PacedRequestsTest.VirtualClock();
    var monotonic = new AtomicLong();
    EntitlementLookup lookup =
        (scope, now) ->
            Optional.of(
                new EntitlementEvidence(
                    "synthetic-publication-integration-test",
                    TpM1SyntheticFixtures.ACCOUNT,
                    TpM1SyntheticFixtures.SOURCE,
                    Set.of(Operation.ACQUIRE, Operation.STORE),
                    Set.of(dataset.value()),
                    new PlannedRange(shape.windowStart(), shape.windowEnd()),
                    shape.windowStart(),
                    clock.instant().plusSeconds(3_000_000),
                    true));
    try (var stub = new StubMarketDataServer()) {
      shape.serve(stub);
      var composition =
          new TpM1AcquisitionComposition(
              root,
              pacing,
              scope -> Origin.LICENSED,
              lookup,
              id -> {},
              (metadata, stagerGate, stagerClock) ->
                  new TimescaleM1Stager(
                      metadata,
                      writerSource(),
                      stagerGate,
                      new DatabaseReadiness(writerSource(), WRITER),
                      stagerClock),
              clock,
              (apiKey, pacingDirectory) ->
                  new MassiveHistoricalProvider(
                      stub.origin(),
                      apiKey,
                      new PacedRequests(
                          pacingDirectory,
                          clock,
                          millis -> {
                            clock.advance(millis);
                            monotonic.addAndGet(millis * 1_000_000L);
                          },
                          monotonic::get)),
              name ->
                  switch (name) {
                    case "MASSIVE_API_KEY" -> SECRET;
                    case "MARKET_DATA_DB_PASSWORD" -> DB_PASSWORD;
                    default -> null;
                  });
      var request =
          new TpM1Acquisition.Request(
              dataset,
              TpM1SyntheticFixtures.ACCOUNT,
              calendarFile,
              TpM1SyntheticFixtures.sha256Hex(calendarFile),
              shape.tradingDates(),
              shape.windowEnd().plusSeconds(600),
              clock.instant().plusSeconds(600),
              8,
              rightsReference);
      var purge =
          new PurgeEvidence(
              dataset,
              clock.instant(),
              Arrays.stream(PurgeInventory.Kind.values())
                  .map(kind -> new LocationResult(kind.name(), kind, Outcome.REMOVED, null))
                  .toList());
      Function<String, Optional<PublicationEvidence.Rights>> effectiveRightsResolver =
          rightsResolver != null
              ? rightsResolver
              : TpM1SyntheticFixtures.syntheticRightsResolver(request);
      TpM1AcquisitionHost host =
          withPublication
              ? new TpM1AcquisitionHost(
                  composition,
                  generation,
                  new TpM1PublicationEvidence(
                      writerSource(),
                      new DatabaseReadiness(writerSource(), WRITER),
                      revocations,
                      root,
                      clock,
                      effectiveRightsResolver))
              : new TpM1AcquisitionHost(composition, generation);
      return host.collect(request, purge);
    }
  }

  private static TpM1AggregateGeneration generationFor(DatasetId dataset) {
    return new TpM1AggregateGeneration(
        new TimescaleAggregatePreparation(
            writerSource(), new DatabaseReadiness(writerSource(), WRITER), datasetAccess(dataset)));
  }

  private static SnapshotAccess datasetAccess(DatasetId dataset) {
    return new SnapshotAccess(
        id ->
            new AccessScope(
                Operation.STORE,
                id.value(),
                TpM1SyntheticFixtures.SOURCE,
                TpM1SyntheticFixtures.ACCOUNT,
                dataset.value(),
                null),
        (scope, decision) -> {},
        Clock.systemUTC());
  }

  private static String currentPointerForProfile(Connection connection, String profile)
      throws SQLException {
    try (var statement =
        connection.prepareStatement(
            "SELECT dataset_id::text FROM market_data.dataset_current WHERE profile_id = ?")) {
      statement.setString(1, profile);
      try (var rows = statement.executeQuery()) {
        return rows.next() ? rows.getString(1) : null;
      }
    }
  }

  private static List<Path> filesNamedUnder(Path root, String fileName) {
    if (root == null || !Files.exists(root)) {
      return List.of();
    }
    try (var stream = Files.walk(root)) {
      return stream
          .filter(Files::isRegularFile)
          .filter(path -> path.getFileName().toString().equals(fileName))
          .toList();
    } catch (IOException exception) {
      throw new AssertionError(exception);
    }
  }

  private static String scalar(String sql) throws SQLException {
    try (Connection connection = adminConnection();
        Statement statement = connection.createStatement();
        var rows = statement.executeQuery(sql)) {
      assertTrue(rows.next(), "expected exactly one row for " + sql);
      return rows.getString(1);
    }
  }

  private static long count(String sql) throws SQLException {
    try (Connection connection = adminConnection();
        Statement statement = connection.createStatement();
        var rows = statement.executeQuery(sql)) {
      assertTrue(rows.next(), "expected one count row for " + sql);
      return rows.getLong(1);
    }
  }

  private static Connection adminConnection() throws SQLException {
    return DriverManager.getConnection(
        DATABASE_SERVICE.getJdbcUrl(), DATABASE_SERVICE.getUsername(), PASSWORD);
  }

  private static FluentConfiguration migration() {
    return Flyway.configure()
        .dataSource(DATABASE_SERVICE.getJdbcUrl(), "market_data_migrator", PASSWORD)
        .defaultSchema("market_data")
        .locations("classpath:db/marketdata");
  }

  private static DataSource writerSource() {
    var source = new PGSimpleDataSource();
    source.setUrl(DATABASE_SERVICE.getJdbcUrl());
    source.setUser(WRITER);
    source.setPassword(PASSWORD);
    return source;
  }

  private static void execute(String sql) throws SQLException {
    try (Connection connection =
            DriverManager.getConnection(
                DATABASE_SERVICE.getJdbcUrl(), DATABASE_SERVICE.getUsername(), PASSWORD);
        Statement statement = connection.createStatement()) {
      for (String item : sql.split(";")) {
        if (!item.isBlank()) statement.execute(item);
      }
    }
  }
}
