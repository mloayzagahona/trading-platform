# Live Trading Service — Vision & Design Grilling (PAUSED checkpoint)

> **Status: PAUSED mid-grilling.** This is NOT an implementation plan and nothing has been built.
> We are stress-testing a vision for a live trading service using the `grilling` skill (interview in
> rounds over a design tree; find facts myself; decisions belong to the user; **do not act until the
> user confirms shared understanding**). Round 1 is settled. Round 2 (Q5–Q7) was asked and is
> **unanswered**. Round 3 is armed and waiting on those answers.
>
> **To resume:** load the `grilling` skill, re-read this file, then pick up at §3 (Q5–Q7 still open).
> Do not jump to code. The two fact-finding researchers are complete; their findings are captured in
> §4 so they need not be re-run.
>
> **Date paused:** 2026-12-22 · **Repo:** `/home/mloayzag/development/trading-platform`

---

## 1. The vision (user's stated expectations, captured verbatim in intent)

Once the whole app is up and running:

- The app runs **as a service**. It checks which **strategy/strategies** should start, and **spawns a
  new process that listens every minute** from the market-data engine.
- When the conditions to enter are met, it **sends an alert** to WhatsApp / Telegram / email.
- If a **"create-entry" flag is true** AND paper-trading or an **IBR (Interactive Brokers) API** is set
  up, it can **call the API to make an entry**.
- The **TTFM strategy can have more than one process**: a **main process** validates the condition at
  its level **bias using 1-day candles**, and **checks CISD at 1-hour candles**; this can **start a new
  process to check at 5-minute bars**.

---

## 2. Settled decisions — Round 1 (user answered "yes to all")

| # | Decision | Outcome |
|---|----------|---------|
| Q1 | Initiative boundary | **New, separately-gated initiative.** The existing POC stays `BACKTEST`-only and becomes the upstream certifying/data layer. |
| Q2 | Money & risk posture | **Paper-first.** IB live only behind its own approval + full guardrails (idempotent order keys, reconcile-on-restart, max-position/notional limits, kill switch, fail-closed-on-uncertainty, audit log). `create-entry` defaults **false**; alerts-only is default mode. |
| Q3 | Runtime shape | **One long-running supervisor** with **logical task workers** per strategy×timeframe (**not** OS subprocesses), unless a concrete isolation reason emerges. |
| Q4 | MVP cut | **v1 = alerts-only, zero broker integration.** Execution staged: paper → live, each behind guards. |

---

## 3. Awaiting answers — Round 2 (asked, NOT yet answered)

These three were posed and the user has not responded. Resume here.

- **Q5 — Placement & deployable shape.** (a) new module in this repo, (b) separate service/repo consuming
  POC outputs, or (c) extend the `trading-app` jar. *Recommendation:* a separate **deployable/service**
  with its own compose stack/approval/secrets, living in this repo as a new module so it can reuse the
  TTFM strategy and core types — but **not** bolting live trading onto the `BACKTEST`-only jar.
- **Q6 — Worker lifecycle & supervision model.** Long-lived hierarchical workers under one supervisor
  (restart-on-crash, owned shutdown) vs ephemeral per-tick jobs; and how the D1/H1 parent shares its
  verdict with the M5 child. *Recommendation:* long-lived hierarchical workers, **in-process state
  sharing within the single supervisor container** for v1; DB only for durable audit/alert records, not
  worker IPC. **(This answer most shapes Round 3 — the cascade IS the worker model.)**
- **Q7 — Alert channel & delivery.** Primary channel, fallback order, anti-spam rule; confirm alerts carry
  enough to act but never credentials. *Recommendation:* **Telegram primary**, email optional fallback,
  WhatsApp deferred (Business-API overhead); dedup/rate-limit each distinct signal once; no secrets.

---

## 4. Research findings (two fresh-context investigators — COMPLETE; do not re-run)

### 4a. Market-data path & licensing

- **The engine is 100% batch, run-to-completion.** `MassiveHistoricalProvider` issues blocking paginated
  REST GETs (`resolution=1min`, `window_start.gte/lt` epoch-nanos, `limit=50_000`, follows validated
  `next_url`) — `MassiveHistoricalProvider.java:244-282`. `AcquisitionRunner.collect()` pages a *frozen
  plan* to completion (`AcquisitionRunner.java:71-100`; `RangeFetchLoop.java:148-214`). Replay is a
  synchronous iterator loop (`ReplayCoordinator.java:19-50`). **Zero** `@Scheduled`/timer/websocket/
  streaming infra. `TradingApplication` sets `WebApplicationType.NONE` (`TradingApplication.java:52`) — no
  server. A "listen every minute" daemon is **entirely net-new**.
