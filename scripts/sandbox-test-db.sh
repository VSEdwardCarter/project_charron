#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SECURITY_DIR="$ROOT_DIR/infrastructure/security"
API_DIR="$ROOT_DIR/apps/api"

CONTAINER="charron-test-postgres"
SOURCE_DB="charron_test"
TARGET_DB="charron_test_sandbox"
ADMIN_USER="charron_test"

MIGRATION_USER="charron_test_sandbox_migration"
RUNTIME_USER="charron_test_sandbox_runtime"
LIFECYCLE_USER="charron_test_sandbox_lifecycle"
ISSUER_USER="charron_test_sandbox_issuer"

MIGRATION_PASSWORD="charron_test_sandbox_migration_only"
RUNTIME_PASSWORD="charron_test_sandbox_runtime_only"
LIFECYCLE_PASSWORD="charron_test_sandbox_lifecycle_only"
ISSUER_PASSWORD="charron_test_sandbox_issuer_only"

DATABASE_URL="jdbc:postgresql://127.0.0.1:5435/charron_test_sandbox"

EXPECTED_VERSION="$(bash "$ROOT_DIR/scripts/resolve-migration-version.sh" sandbox)"
EXPECTED_MIGRATIONS="$(bash "$ROOT_DIR/scripts/resolve-migration-version.sh" sandbox count)"

fail() {
    echo "ERROR: $*" >&2
    exit 1
}

usage() {
    echo "Usage: $0 {create|drop|status}"
    exit 1
}

admin_psql() {

    local database="$1"
    shift

    docker exec -i "$CONTAINER" \
        psql -X \
        -U "$ADMIN_USER" \
        -d "$database" \
        -v ON_ERROR_STOP=1 \
        "$@"
}

database_exists() {

    [[ "$(admin_psql postgres -Atc "
        SELECT COUNT(*)
        FROM pg_database
        WHERE datname = '$TARGET_DB';
    ")" == "1" ]]
}

verify_environment() {

    [[ "$(docker inspect \
        --format '{{.State.Running}}' "$CONTAINER")" == "true" ]] ||
        fail "Test database container is not running."

    [[ "$(docker exec "$CONTAINER" printenv POSTGRES_DB)" == "$SOURCE_DB" ]] ||
        fail "Unexpected container database."

    [[ "$(docker exec "$CONTAINER" printenv POSTGRES_USER)" == "$ADMIN_USER" ]] ||
        fail "Unexpected container administrator."

    [[ "$(docker port "$CONTAINER" 5432/tcp)" == *":5435"* ]] ||
        fail "Unexpected test database port."

    [[ "$(admin_psql "$SOURCE_DB" -Atc "
        SELECT current_database();
    ")" == "$SOURCE_DB" ]] ||
        fail "Unexpected source database."

    [[ "$(admin_psql "$SOURCE_DB" -Atc "
        SELECT current_user;
    ")" == "$ADMIN_USER" ]] ||
        fail "Unexpected administrative account."

    [[ "$(admin_psql "$SOURCE_DB" -Atc "
        SELECT rolsuper
        FROM pg_roles
        WHERE rolname = current_user;
    ")" == "t" ]] ||
        fail "Administrative privileges required."
}

validate_role() {

    local role="$1"

    local exists

    exists="$(admin_psql postgres -Atc "
        SELECT COUNT(*)
        FROM pg_roles
        WHERE rolname = '$role';
    ")"

    if [[ "$exists" == "0" ]]; then
        return
    fi

    [[ "$(admin_psql postgres -Atc "
        SELECT COUNT(*)
        FROM pg_roles
        WHERE rolname = '$role'
          AND NOT rolsuper
          AND NOT rolcreatedb
          AND NOT rolcreaterole
          AND NOT rolreplication
          AND NOT rolbypassrls;
    ")" == "1" ]] ||
        fail "Unsafe sandbox test role: $role"

    [[ "$(admin_psql postgres -Atc "
        SELECT COUNT(*)
        FROM pg_auth_members m
        JOIN pg_roles r
          ON r.oid = m.member
          OR r.oid = m.roleid
        WHERE r.rolname = '$role';
    ")" == "0" ]] ||
        fail "Unexpected role membership: $role"

    [[ "$(admin_psql postgres -Atc "
        SELECT COUNT(*)
        FROM pg_database d
        JOIN pg_roles r ON r.oid = d.datdba
        WHERE r.rolname = '$role';
    ")" == "0" ]] ||
        fail "Sandbox test role owns a database: $role"
}

