package com.melg.trading.app.marketdata;

import com.melg.trading.app.DatabaseReadiness;
import com.melg.trading.core.Timeframe;
import com.melg.trading.core.marketdata.AccessScope;
import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.DatasetStager;
import com.melg.trading.core.marketdata.MarketDataMetadata;
import com.melg.trading.core.marketdata.MinuteBar;
import com.melg.trading.core.marketdata.Quality;
import com.melg.trading.core.marketdata.StagedDataset;
import com.melg.trading.core.marketdata.StagingResult;
import com.melg.trading.marketdata.MarketDataInputException;
import com.melg.trading.marketdata.dataset.CanonicalM1;
import com.melg.trading.marketdata.dataset.M1Exception;
import com.melg.trading.marketdata.dataset.MinuteCoverage;
import com.melg.trading.marketdata.governance.EntitlementGate;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.postgresql.PGConnection;
import tools.jackson.databind.json.JsonMapper;

/**
 * Staging/reconcile runtime for canonical M1 artifacts. Re-verifies the artifact before any
 * database side effect, authorizes STORE entitlement, confirms V002 readiness, serializes attempts
 * per dataset ID, copies rows directly into the final {@code candle_1m} hypertable, and streams
 * stored rows back inside the same transaction before committing frozen metadata/evidence and a
 * matching attestation atomically. Never publishes, never writes {@code dataset_current}, never
 * exposes staged data to the reader.
 */
public final class TimescaleM1Stager implements DatasetStager {
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Pattern DB_CATEGORY = Pattern.compile("\\bDB_[A-Za-z_]+\\b");

  private final MarketDataMetadata metadata;
  private final DataSource source;
  private final EntitlementGate gate;
  private final DatabaseReadiness readiness;
  private final Runnable beforeCopy;
  private final Runnable afterLocked;

  public TimescaleM1Stager(
      MarketDataMetadata metadata,
      DataSource source,
      EntitlementGate gate,
      DatabaseReadiness readiness) {
    this(metadata, source, gate, readiness, () -> {}, () -> {});
  }

  TimescaleM1Stager(
      MarketDataMetadata metadata,
      DataSource source,
      EntitlementGate gate,
      DatabaseReadiness readiness,
      Runnable beforeCopy,
      Runnable afterLocked) {
    this.metadata = Objects.requireNonNull(metadata, "metadata");
    this.source = Objects.requireNonNull(source, "source");
    this.gate = Objects.requireNonNull(gate, "gate");
    this.readiness = Objects.requireNonNull(readiness, "readiness");
    // Test-only seams: beforeCopy fires during the COPY; afterLocked fires after the per-ID
    // advisory lock is acquired inside the transaction. Neither is invoked in production.
    this.beforeCopy = Objects.requireNonNull(beforeCopy, "beforeCopy");
    this.afterLocked = Objects.requireNonNull(afterLocked, "afterLocked");
  }

  /* ---------------- public port ---------------- */

  @Override
  public StagingResult stage(DatasetId id, Path artifact) {
    VerifiedArtifact verified;
    try {
      verified = verifyArtifact(artifact);
    } catch (M1Exception ex) {
      return StagingResult.rejected(ex.code().name(), "artifact verification failed");
    } catch (Throwable ex) {
      return StagingResult.unavailable("M1_UNAVAILABLE", "artifact unreadable");
    }
    StagingResult early = earlyGate(id, false);
    if (early != null) {
      return early;
    }
    String uuid;
    try {
      uuid = uuidOf(id);
    } catch (IllegalArgumentException ex) {
      return StagingResult.rejected("M1_INPUT_INVALID", "dataset ID must be a UUID");
    }
    return execute(id, verified, uuid, true);
  }

