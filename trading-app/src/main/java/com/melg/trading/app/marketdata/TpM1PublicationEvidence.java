package com.melg.trading.app.marketdata;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.DataAccessGate;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.core.marketdata.RevocationGate;
import com.melg.trading.core.marketdata.RollPolicy;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.marketdata.acquisition.AcquisitionLifecycle;
import com.melg.trading.marketdata.acquisition.CollectionOutcome;
import com.melg.trading.marketdata.acquisition.D4LineageVerifier;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import javax.sql.DataSource;

/**
 * Fail-closed publication seam applied after the aggregate-parity seam when staging reports STAGED
 * with a parity digest: it assembles the generation evidence package (attestation digests from the
 * persisted database rows, a single-candidate roll policy derived from the frozen plan's own
 * candidate per OD-3, the calendar digest recomputed from the persisted calendar rows per A1,
 * lineage via {@link D4LineageVerifier} against the actual frozen plan, and the operator's rights
 * reference per OD-4), publishes it atomically through {@link TimescaleSnapshotPublisher}, and
 * extends the outcome with the published dataset identity. A publication failure — or an absent
 * publisher on a writer-shaped composition — fails closed under {@value #PUBLICATION_INVALID} while
 * retaining the committed staging and parity evidence, so an un-published STAGED outcome can never
 * escape silently.
 *
 * <p>The publisher is constructed per publish call because the validator's trusted plan, STORE
 * scope, and rights resolution are run-scoped for TP-M1: the plan is frozen per collection, and the
 * account and rights reference come from the request. The roll policy is derived from the plan's
 * single contract candidate ({@link com.melg.trading.marketdata.acquisition.SingleContractPlanner}
 * plans are always single candidate), so the degenerate attestation always matches the frozen
 * contract.
 */
public final class TpM1PublicationEvidence {
  static final String PUBLICATION_INVALID = "PUBLICATION_INVALID";
  static final String SANITIZED_REASON = "Publication failed";
  static final String PROFILE_ID = "tp-m1";
  private static final String SOURCE = "massive";
  private static final String POLICY_VERSION = "tp-m1-roll/v1";

  /**
   * The POC rights attestation (the operator-supplied reference) is valid from the metadata
   * reference until revoked; revocation is enforced by the gate, not by the window. The SQL
   * publication checks the window against the database clock, so the sentinel stays inside the
   * timestamptz range. A licensed path requires an authoritative rights resolver with real windows
   * (recorded in the evidence-doc gated follow-up).
   */
  private static final Instant RIGHTS_VALID_UNTIL = Instant.parse("9999-12-31T23:59:59Z");

  private final DataSource source;
  private final DatabaseReadiness readiness;
  private final RevocationGate revocations;
  private final Clock clock;
  private final D4LineageVerifier lineageVerifier;
  private final ControlledAggregateSql aggregateSql = new ControlledAggregateSql();
  private final ControlledRollSql rollSql = new ControlledRollSql();

  public TpM1PublicationEvidence(
      DataSource source,
      DatabaseReadiness readiness,
      RevocationGate revocations,
      Path acquisitionRoot,
      Clock clock) {
    this.source = Objects.requireNonNull(source, "source");
    this.readiness = Objects.requireNonNull(readiness, "readiness");
    this.revocations = Objects.requireNonNull(revocations, "revocations");
    this.clock = Objects.requireNonNull(clock, "clock");
    this.lineageVerifier = new D4LineageVerifier(acquisitionRoot, revocations);
  }

