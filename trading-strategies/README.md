# trading-strategies

## Concise description

Strategy composition and execution for the TTFM and JadeCap profiles, including per-run instances, protective/managed trade state, and deterministic same-watermark arbitration.

## What it does and how

`trading-strategies` turns analysis batches and market snapshots into strategy outcomes and arbitrated trade intents. `StrategyPlan` holds the enabled profiles, resolved capability bindings, and API versions; `StrategyPlanValidator` validates profile/capability composition before a run starts. `StrategyEngine` creates fresh strategy instances for each run so state cannot leak between replays.

On every snapshot, `StrategyEngine` evaluates each enabled profile in order, records a `ProfileEvaluation`, collects `TradeIntent` candidates tagged with profile priority, and gathers protective requests separately. Protective requests never enter entry arbitration. `SameWatermarkArbiter` groups candidates by contract and deterministically rejects candidates when the contract already has exposure, rejects opposing long/short batches for the same contract, and otherwise selects the winner by ascending priority, profile ID, then intent ID. Every candidate receives an `ArbitrationDecision` and the engine returns a `StrategyEvaluationBatch`.

Built-in profiles are TTFM (`TtfmStrategyProvider`/`TtfmStrategyInstance`/`TtfmProfileConfig`) and JadeCap (`JadeCapStrategyProvider`/`JadeCapStrategy`, with `JadeCapSchedule`, `JadeCapSetup`, `JadeCapEntry`, and `JadeCapTrade` tracking armed entries, fills, targets, cancellations, and terminal outcomes). The priority order used by the bundled profiles is TTFM `50`, JadeCap `60`; lower values win same-direction conflicts. All state transitions use UTC watermarks and availability instants from `trading-core`; the module stays independent of persistence and D4 snapshot adapters.

## Activity chart

```mermaid
flowchart TD
    Plan["StrategyPlan<br/>enabled profiles + bindings"] --> Validate["StrategyPlanValidator"]
    Validate --> Engine["StrategyEngine<br/>fresh instances per run"]
    Snap["MarketSnapshot + AnalysisBatch"] --> Input["StrategyInput"]
    Input --> Engine
    Engine --> TTFM["TTFM profile<br/>priority 50"]
    Engine --> JC["JadeCap profile<br/>priority 60"]
    TTFM --> Outcomes["ProfileEvaluation<br/>intents + protective requests"]
    JC --> Outcomes
    Outcomes --> Arbiter["SameWatermarkArbiter<br/>exposure, opposition, priority"]
    Arbiter --> Batch["StrategyEvaluationBatch"]
    Batch --> Backtesting["trading-backtesting<br/>risk + simulated execution"]
```
