package com.melg.trading.app.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import com.melg.trading.core.marketdata.CoverageAssessment;
import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.PublicationEvidence;
import com.melg.trading.core.marketdata.StagedDataset;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * Digest-era pins for the F1 fold-in (SPEC-M1-PUB-001 REQ-M1PUB-012/013): the content digest hashes
 * all six coverage components under a self-describing v2 era prefix at both prefix sites.
 */
class PublicationDigestEraTest {

  private static final String PROFILE = "tp-m1";
  private static final String CALENDAR_IDENTITY = "MNQ|v1|0000|America/New_York";
  private static final String DIGEST_64 = "0".repeat(64);
  private static final String DATASET = "tp-m1-digest-era-pin";

  @Test
  void contentDigestCoversDocumentedHalt() {
    PublicationEvidence evidence = evidence();
    PublicationEvidence.Rights rights = rights();
    String withHalt =
        PublicationContentDigest.contentDigest(
            PROFILE, staged(42), evidence, rights, CALENDAR_IDENTITY);
    String withoutHalt =
        PublicationContentDigest.contentDigest(
            PROFILE, staged(0), evidence, rights, CALENDAR_IDENTITY);
    assertNotEquals(withoutHalt, withHalt, "documentedHalt must be hashed (F1)");
  }

  @Test
  void digestIsDeterministicForSameInputs() {
    PublicationEvidence evidence = evidence();
    PublicationEvidence.Rights rights = rights();
    StagedDataset staged = staged(42);
    assertEquals(
        PublicationContentDigest.contentDigest(
            PROFILE, staged, evidence, rights, CALENDAR_IDENTITY),
        PublicationContentDigest.contentDigest(
            PROFILE, staged, evidence, rights, CALENDAR_IDENTITY));
  }

  @Test
  void eraPrefixIsV2AtBothSites() {
    assertEquals("d4-snapshot-evidence/v2\n", PublicationContentDigest.EVIDENCE_PREFIX);
    assertEquals(PublicationContentDigest.EVIDENCE_PREFIX, PublicationPayloads.EVIDENCE_PREFIX);
  }

  private static StagedDataset staged(long documentedHalt) {
    return new StagedDataset(
        new DatasetId(DATASET),
        DIGEST_64,
        new CoverageAssessment(600, 540, 30, 20, 10, documentedHalt));
  }

  private static PublicationEvidence evidence() {
    return new PublicationEvidence(
        "REF-ERA-PIN",
        new PublicationEvidence.Lineage(
            PublicationEvidence.LineageKind.DIRECT,
            "plan-era-pin",
            "fingerprint-era-pin",
            DIGEST_64,
            "receipt-era-pin",
            DIGEST_64,
            DATASET,
            DIGEST_64,
            null,
            null,
            null,
            null,
            null,
            null),
        "schedule-v1",
        DIGEST_64,
        DIGEST_64,
        DIGEST_64,
        DIGEST_64,
        DIGEST_64,
        DIGEST_64,
        DIGEST_64);
  }

  private static PublicationEvidence.Rights rights() {
    return new PublicationEvidence.Rights(
        "REF-ERA-PIN",
        "massive",
        "synthetic-account",
        Instant.parse("2026-12-01T00:00:00Z"),
        Instant.parse("9999-12-31T23:59:59Z"));
  }
}
