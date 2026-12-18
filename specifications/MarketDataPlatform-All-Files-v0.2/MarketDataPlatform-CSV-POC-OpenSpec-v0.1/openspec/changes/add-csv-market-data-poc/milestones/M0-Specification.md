# M0 — Foundation and governance: EARS technical specification

Status: Proposed. Depends on earlier milestones (except independent synthetic fixture setup). No implementation.

## Scope
Configure Maven/Java 25 and synthetic fixtures; record actual rights and purge inventory.

## Requirements and acceptance

### MD-002 License gate
While account eligibility or permissions for local storage, automated historical processing, aggregation and retention are unconfirmed, the system SHALL disable real-data download and replay; synthetic fixtures remain permitted.

- MD-002-P: GIVEN dated documented permission and eligible account; WHEN starting historical acquisition; THEN enable only authorized scope
- MD-002-N: GIVEN missing or expired approval; WHEN download or replay is requested; THEN deny it before network or data access

### MD-022 Retention and isolation
If CME data rights end or are suspended, the system SHALL immediately deny affected reads and downloads; on termination it SHALL immediately purge affected data and copies, including derived reconstructible files, subject to documented binding exceptions.

- MD-022-P: GIVEN license ends for an archived dataset; WHEN revocation is recorded; THEN block access and produce purge confirmation across tracked locations
- MD-022-N: GIVEN a revoked snapshot or unauthorized export; WHEN accessed; THEN deny access; do not restore a backup or upload data

### MD-026 Credentials and observability
The application SHALL keep credentials outside files and logs, emit bounded operational metrics and redacted diagnostics, and prevent external data exports or accidental paid requests.

- MD-026-P: GIVEN a successful authorized run; WHEN inspecting reports; THEN counts, timing, status and hashes appear without key or raw prices
- MD-026-N: GIVEN a redirect, secret-bearing URL or paid request prompt; WHEN encountered; THEN refuse or sanitize as applicable, and never submit payment

## Exit gate
All listed acceptance scenarios pass; store logs and hashes without provider payloads or secrets. Do not mark complete until evidence is reviewed. See master §9 for unresolved dependencies.
