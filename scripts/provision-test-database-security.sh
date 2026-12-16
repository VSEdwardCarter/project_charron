#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SECURITY_DIR="$ROOT_DIR/infrastructure/security"

CONTAINER="charron-test-postgres"
DATABASE="charron_test"
ADMIN_USER="charron_test"

MIGRATION_USER="charron_test_migration"
RUNTIME_USER="charron_test_runtime"
LIFECYCLE_USER="charron_test_lifecycle"

EXPECTED_VERSION="$(bash "$ROOT_DIR/scripts/resolve-migration-version.sh" persistent)"

fail() {
    echo "ERROR: $*" >&2
    exit 1
}

admin_psql() {

    docker exec -i "$CONTAINER" \
        psql -X \
        -U "$ADMIN_USER" \
        -d "$DATABASE" \
        -v ON_ERROR_STOP=1 \
        "$@"
}

echo
echo "===== CHARRON TEST DATABASE SECURITY ====="
echo

# ============================================================
# Validate target environment
# ============================================================

[[ "$(docker inspect \
    --format '{{.State.Running}}' "$CONTAINER")" == "true" ]] ||
    fail "Test database container is not running."

[[ "$(docker exec "$CONTAINER" printenv POSTGRES_DB)" == "$DATABASE" ]] ||
    fail "Unexpected container database."

[[ "$(docker exec "$CONTAINER" printenv POSTGRES_USER)" == "$ADMIN_USER" ]] ||
    fail "Unexpected container administrative account."

[[ "$(admin_psql -Atc 'SELECT current_database();')" == "$DATABASE" ]] ||
    fail "Unexpected connected database."

[[ "$(admin_psql -Atc 'SELECT current_user;')" == "$ADMIN_USER" ]] ||
    fail "Unexpected connected database account."

[[ "$(admin_psql -Atc "
    SELECT rolsuper
    FROM pg_roles
    WHERE rolname = current_user;
")" == "t" ]] ||
    fail "Test provisioning requires administrative privileges."

VERSION="$(admin_psql -Atc "
    SELECT version
    FROM public.flyway_schema_history
    WHERE success = true
      AND version IS NOT NULL
    ORDER BY installed_rank DESC
    LIMIT 1;
")"

[[ "$VERSION" == "$EXPECTED_VERSION" ]] ||
    fail "Test security provisioning requires V${EXPECTED_VERSION}."

echo "Target database verified."
echo "Migration version: V${VERSION}"

# ============================================================
# Validate existing restricted accounts
# ============================================================

validate_role() {

    local role="$1"
    local result

    result="$(admin_psql -Atc "
        SELECT COUNT(*)
        FROM pg_roles
        WHERE rolname = '$role'
          AND rolcanlogin
          AND NOT rolsuper
          AND NOT rolcreatedb
          AND NOT rolcreaterole
          AND NOT rolreplication
          AND NOT rolbypassrls;
    ")"

    [[ "$result" == "1" ]] ||
        fail "Missing or unsafe restricted role: $role"

    result="$(admin_psql -Atc "
        SELECT COUNT(*)
        FROM pg_auth_members m
        JOIN pg_roles r
          ON r.oid = m.member
          OR r.oid = m.roleid
        WHERE r.rolname = '$role';
    ")"

    [[ "$result" == "0" ]] ||
        fail "Unexpected role membership: $role"

    result="$(admin_psql -Atc "
        SELECT COUNT(*)
        FROM pg_database d
        JOIN pg_roles r
          ON r.oid = d.datdba
        WHERE r.rolname = '$role';
    ")"

    [[ "$result" == "0" ]] ||
        fail "Restricted role owns a database: $role"

    echo "Validated role: $role"
}

validate_role "$MIGRATION_USER"
validate_role "$RUNTIME_USER"

# ============================================================
# Provision dedicated lifecycle test account
# ============================================================

if [[ "$(admin_psql -Atc "
    SELECT COUNT(*)
    FROM pg_roles
    WHERE rolname = '$LIFECYCLE_USER';
")" == "1" ]]; then

    validate_role "$LIFECYCLE_USER"

