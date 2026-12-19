package com.melg.trading.app.marketdata;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.marketdata.AcquisitionPlan;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotPublisher;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.marketdata.acquisition.D4LineageVerifier;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import javax.sql.DataSource;

/** TimescaleDB atomic snapshot publication adapter with durable recovery inspection. */
public final class TimescaleSnapshotPublisher implements SnapshotPublisher {
  private final DataSource source;
  private final DatabaseReadiness readiness;
  private final SnapshotAccess access;
  private final Function<DatasetId, AcquisitionPlan> trustedPlans;
  private final D4LineageVerifier lineageVerifier;
  private final Function<String, Optional<PublicationEvidence.Rights>> rightsLookup;
  private final Clock clock;
  private final Runnable beforeCommit;
  private final Runnable afterCommit;
  private final Runnable beforeInspection;
  private final ControlledPublicationSql publicationSql = new ControlledPublicationSql();
  private final ControlledRollSql rollSql = new ControlledRollSql();

  public TimescaleSnapshotPublisher(
      DataSource source,
      DatabaseReadiness readiness,
      SnapshotAccess access,
      Function<DatasetId, AcquisitionPlan> trustedPlans,
      D4LineageVerifier lineageVerifier,
      Function<String, Optional<PublicationEvidence.Rights>> rightsLookup,
      Clock clock) {
    this(
        source,
        readiness,
        access,
        trustedPlans,
        lineageVerifier,
        rightsLookup,
        clock,
        () -> {},
        () -> {},
        () -> {});
  }

  TimescaleSnapshotPublisher(
      DataSource source,
      DatabaseReadiness readiness,
      SnapshotAccess access,
      Function<DatasetId, AcquisitionPlan> trustedPlans,
      D4LineageVerifier lineageVerifier,
      Function<String, Optional<PublicationEvidence.Rights>> rightsLookup,
      Clock clock,
      Runnable beforeCommit,
      Runnable afterCommit,
      Runnable beforeInspection) {
    this.source = Objects.requireNonNull(source, "source");
    this.readiness = Objects.requireNonNull(readiness, "readiness");
    this.access = Objects.requireNonNull(access, "access");
    this.trustedPlans = Objects.requireNonNull(trustedPlans, "trustedPlans");
    this.lineageVerifier = Objects.requireNonNull(lineageVerifier, "lineageVerifier");
    this.rightsLookup = Objects.requireNonNull(rightsLookup, "rightsLookup");
    this.clock = Objects.requireNonNull(clock, "clock");
    this.beforeCommit = Objects.requireNonNull(beforeCommit, "beforeCommit");
    this.afterCommit = Objects.requireNonNull(afterCommit, "afterCommit");
    this.beforeInspection = Objects.requireNonNull(beforeInspection, "beforeInspection");
  }

  @Override
  public DatasetId publish(String profileId, StagedDataset staged, PublicationEvidence evidence) {
    PublicationRequestValidator.Validated validated =
        PublicationRequestValidator.validate(
            profileId,
            staged,
            evidence,
            access,
            readiness,
            trustedPlans,
            lineageVerifier,
            rightsLookup,
            clock);
    PublicationEvidence.Rights rights = validated.rights();
    String uuid = staged.id().value();
    String contentDigest = null;
    try (Connection connection = source.getConnection()) {
      try {
        connection.setAutoCommit(false);
        ControlledPublicationSql.Status observed =
            publicationSql.status(connection, profileId, uuid);
        List<ControlledRollSql.CalendarRow> calendarRows = rollSql.calendars(connection, uuid);
        if (calendarRows.isEmpty()) {
          throw new SnapshotException("MD_SNAPSHOT_INVALID", "calendar evidence missing");
        }
        String calendarIdentity = PublicationPayloads.calendarIdentity(calendarRows);
        if (!evidence
            .calendarDigest()
            .equals(PublicationPayloads.calendarDigest(calendarIdentity))) {
          throw new SnapshotException("MD_SNAPSHOT_INVALID", "calendar digest mismatch");
        }
        contentDigest =
            PublicationPayloads.contentDigest(
                profileId, staged, evidence, rights, calendarIdentity);
        String evidenceJson =
            PublicationPayloads.evidenceJson(
                profileId, staged, evidence, rights, calendarIdentity, contentDigest);
        String prior = observed.currentDatasetId();
        publicationSql.publish(connection, profileId, uuid, prior, evidenceJson);
        beforeCommit.run();
        connection.commit();
      } catch (SnapshotException exception) {
        PublisherErrors.rollback(connection);
        throw exception;
      } catch (SQLException exception) {
        PublisherErrors.rollback(connection);
        SnapshotException mapped = PublisherErrors.mapSql(exception);
        if (mapped != null) {
          throw mapped;
        }
        return PublicationInspection.inspect(
            source, profileId, staged.id(), contentDigest, beforeInspection);
      } catch (RuntimeException exception) {
        PublisherErrors.rollback(connection);
        return PublicationInspection.inspect(
            source, profileId, staged.id(), contentDigest, beforeInspection);
      }
      try {
        afterCommit.run();
      } catch (RuntimeException exception) {
        return PublicationInspection.inspect(
            source, profileId, staged.id(), contentDigest, beforeInspection);
      }
      return staged.id();
    } catch (SQLException exception) {
      throw new SnapshotException("DB_UNREACHABLE", "database unavailable");
    }
  }
}
