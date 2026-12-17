# P4 Implementation Evidence

- Change: `2026-12-17-p4-replay-risk-simulator-reporting`
- Date: 2026-12-17
- Standalone authority: `specifications/TradingPlatform-POC-P4-Replay-Risk-Simulator-Reporting-EARS-Specification.md`

## Verification gates

- `./mvnw spotless:apply` — formatting applied.
- `./mvnw -B verify` — BUILD SUCCESS; 72 trading-app tests and all reactor module tests pass; ArchUnit boundaries pass; aggregate JaCoCo line coverage gate (>= 80%) passes; Spotless check passes; SBOM generated.
- `unshare --user --map-current-user --net -- ./mvnw -B -o -pl trading-app -am -Dtest=SyntheticReplayTest -Dsurefire.failIfNoSpecifiedTests=false test` — passes offline with networking disabled (legacy one-bar smoke replay, zero orders).
- Packaged P4 CLI (`java -jar trading-app/target/trading-app-0.1.0-SNAPSHOT.jar`) against `data/synthetic/p4-replay` — exit 0, `ReplayCompleted orders=4`, all nine artifacts present including `fills.csv` with two fill rows, no legacy `manifest.json`, canonical result hash `2e0b44f92b2185d2779db177677b98f9ea80617b2d6544b69f5558d3e63dab92`.
- Packaged legacy CLI with Docker `--network none`, read-only `data/synthetic/valid-session` fixture — exit 0, `ReplayCompleted orders=0`, `manifest.json` present.

## Acceptance evidence

- P4 fixture end-to-end: TTFM signal at 10:00 EDT; stop entry fill at `21500.25` on 10:01 EDT; actual-fill room failure exit request; market exit at `21498.75` on 10:02 EDT; gross `-3.00`, fees `0.80`, spread `0.50`, slippage `1.00`, net `-4.30`, frozen planned risk `6.30`, final equity `9995.70`, net expectancy R `-0.682540`, win rate `0.000000`, profit factor `0.00`, max drawdown `4.30` (`0.0430%`).
- Independent JVM CLI runs over different results parents produce the same canonical hash and identical `backtest-results.json`.
- End-of-data variant keeps the open position marked at `21499.25` with unrealized `-2.00`, no fabricated close, and no trade in `trades.csv`.
- Focused tests cover risk rejections/capacity/reservation, market/stop/limit/gap semantics (long and short), strict limit trade-through, expiry boundaries, same-interval protection, stop-first ambiguity, end-to-end target rearm forwarding, delayed-publication non-retroactivity, fine-tick price precision, exact odd-cent spread allocation, sub-cent planned-risk rejection, cancellation ownership and terminal-ack idempotency, empty/no-loss/no-closed metric null reasons, failed allocated-run manifest publication, concurrent atomic run reservation and owned staging, fill reporting/hash participation, prefix invariance, reversed provider registration, report escaping/schemas, configured TTFM contract/quantity flow, and production session-calendar/digest/config composition.
- P4 fixture digests verified in `P4FixtureDigestTest`; P3 fixture files/digests remain unchanged and P3 regression tests pass.