verify_database_owner() {

    [[ "$(admin_psql postgres -Atc "
        SELECT pg_get_userbyid(datdba)
        FROM pg_database
        WHERE datname = '$TARGET_DB';
    ")" == "$ADMIN_USER" ]] ||
        fail "Unexpected sandbox test database owner."
}

verify_security() {

    admin_psql "$TARGET_DB" <<'SQL'

DO $$
BEGIN

    IF (
        SELECT COUNT(*)
        FROM pg_class c
        JOIN pg_namespace n
          ON n.oid = c.relnamespace
        WHERE n.nspname = 'public'
          AND c.relkind = 'r'
          AND c.relrowsecurity
          AND c.relforcerowsecurity
    ) <> 25 THEN

        RAISE EXCEPTION
            'Expected 25 forced RLS tables';

    END IF;

    -- Geographic compatibility policy security.

    IF NOT EXISTS (
        SELECT 1
        FROM pg_class
        WHERE oid =
            'public.geographic_compatibility_policies'::regclass
          AND relrowsecurity
          AND relforcerowsecurity
    ) THEN

        RAISE EXCEPTION
            'Geographic policy requires forced RLS';

    END IF;

    IF NOT has_table_privilege(
        'charron_test_sandbox_runtime',
        'public.geographic_compatibility_policies',
        'SELECT'
    ) OR NOT has_table_privilege(
        'charron_test_sandbox_runtime',
        'public.geographic_compatibility_policies',
        'INSERT'
    ) OR NOT has_table_privilege(
        'charron_test_sandbox_runtime',
        'public.geographic_compatibility_policies',
        'UPDATE'
    ) OR has_table_privilege(
        'charron_test_sandbox_runtime',
        'public.geographic_compatibility_policies',
        'DELETE'
    ) OR has_table_privilege(
        'charron_test_sandbox_runtime',
        'public.geographic_compatibility_policies',
        'TRUNCATE'
    ) THEN

        RAISE EXCEPTION
            'Unexpected geographic policy runtime privileges';

    END IF;

    -- Travel estimation policy security.

    IF NOT EXISTS (
        SELECT 1
        FROM pg_class
        WHERE oid =
            'public.travel_estimation_policies'::regclass
          AND relrowsecurity
          AND relforcerowsecurity
    ) THEN

        RAISE EXCEPTION
            'Travel estimation policy requires forced RLS';

    END IF;

    IF NOT has_table_privilege(
        'charron_test_sandbox_runtime',
        'public.travel_estimation_policies',
        'SELECT'
    ) OR NOT has_table_privilege(
        'charron_test_sandbox_runtime',
        'public.travel_estimation_policies',
        'INSERT'
    ) OR NOT has_table_privilege(
        'charron_test_sandbox_runtime',
        'public.travel_estimation_policies',
        'UPDATE'
    ) OR has_table_privilege(
        'charron_test_sandbox_runtime',
        'public.travel_estimation_policies',
        'DELETE'
    ) OR has_table_privilege(
        'charron_test_sandbox_runtime',
        'public.travel_estimation_policies',
        'TRUNCATE'
    ) THEN

        RAISE EXCEPTION
            'Unexpected travel estimation policy runtime privileges';

    END IF;

    -- Handling duration profile security.

    IF NOT EXISTS (
        SELECT 1
        FROM pg_class
        WHERE oid =
            'public.handling_duration_profiles'::regclass
          AND relrowsecurity
          AND relforcerowsecurity
    ) THEN

        RAISE EXCEPTION
            'Handling profiles require forced RLS';

    END IF;

    IF NOT has_table_privilege(
        'charron_test_sandbox_runtime',
        'public.handling_duration_profiles',
        'SELECT'
    ) OR NOT has_table_privilege(
        'charron_test_sandbox_runtime',
        'public.handling_duration_profiles',
        'INSERT'
    ) OR NOT has_table_privilege(
        'charron_test_sandbox_runtime',
        'public.handling_duration_profiles',
        'UPDATE'
    ) OR has_table_privilege(
        'charron_test_sandbox_runtime',
        'public.handling_duration_profiles',
        'DELETE'
    ) OR has_table_privilege(
        'charron_test_sandbox_runtime',
        'public.handling_duration_profiles',
        'TRUNCATE'
    ) THEN

        RAISE EXCEPTION
            'Unexpected handling profile runtime privileges';

    END IF;

    IF has_function_privilege(
        'charron_test_sandbox_runtime',
        'public.authorize_sandbox_transaction(uuid,uuid,uuid)',
        'EXECUTE'
    ) THEN

        RAISE EXCEPTION
            'Legacy sandbox admission must not be executable';

    END IF;

    IF has_function_privilege(
        'charron_test_sandbox_runtime',
        'public.resolve_sandbox_transaction_authorization()',
        'EXECUTE'
    ) THEN

        RAISE EXCEPTION
            'Internal authorization resolver exposed';

    END IF;

    IF has_function_privilege(
        'charron_test_sandbox_runtime',
        'public.sandbox_cleanup_permitted(uuid)',
        'EXECUTE'
    ) THEN

        RAISE EXCEPTION
            'Runtime must not execute lifecycle cleanup helper';

    END IF;

    IF NOT has_function_privilege(
        'charron_test_sandbox_runtime',
        'public.admit_sandbox_transaction()',
        'EXECUTE'
    ) OR NOT has_function_privilege(
        'charron_test_sandbox_runtime',
        'public.resolve_admitted_sandbox_identity()',
        'EXECUTE'
    ) OR NOT has_function_privilege(
        'charron_test_sandbox_runtime',
        'public.resolve_sandbox_context()',
        'EXECUTE'
    ) THEN

        RAISE EXCEPTION
            'Protected sandbox authorization privilege missing';

    END IF;

    IF NOT has_function_privilege(
        'charron_test_sandbox_runtime',
        'public.current_organization_id()',
        'EXECUTE'
    ) OR NOT has_function_privilege(
        'charron_test_sandbox_runtime',
        'public.current_user_id()',
        'EXECUTE'
    ) OR NOT has_function_privilege(
        'charron_test_sandbox_runtime',
        'public.current_membership_id()',
        'EXECUTE'
    ) THEN

        RAISE EXCEPTION
            'Protected tenant context privilege missing';

    END IF;

    IF has_function_privilege(
        'charron_test_sandbox_runtime',
        'public.terminate_sandbox_workspace(uuid,uuid)',
        'EXECUTE'
    ) THEN

        RAISE EXCEPTION
            'Runtime must not terminate workspaces';

    END IF;

    IF has_function_privilege(
        'charron_test_sandbox_runtime',
        'public.provision_sandbox_workspace(uuid,uuid,uuid,uuid,timestamptz)',
        'EXECUTE'
    ) THEN

        RAISE EXCEPTION
            'Runtime must not provision workspaces';

    END IF;

    IF NOT has_function_privilege(
        'charron_test_sandbox_lifecycle',
        'public.terminate_sandbox_workspace(uuid,uuid)',
        'EXECUTE'
    ) THEN

        RAISE EXCEPTION
            'Lifecycle termination privilege missing';

    END IF;

    IF NOT has_function_privilege(
        'charron_test_sandbox_lifecycle',
        'public.provision_sandbox_workspace(uuid,uuid,uuid,uuid,timestamptz)',
        'EXECUTE'
    ) THEN

        RAISE EXCEPTION
            'Lifecycle provisioning privilege missing';

    END IF;

    IF EXISTS (
        SELECT 1
        FROM pg_class c
        JOIN pg_namespace n
          ON n.oid = c.relnamespace
        WHERE n.nspname = 'public'
          AND c.relkind IN ('r', 'p')
          AND has_table_privilege(
              'charron_test_sandbox_lifecycle',
              c.oid,
              'SELECT,INSERT,UPDATE,DELETE,TRUNCATE'
          )
    ) THEN

        RAISE EXCEPTION
            'Lifecycle account has direct table privileges';

    END IF;

    IF has_table_privilege(
        'charron_test_sandbox_runtime',
        'public.users',
        'SELECT,INSERT,UPDATE,DELETE,TRUNCATE'
    ) OR has_table_privilege(
        'charron_test_sandbox_runtime',
        'public.sandbox_workspaces',
        'SELECT,INSERT,UPDATE,DELETE,TRUNCATE'
    ) THEN

        RAISE EXCEPTION
            'Sandbox runtime has prohibited identity access';

    END IF;

    -- Authorization issuer must have exactly one approved
    -- public application function.

    IF (
        SELECT COUNT(*)
        FROM pg_proc p
        JOIN pg_namespace n
          ON n.oid = p.pronamespace
        WHERE n.nspname = 'public'
          AND has_function_privilege(
              'charron_test_sandbox_issuer',
              p.oid,
              'EXECUTE'
          )
    ) <> 1 THEN

        RAISE EXCEPTION
            'Unexpected authorization issuer function privileges';

    END IF;

    IF NOT has_function_privilege(
        'charron_test_sandbox_issuer',
        'public.issue_sandbox_transaction_authorization(xid8,integer,uuid,uuid,uuid,uuid)',
        'EXECUTE'
    ) THEN

        RAISE EXCEPTION
            'Authorization issuer privilege missing';

    END IF;

    IF has_function_privilege(
        'charron_test_sandbox_runtime',
        'public.issue_sandbox_transaction_authorization(xid8,integer,uuid,uuid,uuid,uuid)',
        'EXECUTE'
    ) OR has_function_privilege(
        'charron_test_sandbox_lifecycle',
        'public.issue_sandbox_transaction_authorization(xid8,integer,uuid,uuid,uuid,uuid)',
        'EXECUTE'
    ) THEN

        RAISE EXCEPTION
            'Unauthorized transaction issuance privilege';

    END IF;

    IF NOT has_function_privilege(
        'charron_test_sandbox_runtime',
        'public.admit_sandbox_transaction()',
        'EXECUTE'
    ) THEN

        RAISE EXCEPTION
            'Protected runtime admission privilege missing';

    END IF;

    IF NOT has_function_privilege(
        'charron_test_sandbox_lifecycle',
        'public.cleanup_sandbox_transaction_authorizations(integer)',
        'EXECUTE'
    ) THEN

        RAISE EXCEPTION
            'Authorization cleanup privilege missing';

    END IF;

    IF EXISTS (
        SELECT 1
        FROM pg_class c
        JOIN pg_namespace n
          ON n.oid = c.relnamespace
        WHERE n.nspname = 'public'
          AND c.relkind IN ('r', 'p')
          AND has_table_privilege(
              'charron_test_sandbox_issuer',
              c.oid,
              'SELECT,INSERT,UPDATE,DELETE,TRUNCATE'
          )
    ) THEN

        RAISE EXCEPTION
            'Authorization issuer has direct table privileges';

    END IF;

    IF EXISTS (
        SELECT 1
        FROM public.sandbox_authorization_configuration
        WHERE runtime_role <> 'charron_test_sandbox_runtime'
    ) OR (
        SELECT COUNT(*)
        FROM public.sandbox_authorization_configuration
    ) <> 1 THEN

        RAISE EXCEPTION
            'Unexpected authorization runtime configuration';

    END IF;

    IF has_database_privilege(
        'charron_test_sandbox_issuer',
        'charron_test',
        'CONNECT'
    ) THEN

        RAISE EXCEPTION
            'Sandbox issuer can connect to persistent database';

    END IF;

    IF has_database_privilege(
        'charron_test_runtime',
        'charron_test_sandbox',
        'CONNECT'
    ) THEN

        RAISE EXCEPTION
            'Persistent runtime can connect to sandbox database';

    END IF;

    IF has_database_privilege(
        'charron_test_sandbox_runtime',
        'charron_test',
        'CONNECT'
    ) THEN

        RAISE EXCEPTION
            'Sandbox runtime can connect to persistent database';

    END IF;

END;
$$;

SQL

    echo "Sandbox security verification passed."
}

