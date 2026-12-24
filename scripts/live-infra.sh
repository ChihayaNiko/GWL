#!/bin/bash
# Local single-broker KRaft lab. Never register launch agents or open public ports.
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
dir="$PWD/.local/live"
mkdir -p "$dir/redis" "$dir/broker"
export PATH="/opt/homebrew/bin:/usr/local/bin:$PATH"
source scripts/java21.sh
export KAFKA_HEAP_OPTS="-Xms128m -Xmx512m"
export LOG_DIR="$dir/logs"
home="${KAFKA_HOME:-$PWD/.local/kafka/libexec}"
if [[ ! -x "$home/bin/kafka-storage.sh" ]]; then home="$(brew --prefix kafka)/libexec"; fi
case "${1:-start}" in
stop)
  for svc in kafka redis; do
    if [[ -f "$dir/$svc.pid" ]]; then
      pid=$(cat "$dir/$svc.pid")
      if [[ "$svc" == kafka ]] && ps -p "$pid" -o command= |grep -Fq "$dir/server.properties"; then kill "$pid"; fi
      if [[ "$svc" == redis ]] && redis-cli -p 16379 info server | tr -d '\r' | grep -qx "process_id:$pid"; then redis-cli -p 16379 shutdown; fi
    fi
  done
  exit 0 ;;
start) ;;
*) echo 'usage: live-infra.sh start|stop'; exit 2 ;;
esac
if ! redis-cli -p 16379 ping 2>/dev/null | grep -q PONG; then
  redis-server --bind 127.0.0.1 --port 16379 --dir "$dir/redis" --appendonly yes --daemonize yes --pidfile "$dir/redis.pid" --logfile "$dir/redis.log"
fi
if nc -z 127.0.0.1 19092 2>/dev/null; then exit 0; fi
cat >"$dir/server.properties" <<CFG
process.roles=broker,controller
node.id=1
controller.quorum.bootstrap.servers=127.0.0.1:19093
listeners=PLAINTEXT://127.0.0.1:19092,CONTROLLER://127.0.0.1:19093
advertised.listeners=PLAINTEXT://127.0.0.1:19092
controller.listener.names=CONTROLLER
listener.security.protocol.map=CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT
log.dirs=$dir/broker
num.partitions=6
offsets.topic.replication.factor=1
transaction.state.log.replication.factor=1
transaction.state.log.min.isr=1
group.initial.rebalance.delay.ms=300
auto.create.topics.enable=false
log.retention.hours=24
log.segment.bytes=16777216
CFG
if [[ ! -f "$dir/broker/meta.properties" ]]; then
  cluster=$("$home/bin/kafka-storage.sh" random-uuid |tail -1)
  "$home/bin/kafka-storage.sh" format --standalone -t "$cluster" -c "$dir/server.properties"
fi
nohup "$home/bin/kafka-server-start.sh" "$dir/server.properties" >"$dir/kafka.log" 2>&1 </dev/null &
echo "$!" >"$dir/kafka.pid"
for i in {1..45}; do
  if nc -z 127.0.0.1 19092 2>/dev/null; then exit 0; fi
  kill -0 "$!" || break
  sleep 1
done
tail -20 "$dir/kafka.log"
exit 1
