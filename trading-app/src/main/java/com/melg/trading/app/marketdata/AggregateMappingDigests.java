package com.melg.trading.app.marketdata;

import com.melg.trading.core.marketdata.BucketMapping;
import com.melg.trading.core.marketdata.BucketMapping.Definition;
import com.melg.trading.core.marketdata.BucketMapping.Membership;
import com.melg.trading.core.marketdata.CalendarDefinition;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

/** Canonical mapping digest for prepared bucket definitions and memberships. */
final class AggregateMappingDigests {
  private AggregateMappingDigests() {}

  static String mappingDigest(
      BucketMapping mapping, List<CalendarDefinition> calendars, Instant closedThrough) {
    StringBuilder sb = new StringBuilder(AggregateDigestSupport.MAPPING_PREFIX);
    AggregateDigestSupport.field(sb, "closedThrough", closedThrough.toString());
    List<CalendarDefinition> orderedCalendars =
        calendars.stream().sorted(Comparator.comparing(CalendarDefinition::root)).toList();
    for (CalendarDefinition calendar : orderedCalendars) {
      AggregateDigestSupport.field(sb, "calendarRoot", calendar.root());
      AggregateDigestSupport.field(sb, "calendarVersion", calendar.version());
      AggregateDigestSupport.field(sb, "calendarDigest", calendar.digest());
      AggregateDigestSupport.field(sb, "calendarZone", calendar.zone().getId());
    }
    List<Definition> definitions =
        mapping.definitions().stream()
            .sorted(
                Comparator.comparing((Definition d) -> d.key().contractId())
                    .thenComparing(d -> d.key().frame().ordinal())
                    .thenComparing(d -> d.key().start()))
            .toList();
    for (Definition d : definitions) {
      AggregateDigestSupport.field(sb, "contract", d.key().contractId());
      AggregateDigestSupport.field(sb, "frame", d.key().frame().name());
      AggregateDigestSupport.field(sb, "start", d.key().start().toString());
      AggregateDigestSupport.field(sb, "root", d.root());
      AggregateDigestSupport.field(sb, "scheduledStart", d.scheduledStart().toString());
      AggregateDigestSupport.field(sb, "scheduledEnd", d.scheduledEnd().toString());
      AggregateDigestSupport.field(sb, "actualEnd", d.actualEnd().toString());
      AggregateDigestSupport.field(sb, "tradingDate", d.tradingDate().toString());
      AggregateDigestSupport.field(sb, "weekMonday", d.weekMonday().toString());
      AggregateDigestSupport.field(sb, "partialRange", Boolean.toString(d.partialRange()));
      AggregateDigestSupport.field(sb, "truncated", Boolean.toString(d.truncated()));
    }
    List<Membership> memberships =
        mapping.memberships().stream()
            .sorted(
                Comparator.comparing((Membership m) -> m.bucket().contractId())
                    .thenComparing(m -> m.bucket().frame().ordinal())
                    .thenComparing(m -> m.bucket().start())
                    .thenComparing(Membership::minuteStart))
            .toList();
    for (Membership m : memberships) {
      AggregateDigestSupport.field(sb, "mContract", m.bucket().contractId());
      AggregateDigestSupport.field(sb, "mFrame", m.bucket().frame().name());
      AggregateDigestSupport.field(sb, "mBucketStart", m.bucket().start().toString());
      AggregateDigestSupport.field(sb, "mMinuteStart", m.minuteStart().toString());
      AggregateDigestSupport.field(sb, "mKind", m.kind().name());
    }
    return AggregateDigestSupport.sha256(sb.toString());
  }
}
