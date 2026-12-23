
#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
API_DIR="$ROOT_DIR/apps/api"
WEB_DIR="$ROOT_DIR/apps/web"
ENV_FILE="$ROOT_DIR/infrastructure/.env"
SANDBOX_ENV_FILE="$ROOT_DIR/infrastructure/.env.sandbox"

api_pid=""
web_pid=""

cleanup() {
    echo
    echo "Stopping CHARRON application servers..."

    if [[ -n "$web_pid" ]]; then
        kill -- "-$web_pid" 2>/dev/null || true
    fi

    if [[ -n "$api_pid" ]]; then
        kill -- "-$api_pid" 2>/dev/null || true
    fi

    wait 2>/dev/null || true

    echo "Application servers stopped."
    echo "PostgreSQL remains running."
}

trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

echo "===== CHARRON DEVELOPMENT ENVIRONMENT ====="

# Load persistent database configuration.
set -a
source "$ENV_FILE"
set +a

# Load sandbox configuration without overwriting persistent settings.
if [[ ! -f "$SANDBOX_ENV_FILE" ]]; then
    echo "Missing sandbox environment configuration."
    exit 1
fi

load_sandbox_configuration() (
    unset CHARRON_DB_URL
    unset CHARRON_DB_RUNTIME_USER
    unset CHARRON_DB_RUNTIME_PASSWORD
    unset CHARRON_DB_LIFECYCLE_USER
    unset CHARRON_DB_LIFECYCLE_PASSWORD
    unset CHARRON_DB_ISSUER_USER
    unset CHARRON_DB_ISSUER_PASSWORD

    source "$SANDBOX_ENV_FILE"

    : "${CHARRON_DB_URL:?Missing sandbox database URL}"
    : "${CHARRON_DB_RUNTIME_USER:?Missing sandbox runtime user}"
    : "${CHARRON_DB_RUNTIME_PASSWORD:?Missing sandbox runtime password}"
    : "${CHARRON_DB_LIFECYCLE_USER:?Missing sandbox lifecycle user}"
    : "${CHARRON_DB_LIFECYCLE_PASSWORD:?Missing sandbox lifecycle password}"
    : "${CHARRON_DB_ISSUER_USER:?Missing sandbox issuer user}"
    : "${CHARRON_DB_ISSUER_PASSWORD:?Missing sandbox issuer password}"

    if [[ "$CHARRON_DB_URL" != "jdbc:postgresql://127.0.0.1:5438/charron_sandbox" ]]; then
        echo "Unexpected local sandbox database URL." >&2
        exit 1
    fi

    printf 'export CHARRON_SANDBOX_DB_URL=%q\n' "$CHARRON_DB_URL"
    printf 'export CHARRON_SANDBOX_DB_RUNTIME_USER=%q\n' "$CHARRON_DB_RUNTIME_USER"
    printf 'export CHARRON_SANDBOX_DB_RUNTIME_PASSWORD=%q\n' "$CHARRON_DB_RUNTIME_PASSWORD"
    printf 'export CHARRON_SANDBOX_DB_LIFECYCLE_USER=%q\n' "$CHARRON_DB_LIFECYCLE_USER"
    printf 'export CHARRON_SANDBOX_DB_LIFECYCLE_PASSWORD=%q\n' "$CHARRON_DB_LIFECYCLE_PASSWORD"
    printf 'export CHARRON_DB_ISSUER_USER=%q\n' "$CHARRON_DB_ISSUER_USER"
    printf 'export CHARRON_DB_ISSUER_PASSWORD=%q\n' "$CHARRON_DB_ISSUER_PASSWORD"
)

sandbox_exports="$(load_sandbox_configuration)"
eval "$sandbox_exports"
unset sandbox_exports

: "${CHARRON_DB_LIFECYCLE_USER:?Missing persistent lifecycle user}"
: "${CHARRON_DB_LIFECYCLE_PASSWORD:?Missing persistent lifecycle password}"

