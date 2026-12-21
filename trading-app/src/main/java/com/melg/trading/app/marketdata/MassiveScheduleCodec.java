package com.melg.trading.app.marketdata;

import static com.melg.trading.core.marketdata.AcquisitionException.Category.MD_SCHEDULE_UNKNOWN;

import com.melg.trading.core.marketdata.AcquisitionException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Validates Massive schedule events and maps them to the canonical dated schedule shape. */
final class MassiveScheduleCodec {
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private enum Event {
    PRE_OPEN,
    OPEN,
    CLOSE
  }

  private record EventKey(Event event, Instant timestamp) {}

  private record Interval(Instant start, Instant end) {}

  private record Session(LocalDate tradingDate, Instant start, Instant end) {}

  private final Map<String, Map<LocalDate, Set<EventKey>>> eventsByRoot = new TreeMap<>();

  void add(String root, JsonNode results) {
    Map<LocalDate, Set<EventKey>> byDate =
        eventsByRoot.computeIfAbsent(root, ignored -> new TreeMap<>());
    for (JsonNode row : results) {
      if (!row.isObject()) throw unknown("Malformed schedule row");
      if (!root.equals(text(row, "product_code"))) {
        throw unknown("Schedule row product does not match root");
      }
      LocalDate date = date(row, "session_end_date");
      EventKey key = new EventKey(event(row, "event"), timestamp(row, "timestamp"));
      byDate.computeIfAbsent(date, ignored -> new HashSet<>()).add(key);
    }
  }

  byte[] canonicalBody() {
    ObjectNode body = JSON.createObjectNode();
    ArrayNode products = JSON.createArrayNode();
    for (var entry : eventsByRoot.entrySet()) {
      ObjectNode product = products.addObject();
      product.put("root", entry.getKey());
      ArrayNode sessions = product.putArray("sessions");
      for (Session session : sessions(entry.getValue())) {
        ObjectNode node = sessions.addObject();
        node.put("tradingDate", session.tradingDate().toString());
        node.put("start", session.start().toString());
        node.put("end", session.end().toString());
        node.put("status", "OPEN");
      }
    }
    String hash = hash(products);
    body.put("version", "massive-schedules-" + hash.substring(0, 16));
    body.put("hash", hash);
    body.set("products", products);
    return JSON.writeValueAsBytes(body);
  }

  private static List<Session> sessions(Map<LocalDate, Set<EventKey>> byDate) {
    var sessions = new ArrayList<Session>();
    for (Map.Entry<LocalDate, Set<EventKey>> entry : byDate.entrySet()) {
      for (Interval interval : datedSessions(entry.getValue())) {
        sessions.add(new Session(entry.getKey(), interval.start(), interval.end()));
      }
    }
    sessions.sort(Comparator.comparing(Session::start).thenComparing(Session::end));
    Instant previousEnd = null;
    for (Session session : sessions) {
      if (!session.start().isBefore(session.end())) throw unknown("Non-positive schedule session");
      if (previousEnd != null && session.start().isBefore(previousEnd)) {
        throw unknown("Overlapping schedule sessions");
      }
      previousEnd = session.end();
    }
    return sessions;
  }

  private static List<Interval> datedSessions(Set<EventKey> events) {
    var ordered = new ArrayList<>(events);
    ordered.sort(Comparator.comparing(EventKey::timestamp).thenComparing(EventKey::event));
    if (ordered.size() < 3 || ordered.size() % 2 == 0) {
      throw unknown("Malformed schedule event sequence");
    }
    for (int i = 0; i < ordered.size() - 1; i++) {
      Event expected = i % 2 == 0 ? Event.PRE_OPEN : Event.OPEN;
      if (ordered.get(i).event() != expected) throw unknown("Malformed schedule event sequence");
    }
    if (ordered.getLast().event() != Event.CLOSE
        || ordered.stream().filter(event -> event.event() == Event.CLOSE).count() != 1) {
      throw unknown("Schedule date must have one closing event");
    }
    for (int i = 1; i < ordered.size(); i++) {
      if (!ordered.get(i - 1).timestamp().isBefore(ordered.get(i).timestamp())) {
        throw unknown("Schedule events must be strictly ordered");
      }
    }
    var sessions = new ArrayList<Interval>();
    for (int i = 1; i < ordered.size(); i += 2) {
      Instant start = ordered.get(i).timestamp();
      Instant end = ordered.get(i + 1).timestamp();
      if (!start.isBefore(end)) throw unknown("Non-positive schedule session");
      sessions.add(new Interval(start, end));
    }
    return sessions;
  }

  private static String hash(JsonNode products) {
    try {
      return HexFormat.of()
          .formatHex(MessageDigest.getInstance("SHA-256").digest(JSON.writeValueAsBytes(products)));
    } catch (NoSuchAlgorithmException e) {
      throw new AssertionError(e);
    }
  }

  private static LocalDate date(JsonNode row, String field) {
    try {
      return LocalDate.parse(text(row, field));
    } catch (DateTimeException e) {
      throw unknown("Invalid schedule date");
    }
  }

  private static Instant timestamp(JsonNode row, String field) {
    try {
      return OffsetDateTime.parse(text(row, field)).toInstant();
    } catch (DateTimeException e) {
      throw unknown("Invalid schedule timestamp");
    }
  }

  private static Event event(JsonNode row, String field) {
    return switch (text(row, field)) {
      case "pre_open" -> Event.PRE_OPEN;
      case "open" -> Event.OPEN;
      case "close" -> Event.CLOSE;
      default -> throw unknown("Unknown schedule event");
    };
  }

  private static String text(JsonNode row, String field) {
    JsonNode value = row.path(field);
    if (!value.isString() || value.asText().isBlank()) {
      throw unknown("Missing or invalid schedule field: " + field);
    }
    return value.asText();
  }

  private static AcquisitionException unknown(String reason) {
    return new AcquisitionException(MD_SCHEDULE_UNKNOWN, reason);
  }
}
