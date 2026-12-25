#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
export PATH="$PWD/.local/apache-maven-3.9.9/bin:/opt/homebrew/opt/openjdk@21/bin:/usr/local/opt/openjdk@21/bin:/opt/homebrew/bin:/usr/local/bin:$PATH"
source scripts/java21.sh
bash scripts/mysql.sh
source .local/env
if [[ -f .local/obs/token && -z "${GWL_MONITOR_TOKEN:-}" ]]; then
  export GWL_MONITOR_TOKEN="$(cat .local/obs/token)"
fi
jar=target/workshop-0.9.0.jar
if [[ ! -f "$jar" || -n "$(find src pom.xml frontend/src frontend/index.html frontend/package*.json frontend/vite.config.ts frontend/tsconfig.json scripts/build.sh -newer "$jar" -print -quit)" ]]; then
  bash scripts/build.sh
fi
if [[ "${GWL_LIVE:-auto}" == 1 || ( "${GWL_LIVE:-auto}" == auto && -x .local/kafka/libexec/bin/kafka-server-start.sh ) ]]; then
  bash scripts/live-infra.sh
  export SPRING_PROFILES_ACTIVE=live
fi
echo "http://127.0.0.1:${GWL_PORT:-8765}"
exec java -jar "$jar"
