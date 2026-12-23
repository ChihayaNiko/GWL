#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
export PATH="/opt/homebrew/opt/mysql@8.4/bin:/usr/local/opt/mysql@8.4/bin:$PATH"
db=gwl
if [[ "${GWL_DB:-}" == gwl_test ]]; then db=gwl_test; fi
client=(mysql --defaults-file="$PWD/.local/admin.cnf" "$db")
case "${1:-}" in
 grant|revoke)
  [[ "${2:-}" =~ ^[1-9][0-9]*$ ]] || exit 2
  role=USER
  if [[ "$1" == grant ]]; then role=ADMIN; fi
  "${client[@]}" -e "UPDATE users SET role='$role' WHERE id=$2; SELECT id,nickname,role FROM users WHERE id=$2"
  ;;
 reports) "${client[@]}" -e 'SELECT r.id,work,author,reason,detail,status FROM reports r JOIN works w ON w.id=r.work' ;;
 remove|dismiss)
  [[ "${2:-}" =~ ^[1-9][0-9]*$ ]] || exit 2
  "${client[@]}" <<SQL
START TRANSACTION;
SELECT work INTO @work FROM reports WHERE id=$2 AND status='pending' FOR UPDATE;
UPDATE reports SET status='$1' WHERE id=$2 AND status='pending';
UPDATE works SET active=0 WHERE id=@work AND '$1'='remove';
COMMIT;
SELECT IF(@work IS NULL,'没有这条待处理举报','已处理') AS result;
SQL
 ;;
 *) echo 'admin.sh reports | remove ID | dismiss ID | grant USER_ID | revoke USER_ID'; exit 2 ;;
esac
