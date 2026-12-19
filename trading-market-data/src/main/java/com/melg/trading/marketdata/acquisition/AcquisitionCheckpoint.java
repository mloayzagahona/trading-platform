package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_CHECKPOINT_INVALID;
import static com.melg.trading.marketdata.acquisition.AcquisitionFiles.JSON;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionException;
import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.node.ObjectNode;

/** Stores the last durable transition for a frozen plan. */
public final class AcquisitionCheckpoint {
  private final Path root;

  public AcquisitionCheckpoint(Path root) {
    this.root = root;
  }

  public Optional<Checkpoint> load(String planId) throws IOException {
    byte[] bytes;
    try {
      bytes = AcquisitionFiles.read(path(planId));
    } catch (NoSuchFileException e) {
      return Optional.empty();
    }
    try {
      if (!(JSON.readTree(bytes) instanceof ObjectNode fields)) throw invalid();
      var hash = fields.remove("digest");
      if (hash == null
          || !hash.isString()
          || !hash.asText().equals(AcquisitionFiles.digest(JSON.writeValueAsBytes(fields)))) {
        throw invalid();
      }
      var checkpoint = JSON.treeToValue(fields, Checkpoint.class);
      if (!planId.equals(checkpoint.planId()) || !fields.equals(fields(checkpoint))) {
        throw invalid();
      }
      return Optional.of(checkpoint);
    } catch (JacksonException | IllegalArgumentException | NullPointerException e) {
      throw invalid();
    }
  }

  public void save(Checkpoint checkpoint) throws IOException {
    ObjectNode fields = fields(checkpoint);
    fields.put("digest", AcquisitionFiles.digest(JSON.writeValueAsBytes(fields)));
    AcquisitionFiles.write(path(checkpoint.planId()), JSON.writeValueAsBytes(fields));
  }

  private static ObjectNode fields(Checkpoint checkpoint) {
    var fields = JSON.createObjectNode();
    fields.put("planId", checkpoint.planId());
    fields.put("requestFingerprint", checkpoint.requestFingerprint());
    fields.set("frozenRange", JSON.valueToTree(checkpoint.frozenRange()));
    fields.set("candidateContractIds", JSON.valueToTree(checkpoint.candidateContractIds()));
    fields.set("ranges", JSON.valueToTree(checkpoint.ranges()));
    fields.put("attempts", checkpoint.attempts());
    fields.set("deadline", JSON.valueToTree(checkpoint.deadline()));
    fields.put("retryState", checkpoint.retryState());
    return fields;
  }

  private Path path(String planId) {
    if (!AcquisitionFiles.safeComponent(planId)) throw invalid();
    return root.resolve("checkpoints").resolve(planId + ".json");
  }

  record AttemptLedger(String fingerprint, int count, Instant deadline) {
    AttemptLedger {
      if (fingerprint == null || count < 5 || deadline == null) throw invalid();
    }
  }

  Optional<AttemptLedger> attempts(String planId) throws IOException {
    return AcquisitionFiles.readRecord(attemptPath(planId), AttemptLedger.class);
  }

  void recordAttempt(String planId, AttemptLedger attempt) throws IOException {
    AcquisitionFiles.writeRecord(attemptPath(planId), attempt);
  }

  private Path attemptPath(String planId) {
    if (!AcquisitionFiles.safeComponent(planId)) throw invalid();
    return root.resolve("attempts").resolve(planId + ".json");
  }

  public record Checkpoint(
      String planId,
      String requestFingerprint,
      PlannedRange frozenRange,
      List<String> candidateContractIds,
      Map<String, RangeProgress> ranges,
      int attempts,
      Instant deadline,
      String retryState) {
    public Checkpoint {
      candidateContractIds = List.copyOf(candidateContractIds);
      ranges = Map.copyOf(ranges);
      Objects.requireNonNull(frozenRange);
      Objects.requireNonNull(deadline);
      if (attempts < 0 || !("NONE".equals(retryState) || "REQUERY".equals(retryState)))
        throw invalid();
    }

    public record RangeProgress(
        String cursor,
        int nextPageOrdinal,
        String lastDurablePageDigest,
        String lastVerifiedKey,
        String status) {
      public RangeProgress {
        if (nextPageOrdinal < 0 || !("FETCHING".equals(status) || "COMPLETE".equals(status)))
          throw invalid();
      }

      @Override
      public String toString() {
        return "RangeProgress[nextPageOrdinal=" + nextPageOrdinal + ", status=" + status + "]";
      }
    }
  }

  private static AcquisitionException invalid() {
    return new AcquisitionException(MD_CHECKPOINT_INVALID, "Invalid checkpoint or digest");
  }
}
