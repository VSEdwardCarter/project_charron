#!/usr/bin/env bash

set -euo pipefail

CONTAINER="charron-test-postgres"
ADMIN_USER="charron_test"
SOURCE_DB="charron_test"
TARGET_DB="charron_test_concurrency"

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
LIFECYCLE_USER="charron_test_lifecycle"

psql_admin() {
    docker exec -i "$CONTAINER" \
        psql \
        -X \
        -U "$ADMIN_USER" \
        -d postgres \
        -v ON_ERROR_STOP=1 \
        "$@"
}

create_database() {

    echo "Checking concurrency database prerequisites..."

    local existing
    existing=$(psql_admin -Atc "
        SELECT COUNT(*)
        FROM pg_database
        WHERE datname = '$TARGET_DB';
    ")

    if [[ "$existing" != "0" ]]; then
        echo "Concurrency database already exists."
        echo "Run the drop command before recreating it."
        exit 1
    fi

    local connections
    connections=$(psql_admin -Atc "
        SELECT COUNT(*)
        FROM pg_stat_activity
        WHERE datname = '$SOURCE_DB';
    ")

    if [[ "$connections" != "0" ]]; then
        echo "Source database has active connections."
        echo "Stop running tests before continuing."
        exit 1
    fi

    local version

    version=$(psql_admin -d "$SOURCE_DB" -Atc "
        SELECT version
        FROM public.flyway_schema_history
        WHERE success = true
          AND version IS NOT NULL
        ORDER BY installed_rank DESC
        LIMIT 1;
    ")

    local expected_version

    expected_version="$(bash "$ROOT_DIR/scripts/resolve-migration-version.sh" persistent)"

    if [[ "$version" != "$expected_version" ]]; then
        echo "Source test database must be migrated to V${expected_version}."
        exit 1
    fi

    echo "Creating disposable concurrency database..."

    psql_admin -c "
        CREATE DATABASE $TARGET_DB
        WITH TEMPLATE $SOURCE_DB
        OWNER $ADMIN_USER;
    "

    psql_admin <<SQL
REVOKE CONNECT, TEMPORARY
ON DATABASE $TARGET_DB FROM PUBLIC;

GRANT CONNECT
ON DATABASE $TARGET_DB
TO charron_test_migration, charron_test_runtime;

GRANT TEMPORARY
ON DATABASE $TARGET_DB
TO charron_test_migration, charron_test_runtime;
SQL

    echo "Configuring restricted lifecycle test account..."

    psql_admin -d "$TARGET_DB" <<'SQL'
BEGIN;

DO $role$
BEGIN

    IF NOT EXISTS (
        SELECT 1
        FROM pg_roles
        WHERE rolname = 'charron_test_lifecycle'
    ) THEN

        CREATE ROLE charron_test_lifecycle
            LOGIN
            NOSUPERUSER
            NOCREATEDB
            NOCREATEROLE
            NOINHERIT
            NOREPLICATION
            NOBYPASSRLS
            PASSWORD 'charron_test_lifecycle_only';

    END IF;

    IF EXISTS (
        SELECT 1
        FROM pg_roles
        WHERE rolname = 'charron_test_lifecycle'
          AND (
              rolsuper
              OR rolcreatedb
              OR rolcreaterole
              OR rolinherit
              OR rolreplication
              OR rolbypassrls
              OR NOT rolcanlogin
          )
    ) THEN
        RAISE EXCEPTION 'Unsafe lifecycle test role';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM pg_auth_members membership
        JOIN pg_roles role
          ON role.oid = membership.member
          OR role.oid = membership.roleid
        WHERE role.rolname = 'charron_test_lifecycle'
    ) THEN
        RAISE EXCEPTION 'Unexpected lifecycle role membership';
    END IF;

END;
$role$;

GRANT CONNECT
ON DATABASE charron_test_concurrency
TO charron_test_lifecycle;

GRANT USAGE
ON SCHEMA public
TO charron_test_lifecycle;

REVOKE CREATE
ON SCHEMA public
FROM charron_test_lifecycle;

REVOKE TEMPORARY
ON DATABASE charron_test_concurrency
FROM charron_test_lifecycle;

COMMIT;
SQL

    psql_admin         -d "$TARGET_DB"         -v lifecycle_user="$LIFECYCLE_USER"         -v runtime_user="charron_test_runtime"         -f - < "$ROOT_DIR/infrastructure/security/persistent-lifecycle-post-migration.sql"

    echo "Concurrency database created successfully."
}

drop_database() {

    echo "Removing disposable concurrency database..."

    psql_admin -c "
        DROP DATABASE IF EXISTS $TARGET_DB WITH (FORCE);
    "

    echo "Concurrency database removed."
}

database_status() {

    psql_admin -c "
        SELECT
            datname,
            pg_get_userbyid(datdba) AS owner,
            pg_size_pretty(
                pg_database_size(datname)
            ) AS size,
            datacl
        FROM pg_database
        WHERE datname IN (
            '$SOURCE_DB',
            '$TARGET_DB'
        )
        ORDER BY datname;
    "
}

case "${1:-}" in
    create)
        create_database
        ;;
    drop)
        drop_database
        ;;
    status)
        database_status
        ;;
    *)
        echo "Usage: $0 {create|drop|status}"
        exit 1
        ;;
esac