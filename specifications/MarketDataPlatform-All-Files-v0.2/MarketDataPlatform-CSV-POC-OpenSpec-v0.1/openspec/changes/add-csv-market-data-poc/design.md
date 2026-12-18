# Design: CSV market data POC

## Context
See the packaged 13-section master specification for all domain details and §9 ADRs. The current trading POC already accepts CSV, so this change provides data acquisition and a storage boundary, not strategy logic.

## Goals / Non-Goals
Two-month four-root acquisition, seven higher timeframes, reproducibility and future DB parity. No code, broker, live/tick feeds, database or AI training in this proposal.

## Decisions
- CSV partitioned by root/contract/timeframe/UTC month; exact decimal and UTC keys. Immutable raw bytes while licensed; versioned contracts/calendar/roll map.
- Single paced RestClient with Bucket4j, 15s minimum between attempts; deadline checkpoints rather than skipping pages.
- Staged data and manifest pointer commit last, with file locks, checksums and atomic same-filesystem move.
- Direct M1 OHLCV reductions and schedule-aware bounds, local H4 anchor proposed 18:00 ET; D1 and W1 by trading date.
- Prior-session volume roll selection, delivery cutoffs and contract-isolated state; no synthetic execution price.
- Snapshot repository SPI shared by future TimescaleDB; exact replay digest comparison.
- License gate defaults disabled; revocation overrides immutability and purges copies.

## Risks / Trade-offs
- Discovery/overlap and rate limits can miss ten minutes; report actual benchmark separately.
- Minute omissions cannot prove zero trades; strict gate may block without evidence.
- H4 boundaries may differ from chart vendor; require acceptance before strategy parity claim.
- CSV single writer trades concurrent query performance for simplicity.
- CME source terms may prohibit or require separate permissions for use; synthetic fixtures until clarified.

## Migration Plan
Implement against synthetic fixtures; confirm permissions; smoke test real Basic; authorized cold run. Integrate read-only snapshot adapter into C01. Future TimescaleDB import and shadow comparison only after separate change. Rollback by retaining prior authorized generation or disabling real-data mode.

## Open Questions
See O1–O7 in master §9. No existing files are overwritten by this package.
