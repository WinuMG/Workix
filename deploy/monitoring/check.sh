#!/usr/bin/env bash
# Checks that the monitoring of a running staging setup works: Prometheus reads the backend, both dashboards are there
# and no alert rule has an error. The pipeline runs it; on the server it can be run by hand.
set -euo pipefail
cd "$(dirname "$0")/.."

readonly grafana=http://127.0.0.1:3000
password=$(sed -n 's/^WORKIX_GRAFANA_PASSWORD=//p' .env)

ask() { # path
    curl --fail --silent --show-error --user "admin:$password" "$grafana/api/$1"
}

fail() {
    echo "$1" >&2
    exit 1
}

for ((attempt = 1; ; attempt++)); do
    up=$(ask "datasources/proxy/uid/prometheus/api/v1/query?query=up" 2> /dev/null | jq -r '.data.result[0].value[1]' || true)
    rules=$(ask "prometheus/grafana/api/v1/rules" 2> /dev/null | jq '[.data.groups[].rules[]]' || echo '[]')
    # Every rule has to run once before its health is known.
    if [[ $up == 1 ]] && jq --exit-status 'length > 0 and all(.health == "ok" or .health == "nodata")' <<< "$rules" > /dev/null; then
        break
    fi
    if ((attempt == 24)); then
        jq -r '.[] | select(.health != "ok") | "\(.name): \(.health) \(.lastError // "")"' <<< "$rules" >&2
        fail "The monitoring does not work. Backend seen by Prometheus: ${up:-no answer}"
    fi
    sleep 5
done

for dashboard in workix-operations workix-security; do
    ask "dashboards/uid/$dashboard" > /dev/null || fail "The dashboard $dashboard is missing."
done
echo "Prometheus reads the backend. $(jq length <<< "$rules") alert rules and 2 dashboards are in place."
