#!/usr/bin/env bash

set -euo pipefail

CONTAINER="charron-test-postgres"
ADMIN_USER="charron_test"
SOURCE_DB="charron_test"
TARGET_DB="charron_test_concurrency"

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