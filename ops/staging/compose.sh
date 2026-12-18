#!/bin/sh
set -eu
cd "$(dirname "$0")/../.."

: "${1:?Usage: sh ops/staging/compose.sh PROJECT COMPOSE_COMMAND...}"
project=$1
shift
export COMPOSE_PROFILES=
exec docker compose -f compose.demo.yaml -f compose.staging.yaml -p "$project" --profile balanced "$@"
