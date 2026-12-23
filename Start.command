#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
export PATH="$PWD/.local/apache-maven-3.9.9/bin:/opt/homebrew/opt/openjdk@17/bin:/opt/homebrew/bin:/usr/local/bin:$PATH"
bash scripts/mysql.sh
source .local/env
jar=target/workshop-0.3.0.jar
if [[ ! -f "$jar" || -n "$(find src pom.xml frontend/src frontend/index.html frontend/package*.json frontend/vite.config.ts frontend/tsconfig.json scripts/build.sh -newer "$jar" -print -quit)" ]]; then
  bash scripts/build.sh
fi
echo "http://127.0.0.1:${GWL_PORT:-8765}"
exec java -jar "$jar"
