# ADR 0002: Replay and New York time

**Status:** Accepted for P0

The backtest coordinator reads a stream of already-closed bars in source order and publishes each `BarClosed` event synchronously. The Spring Boot CLI validates `BACKTEST` mode before it creates or opens a source. The P0 fixture starts through that entry point with an in-memory source on the test classpath.

Closed-bar timestamps and availability are UTC `Instant` values. Replay follows source order and does not derive ordering from formatted local timestamps. The CLI displays the event close in `America/New_York` with the effective UTC offset, so the two occurrences of 01:30 during the fall-back hour are distinct. A fixed EST offset would give the wrong local time in summer, and host timezones would make output machine-dependent.

P1 owns scheduled bars and gap detection. Each authoritative exchange schedule will identify the timezone in which its session rules are defined; New York display time does not override exchange schedule inputs.
