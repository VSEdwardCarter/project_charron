#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MIGRATION_DIR="$ROOT_DIR/apps/api/src/main/resources/db"

fail() {
    echo "ERROR: $*" >&2
    exit 1
}

[[ $# -ge 1 && $# -le 2 ]] ||
    fail "Usage: $0 <persistent|sandbox> [version|count]"

MODE="$1"
OUTPUT="${2:-version}"

case "$OUTPUT" in
    version|count)
        ;;
    *)
        fail "Unsupported output type: $OUTPUT"
        ;;
esac

case "$MODE" in
    persistent|sandbox)
        ;;
    *)
        fail "Unsupported migration mode: $MODE"
        ;;
esac

DIRECTORIES=(
    "$MIGRATION_DIR/migration"
    "$MIGRATION_DIR/$MODE"
)

declare -A SEEN_VERSIONS

LATEST_VERSION=0
MIGRATION_COUNT=0

shopt -s nullglob

for DIRECTORY in "${DIRECTORIES[@]}"
do
    [[ -d "$DIRECTORY" ]] ||
        fail "Migration directory missing: $DIRECTORY"

    for FILE in "$DIRECTORY"/V*.sql
    do
        NAME="$(basename "$FILE")"

        if [[ ! "$NAME" =~ ^V([1-9][0-9]*)__.+\.sql$ ]]; then
            fail "Unsupported migration filename: $NAME"
        fi

        VERSION="${BASH_REMATCH[1]}"

        if [[ -n "${SEEN_VERSIONS[$VERSION]+exists}" ]]; then
            fail "Duplicate migration version: V$VERSION"
        fi

        SEEN_VERSIONS[$VERSION]="$FILE"

        MIGRATION_COUNT=$((MIGRATION_COUNT + 1))

        if [[ ! -s "$FILE" ]]; then

            # Historical empty migrations corrected by V60 and V64.
            case "$FILE" in
                "$MIGRATION_DIR/sandbox/V59__extend_sandbox_location_cleanup.sql")
                    ;;
                "$MIGRATION_DIR/migration/V63__extend_cargo_handling_characteristics.sql")
                    ;;
                *)
                    fail "Empty migration file: $FILE"
                    ;;
            esac

        fi

        if (( VERSION > LATEST_VERSION )); then
            LATEST_VERSION="$VERSION"
        fi
    done
done

(( LATEST_VERSION > 0 )) ||
    fail "No applicable migrations found."

case "$OUTPUT" in
    version)
        printf '%s\n' "$LATEST_VERSION"
        ;;
    count)
        printf '%s\n' "$MIGRATION_COUNT"
        ;;
esac