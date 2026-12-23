#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
export PATH="/opt/homebrew/opt/mysql@8.4/bin:/usr/local/opt/mysql@8.4/bin:$PATH"
umask 077
mkdir -p .local
chmod 700 .local
dir="$PWD/.local"
socket="$dir/gwl.sock"
server=(mysqld --no-defaults --datadir="$dir/mysql" --socket="$socket" --pid-file="$dir/mysql.pid" --log-error="$dir/mysql.err" --mysqlx=OFF --bind-address=127.0.0.1 --port=13306 --skip-name-resolve)
if [[ ! -d "$dir/mysql" ]]; then
  "${server[@]}" --initialize-insecure
fi
if [[ ! -e "$dir/admin.cnf" ]]; then
  rootpass=$(openssl rand -hex 32)
  password=$(openssl rand -hex 32)
  "${server[@]}" --daemonize --skip-networking
  mysql --no-defaults -S "$socket" -uroot <<SQL
ALTER USER 'root'@'localhost' IDENTIFIED BY '$rootpass';
CREATE DATABASE gwl CHARACTER SET utf8mb4;
CREATE DATABASE gwl_test CHARACTER SET utf8mb4;
CREATE USER 'gwl'@'127.0.0.1' IDENTIFIED BY '$password';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, REFERENCES ON gwl.* TO 'gwl'@'127.0.0.1';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, REFERENCES ON gwl_test.* TO 'gwl'@'127.0.0.1';
SQL
  printf '[client]\nuser=root\npassword=%s\nsocket="%s"\n' "$rootpass" "$socket" > "$dir/admin.cnf"
  printf 'export GWL_PASSWORD=%s\n' "$password" > "$dir/env"
  mysqladmin --defaults-file="$dir/admin.cnf" shutdown
fi
if ! mysqladmin --defaults-file="$dir/admin.cnf" ping --silent >/dev/null 2>&1; then
  "${server[@]}" --daemonize
fi
mysql --defaults-file="$dir/admin.cnf" <<'SQL'
GRANT ALTER, INDEX ON gwl.* TO 'gwl'@'127.0.0.1';
GRANT ALTER, INDEX ON gwl_test.* TO 'gwl'@'127.0.0.1';
SQL
