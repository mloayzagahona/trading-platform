package com.melg.trading.marketdata.acquisition;

import static org.junit.jupiter.api.Assertions.*;

import com.melg.trading.core.marketdata.AcquisitionException;
import com.melg.trading.core.marketdata.AcquisitionException.Category;
import com.melg.trading.core.marketdata.RawPage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

class RawPageArchiveTest {
  @TempDir Path root;
  private static final Instant RECEIVED = Instant.parse("2026-12-19T00:00:00Z");
  private static final String BODY = "{  \"rows\":[] }\n";

  @Test
  void storesExactBytesAndVerifiableProvenance() throws IOException {
    var archive = new RawPageArchive(root);
    String digest = store(archive, BODY);
    assertArrayEquals(bytes(BODY), Files.readAllBytes(object(digest)));
    String meta = Files.readString(provenance());
    var parsed = JsonMapper.builder().build().readTree(meta);
    assertEquals("plan-1", parsed.path("planId").asText());
    assertEquals("req-1", parsed.path("requestIdentity").asText());
    assertEquals(digest, parsed.path("responseDigest").asText());
    assertEquals("EXACT", parsed.path("archiveFormat").asText());
    assertEquals(AcquisitionFiles.digest(bytes(BODY)), digest);
    assertFalse(meta.contains("://"));
    assertFalse(meta.contains("cursor"));
    assertFalse(meta.contains("credential"));
    assertFalse(meta.contains("token"));
  }

  @Test
  void recordsRedactedStoredRepresentationAndTransformation() throws IOException {
    var archive = new RawPageArchive(root);
    String sanitized = "{\"results\":[],\"next_url\":\"https://example.test/aggs?cursor=2\"}";
    String response =
        "{\"results\":[],\"next_url\":\"https://example.test/aggs?cursor=2&apiKey=secret\"}";
    byte[] stored = bytes(sanitized);
    String originalDigest = AcquisitionFiles.digest(bytes(response));
    String digest =
        archive.store(
            "plan-1",
            "fp-1",
            "page-redacted",
            "req-redacted",
            new RawPage(
                RawPage.Status.OK,
                stored,
                "private",
                "NQZ6",
                null,
                null,
                "https://example.test/aggs?cursor=2&apiKey=secret",
                RawPage.ArchiveFormat.REDACTED_JSON_V1,
                originalDigest),
            RECEIVED);

    assertEquals(AcquisitionFiles.digest(stored), digest);
    assertNotEquals(AcquisitionFiles.digest(bytes(response)), digest);
    assertArrayEquals(stored, Files.readAllBytes(object(digest)));
    assertArrayEquals(stored, archive.loadVerified(digest));
    String meta = Files.readString(root.resolve("raw-meta/fp-1/page-redacted.json"));
    assertFalse(meta.contains("secret"));
    assertFalse(meta.contains("apiKey"));
    assertFalse(meta.contains("cursor"));
    var parsed = JsonMapper.builder().build().readTree(meta);
    assertEquals("REDACTED_JSON_V1", parsed.path("archiveFormat").asText());
    assertEquals(digest, parsed.path("responseDigest").asText());
    assertEquals("req-redacted", parsed.path("requestIdentity").asText());
    assertEquals(originalDigest, parsed.path("originalResponseDigest").asText());
    var provenance = archive.provenance("fp-1", "page-redacted").orElseThrow();
    assertEquals(RawPage.ArchiveFormat.REDACTED_JSON_V1, provenance.archiveFormat());
    assertEquals(digest, provenance.responseDigest());
    assertEquals(originalDigest, provenance.originalResponseDigest());
  }

  @Test
  void omitsOriginalDigestForExactPages() throws IOException {
    var archive = new RawPageArchive(root);
    store(archive, BODY);
    String meta = Files.readString(provenance());
    assertFalse(meta.contains("originalResponseDigest"));
    assertNull(archive.provenance("fp-1", "page-0").orElseThrow().originalResponseDigest());
  }

  @Test
  void rawDirectoryCannotEscapeThroughSymlink() throws IOException {
    Path elsewhere = Files.createDirectory(root.resolve("elsewhere"));
    Files.createSymbolicLink(root.resolve("raw"), elsewhere);
    assertThrows(IOException.class, () -> store(new RawPageArchive(root), BODY));
    try (var files = Files.list(elsewhere)) {
      assertEquals(0, files.count());
    }
  }

  @Test
  void identicalReStoreIsIdempotent() throws IOException {
    var archive = new RawPageArchive(root);
    assertEquals(store(archive, BODY), store(archive, BODY));
    try (var objects = Files.list(root.resolve("raw"))) {
      assertEquals(1, objects.count());
    }
  }

  @Test
  void storeRejectsDifferingContentForSamePageId() throws IOException {
    var archive = new RawPageArchive(root);
    String digest = store(archive, BODY);
    assertEquals(
        Category.MD_ARCHIVE_INVALID,
        assertThrows(AcquisitionException.class, () -> store(archive, "{}")).category());
    assertArrayEquals(bytes(BODY), Files.readAllBytes(object(digest)));
    assertEquals(
        digest,
        JsonMapper.builder()
            .build()
            .readTree(Files.readString(provenance()))
            .path("responseDigest")
            .asText());
    try (var objects = Files.list(root.resolve("raw"))) {
      assertEquals(1, objects.count());
    }
  }

  @Test
  void reopensVerifiedAndQuarantinesTamperedObject() throws IOException {
    var archive = new RawPageArchive(root);
    String digest = store(archive, BODY);
    assertArrayEquals(bytes(BODY), archive.loadVerified(digest));
    Files.writeString(object(digest), "{}");
    assertEquals(
        Category.MD_ARCHIVE_INVALID,
        assertThrows(AcquisitionException.class, () -> archive.loadVerified(digest)).category());
    assertTrue(Files.exists(root.resolve("quarantine").resolve(digest + ".json")));
    assertFalse(Files.exists(object(digest)));
  }

  @Test
  void failedMoveLeavesNoPartFileAndPriorObjectIntact() throws IOException {
    var archive = new RawPageArchive(root);
    String digest = store(archive, BODY);
    Path broken = Files.createDirectory(root.resolve("broken"));
    Files.writeString(broken.resolve("raw"), "not a directory");
    assertThrows(IOException.class, () -> store(new RawPageArchive(broken), BODY));
    try (var paths = Files.walk(root)) {
      assertFalse(paths.anyMatch(path -> path.toString().endsWith(".part")));
    }
    assertArrayEquals(bytes(BODY), archive.loadVerified(digest));
  }

  private static String store(RawPageArchive archive, String body) throws IOException {
    return archive.store(
        "plan-1",
        "fp-1",
        "page-0",
        "req-1",
        new RawPage(
            RawPage.Status.OK,
            bytes(body),
            "private",
            null,
            null,
            null,
            "https://example.test?token=secret"),
        RECEIVED);
  }

  private Path object(String digest) {
    return root.resolve("raw").resolve(digest + ".json");
  }

  private Path provenance() {
    return root.resolve("raw-meta/fp-1/page-0.json");
  }

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }
}
