#!/bin/bash
# Foreground supervisor. The workshop itself has a separate lifecycle.
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
o="$PWD/.local/obs"
mkdir -p "$o"
chmod 700 "$o"
case "${1:-main}" in
  init|main|lab) ;;
  *) echo "Usage: bash scripts/monitor.sh [init|main|lab]"; exit 2;;
esac
for file in token grafana-password; do
  if [[ ! -s "$o/$file" ]]; then openssl rand -hex 32 >"$o/$file"; fi
  chmod 600 "$o/$file"
done
[[ "${1:-main}" == init ]] && exit 0
mode="${1:-main}"
for port in 19090 13000; do
  if nc -z 127.0.0.1 "$port" 2>/dev/null; then echo "端口 $port 已占用"; exit 1; fi
done
if [[ -x "$o/pbin/prometheus" ]]; then
  pbin="$o/pbin"
else
  pbin="${PROMETHEUS_BIN:-$(brew --prefix prometheus)/bin}"
fi
if [[ -d "$o/grafana" ]]; then
  roots=("$o"/grafana/*)
  root="${roots[0]}"
else
  root="${GRAFANA_PREFIX:-$(brew --prefix grafana)}"
fi
python3 monitoring/configure.py "$mode"
"$pbin/promtool" check config "$o/prometheus.yml"
if [[ ! -e "$o/plugins/prometheus/plugin.json" && ! -e "$root/share/grafana/public/app/plugins/datasource/prometheus/plugin.json" && ! -d "$root/share/grafana/data/plugins-bundled/prometheus" ]]; then
  "$root/bin/grafana" cli --homepath "$root/share/grafana" --pluginsDir "$o/plugins" plugins install prometheus 13.3.2
fi
pids=()
cleanup() {
  for pid in "${pids[@]}"; do kill "$pid" 2>/dev/null || true; done
  wait || true
}
trap cleanup EXIT
trap 'exit 0' INT TERM
"$pbin/prometheus" --config.file="$o/prometheus.yml" --web.listen-address=127.0.0.1:19090 \
  --storage.tsdb.path="$o/tsdb-$mode" --storage.tsdb.retention.time=7d --storage.tsdb.retention.size=1GB \
  >"$o/prometheus.log" 2>&1 &
pids+=("$!")
export GF_SERVER_HTTP_ADDR=127.0.0.1 GF_SERVER_HTTP_PORT=13000 GF_SERVER_ROOT_URL=http://127.0.0.1:13000/
export GF_PATHS_DATA="$o/data" GF_PATHS_LOGS="$o/logs" GF_PATHS_PLUGINS="$o/plugins" GF_PATHS_PROVISIONING="$o/provisioning"
export GF_SECURITY_ADMIN_PASSWORD="$(cat "$o/grafana-password")" GF_USERS_ALLOW_SIGN_UP=false
export GF_AUTH_ANONYMOUS_ENABLED=true GF_AUTH_ANONYMOUS_ORG_ROLE=Viewer
export GF_ANALYTICS_REPORTING_ENABLED=false GF_ANALYTICS_CHECK_FOR_UPDATES=false GF_ANALYTICS_CHECK_FOR_PLUGIN_UPDATES=false
export GF_PLUGINS_PREINSTALL_DISABLED=true GF_NEWS_NEWS_FEED_ENABLED=false
"$root/bin/grafana" server --homepath "$root/share/grafana" >"$o/grafana.log" 2>&1 &
pids+=("$!")
for i in {1..90}; do
  for pid in "${pids[@]}"; do kill -0 "$pid" 2>/dev/null || { echo "启动失败，查看 $o 下的日志"; exit 1; }; done
  if curl -fs http://127.0.0.1:19090/-/ready >/dev/null && curl -fs http://127.0.0.1:13000/api/health >/dev/null; then break; fi
  if [[ $i == 90 ]]; then echo "监控启动超时"; exit 1; fi
  sleep 1
done
curl -fsS http://127.0.0.1:13000/api/datasources/uid/gwl-prom/health | python3 -c 'import json,sys;sys.exit(json.load(sys.stdin).get("status")!="OK")'
echo "GWL ($mode) http://127.0.0.1:13000/d/gwl-overview/  Ctrl+C 停止监控"
while kill -0 "${pids[0]}" 2>/dev/null && kill -0 "${pids[1]}" 2>/dev/null; do sleep 2; done
exit 1
