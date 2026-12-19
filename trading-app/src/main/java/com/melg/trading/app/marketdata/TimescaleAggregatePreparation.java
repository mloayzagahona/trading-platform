package com.melg.trading.app.marketdata;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.BucketMapping;
import com.melg.trading.core.marketdata.CalendarDefinition;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DataAccessDeniedException;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.marketdata.MarketDataInputException;
import com.melg.trading.marketdata.dataset.CalendarBucketMapper;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer;
import com.melg.trading.marketdata.dataset.ReferenceCandleReducer.ReducedBucket;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;
import javax.sql.DataSource;

/** TimescaleDB aggregate preparation adapter with independent SQL/Java parity. */
public final class TimescaleAggregatePreparation {
  private static final String SCHEMA_VERSION = "d4-aggregate/v1";

  private final DataSource source;
  private final DatabaseReadiness readiness;
  private final SnapshotAccess access;
  private final UnaryOperator<List<ControlledAggregateSql.Row>> readbackCorruptor;
  private final ControlledM1StageSql m1Sql = new ControlledM1StageSql();
  private final ControlledAggregateSql aggregateSql = new ControlledAggregateSql();

  public TimescaleAggregatePreparation(
      DataSource source, DatabaseReadiness readiness, SnapshotAccess access) {
    this(source, readiness, access, rows -> rows);
  }

  TimescaleAggregatePreparation(
      DataSource source,
      DatabaseReadiness readiness,
      SnapshotAccess access,
      UnaryOperator<List<ControlledAggregateSql.Row>> readbackCorruptor) {
    this.source = Objects.requireNonNull(source, "source");
    this.readiness = Objects.requireNonNull(readiness, "readiness");
    this.access = Objects.requireNonNull(access, "access");
    this.readbackCorruptor = Objects.requireNonNull(readbackCorruptor, "readbackCorruptor");
  }

  public String prepare(
      StagedDataset staged,
      List<CalendarDefinition> calendars,
      Map<String, AccessScope.PlannedRange> listingByContract,
      Instant closedThrough) {
    Objects.requireNonNull(staged, "staged");
    Objects.requireNonNull(calendars, "calendars");
    Objects.requireNonNull(listingByContract, "listingByContract");
    Objects.requireNonNull(closedThrough, "closedThrough");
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
          AggregatePreparationErrors.dbCategory(exception), "database readiness check failed");
    } catch (RuntimeException exception) {
      throw new SnapshotException("DB_UNREACHABLE", "database readiness check failed");
    }
    String uuid = staged.id().value();
    try (Connection connection = source.getConnection()) {
      try {
        connection.setAutoCommit(false);
        String state = m1Sql.state(connection, uuid);
        if (!"STAGED".equals(state)) {
          throw AggregatePreparationErrors.invalid("generation is not staged");
        }
        ControlledM1StageSql.Evidence evidence = m1Sql.evidence(connection, uuid);
        if (evidence.metadataSourceIdentity() == null
            || !scope.source().equals(evidence.metadataSourceIdentity())) {
          throw new SnapshotException(
              "DATA_ACCESS_DENIED", "STORE scope does not match frozen source");
        }
        MarketDataMetadata metadata;
        CoverageAssessment coverage;
        try {
          metadata = AggregatePayloads.metadataFromFrozen(evidence.metadataFrozenMetadata());
          coverage = AggregatePayloads.coverageFromJson(evidence.metadataCoverage());
        } catch (RuntimeException exception) {
          throw AggregatePreparationErrors.invalid("frozen M1 metadata is invalid");
        }
        List<MinuteBar> rows = m1Sql.rows(connection, uuid);
        AggregateStagingEvidence.requireValidated(staged, evidence, metadata, coverage, rows);
        AggregateStagingEvidence.requireClosedThrough(metadata, closedThrough);
        BucketMapping mapping =
            CalendarBucketMapper.map(metadata, calendars, listingByContract, closedThrough);
        String mappingDigest = AggregatePayloads.mappingDigest(mapping, calendars, closedThrough);
        Optional<ControlledAggregateSql.Attestation> existing =
            aggregateSql.attestation(connection, uuid);
        if (existing.isPresent()) {
          ControlledAggregateSql.Attestation attestation = existing.get();
          if (SCHEMA_VERSION.equals(attestation.schemaVersion())
              && closedThrough.equals(attestation.closedThrough())
              && mappingDigest.equals(attestation.mappingDigest())) {
            return attestation.parityDigest();
          }
          throw AggregatePreparationErrors.invalid("conflicting aggregate preparation");
        }
        aggregateSql.prepare(
            connection,
            uuid,
            AggregatePayloads.calendarsJson(calendars),
            AggregatePayloads.definitionsJson(mapping),
            AggregatePayloads.membershipsJson(mapping),
            closedThrough);
        List<ControlledAggregateSql.Row> sqlRows = aggregateSql.rows(connection, uuid);
        sqlRows = readbackCorruptor.apply(sqlRows);
        List<ReducedBucket> javaRows = ReferenceCandleReducer.reduce(mapping, rows.stream());
        AggregateParity.require(sqlRows, javaRows);
        String parityDigest = AggregatePayloads.parityDigest(mappingDigest, sqlRows);
        aggregateSql.attest(
            connection, uuid, SCHEMA_VERSION, closedThrough, mappingDigest, parityDigest);
        connection.commit();
        return parityDigest;
      } catch (SnapshotException exception) {
        AggregatePreparationErrors.rollback(connection);
        throw exception;
      } catch (SQLException exception) {
        AggregatePreparationErrors.rollback(connection);
        throw AggregatePreparationErrors.sqlFailure(exception);
      } catch (RuntimeException exception) {
        AggregatePreparationErrors.rollback(connection);
        throw AggregatePreparationErrors.invalid("aggregate preparation failed");
      }
    } catch (SQLException exception) {
      throw new SnapshotException("DB_UNREACHABLE", "database unavailable");
    }
  }
}
