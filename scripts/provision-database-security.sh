#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SECURITY_DIR="$ROOT_DIR/infrastructure/security"

usage() {
    cat <<'EOF'
Usage:
  provision-database-security.sh <stage> <container> <database> <env-file>

Stages:
  operational-pre
  operational-post
  vpic
  fmcsa

Examples:
  provision-database-security.sh operational-pre \
      charron-postgres charron_dev infrastructure/.env

  provision-database-security.sh operational-post \
      charron-postgres charron_dev infrastructure/.env

  provision-database-security.sh vpic \
      charron-vpic vpic infrastructure/.env

  provision-database-security.sh fmcsa \
      charron-fmcsa fmcsa infrastructure/.env
EOF
}

fail() {
    echo "ERROR: $*" >&2
    exit 1
}

if [[ $# -ne 4 ]]; then
    usage
    exit 1
fi

STAGE="$1"
CONTAINER="$2"
DATABASE="$3"
ENV_FILE="$4"

[[ -f "$ENV_FILE" ]] ||
    fail "Environment file not found: $ENV_FILE"

case "$STAGE" in
    operational-pre)
        SQL_FILE="$SECURITY_DIR/operational-pre-migration.sql"
        ;;
    operational-post)
        SQL_FILE="$SECURITY_DIR/operational-post-migration.sql"
        ;;
    vpic)
        SQL_FILE="$SECURITY_DIR/reference-vpic.sql"
        ;;
    fmcsa)
        SQL_FILE="$SECURITY_DIR/reference-fmcsa.sql"
        ;;
    *)
        usage
        fail "Unsupported provisioning stage."
        ;;
esac

[[ -f "$SQL_FILE" ]] ||
    fail "Provisioning SQL file not found."

# Load trusted, environment-specific configuration.
set -a
source "$ENV_FILE"
set +a

# Support local Docker and AWS Docker installations.
if docker info >/dev/null 2>&1; then
    DOCKER=(docker)
elif sudo docker info >/dev/null 2>&1; then
    DOCKER=(sudo docker)
else
    fail "Docker is unavailable."
fi

[[ "$("${DOCKER[@]}" inspect \
    --format '{{.State.Running}}' "$CONTAINER")" == "true" ]] ||
    fail "Target container is not running."

# Discover the existing administrative account.
ADMIN_USER="$("${DOCKER[@]}" exec "$CONTAINER" \
    printenv POSTGRES_USER)"

CONTAINER_DATABASE="$("${DOCKER[@]}" exec "$CONTAINER" \
    printenv POSTGRES_DB)"

[[ -n "$ADMIN_USER" ]] ||
    fail "Container administrative account is missing."

[[ "$DATABASE" == "$CONTAINER_DATABASE" ]] ||
    fail "Requested database does not match container configuration."

validate_role_name() {
    local role="$1"

    [[ "$role" =~ ^[a-z_][a-z0-9_]{0,62}$ ]] ||
        fail "Invalid database role name: $role"

    [[ "$role" != "$ADMIN_USER" ]] ||
        fail "Restricted role cannot be the administrative account."

    [[ "$role" != pg_* ]] ||
        fail "Reserved PostgreSQL role name."
}