  @Override
  public StagingResult reconcile(DatasetId id, Path artifact) {
    VerifiedArtifact verified;
    try {
      verified = verifyArtifact(artifact);
    } catch (M1Exception ex) {
      return StagingResult.rejected(ex.code().name(), "artifact verification failed");
    } catch (Throwable ex) {
      return StagingResult.unavailable("M1_UNAVAILABLE", "artifact unreadable");
    }
    StagingResult early = earlyGate(id, true);
    if (early != null) {
      return early;
    }
    String uuid;
    try {
      uuid = uuidOf(id);
    } catch (IllegalArgumentException ex) {
      return StagingResult.rejected("M1_INPUT_INVALID", "dataset ID must be a UUID");
    }
    return execute(id, verified, uuid, false);
  }

  /* ---------------- artifact verification ---------------- */

  private VerifiedArtifact verifyArtifact(Path artifact) {
    List<MinuteBar> bars;
    try (var stream = CanonicalM1.open(artifact, metadata)) {
      bars = stream.toList();
    } catch (M1Exception ex) {
      throw ex;
    } catch (Throwable ex) {
      throw new M1Exception(M1Exception.Code.M1_ARTIFACT_INVALID, "artifact unreadable");
    }
    CoverageAssessment coverage = MinuteCoverage.assess(metadata, bars.stream());
    if (coverage.unknownMinutes() > 0) {
      throw new M1Exception(M1Exception.Code.M1_COVERAGE_UNRESOLVED, "unknown eligible minutes");
    }
    String metadataDigest = CanonicalM1.metadataDigest(metadata);
    String digest = CanonicalM1.logicalDigest(bars, coverage, metadataDigest);
    return new VerifiedArtifact(bars, coverage, metadataDigest, digest);
  }

  private StagingResult earlyGate(DatasetId id, boolean reconcile) {
    try {
      gate.require(
          new AccessScope(
              AccessScope.Operation.STORE, id.value(), "synthetic-m1", null, id.value(), null),
          Instant.now());
    } catch (RuntimeException ex) {
      return StagingResult.rejected("DATA_ACCESS_DENIED", "STORE entitlement denied");
    }
    try {
      readiness.verify();
    } catch (MarketDataInputException ex) {
      if (reconcile) {
        return StagingResult.unavailable(dbCategory(ex), "database unavailable");
      }
      return StagingResult.rejected(dbCategory(ex), "database readiness check failed");
    } catch (RuntimeException ex) {
      if (reconcile) {
        return StagingResult.unavailable("DB_UNREACHABLE", "database unavailable");
      }
      return StagingResult.rejected("DB_UNREACHABLE", "database readiness check failed");
    }
    return null;
  }

  private static String dbCategory(Throwable ex) {
    Matcher m = DB_CATEGORY.matcher(ex.getMessage() == null ? "" : ex.getMessage());
    if (m.find()) {
      return m.group();
    }
    return "M1_UNAVAILABLE";
  }

  private static String uuidOf(DatasetId id) {
    try {
      UUID.fromString(id.value());
      return id.value();
    } catch (IllegalArgumentException ex) {
      throw new IllegalArgumentException("dataset ID must be a UUID", ex);
    }
  }

  /* ---------------- transaction flow ---------------- */

