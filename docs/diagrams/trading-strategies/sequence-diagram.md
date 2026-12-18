# trading-strategies Sequence Diagram — JadeCap Trade Lifecycle

```mermaid
sequenceDiagram
  participant Snap as MarketSnapshot
  participant Inst as JadeCapStrategyInstance
  participant Entry as JadeCapEntry
  participant Schedule as JadeCapSchedule
  participant Trade as JadeCapTrade
  participant Out as StrategyOutcome

  Snap->>Inst: onSnapshot(StrategyInput)
  Inst->>Inst: Check active trade exists

  alt No active trade
    Inst->>Entry: evaluateOutsideBar(snapshot)
    Entry->>Entry: Check setup bar + EQ freeze
    Entry->>Schedule: after(setupClose)
    Schedule-->>Entry: Entry window [start,end]
    Entry->>Out: build EntryIntent(stop,target,quantity)
  end

  alt Active trade exists
    Inst->>Trade: evaluate(snapshot)
    Trade->>Trade: Check invalidation, expiry, session end
    Trade->>Schedule: bucketEnd()
    Schedule-->>Trade: holding end

    alt Stop hit
      Trade->>Out: build ProtectiveStopOrder
    else Target hit
      Trade->>Out: build TargetLimitOrder
    else Flatten session end
      Trade->>Out: build FlattenOrder
    end

    Trade->>Trade: feedback(executionReport)
    Trade-->>Inst: updated state
  end
```