  CollectionOutcome applyStaged(
      TpM1Acquisition.Request request, CollectionOutcome staged, AcquisitionPlan plan) {
    StagedDataset dataset = staged.staging().staged();
    try {
      SnapshotAccess access =
          new SnapshotAccess(id -> TpM1Acquisition.storeScope(request), revocationGate(), clock);
      RollPolicy policy = policyFor(plan);
      new TimescaleRollPreparation(source, readiness, access).prepare(dataset, policy);
      PublicationEvidence evidence = assemble(request, dataset, plan, policy);
      Function<String, Optional<PublicationEvidence.Rights>> rightsLookup =
          reference ->
              Optional.of(
                  new PublicationEvidence.Rights(
                      reference,
                      SOURCE,
                      request.account(),
                      request.metadataAsOf(),
                      RIGHTS_VALID_UNTIL));
      DatasetId published =
          new TimescaleSnapshotPublisher(
                  source, readiness, access, id -> plan, lineageVerifier, rightsLookup, clock)
              .publish(PROFILE_ID, dataset, evidence);
      return staged.withPublishedDatasetId(published);
    } catch (RuntimeException exception) {
      return publicationFailed(staged);
    }
  }

  /** The sanitized failure outcome: staging, dataset identity, and parity evidence are retained. */
  static CollectionOutcome publicationFailed(CollectionOutcome staged) {
    return new CollectionOutcome(
        AcquisitionLifecycle.FAILED,
        PUBLICATION_INVALID,
        SANITIZED_REASON,
        staged.datasetId(),
        staged.canonicalDigest(),
        staged.staging(),
        staged.aggregateParityDigest(),
        null);
  }

  private DataAccessGate revocationGate() {
    return (scope, now) -> {
      if (scope.datasetId() != null) {
        revocations.requireActive(new DatasetId(scope.datasetId()));
      }
    };
  }

  /**
   * The OD-3 single-candidate policy over the plan's frozen contract: the listing range is the plan
   * window (degenerate — no roll is selected for a single candidate regardless), and the digest is
   * a content digest of the canonical policy identity, deterministic per plan content.
   */
  private static RollPolicy policyFor(AcquisitionPlan plan) {
    AcquisitionPlan.ContractCandidate candidate = plan.candidates().get(0);
    PlannedRange listing = new PlannedRange(plan.windowStart(), plan.windowEnd());
    Instant cutoff = plan.windowEnd();
    String reference = plan.planId();
    RollPolicy.CutoffKind kind = RollPolicy.CutoffKind.OTHER_APPROVED;
    String identity =
        POLICY_VERSION
            + "\n"
            + candidate.root()
            + "\n"
            + candidate.contractId()
            + "\n"
            + candidate.expiry()
            + "\n"
            + listing
            + "\n"
            + cutoff
            + "\n"
            + reference
            + "\n"
            + kind;
    return new RollPolicy(
        POLICY_VERSION,
        PublicationContentDigest.sha256(identity),
        1,
        List.of(
            new RollPolicy.Candidate(
                candidate.root(),
                candidate.contractId(),
                candidate.expiry(),
                listing,
                cutoff,
                reference,
                kind)));
  }

  private PublicationEvidence assemble(
      TpM1Acquisition.Request request,
      StagedDataset dataset,
      AcquisitionPlan plan,
      RollPolicy policy) {
    String uuid = dataset.id().value();
    try (Connection connection = source.getConnection()) {
      ControlledAggregateSql.Attestation aggregate =
          aggregateSql
              .attestation(connection, uuid)
              .orElseThrow(() -> new IllegalStateException("aggregate attestation missing"));
      ControlledRollSql.RollAttestationRow roll =
          rollSql
              .attestation(connection, uuid)
              .orElseThrow(() -> new IllegalStateException("roll attestation missing"));
      String calendarDigest =
          PublicationPayloads.calendarDigest(
              PublicationPayloads.calendarIdentity(rollSql.calendars(connection, uuid)));
      PublicationEvidence.Lineage lineage = lineageVerifier.verify(plan, dataset);
      return new PublicationEvidence(
          request.rightsReference(),
          lineage,
          plan.scheduleVersion(),
          plan.scheduleHash(),
          calendarDigest,
          aggregate.mappingDigest(),
          aggregate.parityDigest(),
          policy.digest(),
          roll.rollAttestationDigest(),
          roll.projectionDigest());
    } catch (SQLException exception) {
      throw new SnapshotException("DB_UNREACHABLE", "database unavailable");
    }
  }
}