  private StagingResult execute(
      DatasetId id, VerifiedArtifact verified, String uuid, boolean stage) {
    try (Connection connection = source.getConnection()) {
      connection.setAutoCommit(false);
      try {
        acquireLock(connection, uuid);
        afterLocked.run();
        GenerationState state = readGenerationState(connection, uuid);
        if (state == GenerationState.STAGED) {
          StageEvidence evidence = loadStageEvidence(connection, uuid);
          StageOutcome outcome = classifyStage(verified, evidence);
          if (outcome == StageOutcome.STAGED) {
            return StagingResult.staged(stagedDataset(id, verified));
          }
          if (outcome == StageOutcome.DIFFERENT_CONTENT) {
            return StagingResult.rejected(
                "M1_KEY_CONFLICT", "dataset ID already staged with different content");
          }
          // MISMATCH: commit quarantine inside the same transaction.
          quarantineCommitted(connection, uuid);
          connection.commit();
          return StagingResult.quarantined("M1_MISMATCH", "stored stage mismatch");
        }
        if (state == GenerationState.QUARANTINED) {
          return StagingResult.rejected("M1_QUARANTINED", "dataset ID is quarantined");
        }
        if (state == GenerationState.PUBLISHED || state == GenerationState.UNKNOWN) {
          return StagingResult.rejected("M1_MISMATCH", "generation is not stageable");
        }
        // NONE: orphan evidence, retryable absence, or fresh stage.
        long rowCount = countRows(connection, uuid);
        long metadataCount = countRelation(connection, "dataset_metadata", uuid);
        long attestationCount = countRelation(connection, "dataset_attestation", uuid);
        if (rowCount > 0 || metadataCount > 0 || attestationCount > 0) {
          quarantineCommitted(connection, uuid);
          connection.commit();
          return StagingResult.quarantined("M1_MISMATCH", "orphan staged evidence");
        }
        if (!stage) {
          // Reconcile with no committed stage: retryable absence, no mutation.
          return StagingResult.retryable("no committed stage");
        }
        writeAll(connection, uuid, verified);
        connection.commit();
        return StagingResult.staged(stagedDataset(id, verified));
      } catch (Throwable ex) {
        rollback(connection);
        if (ex instanceof StageInterruptedException) {
          return StagingResult.retryable("interrupted before commit");
        }
        return probeAfterFailure(id, verified, uuid, ex);
      }
    } catch (SQLException ex) {
      return StagingResult.unavailable("DB_UNREACHABLE", "database unavailable");
    }
  }

  /** Reads committed state, recomputes what it holds, and yields the artifact verdict. */
  private StageOutcome classifyStage(VerifiedArtifact verified, StageEvidence evidence) {
    boolean artifactMatch =
        evidence.metadataDigest() != null
            && evidence.metadataDigest().equals(verified.digest())
            && evidence.attestationDigest() != null
            && evidence.attestationDigest().equals(verified.digest())
            && Objects.equals(evidence.metadataSourceIdentity(), metadata.sourceIdentity())
            && Objects.equals(evidence.metadataSchemaVersion(), CanonicalM1.SCHEMA_VERSION)
            && Objects.equals(evidence.attestationSchemaVersion(), CanonicalM1.SCHEMA_VERSION)
            && evidence.attestationRowCount() == (long) verified.bars().size()
            && Objects.equals(evidence.metadataCoverage(), verified.coverage())
            && Objects.equals(evidence.attestationCoverage(), verified.coverage())
            && barsEqual(evidence.rows(), verified.bars());
    if (artifactMatch) {
      return StageOutcome.STAGED;
    }
    boolean frozenMetadataMatches =
        jsonEquals(evidence.metadataFrozenMetadata(), frozenMetadataJson());
    boolean internallyConsistent =
        evidence.metadataRowPresent()
            && evidence.attestationRowPresent()
            && evidence.metadataDigest().equals(evidence.attestationDigest())
            && evidence.attestationDigest().equals(evidence.storedDigest())
            && evidence.attestationRowCount() == (long) evidence.rows().size()
            && Objects.equals(evidence.metadataCoverage(), evidence.attestationCoverage())
            && frozenMetadataMatches;
    if (internallyConsistent) {
      return StageOutcome.DIFFERENT_CONTENT;
    }
    return StageOutcome.MISMATCH;
  }

  /* ---------------- copy & persist ---------------- */

  private void writeAll(Connection connection, String uuid, VerifiedArtifact verified)
      throws SQLException {
    insertGeneration(connection, uuid, "STAGED");
    insertRows(connection, uuid, verified.bars());
    insertMetadata(connection, uuid, verified);
    insertAttestation(connection, uuid, verified);
    readbackAndCheck(connection, uuid, verified);
  }

