\getenv migrator_password MARKET_DATA_DB_MIGRATOR_PASSWORD
\getenv reader_password MARKET_DATA_DB_READER_PASSWORD
\getenv writer_password MARKET_DATA_DB_WRITER_PASSWORD

CREATE EXTENSION IF NOT EXISTS timescaledb;

CREATE ROLE market_data_migrator LOGIN PASSWORD :'migrator_password';
CREATE ROLE market_data_reader LOGIN PASSWORD :'reader_password';
CREATE ROLE market_data_writer LOGIN PASSWORD :'writer_password';

REVOKE CONNECT ON DATABASE market_data FROM PUBLIC;
GRANT CONNECT ON DATABASE market_data
    TO market_data_migrator, market_data_reader, market_data_writer;

CREATE SCHEMA market_data AUTHORIZATION market_data_migrator;
GRANT USAGE ON SCHEMA market_data TO market_data_reader, market_data_writer;
