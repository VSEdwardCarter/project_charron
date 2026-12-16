#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

SOURCE_SYSTEM="US_CENSUS_GAZETTEER_2026"
EXPECTED_RECORDS=32363

fail() {
    echo "ERROR: $*" >&2
    exit 1
}

if [[ $# -ne 2 ]]; then
    echo "Usage: $0 <persistent|sandbox> <csv-file>"
    exit 1
fi

MODE="$1"
CSV_FILE="$2"

[[ -s "$CSV_FILE" ]] ||
    fail "CSV file missing or empty: $CSV_FILE"

case "$MODE" in
    persistent)
        CONTAINER="charron-postgres"
        DATABASE="charron_dev"
        EXPECTED_VERSION="$(bash "$ROOT_DIR/scripts/resolve-migration-version.sh" persistent)"
        ;;
    sandbox)
        CONTAINER="charron-sandbox-postgres"
        DATABASE="charron_sandbox"
        EXPECTED_VERSION="$(bash "$ROOT_DIR/scripts/resolve-migration-version.sh" sandbox)"
        ;;
    *)
        fail "Unsupported database mode: $MODE"
        ;;
esac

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

ADMIN_USER="$("${DOCKER[@]}" exec "$CONTAINER" \
    printenv POSTGRES_USER)"

CONTAINER_DATABASE="$("${DOCKER[@]}" exec "$CONTAINER" \
    printenv POSTGRES_DB)"

[[ -n "$ADMIN_USER" ]] ||
    fail "Administrative account missing."

[[ "$DATABASE" == "$CONTAINER_DATABASE" ]] ||
    fail "Database configuration mismatch."

admin_psql() {
    "${DOCKER[@]}" exec -i "$CONTAINER" \
        psql -X \
        -v ON_ERROR_STOP=1 \
        -U "$ADMIN_USER" \
        -d "$DATABASE" \
        "$@"
}

VERSION="$(admin_psql -Atc "
    SELECT version
    FROM public.flyway_schema_history
    WHERE success
      AND version IS NOT NULL
    ORDER BY installed_rank DESC
    LIMIT 1;
")"

[[ "$VERSION" == "$EXPECTED_VERSION" ]] ||
    fail "Expected V${EXPECTED_VERSION}, found V${VERSION}."

echo "Target container: $CONTAINER"
echo "Target database: $DATABASE"
echo "Schema version: V$VERSION"
echo "Source: $CSV_FILE"

{
    cat <<'SQL'
BEGIN;

CREATE TEMP TABLE geographic_reference_stage (
    id UUID PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    country_code VARCHAR(2) NOT NULL,
    state_province VARCHAR(100),
    latitude DOUBLE PRECISION NOT NULL,
    longitude DOUBLE PRECISION NOT NULL,
    source_system VARCHAR(100) NOT NULL,
    source_reference VARCHAR(255) NOT NULL,
    UNIQUE (source_system, source_reference)
) ON COMMIT DROP;

COPY geographic_reference_stage (
    id,
    name,
    country_code,
    state_province,
    latitude,
    longitude,
    source_system,
    source_reference
)
FROM STDIN WITH (FORMAT CSV, HEADER TRUE);
SQL

    cat "$CSV_FILE"
    printf '\\.\n'

    cat <<'SQL'

DO $$
BEGIN

    IF (
        SELECT COUNT(*)
        FROM geographic_reference_stage
    ) <> 32363 THEN

        RAISE EXCEPTION
            'Unexpected geographic reference record count';

    END IF;

    IF EXISTS (
        SELECT 1
        FROM geographic_reference_stage
        WHERE source_system <> 'US_CENSUS_GAZETTEER_2026'
    ) THEN

        RAISE EXCEPTION
            'Unexpected geographic reference source';

    END IF;

    IF EXISTS (
        SELECT 1
        FROM geographic_reference_stage s
        JOIN public.geographic_reference_locations g
          ON g.source_system = s.source_system
         AND g.source_reference = s.source_reference
        WHERE g.id <> s.id
    ) THEN

        RAISE EXCEPTION
            'Existing geographic reference identifier mismatch';

    END IF;

END;
$$;

INSERT INTO public.geographic_reference_locations (
    id,
    name,
    country_code,
    state_province,
    latitude,
    longitude,
    source_system,
    source_reference
)
SELECT
    id,
    name,
    country_code,
    state_province,
    latitude,
    longitude,
    source_system,
    source_reference
FROM geographic_reference_stage
ON CONFLICT (source_system, source_reference)
DO UPDATE SET
    name = EXCLUDED.name,
    country_code = EXCLUDED.country_code,
    state_province = EXCLUDED.state_province,
    latitude = EXCLUDED.latitude,
    longitude = EXCLUDED.longitude
WHERE (
    geographic_reference_locations.name,
    geographic_reference_locations.country_code,
    geographic_reference_locations.state_province,
    geographic_reference_locations.latitude,
    geographic_reference_locations.longitude
) IS DISTINCT FROM (
    EXCLUDED.name,
    EXCLUDED.country_code,
    EXCLUDED.state_province,
    EXCLUDED.latitude,
    EXCLUDED.longitude
);

DO $$
BEGIN

    IF (
        SELECT COUNT(*)
        FROM public.geographic_reference_locations
        WHERE source_system = 'US_CENSUS_GAZETTEER_2026'
    ) <> 32363 THEN

        RAISE EXCEPTION
            'Geographic reference import verification failed';

    END IF;

END;
$$;

COMMIT;

SELECT
    source_system,
    COUNT(*) AS total_records,
    COUNT(*) FILTER (
        WHERE state_province = 'CO'
          AND country_code = 'US'
    ) AS colorado_records
FROM public.geographic_reference_locations
GROUP BY source_system;

SELECT pg_size_pretty(
    pg_total_relation_size(
        'public.geographic_reference_locations'
    )
) AS total_storage;

SQL

} | admin_psql

echo "Geographic reference import completed successfully."