  private void insertRows(Connection connection, String uuid, List<MinuteBar> bars)
      throws SQLException {
    String sql =
        "COPY market_data.candle_1m (dataset_id, contract_id, timeframe, bar_start, bar_end,"
            + " session_date, root, venue, ticker, open, high, low, close, volume,"
            + " dollar_volume, trade_count, source_bar_count, expected_trading_minutes,"
            + " observed_minutes, verified_no_trade_minutes, quality, source)"
            + " FROM STDIN WITH (FORMAT text)";
    Map<String, MarketDataMetadata.ContractTick> ticks = new LinkedHashMap<>();
    for (var tick : metadata.contracts()) {
      ticks.put(tick.contractId(), tick);
    }
    PGConnection pg = (PGConnection) connection;
    var copy = pg.getCopyAPI().copyIn(sql);
    boolean copyFaultFired = false;
    try {
      for (MinuteBar bar : bars) {
        MarketDataMetadata.ContractTick tick = ticks.get(bar.contractId());
        if (tick == null) {
          throw new IllegalStateException("tick not declared for contract");
        }
        String sessionDate = bar.barStart().atZone(ZoneOffset.UTC).toLocalDate().toString();
        String line =
            String.join(
                "\t",
                escape(uuid),
                escape(bar.contractId()),
                escape(bar.timeframe().label()),
                escape(bar.barStart().toString()),
                escape(bar.barEnd().toString()),
                escape(sessionDate),
                escape(tick.root()),
                escape(tick.venue()),
                escape(tick.ticker()),
                escape(bar.open().toPlainString()),
                escape(bar.high().toPlainString()),
                escape(bar.low().toPlainString()),
                escape(bar.close().toPlainString()),
                String.valueOf(bar.volume()),
                bar.dollarVolume() == null ? "\\N" : escape(bar.dollarVolume().toPlainString()),
                bar.tradeCount() == null ? "\\N" : String.valueOf(bar.tradeCount()),
                String.valueOf(bar.sourceBarCount()),
                String.valueOf(bar.expectedTradingMinutes()),
                String.valueOf(bar.observedMinutes()),
                String.valueOf(bar.verifiedNoTradeMinutes()),
                escape(bar.quality().name()),
                escape(bar.source()));
        byte[] bytes = (line + "\n").getBytes(StandardCharsets.UTF_8);
        copy.writeToCopy(bytes, 0, bytes.length);
        if (!copyFaultFired) {
          copyFaultFired = true;
          beforeCopy.run();
        }
      }
      copy.endCopy();
    } catch (Throwable ex) {
      try {
        copy.cancelCopy();
      } catch (Throwable ignored) {
        // best effort
      }
      if (ex instanceof SQLException e) {
        throw e;
      }
      throw new SQLException("COPY failed", ex);
    }
  }

  private void insertGeneration(Connection connection, String uuid, String state)
      throws SQLException {
    try (var ps =
        connection.prepareStatement(
            "INSERT INTO market_data.dataset_generation (dataset_id, state)"
                + " VALUES (?::uuid, ?)")) {
      ps.setString(1, uuid);
      ps.setString(2, state);
      ps.executeUpdate();
    }
  }

  private void insertMetadata(Connection connection, String uuid, VerifiedArtifact verified)
      throws SQLException {
    String frozen = frozenMetadataJson();
    String coverage = coverageJson(verified.coverage());
    try (var ps =
        connection.prepareStatement(
            "INSERT INTO market_data.dataset_metadata"
                + " (dataset_id, source_identity, schema_version, logical_digest,"
                + "  frozen_metadata, coverage) VALUES (?::uuid, ?, ?, ?, ?::jsonb, ?::jsonb)")) {
      ps.setString(1, uuid);
      ps.setString(2, metadata.sourceIdentity());
      ps.setString(3, CanonicalM1.SCHEMA_VERSION);
      ps.setString(4, verified.digest());
      ps.setString(5, frozen);
      ps.setString(6, coverage);
      ps.executeUpdate();
    }
  }

