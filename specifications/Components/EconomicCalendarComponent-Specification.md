# Economic Calendar Component – Specification

**Version:** 0.1 | **Status:** Draft / BACKTEST_ONLY | **Date:** 2026-12-15

## 1. Purpose and scope
Point-in-time economic-event context and timing permission, reusable across JadeCap, TTFM and other strategies. It complements (not replaces) TradingSession's exchange tradability. S = video concept: distinguish scheduled high-impact news, front-/mid-/back-loaded week, pre/post-event timing, FOMC decision versus minutes. E = deterministic contracts and policy thresholds. Source claims about weekly extrema and cleaner post-release moves are hypotheses, not established facts or calibrated probabilities.

## 2. Model overview
```mermaid
flowchart TD
 A[Versioned economic schedule] --> B[As-of event revisions]
 B --> C[Impact and category classification]
 C --> D[Week profile]
 C --> E[Event interval gates]
 D --> F[Timing context]
 E --> F
 F --> G[Strategy policy / shared risk]
```
```text
Illustrative midweek decision:
Mon/Tue        Wed decision + press conf      Thu/Fri
PRE_EVENT  |     BLACKOUT -> COOLDOWN     |    POST_EVENT
Research hypothesis: early chop / later expansion, not a forecast.
```

## 3. Configuration
```yaml
trading:
  components:
    economic-calendar:
      enabled: false
      mode: BACKTEST_ONLY
      zone: America/New_York
      source-policy: VERSIONED_POINT_IN_TIME
      required-currencies: [USD]
      high-impact-types: [FOMC_RATE_DECISION, FOMC_PRESS_CONFERENCE, CPI, NFP]
      impact-mapping-version: "v0.1"
      schedule-max-age-hours: 24
      week-profile:
        dominant-event: FOMC_RATE_DECISION
        minimum-high-impact-events: 1
      blackout:
        before-minutes: 15
        after-minutes: 30
        require-release-observation: true
        missing-release-policy: BLOCK_UNTIL_VERIFIED
      timing-mode: CONTEXT_ONLY
      unknown-policy: UNAVAILABLE
```
E defaults only; all durations configurable. Require valid calendar, impact mapping, currencies, positive age/durations, event-group rules, coverage contract. Actual dated release status and revisions must be available to replay. If vendor has no release-observed timestamp, a separate explicitly named scheduled-time proxy experiment is allowed, never described as verified post-event. No live defaults.

## 4. Mathematical and temporal definitions
Event record has stable eventId, type, currency, scheduledAt, knownAt (publication/revision receipt), status, impact, groupId, sourceVersion, optional actualReleaseAt and releaseObservedAt. Bitemporal: event time is schedule/actual occurrence; knowledge time is when state was available. At decision t select latest revision with knownAt<=t, deterministic revision sequence. A current historical calendar is insufficient evidence of what was scheduled then. Canceled/postponed events update only when known. Missing event coverage differs from an explicitly complete quiet week.

Week from exchange trading dates, classified by local event date mapped to calendar ownership; Monday/Tuesday front, Wednesday mid, Thursday/Friday back. Count distinct high-impact logical groups, not duplicate provider records; linked FOMC decision/press conference one group for week scoring; minutes separate category. Define N_F,N_M,N_B; if dominant FOMC rate decision among known groups, profile FOMC_FRONT/MID/BACK by actual scheduled weekday; otherwise unique maximum of counts gives FRONT_LOADED, MID_LOADED, BACK_LOADED, ties MIXED, no qualifying groups with complete coverage QUIET, insufficient/incomplete coverage UNAVAILABLE. Test alternate weights; no fixed weekday assumptions for CPI/NFP. Trading-week labels depend on schedule as of decision, not realized volatility.

Per relevant event at scheduled s, blackout [s-pre, s+post). In verified mode releaseObservedAt must be known and actualReleaseAt recorded; end = max(s+post, actualReleaseAt+post, releaseObservedAt), and all group members cleared. If observation absent at provisional end, BLOCKED until verified/cancelled known, not permanently assumed released. Group interval spans earliest pre-start through latest member end, including press conference; group members may have different declared schedule. Group timing does not imply actual press conference ended; if completion evidence required, use explicit observed completion; otherwise cooldown from last scheduled/observed release is a proxy, labeled. If revision changes schedule, apply from knowledge time, no retroactive decision edits. Overlapping groups union block windows; unexpected news not known in advance cannot be pre-blocked.

