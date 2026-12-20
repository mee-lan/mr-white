#!/bin/sh
set -eu
cd "$(dirname "$0")/../.."

: "${WHITEBOARD_IMAGE:?Set WHITEBOARD_IMAGE to a locally built or pulled image}"
docker image inspect "$WHITEBOARD_IMAGE" >/dev/null
export WHITEBOARD_DB_PASSWORD="$(openssl rand -hex 24)"
export WHITEBOARD_AUTH_JWT_KEY="$(openssl rand -base64 32)"
export WHITEBOARD_DEMO_PORT=0
export WHITEBOARD_SMOKE_CSRF_LOG_LEVEL=DEBUG
export WHITEBOARD_SMOKE_ERROR_MESSAGES=always

smoke_stack() (
    export WHITEBOARD_SMOKE_PROFILE="$1"
    export WHITEBOARD_SMOKE_PROJECT="p10-smoke-${3:-$1}-$$"
    if [ "${3:-}" = 'compatibility' ]; then
        export WHITEBOARD_SMOKE_CANDIDATE="$WHITEBOARD_IMAGE"
        export WHITEBOARD_IMAGE="$WHITEBOARD_BASELINE_IMAGE"
    fi
    compose() {
        docker compose -f compose.demo.yaml -p "$WHITEBOARD_SMOKE_PROJECT" --profile "$WHITEBOARD_SMOKE_PROFILE" "$@"
    }
    cleanup() {
        status=$?
        trap - EXIT
        if [ "$status" -ne 0 ]; then compose logs --no-color --tail=80 >&2 || true; fi
        compose down --volumes || status=1
        exit "$status"
    }
    trap cleanup EXIT
    trap 'exit 130' INT
    trap 'exit 143' TERM

    compose up -d --wait --wait-timeout 120
    address=$(compose port "$2" 8080)
    export WHITEBOARD_SMOKE_URL="http://$address"
    migrations=$(compose exec -T postgres psql -U whiteboard -d whiteboard -At -v ON_ERROR_STOP=1 \
        -c "SELECT string_agg(version, ',' ORDER BY installed_rank) FROM public.flyway_schema_history WHERE success")
    test "$migrations" = '1,2,3,4,5,6,7,8,9,10,11'
    printf 'Verified Flyway %s in %s\n' "$migrations" "$1"
    (cd frontend && npm exec -- playwright test --config playwright.release.config.ts)
)

smoke_stack quickstart app
smoke_stack balanced nginx
if [ -n "${WHITEBOARD_BASELINE_IMAGE:-}" ]; then
    docker image inspect "$WHITEBOARD_BASELINE_IMAGE" >/dev/null
    smoke_stack quickstart app compatibility
fi