  private void insertAttestation(Connection connection, String uuid, VerifiedArtifact verified)
      throws SQLException {
    String coverage = coverageJson(verified.coverage());
    try (var ps =
        connection.prepareStatement(
            "INSERT INTO market_data.dataset_attestation"
                + " (dataset_id, schema_version, logical_digest, row_count, coverage)"
                + " VALUES (?::uuid, ?, ?, ?, ?::jsonb)")) {
      ps.setString(1, uuid);
      ps.setString(2, CanonicalM1.SCHEMA_VERSION);
      ps.setString(3, verified.digest());
      ps.setLong(4, verified.bars().size());
      ps.setString(5, coverage);
      ps.executeUpdate();
    }
  }

  /** Reads stored rows back inside the transaction and recomputes the digest. */
  private void readbackAndCheck(Connection connection, String uuid, VerifiedArtifact verified)
      throws SQLException {
    List<MinuteBar> stored = readRows(connection, uuid);
    if (!barsEqual(stored, verified.bars())) {
      throw new StageInterruptedException("readback rows differ");
    }
    String digest =
        CanonicalM1.logicalDigest(stored, verified.coverage(), verified.metadataDigest());
    if (!digest.equals(verified.digest())) {
      throw new StageInterruptedException("readback digest mismatch");
    }
  }

  /* ---------------- readback / state inspection ---------------- */

  private List<MinuteBar> readRows(Connection connection, String uuid) throws SQLException {
    List<MinuteBar> rows = new ArrayList<>();
    try (var ps =
        connection.prepareStatement(
            "SELECT contract_id, timeframe, bar_start, bar_end, open, high, low, close, volume,"
                + " dollar_volume, trade_count, source_bar_count, expected_trading_minutes,"
                + " observed_minutes, verified_no_trade_minutes, quality, source"
                + " FROM market_data.candle_1m WHERE dataset_id = ?::uuid"
                + " ORDER BY contract_id, bar_start")) {
      ps.setString(1, uuid);
      try (var rs = ps.executeQuery()) {
        while (rs.next()) {
          Object tradeCountValue = rs.getObject("trade_count");
          rows.add(
              new MinuteBar(
                  rs.getString("contract_id"),
                  Timeframe.fromLabel(rs.getString("timeframe")),
                  rs.getTimestamp("bar_start").toInstant(),
                  rs.getTimestamp("bar_end").toInstant(),
                  rs.getBigDecimal("open"),
                  rs.getBigDecimal("high"),
                  rs.getBigDecimal("low"),
                  rs.getBigDecimal("close"),
                  rs.getLong("volume"),
                  rs.getBigDecimal("dollar_volume"),
                  tradeCountValue == null ? null : ((Number) tradeCountValue).longValue(),
                  rs.getInt("source_bar_count"),
                  rs.getInt("expected_trading_minutes"),
                  rs.getInt("observed_minutes"),
                  rs.getInt("verified_no_trade_minutes"),
                  Quality.valueOf(rs.getString("quality")),
                  rs.getString("source")));
        }
      }
    }
    return rows;
  }

  private StageEvidence loadStageEvidence(Connection connection, String uuid) throws SQLException {
    String metadataSourceIdentity = null;
    String metadataSchemaVersion = null;
    String metadataDigest = null;
    String metadataFrozenMetadata = null;
    CoverageAssessment metadataCoverage = null;
    try (var ps =
        connection.prepareStatement(
            "SELECT source_identity, schema_version, logical_digest, frozen_metadata, coverage"
                + " FROM market_data.dataset_metadata WHERE dataset_id = ?::uuid")) {
      ps.setString(1, uuid);
      try (var rs = ps.executeQuery()) {
        if (rs.next()) {
          metadataSourceIdentity = rs.getString("source_identity");
          metadataSchemaVersion = rs.getString("schema_version");
          metadataDigest = rs.getString("logical_digest");
          metadataFrozenMetadata = rs.getString("frozen_metadata");
          metadataCoverage = readCoverage(rs.getString("coverage"));
        }
      }
    }
    String attestationSchemaVersion = null;
    String attestationDigest = null;
    long attestationRowCount = -1;
    CoverageAssessment attestationCoverage = null;
    try (var ps =
        connection.prepareStatement(
            "SELECT schema_version, logical_digest, row_count, coverage"
                + " FROM market_data.dataset_attestation WHERE dataset_id = ?::uuid")) {
      ps.setString(1, uuid);
      try (var rs = ps.executeQuery()) {
        if (rs.next()) {
          attestationSchemaVersion = rs.getString("schema_version");
          attestationDigest = rs.getString("logical_digest");
          attestationRowCount = rs.getLong("row_count");
          attestationCoverage = readCoverage(rs.getString("coverage"));
        }
      }
    }
    List<MinuteBar> rows = readRows(connection, uuid);
    CoverageAssessment storedCoverage = attestationCoverage;
    String storedDigest = null;
    if (attestationCoverage != null && !rows.isEmpty()) {
      storedDigest =
          CanonicalM1.logicalDigest(
              rows, attestationCoverage, CanonicalM1.metadataDigest(metadata));
    }
    return new StageEvidence(
        uuid,
        metadataSourceIdentity,
        metadataSchemaVersion,
        metadataDigest,
        metadataCoverage,
        metadataFrozenMetadata,
        attestationSchemaVersion,
        attestationDigest,
        attestationRowCount,
        attestationCoverage,
        rows,
        storedDigest);
  }