fi

{
    printf '%s\n' 'charron_test_lifecycle_only'

    cat "$SECURITY_DIR/persistent-lifecycle-pre-migration.sql"

} | admin_psql \
    -v lifecycle_user="$LIFECYCLE_USER" \
    -c '\prompt lifecycle_password' \
    -f -

validate_role "$LIFECYCLE_USER"

# ============================================================
# Apply centralized database security
# ============================================================

echo
echo "Applying operational runtime privileges..."

admin_psql \
    -v migration_user="$MIGRATION_USER" \
    -v runtime_user="$RUNTIME_USER" \
    -f - < "$SECURITY_DIR/operational-post-migration.sql"

echo
echo "Applying persistent lifecycle privileges..."

admin_psql \
    -v lifecycle_user="$LIFECYCLE_USER" \
    -v runtime_user="$RUNTIME_USER" \
    -f - < "$SECURITY_DIR/persistent-lifecycle-post-migration.sql"

# ============================================================
# Verify authentication security boundary
# ============================================================

admin_psql <<'SQL'

DO $verification$
DECLARE
    function_signature TEXT;
    table_name TEXT;
    role_name TEXT;
    privilege_name TEXT;
BEGIN

    FOREACH function_signature IN ARRAY ARRAY[
        'public.create_authentication_session(uuid)',
        'public.validate_authentication_session(uuid,uuid)',
        'public.touch_authentication_session(uuid,uuid)',
        'public.invalidate_authentication_session(uuid,uuid,varchar)'
    ]
    LOOP

        IF NOT has_function_privilege(
            'charron_test_runtime',
            function_signature,
            'EXECUTE'
        ) THEN

            RAISE EXCEPTION
                'Missing runtime function privilege: %',
                function_signature;

        END IF;

        IF has_function_privilege(
            'charron_test_lifecycle',
            function_signature,
            'EXECUTE'
        ) THEN

            RAISE EXCEPTION
                'Unexpected lifecycle function privilege: %',
                function_signature;

        END IF;

    END LOOP;

    -- Trusted entitlement authorization is restricted
    -- to the persistent lifecycle account.

    IF NOT has_function_privilege(
        'charron_test_lifecycle',
        'public.lock_sandbox_transaction_entitlement(uuid,uuid,uuid)',
        'EXECUTE'
    ) THEN

        RAISE EXCEPTION
            'Lifecycle entitlement authorization privilege missing';

    END IF;

    IF has_function_privilege(
        'charron_test_runtime',
        'public.lock_sandbox_transaction_entitlement(uuid,uuid,uuid)',
        'EXECUTE'
    ) THEN

        RAISE EXCEPTION
            'Runtime must not lock sandbox entitlement';

    END IF;

    IF has_function_privilege(
        'charron_test_runtime',
        'public.lock_valid_authentication_session(uuid,uuid)',
        'EXECUTE'
    ) OR has_function_privilege(
        'charron_test_lifecycle',
        'public.lock_valid_authentication_session(uuid,uuid)',
        'EXECUTE'
    ) THEN

        RAISE EXCEPTION
            'Internal authentication locking function exposed';

    END IF;

    FOREACH role_name IN ARRAY ARRAY[
        'charron_test_runtime',
        'charron_test_lifecycle'
    ]
    LOOP

        FOREACH table_name IN ARRAY ARRAY[
            'public.authentication_sessions',
            'public.sandbox_sessions'
        ]
        LOOP

            FOREACH privilege_name IN ARRAY ARRAY[
                'SELECT',
                'INSERT',
                'UPDATE',
                'DELETE',
                'TRUNCATE',
                'REFERENCES',
                'TRIGGER'
            ]
            LOOP

                IF has_table_privilege(
                    role_name,
                    table_name,
                    privilege_name
                ) THEN

                    RAISE EXCEPTION
                        'Unexpected registry access: % % %',
                        role_name,
                        privilege_name,
                        table_name;

                END IF;

            END LOOP;

        END LOOP;

    END LOOP;

END;
$verification$;

SQL

echo
echo "Test database security provisioning completed."
echo