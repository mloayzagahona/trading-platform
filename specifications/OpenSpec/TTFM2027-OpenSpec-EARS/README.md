# TTFM 2027 SDD starter

17 proposed milestone changes; not implemented or archived. Copy into an initialized OpenSpec repository. Keep original strategy/component specs under docs/trading-specifications/ unchanged. Review each change, create design.md, resolve dependency contracts and run OpenSpec validation before apply. Do not apply all changes at once.

## Order
- M0: `project-foundation` — depends on none
- M1: `market-data` — depends on M0
- M2: `fractal-model` — depends on M1
- M3: `structure-primitives` — depends on M2
- M4: `cisd` — depends on M3
- M5: `protected-swing` — depends on M4
- M6: `daily-bias` — depends on M3,M5
- M7: `daily-wick` — depends on M6
- M8: `timeframe-alignment` — depends on M7
- M9: `entry-risk-objective` — depends on M8
- M10: `strategy-lifecycle` — depends on M9
- M11: `backtesting-execution` — depends on M10
- M12: `cost-performance` — depends on M11
- M13: `smt-context` — depends on M8,M11
- M14: `audit-observability` — depends on M10,M12
- M15: `historical-validation` — depends on M12,M13,M14
- M16: `ibkr-paper` — depends on M15

## Blockers
CISD small interleaving definition, dependency-specific protected swing and SMT rules, verified exchange calendar and broker fees, quantitative release gates. No live trading.