  private CoverageAssessment readCoverage(String json) {
    try {
      Map<String, Object> map = JSON.readValue(json, Map.class);
      return new CoverageAssessment(
          ((Number) map.get("expected")).longValue(),
          ((Number) map.get("observed")).longValue(),
          ((Number) map.get("verifiedNoTrade")).longValue(),
          ((Number) map.get("scheduledClosure")).longValue(),
          ((Number) map.get("unknown")).longValue());
    } catch (Exception ex) {
      return null;
    }
  }

  private GenerationState readGenerationState(Connection connection, String uuid)
      throws SQLException {
    try (var ps =
        connection.prepareStatement(
            "SELECT state FROM market_data.dataset_generation WHERE dataset_id = ?::uuid")) {
      ps.setString(1, uuid);
      try (var rs = ps.executeQuery()) {
        if (!rs.next()) {
          return GenerationState.NONE;
        }
        String state = rs.getString("state");
        return switch (state) {
          case "STAGED" -> GenerationState.STAGED;
          case "QUARANTINED" -> GenerationState.QUARANTINED;
          case "PUBLISHED" -> GenerationState.PUBLISHED;
          default -> GenerationState.UNKNOWN;
        };
      }
    }
  }

  private long countRows(Connection connection, String uuid) throws SQLException {
    try (var ps =
        connection.prepareStatement(
            "SELECT count(*) FROM market_data.candle_1m WHERE dataset_id = ?::uuid")) {
      ps.setString(1, uuid);
      try (var rs = ps.executeQuery()) {
        rs.next();
        return rs.getLong(1);
      }
    }
  }

  private long countRelation(Connection connection, String table, String uuid) throws SQLException {
    try (var ps =
        connection.prepareStatement(
            "SELECT count(*) FROM market_data." + table + " WHERE dataset_id = ?::uuid")) {
      ps.setString(1, uuid);
      try (var rs = ps.executeQuery()) {
        rs.next();
        return rs.getLong(1);
      }
    }
  }

  private void acquireLock(Connection connection, String uuid) throws SQLException {
    try (var statement = connection.createStatement()) {
      statement.execute("SELECT pg_advisory_xact_lock(hashtextextended('" + uuid + "', 0))");
    }
  }

  private void quarantineCommitted(Connection connection, String uuid) throws SQLException {
    try (var ps =
        connection.prepareStatement(
            "INSERT INTO market_data.dataset_generation (dataset_id, state)"
                + " VALUES (?::uuid, 'QUARANTINED')"
                + " ON CONFLICT (dataset_id) DO UPDATE SET state = 'QUARANTINED'")) {
      ps.setString(1, uuid);
      ps.executeUpdate();
    }
  }

  private void rollback(Connection connection) {
    try {
      if (!connection.getAutoCommit() && !connection.isClosed()) {
        connection.rollback();
      }
    } catch (SQLException ignored) {
      // best effort
    }
  }

