"""One-time, local SQLite import into a new empty MySQL schema."""
from pathlib import Path
import sqlite3, subprocess, os

root = Path(__file__).resolve().parents[1]
os.chdir(root)
os.environ['PATH']='/opt/homebrew/opt/mysql@8.4/bin:/usr/local/opt/mysql@8.4/bin:'+os.environ['PATH']
client=['mysql','--defaults-file='+str(root/'.local/admin.cnf'),'-BN','gwl']
tables=['sessions','works','stars','reports']
def mysql(sql):
    return subprocess.check_output(client,input=sql.encode()).decode().splitlines()

def literal(value):
    if isinstance(value,int): return str(value)
    if isinstance(value,str): value=value.encode()
    return "X'"+value.hex()+"'"

mysql(Path("src/main/resources/db/migration/V1__workshop.sql").read_text())
source=sqlite3.connect('file:community.sqlite?mode=ro',uri=True)
source.execute('begin')
if any(mysql(f'SELECT 1 FROM {t} LIMIT 1') for t in tables):
    raise SystemExit('目标库非空，取消导入')
sql=['START TRANSACTION']
for t in tables:
    for row in source.execute(f'SELECT * FROM {t}'):
        sql.append(f'INSERT INTO {t} VALUES('+','.join(map(literal,row))+')')
mysql(';\n'.join(sql+['COMMIT;']))
for t in tables:
    cols=len(source.execute(f'SELECT * FROM {t}').description)
    keys=mysql(f'SHOW COLUMNS FROM {t}')
    assert len(keys)==cols
    expr=','.join('HEX(CAST('+key.split()[0]+' AS BINARY))' for key in keys)
    rows=mysql(f'SELECT {expr} FROM {t}')
    expected=['\t'.join((x if isinstance(x,bytes) else str(x).encode()).hex().upper() for x in row)
              for row in source.execute(f'SELECT * FROM {t}')]
    if sorted(rows)!=sorted(expected): raise SystemExit(f'{t} 校验不一致')
    print(t,len(rows),'verified')
