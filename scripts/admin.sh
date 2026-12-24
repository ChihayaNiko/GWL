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
  "${client[@]}" <<SQL
START TRANSACTION;
UPDATE users SET role='$role' WHERE id=$2 AND role<>'$role' AND NOT banned;
INSERT INTO admin_logs(actor,action,target,reason)
SELECT '本机控制台','$1','user:$2','本机管理员角色维护' WHERE ROW_COUNT()=1;
COMMIT;
SELECT id,nickname,role,banned FROM users WHERE id=$2;
SQL
  ;;
 reports) "${client[@]}" -e 'SELECT r.id,work,author,reason,detail,status FROM reports r JOIN works w ON w.id=r.work' ;;
 remove|dismiss)
  [[ "${2:-}" =~ ^[1-9][0-9]*$ ]] || exit 2
  "${client[@]}" <<SQL
START TRANSACTION;
SELECT work INTO @work FROM reports WHERE id=$2 AND status='pending' FOR UPDATE;
SET @reason=IF('$1'='remove','本机控制台确认下架','本机控制台驳回举报');
UPDATE reports SET status='$1',decision=@reason WHERE id=$2 AND status='pending';
UPDATE works SET active=0,removed=1,moderation_reason=@reason WHERE id=@work AND active AND '$1'='remove';
INSERT INTO admin_logs(actor,action,target,reason)
SELECT '本机控制台','$1',CONCAT('report:$2 work:',@work),@reason WHERE @work IS NOT NULL;
COMMIT;
SELECT IF(@work IS NULL,'没有这条待处理举报','已处理') AS result;
SQL
 ;;
 *) echo 'admin.sh reports | remove ID | dismiss ID | grant USER_ID | revoke USER_ID'; exit 2 ;;
esac