  /* ---------------- uncertain acknowledgement ---------------- */

  private StagingResult probeAfterFailure(
      DatasetId id, VerifiedArtifact verified, String uuid, Throwable cause) {
    try (Connection connection = source.getConnection()) {
      connection.setAutoCommit(true);
      GenerationState state = readGenerationState(connection, uuid);
      if (state == GenerationState.STAGED) {
        StageEvidence evidence = loadStageEvidence(connection, uuid);
        StageOutcome outcome = classifyStage(verified, evidence);
        if (outcome == StageOutcome.STAGED) {
          return StagingResult.staged(stagedDataset(id, verified));
        }
        if (outcome == StageOutcome.DIFFERENT_CONTENT) {
          return StagingResult.rejected(
              "M1_KEY_CONFLICT", "dataset ID already staged with different content");
        }
        // MISMATCH: apply quarantine via a fresh committed transaction.
        try (Connection probe = source.getConnection()) {
          probe.setAutoCommit(false);
          try {
            acquireLock(probe, uuid);
            quarantineCommitted(probe, uuid);
            probe.commit();
          } catch (Throwable inner) {
            try {
              probe.rollback();
            } catch (SQLException ignored) {
              // best effort
            }
            throw new IllegalStateException("quarantine commit failed", inner);
          }
        }
        return StagingResult.quarantined("M1_MISMATCH", "stored stage mismatch");
      }
      if (state == GenerationState.QUARANTINED) {
        return StagingResult.rejected("M1_QUARANTINED", "dataset ID is quarantined");
      }
      if (state == GenerationState.PUBLISHED || state == GenerationState.UNKNOWN) {
        return StagingResult.rejected("M1_MISMATCH", "generation is not stageable");
      }
      return StagingResult.retryable("interrupted before commit");
    } catch (Throwable ex) {
      return StagingResult.unavailable("DB_UNREACHABLE", "database unavailable");
    }
  }

  /* ---------------- JSON & escape helpers ---------------- */

  private String frozenMetadataJson() {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("sourceIdentity", metadata.sourceIdentity());
    m.put(
        "contracts",
        metadata.contracts().stream()
            .map(c -> {
              Map<String, Object> entry = new LinkedHashMap<>();
              entry.put("root", c.root());
              entry.put("venue", c.venue());
              entry.put("ticker", c.ticker());
              entry.put("contractId", c.contractId());
              entry.put("tickSize", c.tickSize().stripTrailingZeros().toPlainString());
              return entry;
            })
            .toList());
    m.put(
        "windows",
        metadata.windows().stream()
            .map(w -> {
              Map<String, Object> entry = new LinkedHashMap<>();
              entry.put("contractId", w.contractId());
              entry.put("start", w.start().toString());
              entry.put("end", w.end().toString());
              return entry;
            })
            .toList());
    Map<String, Object> schedule = new LinkedHashMap<>();
    schedule.put("version", metadata.schedule().version());
    schedule.put("start", metadata.schedule().start().toString());
    schedule.put("end", metadata.schedule().end().toString());
    m.put("schedule", schedule);
    m.put(
        "noTradeEvidence",
        metadata.noTradeEvidence().stream()
            .map(e -> {
              Map<String, Object> entry = new LinkedHashMap<>();
              entry.put("contractId", e.contractId());
              entry.put("minuteStart", e.minuteStart().toString());
              entry.put("kind", e.kind().name());
              entry.put("reason", e.reason());
              return entry;
            })
            .toList());
    m.put("manifestHashes", metadata.manifestHashes());
    try {
      return JSON.writeValueAsString(m);
    } catch (Exception ex) {
      throw new IllegalStateException("metadata serialization failed", ex);
    }
  }

