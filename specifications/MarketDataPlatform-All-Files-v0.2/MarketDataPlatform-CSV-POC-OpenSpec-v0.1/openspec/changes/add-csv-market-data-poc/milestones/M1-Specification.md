# M1 — CSV contracts and persistence: EARS technical specification

Status: Proposed. Depends on earlier milestones (except independent synthetic fixture setup). No implementation.

## Scope
Define immutable records, exact schema, snapshot writer and repository adapter.

## Requirements and acceptance

### MD-007 Raw page integrity
When a successful response is received, the repository SHALL preserve its exact body bytes and redacted provenance in a content-addressed SHA-256 archive before advancing its checkpoint; raw objects are immutable while licensed.

- MD-007-P: GIVEN a valid page; WHEN persisted; THEN digest matches archived bytes and request metadata excludes credentials
- MD-007-N: GIVEN modified archived bytes; WHEN reopening; THEN detect digest mismatch, isolate and refuse publication

### MD-009 Canonical partition format
The repository SHALL store UTF-8 canonical CSV by product, contract, timeframe and UTC start month with a unique ordered key, exact decimal values, UTC timestamps and explicit schema/version provenance.

- MD-009-P: GIVEN repeated identical M1 rows; WHEN normalized; THEN one ordered canonical row remains
- MD-009-N: GIVEN two conflicting rows with the same key; WHEN normalized; THEN flag conflict and refuse silent last-write-wins

### MD-010 Atomic publication
When publishing a dataset, the writer SHALL validate staged files, force data, atomically move files on the same filesystem, and switch a verified manifest pointer last; readers SHALL see one complete generation.

- MD-010-P: GIVEN a reader during refresh; WHEN pointer switches; THEN old or new verified generation is visible, never mixed
- MD-010-N: GIVEN unsupported atomic move, disk full or crash mid-build; WHEN publishing; THEN fail closed and preserve prior snapshot

### MD-019 Storage-independent read model
The market data service SHALL expose snapshot-pinned contract/timeframe range queries and metadata without exposing CSV paths, provider payloads or database types to strategies.

- MD-019-P: GIVEN a pinned dataset and query; WHEN read via CSV adapter; THEN return ordered immutable domain bars in the half-open range
- MD-019-N: GIVEN unavailable dataset or corrupt partition; WHEN requested; THEN return explicit failure and no partial stream presented as complete

## Exit gate
All listed acceptance scenarios pass; store logs and hashes without provider payloads or secrets. Do not mark complete until evidence is reviewed. See master §9 for unresolved dependencies.