Context phases PRE_EVENT (before first relevant group blackout), BLACKOUT/WAIT_RELEASE/COOLDOWN, POST_EVENT (after group cleared), NO_EVENT, UNAVAILABLE. Relevance selected by consumer's explicit focus group(s); general blackout for all configured relevant events. For post-event-only consumer require focus group cleared and all current general gates open. Event schedule does not predict direction or guarantee lower volatility. Separate contextual risk classification from actual permission. Existing positions are not forcibly closed by component; strategy owns policy with executable fills.

## 5. EARS stage requirements
| ID | Requirement |
|---|---|
| ECO-001 | When schedule revisions arrive, system SHALL store immutable source, knownAt and event identifiers. |
| ECO-002 | When queried as of t, system SHALL expose only versions known at or before t. |
| ECO-003 | If coverage, freshness, currency/type mapping or time zone is insufficient, then system SHALL return UNAVAILABLE rather than QUIET. |
| ECO-004 | When relevant groups are known, system SHALL classify front/mid/back/mixed/quiet or FOMC profile using frozen as-of schedule. |
| ECO-005 | When focus group approaches configured blackout, system SHALL report BLOCKED on half-open interval semantics. |
| ECO-006 | While release verification is required and absent, system SHALL remain blocked through unresolved release. |
| ECO-007 | When all group members and cooldown clear, system SHALL report POST_EVENT if general blackout gates also clear. |
| ECO-008 | If event is rescheduled/cancelled, system SHALL use new revision only from knownAt, preserving prior outputs. |
| ECO-009 | System SHALL distinguish rate decision, press conference and meeting minutes, never treat minutes as rate decision. |
| ECO-010 | Where context-only mode active, system SHALL emit observations without changing existing strategy permissions. |
| ECO-011 | Where strict timing gate active and data unavailable, system SHALL deny new entries without fabricating fills or existing exits. |
| ECO-012 | When multiple groups overlap, system SHALL union blackout intervals and report every blocking cause. |
| ECO-013 | When replay or restart occurs, system SHALL preserve deterministic classification and sequence. |
| ECO-014 | Where schedule proxy research is selected, system SHALL label output PROXY and not assert actual release observed. |
| ECO-015 | When publication revision follows decision, system SHALL not mutate previously emitted permissions. |
| ECO-016 | System SHALL not emit directional predictions from news type or classify future weekly extrema as available evidence. |

## 6. Lifecycle
SCHEDULED -> BLACKOUT -> WAIT_RELEASE -> COOLDOWN -> CLEARED; CANCELLED or RESCHEDULED as known revisions; UNAVAILABLE for stale/incomplete input. A group clears only when all relevant members clear. Recompute as of ordered events; terminal revision state retained. New schedule revision can reopen current gate without rewriting history. Exchange calendar risk gates take precedence over economic timing; existing order fills follow simulator/observed ordering.

## 7. Java contracts and data architecture
```java
public record EconomicEventRevision(String eventId, String groupId,
    EventType type, String currency, Instant scheduledAt, Instant knownAt,
    EventStatus status, ImpactLevel impact,
    Optional<Instant> actualReleaseAt, Optional<Instant> releaseObservedAt,
    String sourceVersion, long revision) {}
public record EconomicTimingContext(WeekProfile profile, EventPhase phase,
    boolean entryBlocked, Set<String> blockingEventIds,
    DataReadiness readiness, TimingEvidenceMode evidenceMode,
    Instant availableAt, String scheduleVersion) {}
public interface EconomicCalendarPort {
    EconomicTimingContext asOf(CalendarQuery query);
}
```
Illustrative Java 25/Spring Boot 4.x, Maven pure domain plus provider adapter; UTC Instant and IANA zone; avoid implicit JVM timezone. PostgreSQL append-only event revisions, indexes by eventId/knownAt and scheduledAt, coverage manifests with ingestion timestamps; immutable snapshots/config hashes in replay. Provider adapter ingest licensed historical releases/schedules with observed time, source provenance and quality audits; official release schedules or commercial economic calendar data may supply inputs, no provider selected. Version mapping of impact/event taxonomy. Cache bounded by date/currency/version; Micrometer readiness, lag, blackout and reason counts (low cardinality). Store full evidence in logs/audit. No broker dependencies. No network required for deterministic replay.

