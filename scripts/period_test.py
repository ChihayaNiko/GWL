"""Exercise date boundaries on synthetic records in the local gwl_test schema."""
import os
import secrets
import subprocess
from concurrent.futures import ThreadPoolExecutor
from smoke import ROOT, request
from v06_test import register, rankings

if not __debug__ or request('/api/me')[1].get('X-GWL-Test')!='1':
    raise SystemExit('Requires the isolated test server on port 8766')
os.environ['PATH']='/opt/homebrew/opt/mysql@8.4/bin:/usr/local/opt/mysql@8.4/bin:'+os.environ['PATH']

def sql(query):
    return subprocess.check_output(['mysql','--defaults-file='+str(ROOT/'.local/admin.cnf'),
        'gwl_test','-NBe',query],text=True).strip()

suffix=secrets.token_hex(5)
author,uid=register('period',suffix)
reader,_=register('viewer',suffix)
assert sql(f"SELECT email FROM users WHERE id={uid}")==f'period-{suffix}@example.com'
raw=(ROOT/'example.gwl').read_text()
obj=author.api('/publish',dict(file=raw,rights='original',game='日期'+suffix,tags='',note=''))
wid=obj['id']
game=reader.work(wid)['gameId']
try:
    with ThreadPoolExecutor(max_workers=4) as pool:
        data=list(pool.map(lambda i:request(f'/download/{wid}?version=1')[0],range(8)))
    assert all(x==raw.encode() for x in data)
    assert author.api('/api/studio')['daily'][-1]['downloads']==8
    reader.api('/star',obj)
    reader.api(f'/api/works/{wid}/like',{})
    reader.api(f'/api/works/{wid}/comments',dict(text='时间窗测试',parentId=0))
    # Model one undated legacy star, one 7-day-old like and a comment at the 7-day boundary.
    sql(f"""
        SET time_zone='+08:00';
        SET @today=CURRENT_DATE;
        START TRANSACTION;
        UPDATE stars SET activity_day=NULL WHERE work={wid};
        UPDATE work_hearts SET activity_day=@today - INTERVAL 7 DAY WHERE work={wid};
        UPDATE work_comments SET created_at=@today - INTERVAL 6 DAY WHERE work={wid};
        INSERT INTO work_traffic VALUES({wid},@today - INTERVAL 29 DAY,3,4),({wid},@today - INTERVAL 30 DAY,5,2);
        UPDATE works SET downloads=downloads+6 WHERE id={wid};
        COMMIT;
    """)
    for days,score in [(1,8),(7,10),(30,16),(0,21)]:
        row,=rankings(reader,gameId=game,days=days)
        assert row['score']==score,(days,row)
    stats=author.api('/api/studio?days=30')
    assert stats['totals']['stars']==1 and stats['totals']['previews']==8
    assert stats['daily'][0]['previews']==3 and stats['daily'][-7]['comments']==1
    assert stats['daily'][-8]['hearts']==1 and sum(d['stars'] for d in stats['daily'])==0
    print('Date boundaries, legacy totals and concurrent downloads passed')
finally:
    author.api('/withdraw',obj)
