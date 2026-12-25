#!/bin/bash
# Foreground test cluster. The primary website and database are left alone.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/java21.sh
for port in 8766 8767 8768; do
  if nc -z 127.0.0.1 "$port" 2>/dev/null; then echo "端口 $port 已占用"; exit 1; fi
done
bash scripts/mysql.sh
source .local/env
if [[ -f .local/obs/token && -z "${GWL_MONITOR_TOKEN:-}" ]]; then
  export GWL_MONITOR_TOKEN="$(cat .local/obs/token)"
fi
bash scripts/live-infra.sh
jar=target/workshop-0.9.0.jar
if [[ ! -f "$jar" || -n "$(find src pom.xml frontend/src frontend/index.html frontend/package*.json frontend/vite.config.ts scripts/build.sh -newer "$jar" -print -quit)" ]]; then bash scripts/build.sh; fi
export GWL_DB=gwl_test SPRING_PROFILES_ACTIVE=live
pids=()
stop_nodes() { for pid in "${pids[@]}"; do kill "$pid" 2>/dev/null || true; done; wait || true; }
trap stop_nodes EXIT
trap 'exit 0' INT TERM
for port in 8766 8767 8768; do
  GWL_PORT=$port java -Xms72m -Xmx320m -jar "$jar" --gwl.ws.batch-ms="${BATCH_MS:-60}" >".local/lab-$port.log" 2>&1 &
  pid=$!
  pids+=("$pid")
  for t in {1..45}; do
    if curl -fsS -D - "http://127.0.0.1:$port/api/me" -o /dev/null 2>/dev/null |grep -qi '^X-GWL-Test: 1'; then break; fi
    if ! kill -0 "$pid" 2>/dev/null || [[ $t == 45 ]]; then tail -20 ".local/lab-$port.log"; exit 1; fi
    sleep 1
  done
done
echo "三实例 gwl_test 已就绪，8766–8768，合批窗口 ${BATCH_MS:-60} ms。Ctrl+C 退出。"
wait