validate_password() {
    local password="$1"

    [[ ${#password} -ge 16 ]] ||
        fail "Database password must contain at least 16 characters."

    [[ "$password" != replace_with_* ]] ||
        fail "Placeholder password detected."

    [[ "$password" != *$'\n'* && "$password" != *$'\r'* ]] ||
        fail "Database passwords cannot contain line breaks."
}

admin_psql() {
    "${DOCKER[@]}" exec -i "$CONTAINER" \
        psql -X \
        -U "$ADMIN_USER" \
        -d "$DATABASE" \
        -v ON_ERROR_STOP=1 \
        "$@"
}

# Confirm that the actual database connection matches
# the requested target.
ACTUAL_DATABASE="$(admin_psql -Atc 'SELECT current_database();')"

[[ "$ACTUAL_DATABASE" == "$DATABASE" ]] ||
    fail "Connected database does not match requested database."

ADMIN_IS_SUPERUSER="$(admin_psql -Atc "
    SELECT rolsuper
    FROM pg_roles
    WHERE rolname = current_user;
")"

[[ "$ADMIN_IS_SUPERUSER" == "t" ]] ||
    fail "Provisioning requires the administrative account."

validate_existing_role() {
    local role="$1"

    local memberships

    memberships="$(admin_psql -Atc "
        SELECT COUNT(*)
        FROM pg_auth_members m
        JOIN pg_roles r
            ON r.oid = m.member
            OR r.oid = m.roleid
        WHERE r.rolname = '$role';
    ")"

    [[ "$memberships" == "0" ]] ||
        fail "Unexpected role memberships involving $role."

    local owns_database

    owns_database="$(admin_psql -Atc "
        SELECT COUNT(*)
        FROM pg_database d
        JOIN pg_roles r ON r.oid = d.datdba
        WHERE r.rolname = '$role';
    ")"

    [[ "$owns_database" == "0" ]] ||
        fail "Restricted role owns an existing database: $role"
}

echo
echo "CHARRON database security provisioning"
echo "Stage:     $STAGE"
echo "Container: $CONTAINER"
echo "Database:  $DATABASE"
echo "Admin:     $ADMIN_USER"
echo

case "$STAGE" in

    operational-pre|operational-post)

        MIGRATION_USER="${CHARRON_DB_MIGRATION_USER:?Missing migration user}"
        RUNTIME_USER="${CHARRON_DB_RUNTIME_USER:?Missing runtime user}"

        validate_role_name "$MIGRATION_USER"
        validate_role_name "$RUNTIME_USER"

        [[ "$MIGRATION_USER" != "$RUNTIME_USER" ]] ||
            fail "Migration and runtime accounts must be different."

        validate_existing_role "$MIGRATION_USER"
        validate_existing_role "$RUNTIME_USER"

        if [[ "$STAGE" == "operational-pre" ]]; then

            MIGRATION_PASSWORD="${CHARRON_DB_MIGRATION_PASSWORD:?Missing migration password}"
            RUNTIME_PASSWORD="${CHARRON_DB_RUNTIME_PASSWORD:?Missing runtime password}"

            validate_password "$MIGRATION_PASSWORD"
            validate_password "$RUNTIME_PASSWORD"

            [[ "$MIGRATION_PASSWORD" != "$RUNTIME_PASSWORD" ]] ||
                fail "Migration and runtime passwords must differ."

            # Pass credentials through standard input rather
            # than exposing them as process arguments.
            {
                printf '%s\n' "$MIGRATION_PASSWORD"
                printf '%s\n' "$RUNTIME_PASSWORD"
                cat "$SQL_FILE"
            } | admin_psql \
                -v migration_user="$MIGRATION_USER" \
                -v runtime_user="$RUNTIME_USER" \
                -c '\prompt migration_password' \
                -c '\prompt runtime_password' \
                -f -

        else

            VERSION="$(admin_psql -Atc "
                SELECT version
                FROM public.flyway_schema_history
                WHERE success = true
                  AND version IS NOT NULL
                ORDER BY installed_rank DESC
                LIMIT 1;
            ")"

            [[ "$VERSION" == "44" ]] ||
                fail "Post-migration provisioning requires V44."

            admin_psql \
                -v runtime_user="$RUNTIME_USER" \
                -f - < "$SQL_FILE"

        fi

        ;;

    vpic|fmcsa)

        if [[ "$STAGE" == "vpic" ]]; then
            READER_USER="${VPIC_DB_USERNAME:?Missing vPIC reader user}"
            READER_PASSWORD="${VPIC_DB_PASSWORD:?Missing vPIC reader password}"
            REQUIRED_SCHEMA="vpic"
        else
            READER_USER="${FMCSA_DB_USERNAME:?Missing FMCSA reader user}"
            READER_PASSWORD="${FMCSA_DB_PASSWORD:?Missing FMCSA reader password}"
            REQUIRED_SCHEMA="reference"
        fi

        validate_role_name "$READER_USER"
        validate_password "$READER_PASSWORD"
        validate_existing_role "$READER_USER"

        SCHEMA_EXISTS="$(admin_psql -Atc "
            SELECT EXISTS (
                SELECT 1
                FROM pg_namespace
                WHERE nspname = '$REQUIRED_SCHEMA'
            );
        ")"

        [[ "$SCHEMA_EXISTS" == "t" ]] ||
            fail "Required reference schema is missing."

        {
            printf '%s\n' "$READER_PASSWORD"
            cat "$SQL_FILE"
        } | admin_psql \
            -v reader_user="$READER_USER" \
            -c '\prompt reader_password' \
            -f -

        ;;

esac

echo
echo "Provisioning stage completed successfully."