create_database() {

    if database_exists; then
        fail "Sandbox test database already exists."
    fi

    for role in \
        "$MIGRATION_USER" \
        "$RUNTIME_USER" \
        "$LIFECYCLE_USER" \
        "$ISSUER_USER"
    do
        validate_role "$role"
    done

    for file in \
        operational-pre-migration.sql \
        sandbox-post-migration.sql \
        sandbox-lifecycle-pre-migration.sql \
        sandbox-lifecycle-post-migration.sql \
        sandbox-authorization-pre-migration.sql \
        sandbox-authorization-post-migration.sql
    do

        [[ -f "$SECURITY_DIR/$file" ]] ||
            fail "Missing security SQL: $file"

    done

    [[ -x "$API_DIR/gradlew" ]] ||
        fail "Gradle wrapper unavailable."

    echo "Creating disposable sandbox test database..."

    admin_psql postgres -c "
        CREATE DATABASE charron_test_sandbox
        WITH OWNER charron_test
        TEMPLATE template0;
    "

    admin_psql postgres -c "
        REVOKE CONNECT, TEMPORARY
        ON DATABASE charron_test_sandbox
        FROM PUBLIC;
    "

    verify_database_owner

    echo "Applying pre-migration security..."

    admin_psql "$TARGET_DB" \
        -v migration_user="$MIGRATION_USER" \
        -v migration_password="$MIGRATION_PASSWORD" \
        -v runtime_user="$RUNTIME_USER" \
        -v runtime_password="$RUNTIME_PASSWORD" \
        < "$SECURITY_DIR/operational-pre-migration.sql"

    admin_psql "$TARGET_DB" \
        -v lifecycle_user="$LIFECYCLE_USER" \
        -v lifecycle_password="$LIFECYCLE_PASSWORD" \
        < "$SECURITY_DIR/sandbox-lifecycle-pre-migration.sql"

    {
        printf '%s\n' "$ISSUER_PASSWORD"
        cat "$SECURITY_DIR/sandbox-authorization-pre-migration.sql"
    } | admin_psql "$TARGET_DB" \
        -v issuer_user="$ISSUER_USER" \
        -c '\prompt issuer_password' \
        -f -

    for role in \
        "$MIGRATION_USER" \
        "$RUNTIME_USER" \
        "$LIFECYCLE_USER" \
        "$ISSUER_USER"
    do
        validate_role "$role"
    done

    echo "Applying sandbox migrations..."

    (
        cd "$API_DIR"

        unset CHARRON_DB_MIGRATION_TARGET

        export CHARRON_DB_URL="$DATABASE_URL"
        export CHARRON_DB_MIGRATION_MODE="sandbox"
        export CHARRON_DB_MIGRATION_USER="$MIGRATION_USER"
        export CHARRON_DB_MIGRATION_PASSWORD="$MIGRATION_PASSWORD"

        ./gradlew migrateDatabase
    )

    echo "Applying sandbox runtime security..."

    admin_psql "$TARGET_DB" \
        -v migration_user="$MIGRATION_USER" \
        -v runtime_user="$RUNTIME_USER" \
        < "$SECURITY_DIR/sandbox-post-migration.sql"

    echo "Applying sandbox lifecycle security..."

    admin_psql "$TARGET_DB" \
        -v lifecycle_user="$LIFECYCLE_USER" \
        < "$SECURITY_DIR/sandbox-lifecycle-post-migration.sql"

    echo "Applying sandbox authorization security..."

    admin_psql "$TARGET_DB" \
        -v issuer_user="$ISSUER_USER" \
        -v runtime_user="$RUNTIME_USER" \
        -v lifecycle_user="$LIFECYCLE_USER" \
        < "$SECURITY_DIR/sandbox-authorization-post-migration.sql"

    local version

    version="$(admin_psql "$TARGET_DB" -Atc "
        SELECT version
        FROM public.flyway_schema_history
        WHERE success
          AND version IS NOT NULL
        ORDER BY installed_rank DESC
        LIMIT 1;
    ")"

    [[ "$version" == "$EXPECTED_VERSION" ]] ||
        fail "Unexpected migration version: $version"

    [[ "$(admin_psql "$TARGET_DB" -Atc "
        SELECT COUNT(*)
        FROM public.flyway_schema_history
        WHERE success
          AND version IS NOT NULL;
    ")" == "$EXPECTED_MIGRATIONS" ]] ||
        fail "Unexpected successful migration count."

    verify_security

    echo
    echo "Sandbox test database created successfully."
    echo "Database: $TARGET_DB"
    echo "Version: V$version"
}

