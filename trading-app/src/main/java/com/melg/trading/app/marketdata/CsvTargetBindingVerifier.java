package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.SnapshotException;
import com.melg.trading.core.marketdata.SnapshotMetadata;
import com.melg.trading.core.marketdata.SnapshotMetadata.CalendarInfo;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

final class CsvTargetBindingVerifier {
  private CsvTargetBindingVerifier() {}

  static void requireSameSemantics(SnapshotMetadata dbMetadata, SnapshotMetadata csvMetadata) {
    if (!Objects.equals(dbMetadata.m1LogicalDigest(), csvMetadata.m1LogicalDigest())) {
      throw conflict("CSV target logical M1 differs from committed database");
    }
    if (!Objects.equals(dbMetadata.policyDigest(), csvMetadata.policyDigest())) {
      throw conflict("CSV target roll policy differs from committed database");
    }
    if (!Objects.equals(dbMetadata.sourceIdentity(), csvMetadata.sourceIdentity())
        || !Objects.equals(dbMetadata.rightsReference(), csvMetadata.rightsReference())
        || !Objects.equals(dbMetadata.rightsSource(), csvMetadata.rightsSource())
        || !Objects.equals(dbMetadata.rightsAccount(), csvMetadata.rightsAccount())
        || !Objects.equals(dbMetadata.rightsValidFrom(), csvMetadata.rightsValidFrom())
        || !Objects.equals(dbMetadata.rightsValidUntil(), csvMetadata.rightsValidUntil())) {
      throw conflict("CSV target rights binding differs from committed database");
    }
    if (!calendarMap(dbMetadata.calendars()).equals(calendarMap(csvMetadata.calendars()))) {
      throw conflict("CSV target calendar differs from committed database");
    }
  }

  private static Map<String, CalendarInfo> calendarMap(List<CalendarInfo> calendars) {
    Map<String, CalendarInfo> result = new LinkedHashMap<>();
    for (CalendarInfo calendar : calendars) {
      if (result.put(calendar.root(), calendar) != null) {
        throw conflict("snapshot calendar roots are duplicated");
      }
    }
    return result;
  }

  private static SnapshotException conflict(String reason) {
    return new SnapshotException("MD_PUBLICATION_CONFLICT", reason);
  }
}
