\set ON_ERROR_STOP on

BEGIN;

SELECT format(
               'CREATE ROLE %I',
               :'lifecycle_user'
       )
WHERE NOT EXISTS (
    SELECT 1
    FROM pg_roles
    WHERE rolname = :'lifecycle_user'
)
\gexec

ALTER ROLE :"lifecycle_user"
    LOGIN
    NOSUPERUSER
    NOCREATEDB
    NOCREATEROLE
    NOREPLICATION
    NOBYPASSRLS
    NOINHERIT
    PASSWORD :'lifecycle_password';

SELECT format(
               'GRANT CONNECT ON DATABASE %I TO %I',
               current_database(),
               :'lifecycle_user'
       )
\gexec

SELECT format(
               'REVOKE CREATE, TEMPORARY ON DATABASE %I FROM %I',
               current_database(),
               :'lifecycle_user'
       )
\gexec

REVOKE ALL PRIVILEGES
    ON SCHEMA public
    FROM :"lifecycle_user";

GRANT USAGE ON SCHEMA public
    TO :"lifecycle_user";

COMMIT;

\echo Persistent lifecycle role provisioning complete.