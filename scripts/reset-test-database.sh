#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SECURITY_DIR="$ROOT_DIR/infrastructure/security"
API_DIR="$ROOT_DIR/apps/api"

CONTAINER="charron-test-postgres"
DATABASE="charron_test"
ADMIN_USER="charron_test"

MIGRATION_USER="charron_test_migration"
RUNTIME_USER="charron_test_runtime"

DATABASE_URL="jdbc:postgresql://127.0.0.1:5435/charron_test"

BACKUP_DIR="$HOME/.local/share/charron/test-db-backups"
EXPECTED_VERSION="$(bash "$ROOT_DIR/scripts/resolve-migration-version.sh" persistent)"

fail() {
    echo "ERROR: $*" >&2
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

if [[ $# -ne 1 || "$1" != "--confirm-reset" ]]; then

    echo "Usage: $0 --confirm-reset"
    echo
    echo "WARNING: This reconstructs the functional test database."
    echo "All existing functional test records will be removed."
    echo "A backup is created before reconstruction."

    exit 1
fi

echo
echo "===== CHARRON TEST DATABASE RESET ====="
echo

# ============================================================
# Verify target environment
# ============================================================

[[ "$(docker inspect \
    --format '{{.State.Running}}' "$CONTAINER")" == "true" ]] ||
    fail "Test database container is not running."

[[ "$(docker exec "$CONTAINER" printenv POSTGRES_DB)" == "$DATABASE" ]] ||
    fail "Unexpected container database."

[[ "$(docker exec "$CONTAINER" printenv POSTGRES_USER)" == "$ADMIN_USER" ]] ||
    fail "Unexpected administrative account."

[[ "$(admin_psql "$DATABASE" -Atc 'SELECT current_database();')" == "$DATABASE" ]] ||
    fail "Unexpected connected database."

[[ "$(admin_psql "$DATABASE" -Atc 'SELECT current_user;')" == "$ADMIN_USER" ]] ||
    fail "Unexpected connected account."

[[ "$(admin_psql "$DATABASE" -Atc "
    SELECT rolsuper
    FROM pg_roles
    WHERE rolname = current_user;
")" == "t" ]] ||
    fail "Administrative privileges required."

[[ "$(docker port "$CONTAINER" 5432/tcp)" == *":5435"* ]] ||
    fail "Unexpected test database port."

for SQL_FILE in \
    operational-pre-migration.sql \
    operational-post-migration.sql \
    persistent-lifecycle-pre-migration.sql \
    persistent-lifecycle-post-migration.sql
do

    [[ -f "$SECURITY_DIR/$SQL_FILE" ]] ||
        fail "Missing security SQL: $SQL_FILE"

done

[[ -x "$ROOT_DIR/scripts/provision-test-database-security.sh" ]] ||
    fail "Test security provisioning script is unavailable."

[[ -x "$API_DIR/gradlew" ]] ||
    fail "Gradle wrapper is unavailable."

# ============================================================
# Verify restricted accounts
# ============================================================

for ROLE in "$MIGRATION_USER" "$RUNTIME_USER"
do

    [[ "$(admin_psql "$DATABASE" -Atc "
        SELECT COUNT(*)
        FROM pg_roles
        WHERE rolname = '$ROLE'
          AND rolcanlogin
          AND NOT rolsuper
          AND NOT rolcreatedb
          AND NOT rolcreaterole
          AND NOT rolreplication
          AND NOT rolbypassrls;
    ")" == "1" ]] ||
        fail "Missing or unsafe restricted role: $ROLE"

    [[ "$(admin_psql "$DATABASE" -Atc "
        SELECT COUNT(*)
        FROM pg_auth_members m
        JOIN pg_roles r
          ON r.oid = m.member
          OR r.oid = m.roleid
        WHERE r.rolname = '$ROLE';
    ")" == "0" ]] ||
        fail "Unexpected role membership: $ROLE"

    [[ "$(admin_psql "$DATABASE" -Atc "
        SELECT COUNT(*)
        FROM pg_database d
        JOIN pg_roles r ON r.oid = d.datdba
        WHERE r.rolname = '$ROLE';
    ")" == "0" ]] ||
        fail "Restricted role owns a database: $ROLE"

done

# ============================================================
# Verify database is not in use
# ============================================================

require_no_connections() {

    local connections

    connections="$(admin_psql postgres -Atc "
        SELECT COUNT(*)
        FROM pg_stat_activity
        WHERE datname = '$DATABASE';
    ")"

    [[ "$connections" == "0" ]] ||
        fail "Test database has active connections."

}

require_no_connections

[[ "$(admin_psql postgres -Atc "
    SELECT COUNT(*)
    FROM pg_database
    WHERE datname = 'charron_test_concurrency';
")" == "0" ]] ||
    fail "Drop the disposable concurrency database first."

echo "Target environment verified."

# ============================================================
# Create a local backup
# ============================================================

umask 077

mkdir -p "$BACKUP_DIR"

BACKUP_FILE="$(mktemp \
    "$BACKUP_DIR/charron_test_$(date -u +%Y%m%dT%H%M%SZ)_XXXXXX.dump")"

echo
echo "Creating database backup..."

docker exec "$CONTAINER" \
    pg_dump \
    -U "$ADMIN_USER" \
    -d "$DATABASE" \
    --format=custom \
    > "$BACKUP_FILE"

[[ -s "$BACKUP_FILE" ]] ||
    fail "Database backup is empty."

docker exec -i "$CONTAINER" \
    pg_restore --list \
    < "$BACKUP_FILE" \
    > /dev/null

echo "Backup archive verified:"
echo "$BACKUP_FILE"

# ============================================================
# Reconstruct functional test database
# ============================================================

require_no_connections

echo
echo "Removing existing functional test database..."

admin_psql postgres -c "
    DROP DATABASE charron_test;
"

echo "Creating clean functional test database..."

admin_psql postgres -c "
    CREATE DATABASE charron_test
    WITH OWNER charron_test
    TEMPLATE template0;
"

admin_psql postgres <<'SQL'

REVOKE CONNECT, TEMPORARY
ON DATABASE charron_test
FROM PUBLIC;

SQL

# ============================================================
# Configure migration and runtime accounts
# ============================================================

echo
echo "Applying pre-migration security..."

{
    printf '%s\n' 'charron_test_migration_only'
    printf '%s\n' 'charron_test_runtime_only'

    cat "$SECURITY_DIR/operational-pre-migration.sql"

} | admin_psql "$DATABASE" \
    -v migration_user="$MIGRATION_USER" \
    -v runtime_user="$RUNTIME_USER" \
    -c '\prompt migration_password' \
    -c '\prompt runtime_password' \
    -f -

# ============================================================
# Execute authoritative migrations
# ============================================================

echo
echo "Executing Flyway migrations..."

(
    cd "$API_DIR"

    unset CHARRON_DB_MIGRATION_TARGET

    export CHARRON_DB_URL="$DATABASE_URL"

    export CHARRON_DB_MIGRATION_MODE="persistent"

    export CHARRON_DB_MIGRATION_USER="$MIGRATION_USER"

    export CHARRON_DB_MIGRATION_PASSWORD="charron_test_migration_only"

    ./gradlew --no-daemon migrateDatabase
)

# ============================================================
# Apply post-migration security
# ============================================================

"$ROOT_DIR/scripts/provision-test-database-security.sh"

# ============================================================
# Verify reconstructed database
# ============================================================

VERSION="$(admin_psql "$DATABASE" -Atc "
    SELECT version
    FROM public.flyway_schema_history
    WHERE success = true
      AND version IS NOT NULL
    ORDER BY installed_rank DESC
    LIMIT 1;
")"

[[ "$VERSION" == "$EXPECTED_VERSION" ]] ||
    fail "Unexpected reconstructed migration version."

admin_psql "$DATABASE" <<'SQL'

SELECT
    current_database(),
    current_user;

SELECT
    COUNT(*) FILTER (WHERE success) AS successful_migrations,
    COUNT(*) FILTER (WHERE NOT success) AS failed_migrations
FROM public.flyway_schema_history;

SELECT
    'users' AS table_name,
    COUNT(*) AS records
FROM public.users

UNION ALL

SELECT
    'organizations',
    COUNT(*)
FROM public.organizations

UNION ALL

SELECT
    'authentication_sessions',
    COUNT(*)
FROM public.authentication_sessions

UNION ALL

SELECT
    'sandbox_sessions',
    COUNT(*)
FROM public.sandbox_sessions;

SQL

echo
echo "===== TEST DATABASE RESET COMPLETE ====="
echo
echo "Migration version: V${VERSION}"
echo "Backup retained:   $BACKUP_FILE"
echo