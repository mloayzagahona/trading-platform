package com.melg.trading.app.marketdata;

import com.melg.trading.analysis.replay.ResearchAnalysis;
import com.melg.trading.analysis.replay.ResearchAnalysis.Value;
import com.melg.trading.app.marketdata.ResearchRunTrace.Event;
import com.melg.trading.app.marketdata.ResearchRunTrace.Group;
import com.melg.trading.app.marketdata.ResearchRunTrace.Roll;
import com.melg.trading.app.marketdata.ResearchRunTrace.Strict;
import com.melg.trading.core.marketdata.ResearchReplaySink;
import com.melg.trading.core.marketdata.ResearchReplaySink.RootSeed;
import com.melg.trading.core.marketdata.ResearchReplaySink.StrictInput;
import com.melg.trading.core.marketdata.ResearchSnapshot;
import com.melg.trading.core.marketdata.RollDecision;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

final class ResearchReplayObservation implements ResearchReplaySink {
  private final ResearchAnalysis analysis;
  private final ResearchReplayRunner.Inspector inspector;
  private final List<Event> events = new ArrayList<>();
  private final List<Value> values = new ArrayList<>();

  ResearchReplayObservation(ResearchAnalysis analysis, ResearchReplayRunner.Inspector inspector) {
    this.analysis = analysis;
    this.inspector = inspector;
  }

  @Override
  public void onRoll(RollDecision roll) {
    events.add(new Roll(roll));
    inspector.onRoll(roll);
  }

  @Override
  public void onReset(RootSeed seed) {
    analysis.reset(seed);
    inspector.onReset(seed);
  }

  @Override
  public void onSnapshot(ResearchSnapshot group) {
    events.add(new Group(group));
    inspector.onSnapshot(group);
  }

  @Override
  public void onStrict(Instant asOf, List<StrictInput> inputs) {
    events.add(new Strict(asOf, inputs));
    values.addAll(analysis.accept(asOf, inputs));
    inspector.onStrict(asOf);
  }

  List<Event> events() {
    return List.copyOf(events);
  }

  List<Value> values() {
    return List.copyOf(values);
  }
}
