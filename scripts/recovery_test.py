"""Use scripts/live-lab.sh. Writes only generated fixtures to gwl_test and its local Kafka topics."""
import json
import os
from pathlib import Path
import subprocess
import time
import uuid

from websockets.sync.client import connect
from live_test import account
from transfer_test import ROOT, PORTS, call
from smoke import grant_test_admin

TOPIC='gwl_test.danmaku.v1'
API='/api/admin/dead-letters'
MYSQL=['mysql','--defaults-file='+str(ROOT/'.local/admin.cnf'),'gwl_test','-NBe']
os.environ['PATH']='/opt/homebrew/opt/mysql@8.4/bin:/usr/local/opt/mysql@8.4/bin:'+os.environ['PATH']


def sql(q):
    return subprocess.check_output(MYSQL+[q],text=True).strip()


def write(messages,dead=False):
    home=Path(os.environ.get('KAFKA_HOME',ROOT/'.local/kafka/libexec'))
    if not home.exists():
        home=Path(subprocess.check_output(['brew','--prefix','kafka'],text=True).strip())/'libexec'
    subprocess.run(['bash','-c','source scripts/java21.sh; exec "$@"','kafka',
                    str(home/'bin/kafka-console-producer.sh'),'--bootstrap-server','127.0.0.1:19092',
                    '--topic',TOPIC+('.dead' if dead else ''),'--reader-property','parse.key=true',
                    '--reader-property','key.separator=|','--command-property','acks=all'],
                   cwd=ROOT,input=''.join(f'{k}|{v}\n' for k,v in messages),text=True,timeout=35,check=True)


def wait(probe,timeout=22):
    until=time.monotonic()+timeout
    while time.monotonic()<until:
        result=probe()
        if result: return result
        time.sleep(.25)
    raise AssertionError('condition timed out: '+probe.__name__)


def run():
    if not __debug__: raise SystemExit('Run without -O')
    for port in PORTS: call(port,'/api/me')
    owner,user=account()
    moderator,admin=account()
    call(8767,API,status=401)
    call(8768,API,owner.cookie,status=403)
    form=dict(file=(ROOT/'example.gwl').read_text(),rights='original')
    wid=int(owner.api('/publish',form)['id'])
    room=f'{wid}:1'
    v2=f'{wid}:2'
    v3=f'{wid}:3'
    def event(n):
        return json.dumps(dict(id=str(uuid.uuid4()),seq=n,line=0,user=user['id'],
                               nickname=user['nickname'],text=f'补偿演练 {n}'),ensure_ascii=False)
    first,second,third=event(1),event(2),event(3)
    def rows(resolved=False):
        data=call(8767,API+'?resolved='+str(resolved).lower(),moderator.cookie)
        assert data['enabled']
        return [r for r in data['items'] if r['room'] in [room,v2,v3]]
    def find(target,state):
        return next((r for r in rows(state in ('dismissed','recovered'))
                     if r['room']==target and r['state']==state),None)
    def count(version):
        return int(sql(f'SELECT COUNT(*) FROM danmaku WHERE work={wid} AND version_no={version}'))
    def act(row,action,status=200):
        return call(8768,API+'/'+str(row['id']),moderator.cookie,
                    dict(action=action,reason='本机合成故障演练'),status=status)
    try:
        with grant_test_admin(admin):
            # Malformed data before a good event in the same partition. Later versions do not exist yet.
            write([(room,'{bad'),(room,first),(room,first),(v2,second),(v3,third)])
            wait(lambda: count(1)==1 and len(rows())==4)
            bad=[r for r in rows() if r['state']=='invalid']
            assert {r['route'] for r in bad}=={'history','broadcast'}
            assert all('payload' not in r for r in rows())
            act(bad[0],'retry',409)
            for r in bad: act(r,'discard')
            act(bad[0],'discard',409)
            print('Malformed events quarantined on both routes; healthy event stored once',flush=True)
            owner.api(f'/api/works/{wid}/versions',form|dict(note='补齐第二版'))
            wait(lambda: find(v2,'recovered') and count(2)==1)
            # Advance only our own test fixture's retry schedule, leaving normal delays unchanged.
            pending=wait(lambda:find(v3,'pending'))
            row_id=int(pending['id'])
            def exhausted():
                sql(f"""UPDATE danmaku_failures SET next_at=NOW(3)
                    WHERE id={row_id} AND room='{v3}' AND state='pending'""")
                return find(v3,'parked')
            parked=wait(exhausted)
            assert parked['attempts']==3 and count(3)==0
            owner.api(f'/api/works/{wid}/versions',form|dict(note='补齐第三版'))
            act(parked,'retry')
            recovered=wait(lambda:find(v3,'recovered'))
            assert recovered['attempts']==4 and count(3)==1
            act(parked,'retry',409)
            assert sql(f"SELECT COUNT(*) FROM admin_logs WHERE action='dead-retry' AND target='dead:{row_id}'")=='1'
            print('Automatic recovery, bounded retries, manual retry, idempotency and audit passed',flush=True)
            # A duplicate synthetic broadcast failure must create only one refresh task.
            offset=10**12+wid
            envelope=json.dumps(dict(route='broadcast',partition=0,offset=offset,room=room,payload=first,cause='redis'))
            message=(f'broadcast:0:{offset}',envelope)
            with connect(f'ws://127.0.0.1:8768/ws/danmaku/{wid}/1',
                         origin='http://127.0.0.1:8768',proxy=None) as socket:
                assert 'online' in json.loads(socket.recv(timeout=5))
                write([message,message],True)
                assert json.loads(socket.recv(timeout=20))=={'refresh':0}
                wait(lambda:find(room,'recovered'))
            assert sum(r['room']==room and r['outcome']=='refreshed' for r in rows(True))==1
            assert count(1)==1
            print('Duplicate broadcast dead letters merged; no history duplication')
    finally:
        owner.api('/withdraw',dict(id=wid))


if __name__=='__main__':
    run()
