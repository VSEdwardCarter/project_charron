#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
API_DIR="$ROOT_DIR/apps/api"
ENV_FILE="$ROOT_DIR/infrastructure/.env"
CLASSPATH_FILE="$API_DIR/build/admin/runtime-classpath.txt"

if [[ $# -ne 1 ]]; then
    echo "Usage: $0 <user-id>"
    exit 1
fi

if [[ ! -t 0 || ! -t 1 ]]; then
    echo "An interactive terminal is required."
    exit 1
fi

if [[ ! -f "$ENV_FILE" ]]; then
    echo "CHARRON environment configuration is missing."
    exit 1
fi

# Load the existing local environment configuration.
set -a
source "$ENV_FILE"
set +a

# Use the same Java installation as the local environment.
JAVA_COMMAND="${JAVA_HOME:+$JAVA_HOME/bin/}java"

if ! command -v "$JAVA_COMMAND" >/dev/null 2>&1; then
    echo "Java is not available."
    exit 1
fi

echo "Preparing CHARRON administrative runtime..."

(
    cd "$API_DIR"
    ./gradlew --quiet writeAdminRuntimeClasspath
)

if [[ ! -s "$CLASSPATH_FILE" ]]; then
    echo "Administrative runtime classpath is missing."
    exit 1
fi

echo

exec "$JAVA_COMMAND" \
    -cp "$(cat "$CLASSPATH_FILE")" \
    com.charron.api.security.admin.ProvisionPasswordCommand \
    "$1"