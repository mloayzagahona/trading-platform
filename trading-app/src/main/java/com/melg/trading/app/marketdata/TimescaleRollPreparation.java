package com.melg.trading.app.marketdata;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.MarketFrame;
import com.melg.trading.core.marketdata.RollDecision;
import com.melg.trading.core.marketdata.RollPolicy;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.core.marketdata.StrictEligibility;
import com.melg.trading.marketdata.MarketDataInputException;
import com.melg.trading.marketdata.dataset.CausalRollSelector;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer.ReducedBucket;
import com.melg.trading.marketdata.dataset.RollEligibilityProjector;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;

/** TimescaleDB causal roll-map and strict-eligibility preparation adapter. */
public final class TimescaleRollPreparation {
  private static final String SCHEMA_VERSION = "d4-roll/v1";

  private final DataSource source;
  private final DatabaseReadiness readiness;
  private final SnapshotAccess access;
  private final ControlledM1StageSql m1Sql = new ControlledM1StageSql();
  private final ControlledAggregateSql aggregateSql = new ControlledAggregateSql();
  private final ControlledRollSql rollSql = new ControlledRollSql();

  public TimescaleRollPreparation(
      DataSource source, DatabaseReadiness readiness, SnapshotAccess access) {
    this.source = Objects.requireNonNull(source, "source");
    this.readiness = Objects.requireNonNull(readiness, "readiness");
    this.access = Objects.requireNonNull(access, "access");
  }

  public String prepare(StagedDataset staged, RollPolicy policy) {
    Objects.requireNonNull(staged, "staged");
    Objects.requireNonNull(policy, "policy");
    AccessScope scope;
    try {
      scope = access.requireDataset(AccessScope.Operation.STORE, staged.id());
    } catch (DataAccessDeniedException exception) {
      throw new SnapshotException("DATA_ACCESS_DENIED", "STORE entitlement denied");
    }
    try {
      readiness.verify();
    } catch (MarketDataInputException exception) {
      throw new SnapshotException(
          RollPreparationErrors.dbCategory(exception), "database readiness check failed");
    } catch (RuntimeException exception) {
      throw new SnapshotException("DB_UNREACHABLE", "database readiness check failed");
    }
    String uuid = staged.id().value();
    try (Connection connection = source.getConnection()) {
      try {
        connection.setAutoCommit(false);
        if (!"STAGED".equals(m1Sql.state(connection, uuid))) {
          throw RollPreparationErrors.invalid("generation is not staged");
        }
        Optional<ControlledAggregateSql.Attestation> aggregate =
            aggregateSql.attestation(connection, uuid);
        if (aggregate.isEmpty()) {
          throw new SnapshotException(
              "MD_ROLL_EVIDENCE_MISSING", "aggregate preparation evidence missing");
        }
        ControlledM1StageSql.Evidence evidence = m1Sql.evidence(connection, uuid);
        if (evidence.metadataSourceIdentity() == null
            || !scope.source().equals(evidence.metadataSourceIdentity())) {
          throw new SnapshotException(
              "DATA_ACCESS_DENIED", "STORE scope does not match frozen source");
        }
        ControlledAggregateSql.Attestation aggregateAttestation = aggregate.get();
        Optional<ControlledRollSql.RollAttestationRow> existing =
            rollSql.attestation(connection, uuid);
        if (existing.isPresent()) {
          ControlledRollSql.RollAttestationRow row = existing.get();
          if (SCHEMA_VERSION.equals(row.schemaVersion())
              && Objects.equals(policy.version(), row.policyVersion())
              && Objects.equals(policy.digest(), row.policyDigest())
              && aggregateAttestation.mappingDigest().equals(row.mappingDigest())) {
            return row.rollAttestationDigest();
          }
          throw RollPreparationErrors.invalid("conflicting roll preparation");
        }
        List<ControlledAggregateSql.Row> rows = aggregateSql.rows(connection, uuid);
        List<ReducedBucket> persistedBuckets = RollPayloads.reducedBucketsFromRows(rows);
        List<CalendarDefinition> calendars =
            RollPayloads.calendarsFromRows(rollSql.calendars(connection, uuid));
        if (calendars.isEmpty()) {
          throw new SnapshotException("MD_ROLL_EVIDENCE_MISSING", "dated calendar is missing");
        }
        List<ReducedBucket> dailyBuckets =
            persistedBuckets.stream()
                .filter(bucket -> bucket.definition().key().frame() == MarketFrame.D1)
                .toList();
        List<RollDecision> decisions =
            CausalRollSelector.select(
                policy, calendars, dailyBuckets, aggregateAttestation.closedThrough());
        List<StrictEligibility> projection =
            RollEligibilityProjector.project(persistedBuckets, decisions);
        String decisionsDigest = RollPayloads.decisionsDigest(decisions);
        String projectionDigest = RollPayloads.projectionDigest(projection);
        String rollDigest =
            RollPayloads.rollAttestationDigest(
                SCHEMA_VERSION,
                policy.version(),
                policy.digest(),
                aggregateAttestation.mappingDigest(),
                aggregateAttestation.closedThrough(),
                decisionsDigest,
                projectionDigest);
        rollSql.prepare(
            connection,
            uuid,
            RollPayloads.policyJson(policy),
            RollPayloads.decisionsJson(decisions),
            RollPayloads.projectionJson(projection));
        rollSql.attest(
            connection,
            uuid,
            SCHEMA_VERSION,
            policy.version(),
            policy.digest(),
            aggregateAttestation.mappingDigest(),
            aggregateAttestation.closedThrough(),
            decisionsDigest,
            projectionDigest,
            rollDigest);
        connection.commit();
        return rollDigest;
      } catch (SnapshotException exception) {
        RollPreparationErrors.rollback(connection);
        throw exception;
      } catch (SQLException exception) {
        RollPreparationErrors.rollback(connection);
        throw RollPreparationErrors.sqlFailure(exception);
      } catch (RuntimeException exception) {
        RollPreparationErrors.rollback(connection);
        throw RollPreparationErrors.invalid("roll preparation failed");
      }
    } catch (SQLException exception) {
      throw new SnapshotException("DB_UNREACHABLE", "database unavailable");
    }
  }
}