- **Rights gating permits only `ACQUIRE / STORE / REPLAY`** (`AccessScope.java:14-18`). There is **no
  live/alert/redistribution operation** in the entitlement model.
- 🚩 **THE RIGHTS WALL:** the Massive TOS on record forbids **redistribution / external sharing**
  (`docs/plans/2026-12-21-tp-m1-g1-readiness-evidence.md:16,19`), and approved scope is **backtest-local**.
  **Alerts derived from licensed data pushed to WhatsApp/Telegram/email = external sharing → outside what
  U1/G1 authorized.** v1 "evaluate real market data + alert me" is **likely rights-blocked as described**,
  independent of code.
- **Licensing paths to frame in Round 3 (decision D):** (1) **synthetic-first** — build the whole
  listener/cascade/alert pipeline on synthetic bars (allowed, no exposure), real feed = later approved
  stage; (2) **pursue expanded vendor rights** for live/near-real-time + alert use via the existing
  U1/G1-style written-authorization process; (3) **legal/vendor read** on whether *personal* alerts count
  as prohibited redistribution; (4) **a data source whose terms permit it**.
- **Reusable pieces:** `PacedRequests` ≤4 req/min budget already fits one fetch/minute
  (`PacedRequests.java:25-26`); the paged-fetch primitive could pull a narrow recent window;
  `MarketSnapshotListener` delivery is decoupled from source timing (`ReplayConfiguration.java:44-52`).

### 4b. TTFM multi-timeframe reality

- **Existing TTFM is pinned to profile `TTFM_2027_POC_FIXED_H4_M15`** (`TtfmProfileConfig.java:29-35`).
  Its real cascade is **D1 bias → H4 wick/alignment + M15 CISD → M1 entry**, config-enforced
  (`TtfmProfileConfig.java:32`).
- Concepts: capabilities BIAS/WICK/CONTEXT/CISD/ALIGNMENT/OBJECTIVE (`TtfmCapabilities.java:8-15`). Bias on
  **daily** closes (`TtfmDetectorProvider.java:292-305,340-424`). **CISD computed exclusively on M15**
  (`TtfmDetectorProvider.java:812-837`, evidence tagged `"M15_CISD"`). Alignment H4-closure based.
  Objectives = prior-session high/low from daily bars. Entry requires bias+wick+CISD+alignment aligned
  (`TtfmStrategyInstance.java:598-658`); `armedObjectiveId` cancel-on-consumption
  (`TtfmStrategyInstance.java:63-66,464-475`).
- 🚩 **The user's D1→H1-CISD→M5 cascade is a DIFFERENT pairing, and the named pieces don't exist:**
  - **No H1-CISD anywhere** — all CISD logic is M15. H1 is consumed *only* to void bias on an EQ breach
    (`onH1`, `TtfmDetectorProvider.java:270-288`). No H1 CISD detector to reuse.
  - **No M5 entry/consumption layer** — `MINUTE_5` has no handler in detector dispatch
    (`TtfmDetectorProvider.java:135-158,126-132`); M5 bars exist in enums but no TTFM code reads them.
  - So D1→H1-CISD→M5 is **net-new detection logic**, not a reconfiguration of TTFM.
- **Closest precedent is a different strategy:** JadeCap `JADECAP_POC_H1_M5` (`JadeCapProfileConfig.java:9`,
  filters H1 at `JadeCapAnalysisProvider.java:76`) — not TTFM.
- **Registration seam** (where a new "strategy runner" plugs in): SPI `StrategyProviderFactory`;
  `TtfmStrategyProvider` implements it; defaults auto-install when `enabledProfileIds` contains the profile
  (`InstalledProviders.java:22,50`; `StrategyProperties.java:9-19`); `StrategyConfiguration.strategyPlan`
  composes factories→registry→validator (`StrategyConfiguration.java:24-49`); `StrategyEngine` builds fresh
  instances per run and arbitrates per watermark (`StrategyEngine.java:21-64`). No production process
  spawner exists (only test `CliProcess.java:41`).
- **Verdict:** Exists = D1-bias detection, evidence-driven state machine, multi-frame delivery, provider/
  profile seams. Partial = cascade skeleton but wrong frame pairing. **Net-new** = H1-CISD detector, M5
  entry/consumption layer, worker/process spawn, revised profile/config-pair validation.

---

## 5. Design tree & frontier status

