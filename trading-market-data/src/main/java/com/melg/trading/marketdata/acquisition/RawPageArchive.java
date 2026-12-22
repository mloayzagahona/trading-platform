package com.melg.trading.marketdata.acquisition;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_ARCHIVE_INVALID;
import static com.melg.trading.marketdata.acquisition.AcquisitionFiles.JSON;

import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.RawPage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.node.ObjectNode;

/** Immutable raw responses and their redacted logical-page lineage. */
public final class RawPageArchive {
  private final Path root;

  public RawPageArchive(Path root) {
    this.root = root;
  }

  public Path root() {
    return root;
  }

  public String store(
      String planId,
      String requestFingerprint,
      String pageId,
      String requestIdentity,
      RawPage page,
      Instant receivedAt)
      throws IOException {
    if (!AcquisitionFiles.safeComponent(planId)
        || !AcquisitionFiles.safeComponent(requestIdentity)) {
      throw invalid("Unsafe provenance identity");
    }
    Path metadata = metadata(requestFingerprint, pageId);
    byte[] bytes = page.body();
    String digest = AcquisitionFiles.digest(bytes);
    var existing = provenance(requestFingerprint, pageId);
    if (existing.isPresent()) {
      Provenance previous = existing.orElseThrow();
      if (!previous.responseDigest().equals(digest) || !previous.planId().equals(planId)) {
        throw invalid("Logical page differs; reconciliation required");
      }
      loadVerified(digest);
      return digest;
    }
    Path object = object(digest);
    if (Files.exists(object)) {
      loadVerified(digest);
    } else {
      AcquisitionFiles.write(object, bytes);
    }
    String originalDigest = page.originalResponseDigest();
    if (originalDigest != null && !AcquisitionFiles.isDigest(originalDigest)) {
      throw invalid("Invalid original response digest");
    }
    var provenance =
        new Provenance(
            planId,
            requestFingerprint,
            pageId,
            requestIdentity,
            receivedAt.toString(),
            digest,
            page.archiveFormat(),
            originalDigest);
    var meta = (ObjectNode) JSON.valueToTree(provenance);
    if (originalDigest == null) meta.remove("originalResponseDigest");
    AcquisitionFiles.write(metadata, JSON.writeValueAsBytes(meta));
    return digest;
  }

  public byte[] loadVerified(String digest) throws IOException {
    Path object = object(digest);
    byte[] bytes;
    try {
      bytes = AcquisitionFiles.read(object);
    } catch (NoSuchFileException e) {
      throw invalid("Raw object is missing");
    }
    if (!AcquisitionFiles.digest(bytes).equals(digest)) {
      Path quarantine = root.resolve("quarantine");
      AcquisitionFiles.createDirectories(quarantine);
      Files.move(object, quarantine.resolve(digest + ".json"), StandardCopyOption.ATOMIC_MOVE);
      AcquisitionFiles.force(quarantine);
      AcquisitionFiles.force(object.getParent());
      throw invalid("Raw object failed digest verification");
    }
    return bytes;
  }

  Optional<Provenance> provenance(String fingerprint, String pageId) throws IOException {
    try {
      Provenance previous =
          JSON.readValue(AcquisitionFiles.read(metadata(fingerprint, pageId)), Provenance.class);
      if (previous == null
          || !fingerprint.equals(previous.requestFingerprint())
          || !pageId.equals(previous.pageId())
          || !AcquisitionFiles.safeComponent(previous.planId())
          || !AcquisitionFiles.isDigest(previous.responseDigest())
          || (previous.originalResponseDigest() != null
              && !AcquisitionFiles.isDigest(previous.originalResponseDigest()))) {
        throw invalid("Invalid raw page provenance");
      }
      return Optional.of(previous);
    } catch (NoSuchFileException e) {
      return Optional.empty();
    } catch (JacksonException e) {
      throw invalid("Invalid raw page provenance");
    }
  }

  private Path object(String digest) {
    if (!AcquisitionFiles.isDigest(digest)) throw invalid("Invalid digest reference");
    return root.resolve("raw").resolve(digest + ".json");
  }

  private Path metadata(String fingerprint, String pageId) {
    if (!AcquisitionFiles.safeComponent(fingerprint) || !AcquisitionFiles.safeComponent(pageId)) {
      throw invalid("Unsafe provenance reference");
    }
    return root.resolve("raw-meta").resolve(fingerprint).resolve(pageId + ".json");
  }

  record Provenance(
      String planId,
      String requestFingerprint,
      String pageId,
      String requestIdentity,
      String receivedAt,
      String responseDigest,
      RawPage.ArchiveFormat archiveFormat,
      String originalResponseDigest) {}

  private static AcquisitionException invalid(String reason) {
    return new AcquisitionException(MD_ARCHIVE_INVALID, reason);
  }
}
