#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ -z "${DOCKER_CONTEXT:-}${DOCKER_HOST:-}" && -S "$HOME/.colima/gwl/docker.sock" ]]; then
  export DOCKER_HOST="unix://$HOME/.colima/gwl/docker.sock"
fi
if [[ -n "${DOCKER_CONTEXT:-}" || -z "${DOCKER_HOST:-}" ]]; then
  endpoint=$(docker context inspect --format '{{.Endpoints.docker.Host}}')
else
  endpoint=$DOCKER_HOST
fi
[[ "$endpoint" == unix://* ]] || { echo "仅支持本机 Docker socket"; exit 1; }
o=.local/compose
umask 077
mkdir -p "$o"
chmod 700 "$o"
if [[ ! -s "$o/env" ]]; then
  for key in DB_PASSWORD ROOT_PASSWORD MONITOR_TOKEN GRAFANA_PASSWORD; do
    printf '%s=%s\n' "$key" "$(openssl rand -hex 32)"
  done >"$o/env.tmp"
  mv "$o/env.tmp" "$o/env"
fi
unset DB_PASSWORD ROOT_PASSWORD MONITOR_TOKEN GRAFANA_PASSWORD
dc=(docker compose --env-file "$o/env" -f compose.yaml)
case "${1:-up}" in
  up|source|prebuilt)
    python3 monitoring/configure.py docker
    cp deploy/default.conf "$o/"
    cp monitoring/alerts.yml "$o/prom/"
    sed -n 's/^MONITOR_TOKEN=//p' "$o/env" >"$o/prom/token"
    # Only the mounted subtrees are readable by non-root container users.
    chmod -R a+rX "$o/prom" "$o/provisioning" "$o/dashboards"
    chmod 644 "$o/default.conf"
    mode="${1:-up}"
    if [[ "$mode" == prebuilt ]]; then bash scripts/build.sh; fi
    if [[ "$mode" == source || "$mode" == prebuilt ]] || ! docker image inspect gwl-workshop:local >/dev/null 2>&1; then
      [[ "$mode" != up ]] || mode=source
      BUILD_MODE="$mode" "${dc[@]}" build app1
    fi
    "${dc[@]}" up -d --no-build --wait --wait-timeout 240
    python3 -B scripts/docker_test.py
    echo 'http://localhost:18765/   http://127.0.0.1:13001/d/gwl-overview/'
    ;;
  stop|down|ps) "${dc[@]}" "$1" ;;
  logs) shift; "${dc[@]}" logs --tail=80 "$@" ;;
  *) echo "Usage: scripts/docker.sh [up|source|prebuilt|ps|logs|stop|down]"; exit 2 ;;
esac