export CHARRON_SANDBOX_ENABLED=true
export CHARRON_SANDBOX_LIFECYCLE_ENABLED=true
export CHARRON_SANDBOX_RECOVERY_ENABLED=true

echo "Sandbox configuration loaded."

# Configure the selected local freight intelligence publication.
configure_freight_intelligence() {

    local catalog_id="${CHARRON_FREIGHT_CATALOG_ID:-}"
    local publication_id="${CHARRON_FREIGHT_PUBLICATION_ID:-}"

    if [[ -z "$catalog_id" && -z "$publication_id" ]]; then

        if [[ -n "${CHARRON_FREIGHT_PUBLICATION_DIRECTORY:-}" ]]; then
            echo "Freight intelligence: externally configured publication."
        else
            echo "Freight intelligence: not configured."
        fi

        return 0
    fi

    echo
    echo "Checking freight intelligence publication..."

    : "${CHARRON_FREIGHT_CATALOG_ID:?Missing freight catalog ID}"
    : "${CHARRON_FREIGHT_PUBLICATION_ID:?Missing freight publication ID}"
    : "${CHARRON_FREIGHT_MANIFEST_SHA256:?Missing freight manifest checksum}"

    if [[ ! "$catalog_id" =~ ^[a-f0-9]{64}$ ]]; then
        echo "Invalid freight catalog ID." >&2
        return 1
    fi

    if [[ ! "$publication_id" =~ ^[a-f0-9]{64}$ ]]; then
        echo "Invalid freight publication ID." >&2
        return 1
    fi

    if [[ ! "$CHARRON_FREIGHT_MANIFEST_SHA256" =~ ^[a-f0-9]{64}$ ]]; then
        echo "Invalid freight manifest checksum." >&2
        return 1
    fi

    local publication_root
    publication_root="$ROOT_DIR/analysis/freight-market/results/publications"

    export CHARRON_FREIGHT_PUBLICATION_DIRECTORY="$publication_root/$catalog_id/$publication_id"

    local manifest
    manifest="$CHARRON_FREIGHT_PUBLICATION_DIRECTORY/publication.json"

    if [[ ! -f "$manifest" ]]; then
        echo "Freight intelligence publication manifest unavailable." >&2
        echo "Expected: $manifest" >&2
        return 1
    fi

    local actual_checksum

    actual_checksum="$(sha256sum "$manifest")"
    actual_checksum="${actual_checksum%% *}"

    if [[ "$actual_checksum" != "$CHARRON_FREIGHT_MANIFEST_SHA256" ]]; then
        echo "Freight intelligence manifest checksum mismatch." >&2
        return 1
    fi

    local filename

    for filename in \
        seasonal.json \
        directional.json \
        market-pressure.json \
        gateways.json
    do

        if [[ ! -f "$CHARRON_FREIGHT_PUBLICATION_DIRECTORY/$filename" ]]; then
            echo "Missing freight publication file: $filename" >&2
            return 1
        fi
    done

    export CHARRON_FREIGHT_MANIFEST_SHA256

    echo "PASS | Freight publication manifest checksum"
    echo "PASS | Freight publication file inventory"
    echo "Catalog: $catalog_id"
    echo "Publication: $publication_id"
    echo "Freight intelligence configuration loaded."
}

configure_freight_intelligence

