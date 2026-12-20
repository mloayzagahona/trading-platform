package com.melg.trading.marketdata.dataset;

import com.melg.trading.core.marketdata.DatasetId;
import com.melg.trading.core.marketdata.SnapshotException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import tools.jackson.databind.JsonNode;

/** JSON records and digests for explicit CSV snapshot generations and profile pointers. */
record CsvSnapshotManifest(
    int schemaVersion,
    String profileId,
    DatasetId datasetId,
    String canonicalManifestDigest,
    String m1LogicalDigest,
    String metadataDigest,
    Map<String, String> calendars,
    String policyDigest,
    String rightsReference,
    Instant coverageStart,
    Instant coverageEnd,
    Instant closedThrough,
    Optional<DatabaseBinding> database) {
  static final int SCHEMA_VERSION = 1;

  CsvSnapshotManifest {
    characters("profileId", profileId);
    if (datasetId == null || datasetId.value() == null || datasetId.value().isBlank()) {
      throw corrupt("dataset identity is missing");
    }
    characters("canonicalManifestDigest", canonicalManifestDigest);
    characters("m1LogicalDigest", m1LogicalDigest);
    characters("metadataDigest", metadataDigest);
    characters("policyDigest", policyDigest);
    characters("rightsReference", rightsReference);
    if (calendars == null
        || coverageStart == null
        || coverageEnd == null
        || closedThrough == null) {
      throw corrupt("manifest evidence is incomplete");
    }
    calendars = Map.copyOf(calendars);
    database = database == null ? Optional.empty() : database;
    if (schemaVersion != SCHEMA_VERSION) {
      throw corrupt("unsupported manifest schema");
    }
  }

  static CsvSnapshotManifest parse(byte[] bytes) {
    try {
      JsonNode root = CanonicalM1.JSON.readTree(bytes);
      if (root == null || !root.isObject()) {
        throw corrupt("manifest is not an object");
      }
      int version = integer(root, "schemaVersion");
      if (version != SCHEMA_VERSION) {
        throw corrupt("unsupported manifest schema");
      }
      Map<String, String> calendars = new LinkedHashMap<>();
      JsonNode calendarNode = required(root, "calendars");
      if (!calendarNode.isObject()) {
        throw corrupt("calendars are invalid");
      }
      for (var field : calendarNode.propertyNames()) {
        JsonNode value = calendarNode.get(field);
        if (!value.isString() || value.asText().isBlank()) {
          throw corrupt("calendar digest is invalid");
        }
        calendars.put(field, value.asText());
      }
      Optional<DatabaseBinding> database = Optional.empty();
      JsonNode databaseNode = root.get("database");
      if (databaseNode != null && !databaseNode.isNull()) {
        if (!databaseNode.isObject()) {
          throw corrupt("database binding is invalid");
        }
        database =
            Optional.of(
                new DatabaseBinding(
                    new DatasetId(text(databaseNode, "datasetId")),
                    text(databaseNode, "contentDigest")));
      }
      return new CsvSnapshotManifest(
          version,
          text(root, "profileId"),
          new DatasetId(text(root, "datasetId")),
          text(root, "canonicalManifestDigest"),
          text(root, "m1LogicalDigest"),
          text(root, "metadataDigest"),
          calendars,
          text(root, "policyDigest"),
          text(root, "rightsReference"),
          Instant.parse(text(root, "coverageStart")),
          Instant.parse(text(root, "coverageEnd")),
          Instant.parse(text(root, "closedThrough")),
          database);
    } catch (SnapshotException exception) {
      throw exception;
    } catch (RuntimeException exception) {
      throw corrupt("manifest is invalid");
    }
  }

  static Pointer parsePointer(byte[] bytes) {
    try {
      JsonNode root = CanonicalM1.JSON.readTree(bytes);
      if (root == null || !root.isObject() || integer(root, "schemaVersion") != SCHEMA_VERSION) {
        throw corrupt("pointer schema is invalid");
      }
      return new Pointer(new DatasetId(text(root, "datasetId")), text(root, "manifestDigest"));
    } catch (SnapshotException exception) {
      throw exception;
    } catch (RuntimeException exception) {
      throw corrupt("pointer is invalid");
    }
  }

  static byte[] manifestBytes(CsvSnapshotManifest manifest) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("schemaVersion", SCHEMA_VERSION);
    payload.put("profileId", manifest.profileId());
    payload.put("datasetId", manifest.datasetId().value());
    payload.put("canonicalManifestDigest", manifest.canonicalManifestDigest());
    payload.put("m1LogicalDigest", manifest.m1LogicalDigest());
    payload.put("metadataDigest", manifest.metadataDigest());
    payload.put("calendars", manifest.calendars());
    payload.put("policyDigest", manifest.policyDigest());
    payload.put("rightsReference", manifest.rightsReference());
    payload.put("coverageStart", manifest.coverageStart().toString());
    payload.put("coverageEnd", manifest.coverageEnd().toString());
    payload.put("closedThrough", manifest.closedThrough().toString());
    manifest
        .database()
        .ifPresent(binding -> {
          Map<String, Object> database = new LinkedHashMap<>();
          database.put("datasetId", binding.datasetId().value());
          database.put("contentDigest", binding.contentDigest());
          payload.put("database", database);
        });
    return CanonicalM1.JSON.writeValueAsBytes(payload);
  }

  static byte[] pointerBytes(DatasetId datasetId, String manifestDigest) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("schemaVersion", SCHEMA_VERSION);
    payload.put("datasetId", datasetId.value());
    payload.put("manifestDigest", manifestDigest);
    return CanonicalM1.JSON.writeValueAsBytes(payload);
  }

  static String digest(byte[] bytes) {
    return CanonicalM1.hex(CanonicalM1.sha256(bytes));
  }

  record Pointer(DatasetId datasetId, String manifestDigest) {
    Pointer {
      if (datasetId == null || datasetId.value() == null || datasetId.value().isBlank()) {
        throw corrupt("pointer dataset is missing");
      }
      characters("manifestDigest", manifestDigest);
    }
  }

  record DatabaseBinding(DatasetId datasetId, String contentDigest) {
    DatabaseBinding {
      if (datasetId == null || datasetId.value() == null || datasetId.value().isBlank()) {
        throw corrupt("database dataset is missing");
      }
      characters("contentDigest", contentDigest);
    }
  }

  private static JsonNode required(JsonNode parent, String field) {
    JsonNode node = parent.get(field);
    if (node == null || node.isNull()) {
      throw corrupt(field + " is missing");
    }
    return node;
  }

  private static String text(JsonNode parent, String field) {
    JsonNode node = required(parent, field);
    if (!node.isString() || node.asText().isBlank()) {
      throw corrupt(field + " is invalid");
    }
    return node.asText();
  }

  private static int integer(JsonNode parent, String field) {
    JsonNode node = required(parent, field);
    if (!node.isIntegralNumber() || !node.canConvertToInt()) {
      throw corrupt(field + " is invalid");
    }
    return node.asInt();
  }

  private static void characters(String field, String value) {
    if (value == null || value.isBlank()) {
      throw corrupt(field + " is missing");
    }
  }

  private static SnapshotException corrupt(String reason) {
    return new SnapshotException("MD_SNAPSHOT_CORRUPT", reason);
  }
}
