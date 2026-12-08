\set ON_ERROR_STOP on

BEGIN;

-- Create the reader account if it does not exist.

SELECT format('CREATE ROLE %I', :'reader_user')
WHERE NOT EXISTS (
    SELECT 1
    FROM pg_roles
    WHERE rolname = :'reader_user'
)
\gexec

ALTER ROLE :"reader_user"
    LOGIN
    NOSUPERUSER
    NOCREATEDB
    NOCREATEROLE
    NOREPLICATION
    NOBYPASSRLS
    PASSWORD :'reader_password';

-- Database connectivity and temporary-table support.

SELECT format(
               'GRANT CONNECT, TEMPORARY ON DATABASE %I TO %I',
               current_database(),
               :'reader_user'
       )
\gexec

-- Restrict schema creation.

REVOKE CREATE ON SCHEMA public FROM PUBLIC;
REVOKE CREATE ON SCHEMA vpic FROM PUBLIC;

REVOKE CREATE ON SCHEMA public FROM :"reader_user";
REVOKE CREATE ON SCHEMA vpic FROM :"reader_user";

GRANT USAGE ON SCHEMA vpic TO :"reader_user";

-- Remove existing table and sequence privileges.

REVOKE ALL PRIVILEGES
    ON ALL TABLES IN SCHEMA vpic
    FROM PUBLIC, :"reader_user";

REVOKE ALL PRIVILEGES
    ON ALL SEQUENCES IN SCHEMA vpic
    FROM PUBLIC, :"reader_user";

-- Permit reference data retrieval.

GRANT SELECT ON ALL TABLES IN SCHEMA vpic
    TO :"reader_user";

-- Permit VIN decoding and supporting functions.

GRANT EXECUTE ON ALL FUNCTIONS IN SCHEMA vpic
    TO :"reader_user";

-- VIN decoding requires temporary-table operations.
-- Permanent reference tables remain protected by grants.

SELECT format(
               'ALTER ROLE %I IN DATABASE %I SET default_transaction_read_only = off',
               :'reader_user',
               current_database()
       )
\gexec

COMMIT;

\echo vPIC reference database provisioning complete.