  private String coverageJson(CoverageAssessment coverage) {
    Map<String, Object> c = new LinkedHashMap<>();
    c.put("expected", coverage.expectedTradingMinutes());
    c.put("observed", coverage.observedMinutes());
    c.put("verifiedNoTrade", coverage.verifiedNoTradeMinutes());
    c.put("scheduledClosure", coverage.scheduledClosureMinutes());
    c.put("unknown", coverage.unknownMinutes());
    try {
      return JSON.writeValueAsString(c);
    } catch (Exception ex) {
      throw new IllegalStateException("coverage serialization failed", ex);
    }
  }

  private static boolean jsonEquals(String a, String b) {
    if (a == null || b == null) return false;
    try {
      return JSON.readTree(a).equals(JSON.readTree(b));
    } catch (Exception ex) {
      return false;
    }
  }

  private static String escape(String value) {
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      switch (c) {
        case '\\' -> sb.append("\\\\");
        case '\n' -> sb.append("\\n");
        case '\r' -> sb.append("\\r");
        case '\t' -> sb.append("\\t");
        case '\b' -> sb.append("\\b");
        case '\f' -> sb.append("\\f");
        default -> sb.append(c);
      }
    }
    return sb.toString();
  }

  /* ---------------- equality & identity helpers ---------------- */

  private static boolean barsEqual(List<MinuteBar> a, List<MinuteBar> b) {
    if (a.size() != b.size()) return false;
    for (int i = 0; i < a.size(); i++) {
      MinuteBar x = a.get(i);
      MinuteBar y = b.get(i);
      if (!x.contractId().equals(y.contractId())
          || x.timeframe() != y.timeframe()
          || !x.barStart().equals(y.barStart())
          || !x.barEnd().equals(y.barEnd())
          || x.open().compareTo(y.open()) != 0
          || x.high().compareTo(y.high()) != 0
          || x.low().compareTo(y.low()) != 0
          || x.close().compareTo(y.close()) != 0
          || x.volume() != y.volume()
          || !nullableEquals(x.dollarVolume(), y.dollarVolume())
          || !nullableLongEquals(x.tradeCount(), y.tradeCount())
          || x.sourceBarCount() != y.sourceBarCount()
          || x.expectedTradingMinutes() != y.expectedTradingMinutes()
          || x.observedMinutes() != y.observedMinutes()
          || x.verifiedNoTradeMinutes() != y.verifiedNoTradeMinutes()
          || x.quality() != y.quality()
          || !x.source().equals(y.source())) {
        return false;
      }
    }
    return true;
  }

  private static boolean nullableEquals(BigDecimal a, BigDecimal b) {
    if (a == null || b == null) return a == b;
    return a.compareTo(b) == 0;
  }

  private static boolean nullableLongEquals(Long a, Long b) {
    return Objects.equals(a, b);
  }

  private StagedDataset stagedDataset(DatasetId id, VerifiedArtifact verified) {
    return new StagedDataset(id, verified.digest(), verified.coverage());
  }

  /* ---------------- records & enums ---------------- */

  private record VerifiedArtifact(
      List<MinuteBar> bars, CoverageAssessment coverage, String metadataDigest, String digest) {}

  private record StageEvidence(
      String uuid,
      String metadataSourceIdentity,
      String metadataSchemaVersion,
      String metadataDigest,
      CoverageAssessment metadataCoverage,
      String metadataFrozenMetadata,
      String attestationSchemaVersion,
      String attestationDigest,
      long attestationRowCount,
      CoverageAssessment attestationCoverage,
      List<MinuteBar> rows,
      String storedDigest) {
    boolean metadataRowPresent() {
      return metadataDigest() != null
          && metadataSourceIdentity() != null
          && metadataSchemaVersion() != null;
    }

    boolean attestationRowPresent() {
      return attestationDigest() != null
          && attestationSchemaVersion() != null
          && attestationRowCount() >= 0;
    }
  }

  private enum GenerationState {
    NONE,
    STAGED,
    PUBLISHED,
    QUARANTINED,
    UNKNOWN
  }

  private enum StageOutcome {
    STAGED,
    DIFFERENT_CONTENT,
    MISMATCH
  }

  private static class StageInterruptedException extends RuntimeException {
    StageInterruptedException(String reason) {
      super(reason);
    }
  }
}
