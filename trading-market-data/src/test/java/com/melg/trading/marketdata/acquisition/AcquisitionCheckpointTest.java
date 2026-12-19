package com.melg.trading.marketdata.acquisition;

import static org.junit.jupiter.api.Assertions.*;

import com.melg.trading.core.marketdata.AccessScope.PlannedRange;
import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionException.Category;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.Checkpoint;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.Checkpoint.RangeProgress;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.RangeStatus;
import com.melg.trading.marketdata.acquisition.AcquisitionCheckpoint.RetryState;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AcquisitionCheckpointTest {
  @TempDir Path root;
  private static final Instant START = Instant.parse("2026-10-16T18:00:00Z");
  private static final String ID = "NQ|CME|NQZ6";

  @Test
  void roundTripsEveryFieldAndVerifiesHash() throws IOException {
    var checkpoints = new AcquisitionCheckpoint(root);
    var checkpoint = checkpoint(3);
    checkpoints.save(checkpoint);
    assertEquals(checkpoint, checkpoints.load("plan-1").orElseThrow());
  }

  @Test
  void missingCheckpointLoadsEmpty() throws IOException {
    assertTrue(new AcquisitionCheckpoint(root).load("plan-x").isEmpty());
  }

  @Test
  void tamperedCheckpointRejectsWithCheckpointInvalid() throws IOException {
    var checkpoints = new AcquisitionCheckpoint(root);
    checkpoints.save(checkpoint(3));
    Files.writeString(path(), Files.readString(path()).replace("fp-1", "fp-2"));
    assertEquals(
        Category.MD_CHECKPOINT_INVALID,
        assertThrows(AcquisitionException.class, () -> checkpoints.load("plan-1")).category());
  }

  @Test
  void missingRequiredFieldIsCheckpointCorruption() throws IOException {
    var checkpoints = new AcquisitionCheckpoint(root);
    checkpoints.save(checkpoint(3));
    var fields =
        (tools.jackson.databind.node.ObjectNode)
            AcquisitionFiles.JSON.readTree(Files.readString(path()));
    fields.remove("ranges");
    fields.put("digest", AcquisitionFiles.digest(AcquisitionFiles.JSON.writeValueAsBytes(fields)));
    Files.writeString(path(), AcquisitionFiles.JSON.writeValueAsString(fields));
    assertEquals(
        Category.MD_CHECKPOINT_INVALID,
        assertThrows(AcquisitionException.class, () -> checkpoints.load("plan-1")).category());
  }

  @Test
  void stalePartFileIsReplacedAndPriorCheckpointSurvivesUntilMove() throws IOException {
    var checkpoints = new AcquisitionCheckpoint(root);
    var first = checkpoint(3);
    var next = checkpoint(4);
    checkpoints.save(first);
    Path part = path().resolveSibling("plan-1.json.part");
    Files.writeString(part, "garbage");
    assertEquals(first, checkpoints.load("plan-1").orElseThrow());
    checkpoints.save(next);
    assertEquals(next, checkpoints.load("plan-1").orElseThrow());
    assertFalse(Files.exists(part));
  }

  private Path path() {
    return root.resolve("checkpoints/plan-1.json");
  }

  private static Checkpoint checkpoint(int attempts) {
    return new Checkpoint(
        "plan-1",
        "fp-1",
        new PlannedRange(START, START.plusSeconds(60)),
        List.of(ID),
        Map.of(
            ID,
            new RangeProgress(
                "https://example.test/futures/v1/aggs?t=bookmark",
                2,
                "a".repeat(64),
                ID + "@" + START,
                RangeStatus.FETCHING,
                0)),
        attempts,
        START.plusSeconds(900),
        RetryState.NONE);
  }
}
