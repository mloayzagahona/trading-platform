# MELG Trading Platform

Domain language for deterministic market-data replay and strategy backtesting.

## Language

### Market data

**Contract**:
A specific exchange-listed futures instrument, identified independently of its product root.
_Avoid_: Continuous symbol

**Instrument metadata**:
The versioned reference facts for a **Contract**, including its exchange, tick size, point value, currency, and applicable expiry or rollover information.

**Candle bar**:
The open, high, low, close, and volume for a **Contract** over a closed interval with explicit UTC start and end instants.

**Bar availability**:
The earliest instant a closed **Candle bar** can be used in a decision; it can be later than the bar's end.

**BAR_END_UTC**:
The input timestamp convention in which a timestamp identifies a **Candle bar**'s end in UTC, not its start or availability.

**Trading session**:
An exchange-defined trading period that can span midnight. A trading day's session may include an overnight portion and scheduled breaks; its bounds need not coincide with midnight.

**Calendar revision**:
A specific version of the exchange calendar defining **Trading sessions**, scheduled breaks, and holidays.

**Data gap**:
The absence of an expected **Candle bar** during active trading time, distinct from an interval the calendar marks closed.

**Aggregate bar**:
A higher-timeframe **Candle bar** derived from constituent bars using the first open, highest high, lowest low, last close, and summed volume.

**Same-watermark snapshot**:
The complete set of base and eligible **Aggregate bars** ending at one replay watermark. It is usable only once all included bars are available.

**Run provenance**:
The recorded identities of the inputs used for a replay, including the dataset, **Instrument metadata**, **Calendar revision**, and effective configuration.

### Analysis

**Analysis provider**:
A registered implementation that produces one or more declared **Capabilities** from causal inputs.

**Capability**:
A named analysis output contract that an **Analysis provider** can produce and another provider may require.

**Analysis instance**:
The isolated state of an **Analysis provider** for one replay run.

**Readiness**:
Whether an analysis result has sufficient valid, causally available input to provide its value.

**Dependency graph**:
A directed acyclic relationship between required **Capabilities** and the providers that produce them.

**Analysis result**:
An immutable **Capability** value with a readiness state, **Same-watermark snapshot** watermark, and availability instant.
