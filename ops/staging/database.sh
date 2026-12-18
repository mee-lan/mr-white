#!/bin/sh
set -eu

if [ "$#" -ne 3 ]; then
    echo 'Usage: sh ops/staging/database.sh backup|restore PROJECT ARCHIVE' >&2
    exit 2
fi
action=$1
project=$2
archive=$3
compose="$(dirname "$0")/compose.sh"
umask 077

case "$action" in
    backup)
        scratch=$(mktemp "$(dirname "$archive")/.whiteboard-backup.XXXXXX")
        trap 'rm -f -- "$scratch"' EXIT
        sh "$compose" "$project" exec -T postgres pg_dump -U whiteboard -d whiteboard \
            --format=custom --no-owner --no-acl > "$scratch"
        test -s "$scratch"
        # A hard link publishes the complete archive atomically and fails if it already exists.
        ln -T -- "$scratch" "$archive"
        ;;
    restore)
        test -s "$archive"
        if [ "$(sh "$compose" "$project" ps --services --status running)" != 'postgres' ]; then
            echo 'Start only PostgreSQL in a fresh staging project before restoring.' >&2
            exit 1
        fi
        schema_check=$(sh "$compose" "$project" exec -T postgres psql -U whiteboard -d whiteboard -At -v ON_ERROR_STOP=1 \
            -c "SELECT NOT EXISTS (SELECT FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname NOT IN ('pg_catalog', 'information_schema') AND n.nspname NOT LIKE 'pg_toast%') AND to_regnamespace('whiteboard') IS NULL")
        if [ "$schema_check" != 't' ]; then
            echo 'Restore requires an empty database.' >&2
            exit 1
        fi
        sh "$compose" "$project" exec -T postgres pg_restore -U whiteboard -d whiteboard \
            --no-owner --no-acl --exit-on-error --single-transaction < "$archive"
        ;;
    *)
        echo 'Expected backup or restore.' >&2
        exit 2
        ;;
esac
