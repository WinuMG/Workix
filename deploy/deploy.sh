#!/usr/bin/env bash
# Puts one version of Workix on this server. The pipeline runs it after every merge to main; it can also be run by hand:
#
#   ./deploy.sh <version>      the commit whose images to run
#
# It saves the database, starts the new version and waits until every part reports healthy. If that fails, the version
# from before is started again and this script fails.
set -euo pipefail
cd "$(dirname "$0")"

readonly version=${1:?"Usage: ./deploy.sh <version>"}
readonly backups_kept=7
readonly start_timeout=300

if [[ ! $version =~ ^[A-Za-z0-9._-]+$ ]]; then
    echo "Not a version: $version" >&2
    exit 2
fi

exec 9> .deploy.lock
flock -n 9 || { echo "Another deployment is running." >&2; exit 1; }

compose() { # version, docker compose arguments
    WORKIX_VERSION=$1 docker compose -f compose.staging.yaml "${@:2}"
}

start() { # version
    compose "$1" up --detach --wait --wait-timeout "$start_timeout" --remove-orphans
}

back_up_database() {
    mkdir -p backups && chmod 700 backups || return 1
    local file
    file=backups/$(date -u +%Y%m%dT%H%M%SZ).dump
    if ! compose "$version" up --detach --wait postgres \
        || ! compose "$version" exec -T postgres pg_dump -U workix -Fc workix > "$file.partial"; then
        rm -f "$file.partial"
        return 1
    fi
    mv "$file.partial" "$file"
    echo "Database saved to $file"
    # The names start with the time, so the oldest come first.
    printf "%s\n" backups/*.dump | head -n "-$backups_kept" | xargs -r rm --
}

remove_old_images() { # versions to keep
    local image
    compose "$version" config --images | grep '/workix-' | sed 's/:[^:]*$//' | while read -r image; do
        docker image ls --format '{{.Repository}}:{{.Tag}}' "$image" \
            | grep -vxF "$(printf "$image:%s\n" "$@")" | xargs -r docker image rm > /dev/null || true
    done
}

previous=$(cat .version 2> /dev/null || true)

# Nothing is changed yet if the settings are incomplete or an image is missing. A version's images never change, so ones
# that are here already need no login to the registry.
compose "$version" config --quiet
compose "$version" pull --quiet --policy missing
compose "$version" pull --quiet postgres mailpit prometheus grafana \
    || echo "Not every newer image of the database, the mail catcher and the monitoring could be fetched."

echo "Deploying $version (now running: ${previous:-nothing})"
if back_up_database && start "$version"; then
    echo "$version" > .version
    remove_old_images "$version" ${previous:+"$previous"}
    echo "Workix $version is running."
    exit 0
fi

echo "Workix $version did not start. Its last log lines:" >&2
compose "$version" ps --all >&2 || true
compose "$version" logs --tail 100 backend frontend >&2 || true
if [[ -n $previous && $previous != "$version" ]]; then
    echo "Going back to $previous" >&2
    if start "$previous"; then
        echo "Workix $previous is running again." >&2
    else
        echo "Workix $previous did not start either. The server needs a person." >&2
    fi
fi
exit 1
