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

-- Database connectivity.

SELECT format(
               'GRANT CONNECT ON DATABASE %I TO %I',
               current_database(),
               :'reader_user'
       )
\gexec

-- Restrict schema creation.

REVOKE CREATE ON SCHEMA public FROM PUBLIC;
REVOKE CREATE ON SCHEMA reference FROM PUBLIC;

REVOKE CREATE ON SCHEMA public FROM :"reader_user";
REVOKE CREATE ON SCHEMA reference FROM :"reader_user";

GRANT USAGE ON SCHEMA reference TO :"reader_user";

-- Remove existing table and sequence privileges.

REVOKE ALL PRIVILEGES
    ON ALL TABLES IN SCHEMA reference
    FROM PUBLIC, :"reader_user";

REVOKE ALL PRIVILEGES
    ON ALL SEQUENCES IN SCHEMA reference
    FROM PUBLIC, :"reader_user";

-- Permit access only to the approved reference table.

GRANT SELECT ON TABLE reference.company_census
    TO :"reader_user";

-- Enforce read-only transactions by default.

SELECT format(
               'ALTER ROLE %I IN DATABASE %I SET default_transaction_read_only = on',
               :'reader_user',
               current_database()
       )
\gexec

COMMIT;

\echo FMCSA reference database provisioning complete.