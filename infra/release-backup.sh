#!/bin/sh
# Use a dedicated project and synthetic data for release rehearsals.
set -eu

usage() {
  printf 'Usage: %s backup|restore PROJECT ENV_FILE BACKUP_DIR\n' "$0" >&2
  exit 2
}

[ "$#" -eq 4 ] || usage
operation=$1
project=$2
env_file=$3
backup=$4
[ -n "$project" ] && [ -f "$env_file" ] || usage
compose_file=$(cd "$(dirname "$0")" && pwd)/compose.yaml
databases='auth_users events reports transports badges keycloak'
map_dir=/var/lib/farol/maps

compose() {
  docker compose -p "$project" -f "$compose_file" --env-file "$env_file" "$@"
}

case "$operation" in
  backup)
    umask 077
    mkdir "$backup"
    for database in $databases; do
      compose exec -T postgres sh -c 'exec pg_dump -U "$POSTGRES_USER" -Fc "$1"' backup "$database" \
        > "$backup/$database.dump"
      test -s "$backup/$database.dump"
    done
    compose exec -T events tar -C "$map_dir" -cf - . > "$backup/events-maps.tar"
    tar -tf "$backup/events-maps.tar" >/dev/null
    touch "$backup/complete"
    ;;
  restore)
    test -f "$backup/complete"
    for database in $databases; do
      test -s "$backup/$database.dump"
    done
    tar -tf "$backup/events-maps.tar" >/dev/null
    # In-place restore is intentionally unsupported. Check even stopped Compose resources.
    existing_containers=$(docker ps -aq --filter "label=com.docker.compose.project=$project")
    existing_volumes=$(docker volume ls -q --filter "label=com.docker.compose.project=$project")
    if [ -n "$existing_containers$existing_volumes" ]; then
      printf 'Restore requires a fresh Compose project: %s already exists\n' "$project" >&2
      exit 1
    fi
    compose up -d --wait --no-build postgres
    for database in $databases; do
      compose exec -T postgres sh -c 'exec pg_restore -U "$POSTGRES_USER" --clean --if-exists --exit-on-error --single-transaction -d "$1"' restore "$database" \
        < "$backup/$database.dump"
    done
    compose run -T --rm --no-deps --entrypoint tar events -xf - -C "$map_dir" < "$backup/events-maps.tar"
    compose up -d --wait --no-build
    ;;
  *)
    usage
    ;;
esac