| Branch | Topic | Status |
|--------|-------|--------|
| A | Initiative boundary & POC role | **SETTLED** (Q1) |
| B | Risk & money posture | **SETTLED** (Q2); execution specifics deferred to Stage 2/3 |
| C | Runtime & orchestration | **PARTIAL** — supervisor + logical workers settled (Q3); **OPEN**: placement (Q5), worker lifecycle/state-sharing (Q6), strategy-discovery/registry seam |
| D | Market-data source & live licensing | **OPEN — Round 3**; facts gathered (§4a); decision = synthetic-first vs expanded-rights vs legal-read vs different-source |
| E | Strategy cascade (TTFM D1→H1→M5) | **OPEN — Round 3**; facts gathered (§4b); decision = build H1-CISD+M5 net-new vs pivot onto existing D1/H4+M15/M1 vs redefine cascade |
| F | Entry execution (orders) | **DEFERRED** — Stage 2/3; v1 is alerts-only |
| G | Alerting | **Q7 channel pending**; alert content/triggers depend on E |
| H | Governance / safety / ops | **OPEN — Round 4**; fail-closed, observability, audit for the alerts-only v1 |
| I | Build sequencing / MVP | **Direction settled** (alerts-only v1, staged); **OPEN**: concrete v1 scope — instrument(s), strategy, cascade confirmation |

**Frontier right now:** Q5, Q6, Q7 (user decisions). Everything else either waits on those or is fact-gated
into Round 3/4.

---

## 6. Remaining round agenda

- **Round 3** (after Q5–Q7 answered) — force three decisions with options:
  - **D — licensing path** (§4a rights wall): synthetic-first / expanded vendor rights / legal read / different source.
  - **E — cascade reality** (§4b): build H1-CISD + M5-entry net-new, OR pivot the vision onto the existing
    D1→H4+M15→M1 TTFM strategy, OR redefine the cascade. (Q6's worker-model answer feeds this.)
  - **C — supervisor strategy-discovery/registry** seam (how "which strategies should start" is declared/gated).
- **Round 4** — close **H** (fail-closed, observability, audit for alerts-only v1) and **I** (concrete v1
  scope: which instrument(s), which strategy, confirm the cascade), plus **G** alert content/triggers.
- **Done when** the frontier is empty and the user confirms shared understanding. **Do not build before then.**

---

## 7. Grilling protocol (so resuming honors the method)

- Interview in **rounds** over the design tree; ask the whole **frontier** (decisions whose prerequisites
  are settled) each round, numbered, each with a recommended answer worded so "yes" accepts it.
- **Finding facts is the assistant's job** (dispatch fresh-context sub-agents); **decisions are the user's.**
- A question depending on another still-open question belongs to a **later** round.
- Two structural surprises already surfaced to the user and must stay visible: the **rights wall** (§4a)
  and the **TTFM frame mismatch / net-new cascade** (§4b).

---

## 8. Appendix — other in-flight threads (paused, not part of "this")

- **TP-M1.2 task 2.2 label reconciliation:** implementation plan saved at
  `docs/plans/2026-12-22-tp-m1.2-task-2.2-label-reconciliation-implementation.md` (status READY_FOR_REVIEW,
  awaiting user review; execution mode = subagent-driven, one poteto-agent per task). Note: uncommitted
  WIP for 2.2 exists in the working tree from a separate session (`LabelReconciliation.java`,
  `DataQualityReport.java`, etc.) — not authored here.
- **Docker/compose deployment (app + TimescaleDB):** **built and verified 2026-12-22** (user chose the
  Python-sequenced-migrations + one-shot-readiness-job options). Delivered: `compose.timescaledb.yaml`
  switched to a bind mount (`${MARKET_DATA_DB_DATA_DIR:-./data/timescaledb}`, gitignored); new
  `compose.app.yaml` overlay (app shares the DB's network namespace for the loopback-only constraint;
  `JAVA_TOOL_OPTIONS=-Duser.timezone=UTC` because pgjdbc propagates the client JVM timezone into the
  session and readiness requires UTC); new `scripts/market-data/deploy_local_stack.py` (reuses
  `local_db_readiness.py` primitives: maven package → image build → DB up → Flyway → `compose run --rm
  app`). Verified end-to-end twice (first run: bootstrap + `executed=7`; second: idempotent
  `executed=0` + `DatabaseReady profile=timescaledb`). Data dir is container-postgres-owned `0700`
  (sudo to reset). **The resident live-service runtime is still net-new and gated on the grilling
  below** — this stack is job infra, not the service.
- **A general-purpose Massive fetch script** was created and verified earlier:
  `scripts/market-data/fetch_massive_aggs.py` (+ `test_fetch_massive_aggs.py`, `data/massive-fetch/`
  gitignored). Raw capture only — not connected to any DB or the live-service vision above.
