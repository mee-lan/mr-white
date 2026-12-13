#!/bin/sh
set -eu
cd "$(dirname "$0")/.."

WHITEBOARD_E2E_DB=$(docker run --rm -d -p 127.0.0.1::5432 \
  -e POSTGRES_USER=whiteboard -e POSTGRES_PASSWORD=browser-test -e POSTGRES_DB=whiteboard postgres:17)
redis=''
cleanup() {
  docker stop "$WHITEBOARD_E2E_DB" >/dev/null 2>&1 || true
  if [ -n "$redis" ]; then
    docker stop "$redis" >/dev/null 2>&1 || true
  fi
}
trap cleanup EXIT
export WHITEBOARD_E2E_DB
if [ "${WHITEBOARD_E2E_PRESENCE:-1}" != '0' ]; then
  redis=$(docker run --rm -d -p 127.0.0.1::6379 redis:7-alpine)
fi
export WHITEBOARD_E2E_REDIS="$redis"

for attempt in $(seq 1 30); do
  if docker exec "$WHITEBOARD_E2E_DB" pg_isready -h 127.0.0.1 -U whiteboard -d whiteboard >/dev/null 2>&1 &&
     { [ -z "$redis" ] || docker exec "$redis" redis-cli ping 2>/dev/null | grep -qx PONG; }; then
    break
  fi
  if [ "$attempt" = '30' ]; then
    echo 'The browser test PostgreSQL or Redis service did not start.' >&2
    exit 1
  fi
  sleep 1
done

database_address=$(docker port "$WHITEBOARD_E2E_DB" 5432/tcp)
export SPRING_DATASOURCE_URL="jdbc:postgresql://$database_address/whiteboard"
export SPRING_DATASOURCE_USERNAME=whiteboard
export SPRING_DATASOURCE_PASSWORD=browser-test
if [ -n "$redis" ]; then
  redis_address=$(docker port "$redis" 6379/tcp)
  export SPRING_PROFILES_ACTIVE=redis
  export SPRING_DATA_REDIS_HOST=127.0.0.1
  export SPRING_DATA_REDIS_PORT="${redis_address##*:}"
  export WHITEBOARD_AUTH_JWT_KEY="$(openssl rand -base64 32)"
else
  export SPRING_PROFILES_ACTIVE=default
fi
export WHITEBOARD_AUTH_SECURE_COOKIES=false
export WHITEBOARD_AUTH_PROVISION_DEMO=true
export WHITEBOARD_MAYA_PASSWORD=maya-browser-test
export WHITEBOARD_LEE_PASSWORD=lee-browser-test
./node_modules/.bin/playwright test "$@"