## 8. Relationship to existing specifications
| Component | Relationship |
|---|---|
| TradingSession | Intersection with actual tradable calendar; different from news events |
| TimeframeProfile | Event and bar availability alignment |
| MarketThesis | Separate direction and time evidence |
| JadeCap Daily Sweep | Optional timing filter, baseline unmodified |
| TTFM 2027 | Optional context/permission under native policy, no override |
| StrategyOrchestrator | Context or explicitly configured denial; risk remains shared |
| MarketRegime | Compare observed volatility, no implicit causal claim |

## 9. Decisions and open items
E: 15-min pre, 30-min post, group windows, high-impact mapping, count-based profile, verified release required, 24h freshness. Need actual point-in-time data provider, historical access/licensing, event time/revision coverage, press conference completion semantics, calendar impact mappings and holiday handling. Study source hypotheses rather than hard-code FOMC Wednesdays or CPI Thursdays. A no-news day is not objectively low probability. Do not use economic release values unless separate validated point-in-time contract.

## 10. Test and validation plan
| Test | Given / When | Then | ECO IDs |
|---|---|---|---|
| T01 | event initially 14:00, later known revised to 15:00 | old as-of unchanged; new gate applies prospectively | 001,002,008,015 |
| T02 | complete no events vs missing data | QUIET vs UNAVAILABLE | 003 |
| T03 | Mon/Tue count 3, Wed 1, Thu/Fri 0 | front loaded | 004 |
| T04 | known Wednesday rate decision + press conference | one FOMC_MID group; distinct minutes | 004,009 |
| T05 | s=14:00 pre15/post30 | blocked at 13:45; release verified then earliest 14:30 | 005–007 |
| T06 | late release observed 14:45 actual 14:40 | block at least until 15:10 | 006,007 |
| T07 | missing observation | WAIT_RELEASE; no strict entry | 006,011 |
| T08 | overlapping group windows | union, all causes | 012 |
| T09 | context only | parent permissions unchanged | 010 |
| T10 | proxy | explicit PROXY, never verified | 014 |
| T11 | DST, holiday, date ownership and out-of-order inputs | correct UTC/calendar; fail closed | 002,003 |
| T12 | duplicate/restart, prefix replay | identical outputs | 013,015 |
| T13 | classify schedule without future price | no extreme or directional label | 016 |

JUnit 5, property tests for union/half-open intervals, revision invariance, DST, group ties; >=90% eligibility and lifecycle branches; Mockito provider port; ArchUnit. Source fixtures 6:22–10:09 example calendar, 15:19–15:43 intraday timing. Dates and event schedule in examples should be validated against archival providers, not assumed from transcript.
Experiments: context only vs strict; pre 0/5/15/30; post 5/15/30/60; verified vs proxy; group vs isolated release; FOMC vs minutes; front/mid/back; high-impact count vs weights; focus vs all; pre-event day avoidance; news session cohort; schedule revision lag; impact mapping; DST holiday; missing coverage; after-event trend persistence; weekly extreme timing; event-day exclusion; cost stress. Define weekly extreme timing ex post *evaluation only*: first maximum high/minimum low in completed exchange week with ties first, compare event-day fraction to calendar-matched non-FOMC weeks and market regime; cluster by week, no future feature, report all variants and uncertainty.

## 11. Cost model
No direct trades. Model downstream event-period spread/slippage and gap stress; use actual fills and fees; do not assume fixed low liquidity costs. Report missed opportunities and excluded winners/losers by gate reason.

## 12. Non-goals
No scheduled news trading direction, actual calendar feed implementation, real-time forecast, guarantee of better performance, proprietary provider scraping or live enablement.

## 13. Source references
- JadeCap video, https://youtu.be/OW_4IeQmuqU, Nov 6 2026. Original timestamped transcript: 6:22–10:09 economic calendar, 10:17–12:25 combined thesis, 15:19–15:43 intraday timing. Presenter hypotheses require empirical validation; no verified calendar data supplied.
- TradingSessionComponent-Specification.md v0.1, TimeframeProfileComponent-Specification.md, StrategyOrchestrator-Specification.md.
