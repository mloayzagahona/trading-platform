package com.melg.trading.backtesting;

import com.melg.trading.core.backtesting.JournalEvent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Collects ordered logical journal events with deterministic sequence numbers. */
final class EventJournal {
  private final List<JournalEvent> events = new ArrayList<>();
  private long sequence;

  void record(
      Instant watermark,
      int phase,
      String type,
      String profileId,
      String contractId,
      String intentId,
      String orderId,
      String detail) {
    events.add(
        new JournalEvent(
            ++sequence, watermark, phase, type, profileId, contractId, intentId, orderId, detail));
  }

  List<JournalEvent> events() {
    return List.copyOf(events);
  }
}
