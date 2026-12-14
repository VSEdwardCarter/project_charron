\set ON_ERROR_STOP on

BEGIN;

SELECT format(
               'CREATE ROLE %I',
               :'issuer_user'
       )
WHERE NOT EXISTS (
    SELECT 1
    FROM pg_roles
    WHERE rolname = :'issuer_user'
)
\gexec

ALTER ROLE :"issuer_user"
    LOGIN
    NOSUPERUSER
    NOCREATEDB
    NOCREATEROLE
    NOREPLICATION
    NOBYPASSRLS
    NOINHERIT
    PASSWORD :'issuer_password';

SELECT format(
               'GRANT CONNECT ON DATABASE %I TO %I',
               current_database(),
               :'issuer_user'
       )
\gexec

SELECT format(
               'REVOKE CREATE, TEMPORARY ON DATABASE %I FROM %I',
               current_database(),
               :'issuer_user'
       )
\gexec

REVOKE ALL PRIVILEGES
    ON SCHEMA public
    FROM :"issuer_user";

GRANT USAGE ON SCHEMA public
    TO :"issuer_user";

COMMIT;

\echo Sandbox authorization issuer provisioned.