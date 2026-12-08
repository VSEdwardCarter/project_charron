\set ON_ERROR_STOP on

BEGIN;

-- Supply environment-specific role names and passwords
-- through psql variables.

-- Create roles only when they do not already exist.
SELECT format('CREATE ROLE %I', :'migration_user')
WHERE NOT EXISTS (
    SELECT 1
    FROM pg_roles
    WHERE rolname = :'migration_user'
)
\gexec

SELECT format('CREATE ROLE %I', :'runtime_user')
WHERE NOT EXISTS (
    SELECT 1
    FROM pg_roles
    WHERE rolname = :'runtime_user'
)
\gexec

-- Establish restricted role attributes.
ALTER ROLE :"migration_user"
    LOGIN
    NOSUPERUSER
    NOCREATEDB
    NOCREATEROLE
    NOREPLICATION
    NOBYPASSRLS
    PASSWORD :'migration_password';

ALTER ROLE :"runtime_user"
    LOGIN
    NOSUPERUSER
    NOCREATEDB
    NOCREATEROLE
    NOREPLICATION
    NOBYPASSRLS
    PASSWORD :'runtime_password';

-- Database access.
SELECT format(
               'GRANT CONNECT ON DATABASE %I TO %I, %I',
               current_database(),
               :'migration_user',
               :'runtime_user'
       )
\gexec

-- Schema permissions.
REVOKE CREATE ON SCHEMA public FROM PUBLIC;

GRANT USAGE, CREATE ON SCHEMA public
    TO :"migration_user";

GRANT USAGE ON SCHEMA public
    TO :"runtime_user";

REVOKE CREATE ON SCHEMA public
    FROM :"runtime_user";

-- Transfer existing application tables.
-- Associated indexes follow table ownership automatically.
SELECT format(
               'ALTER TABLE %I.%I OWNER TO %I',
               n.nspname,
               c.relname,
               :'migration_user'
       )
FROM pg_class c
         JOIN pg_namespace n
              ON n.oid = c.relnamespace
WHERE n.nspname = 'public'
  AND c.relkind IN ('r', 'p')
  AND c.relowner = (
    SELECT oid
    FROM pg_roles
    WHERE rolname = current_user
)
  AND NOT EXISTS (
    SELECT 1
    FROM pg_depend d
    WHERE d.classid = 'pg_class'::regclass
      AND d.objid = c.oid
      AND d.deptype = 'e'
)
ORDER BY c.relname
\gexec

-- Transfer existing application functions.
SELECT format(
               'ALTER FUNCTION %I.%I(%s) OWNER TO %I',
               n.nspname,
               p.proname,
               pg_get_function_identity_arguments(p.oid),
               :'migration_user'
       )
FROM pg_proc p
         JOIN pg_namespace n
              ON n.oid = p.pronamespace
WHERE n.nspname = 'public'
  AND p.prokind = 'f'
  AND p.proowner = (
    SELECT oid
    FROM pg_roles
    WHERE rolname = current_user
)
  AND NOT EXISTS (
    SELECT 1
    FROM pg_depend d
    WHERE d.classid = 'pg_proc'::regclass
      AND d.objid = p.oid
      AND d.deptype = 'e'
)
ORDER BY p.proname
\gexec

COMMIT;

\echo Operational pre-migration provisioning complete.