# trading-analysis

## Concise description

Capability-based analysis registry and runtime for the TTFM detector and JadeCap pattern providers, producing deterministic causal results and typed evidence from market snapshots.

## What it does and how

`trading-analysis` implements the analysis side of the trading pipeline. `AnalysisProviderRegistry` validates that every registered provider has a unique ID, a compatible `AnalysisApi` version, and valid descriptors. It binds each required capability to exactly one provider, detects ambiguous producers and dependency cycles, and topologically orders providers into an `AnalysisPlan` so dependencies run before dependents.

`AnalysisConsumer` creates fresh provider instances for a run. For each snapshot it enforces strictly increasing watermarks, passes only the read-only capability results a provider requires, and validates every returned result: capability ownership, matching watermark and availability time, no causal availability reversal, and no promotion from `NOT_READY` to `READY`. Typed `EvidenceResult` values are checked for consistency with their numeric results. Provider failures are wrapped with safe provider/capability/watermark context, never raw market data or secrets.

The module ships two provider families: `TtfmDetectorProvider` with `TtfmRules` for the restricted TTFM evidence capabilities, and `JadeCapAnalysisProvider` with `JadeCapPatterns` for JadeCap setup/session analysis. TA4J compatibility is exercised by tests; production code here stays dependency-light and deterministic, depending on `trading-core` contracts rather than persistence or D4 database adapters.

## Activity chart

```mermaid
flowchart TD
    F["Provider factories"] --> R["AnalysisProviderRegistry<br/>validate IDs + API versions"]
    R --> Bind["Bind required capabilities<br/>reject missing/ambiguous producers"]
    Bind --> Plan["AnalysisPlan<br/>topological provider order"]
    Plan --> Consumer["AnalysisConsumer<br/>fresh instances per run"]
    Snap["MarketSnapshot"] --> Consumer
    Consumer --> P1["TTFM provider<br/>TtfmRules"]
    Consumer --> P2["JadeCap provider<br/>JadeCapPatterns"]
    P1 --> Results["Capability results + EvidenceResult"]
    P2 --> Results
    Results --> Check["Validate watermark, causality,<br/>availability, and readiness"]
    Check --> Batch["AnalysisBatch<br/>to StrategyInput"]
```
