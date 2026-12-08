#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

cd "$ROOT_DIR"

./scripts/concurrency-test-db.sh create

cleanup() {
    "$ROOT_DIR/scripts/concurrency-test-db.sh" drop
}

trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

cd "$ROOT_DIR/apps/api"

./gradlew runtimeConcurrencyTest "$@"