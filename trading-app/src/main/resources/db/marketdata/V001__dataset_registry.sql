CREATE TABLE market_data.dataset_generation (
    dataset_id uuid PRIMARY KEY,
    state text NOT NULL CHECK (state IN ('STAGED', 'PUBLISHED', 'QUARANTINED'))
);

CREATE TABLE market_data.dataset_current (
    profile_id text PRIMARY KEY,
    dataset_id uuid NOT NULL REFERENCES market_data.dataset_generation (dataset_id)
);

GRANT SELECT ON market_data.flyway_schema_history TO market_data_reader, market_data_writer;
GRANT SELECT, INSERT, UPDATE ON market_data.dataset_generation TO market_data_writer;