drop_database() {

    if ! database_exists; then
        echo "Sandbox test database does not exist."
        return
    fi

    verify_database_owner

    [[ "$(admin_psql postgres -Atc "
        SELECT COUNT(*)
        FROM pg_stat_activity
        WHERE datname = '$TARGET_DB';
    ")" == "0" ]] ||
        fail "Sandbox test database has active connections."

    echo "Removing disposable sandbox test database..."

    admin_psql postgres -c "
        DROP DATABASE charron_test_sandbox;
    "

    echo "Sandbox test database removed."
}

database_status() {

    if ! database_exists; then
        echo "Sandbox test database does not exist."
        return
    fi

    verify_database_owner

    admin_psql "$TARGET_DB" <<'SQL'

SELECT current_database(), current_user;

SELECT
    version,
    description,
    success
FROM public.flyway_schema_history
ORDER BY installed_rank DESC
LIMIT 3;

SELECT
    'sandbox_workspaces' AS table_name,
    COUNT(*) AS records
FROM public.sandbox_workspaces

UNION ALL

SELECT
    'sandbox_workspace_tombstones',
    COUNT(*)
FROM public.sandbox_workspace_tombstones

UNION ALL

SELECT
    'users',
    COUNT(*)
FROM public.users

UNION ALL

SELECT
    'organizations',
    COUNT(*)
FROM public.organizations;

SQL

    verify_security
}

[[ $# -eq 1 ]] || usage

case "$1" in
    create|drop|status)
        ;;
    *)
        usage
        ;;
esac

verify_environment

case "$1" in
    create)
        create_database
        ;;
    drop)
        drop_database
        ;;
    status)
        database_status
        ;;
esac