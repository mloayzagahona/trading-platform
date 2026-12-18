# Licensing and operational controls

## ADDED Requirements

### Requirement: MD-002 License gate
While account eligibility or permissions for local storage, automated historical processing, aggregation and retention are unconfirmed, the system SHALL disable real-data download and replay; synthetic fixtures remain permitted.

#### Scenario: MD-002-P
- **GIVEN** dated documented permission and eligible account
- **WHEN** starting historical acquisition
- **THEN** enable only authorized scope

#### Scenario: MD-002-N
- **GIVEN** missing or expired approval
- **WHEN** download or replay is requested
- **THEN** deny it before network or data access

### Requirement: MD-022 Retention and isolation
If CME data rights end or are suspended, the system SHALL immediately deny affected reads and downloads; on termination it SHALL immediately purge affected data and copies, including derived reconstructible files, subject to documented binding exceptions.

#### Scenario: MD-022-P
- **GIVEN** license ends for an archived dataset
- **WHEN** revocation is recorded
- **THEN** block access and produce purge confirmation across tracked locations

#### Scenario: MD-022-N
- **GIVEN** a revoked snapshot or unauthorized export
- **WHEN** accessed
- **THEN** deny access; do not restore a backup or upload data

### Requirement: MD-026 Credentials and observability
The application SHALL keep credentials outside files and logs, emit bounded operational metrics and redacted diagnostics, and prevent external data exports or accidental paid requests.

#### Scenario: MD-026-P
- **GIVEN** a successful authorized run
- **WHEN** inspecting reports
- **THEN** counts, timing, status and hashes appear without key or raw prices

#### Scenario: MD-026-N
- **GIVEN** a redirect, secret-bearing URL or paid request prompt
- **WHEN** encountered
- **THEN** refuse or sanitize as applicable, and never submit payment