# Configure the selected local fuel intelligence publication.
configure_fuel_intelligence() {

    local publication_id="${CHARRON_FUEL_PUBLICATION_ID:-}"
    local publication_directory="${CHARRON_FUEL_PUBLICATION_DIRECTORY:-}"
    local expected_checksum="${CHARRON_FUEL_MANIFEST_SHA256:-}"

    if [[ -z "$publication_id" && -z "$publication_directory" && -z "$expected_checksum" ]]; then
        echo "Fuel intelligence: not configured."
        return 0
    fi

    echo
    echo "Checking fuel intelligence publication..."

    if [[ ! "$expected_checksum" =~ ^[a-f0-9]{64}$ ]]; then
        echo "Missing or invalid fuel manifest checksum." >&2
        return 1
    fi

    if [[ -n "$publication_id" ]]; then

        if [[ ! "$publication_id" =~ ^[a-f0-9]{64}$ ]]; then
            echo "Invalid fuel publication ID." >&2
            return 1
        fi

        local resolved_directory
        resolved_directory="$ROOT_DIR/analysis/freight-market/results/fuel-publications/$publication_id"

        if [[ -n "$publication_directory" && "$publication_directory" != "$resolved_directory" ]]; then
            echo "Conflicting fuel publication configuration." >&2
            return 1
        fi

        publication_directory="$resolved_directory"
    fi

    if [[ -z "$publication_directory" ]]; then
        echo "Missing fuel publication directory." >&2
        return 1
    fi

    local manifest
    manifest="$publication_directory/publication.json"

    if [[ ! -f "$manifest" ]]; then
        echo "Fuel intelligence publication manifest unavailable." >&2
        echo "Expected: $manifest" >&2
        return 1
    fi

    local actual_checksum

    actual_checksum="$(sha256sum "$manifest")"
    actual_checksum="${actual_checksum%% *}"

    if [[ "$actual_checksum" != "$expected_checksum" ]]; then
        echo "Fuel intelligence manifest checksum mismatch." >&2
        return 1
    fi

    local filename

    for filename in \
        geographies.json \
        observations.json \
        forecasts.json
    do

        if [[ ! -f "$publication_directory/$filename" ]]; then
            echo "Missing fuel publication file: $filename" >&2
            return 1
        fi
    done

    export CHARRON_FUEL_PUBLICATION_DIRECTORY="$publication_directory"
    export CHARRON_FUEL_MANIFEST_SHA256="$expected_checksum"

    echo "PASS | Fuel publication manifest checksum"
    echo "PASS | Fuel publication file inventory"
    echo "Publication directory: $publication_directory"
    echo "Fuel intelligence configuration loaded."
}

configure_fuel_intelligence

# Load Node.js through NVM.
export NVM_DIR="${NVM_DIR:-$HOME/.nvm}"
source "$NVM_DIR/nvm.sh"
nvm use v22.21.1 >/dev/null

# Start existing PostgreSQL container if necessary.
echo "Checking PostgreSQL..."

if ! docker container inspect charron-postgres >/dev/null 2>&1; then
    echo "Missing Docker container: charron-postgres"
    echo "Initialize PostgreSQL using the infrastructure setup."
    exit 1
fi

if [[ "$(docker inspect -f '{{.State.Running}}' charron-postgres)" != "true" ]]; then
    docker start charron-postgres
fi

echo "PostgreSQL is running."

# Start the existing sandbox database when necessary.
echo "Checking sandbox PostgreSQL..."

if ! docker container inspect charron-sandbox-postgres >/dev/null 2>&1; then
    echo "Missing Docker container: charron-sandbox-postgres"
    exit 1
fi

if [[ "$(docker inspect -f '{{.State.Running}}' charron-sandbox-postgres)" != "true" ]]; then
    docker start charron-sandbox-postgres
fi

echo "Sandbox PostgreSQL is running."

# Start Spring Boot in its own process group.
echo "Starting Spring Boot..."

setsid bash -c '
    cd "$1"
    exec ./gradlew bootRun
' _ "$API_DIR" &

api_pid=$!

# Start Vite in its own process group.
echo "Starting Svelte frontend..."

setsid bash -c '
    cd "$1"
    exec npm run dev -- --strictPort
' _ "$WEB_DIR" &

web_pid=$!

echo
echo "===== CHARRON SERVICES ====="
echo "Frontend: http://localhost:5173"
echo "API:      http://localhost:8080/api/equipment"
echo "Swagger:  http://localhost:8080/swagger-ui.html"
echo
echo "Press Ctrl+C to stop CHARRON."
echo

# Exit if either application server exits.
wait -n "$api_pid" "$web_pid"
