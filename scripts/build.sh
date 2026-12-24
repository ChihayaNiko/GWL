#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
export PATH="$PWD/.local/apache-maven-3.9.9/bin:/opt/homebrew/opt/openjdk@21/bin:/usr/local/opt/openjdk@21/bin:/opt/homebrew/bin:/usr/local/bin:$PATH:/Applications/ChatGPT.app/Contents/Resources"
source scripts/java21.sh
if command -v npm >/dev/null; then
  npm_cmd=(npm)
elif [[ -f .local/npm/bin/npm-cli.js ]]; then
  npm_cmd=(node "$PWD/.local/npm/bin/npm-cli.js")
else
  echo "请先安装 Node.js 22.12+ 和 npm" >&2
  exit 1
fi
(
  cd frontend
  if [[ ! -f node_modules/.package-lock.json || package-lock.json -nt node_modules/.package-lock.json ]]; then
    "${npm_cmd[@]}" ci --no-audit --no-fund
  fi
  "${npm_cmd[@]}" test
  "${npm_cmd[@]}" run build
)
mvn -B clean package
