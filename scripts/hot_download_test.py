"""Local three-node contention experiment on one synthetic work in gwl_test."""
import argparse
from concurrent.futures import ThreadPoolExecutor
from math import ceil
from http.client import HTTPConnection
from threading import local
from itertools import cycle
from secrets import token_hex
from time import perf_counter
import json
import os
import subprocess

from transfer_test import PORTS, call
from v06_test import ROOT, register, rankings

MYSQL = ['mysql', '--defaults-file='+str(ROOT/'.local/admin.cnf'), 'gwl_test', '-NB', '--unbuffered']
os.environ['PATH'] = '/opt/homebrew/opt/mysql@8.4/bin:/usr/local/opt/mysql@8.4/bin:'+os.environ['PATH']


def sql(statement):
    return subprocess.check_output(MYSQL+['-e',statement],text=True).strip()


def waits():
    return int(sql("SHOW GLOBAL STATUS LIKE 'Innodb_row_lock_waits'").split()[1])


def run(baseline):
    if not __debug__:
        raise SystemExit('Assertions required')
    for port in PORTS:
        call(port, '/api/me')  # verifies X-GWL-Test
    suffix = token_hex(6)
    owner, uid = register('hot',suffix)
    assert sql(f'SELECT email FROM users WHERE id={uid}') == f'hot-{suffix}@example.com'
    raw = (ROOT/'example.gwl').read_bytes()
    obj = owner.api('/publish',dict(file=raw.decode(),rights='original',game='热点'+suffix,tags='',note=''))
    wid = int(obj['id'])
    path = f'/download/{wid}?version=1'

    state = local()
    connections = []
    ports = cycle(PORTS)

    def download(i):
        start = perf_counter()
        if not hasattr(state,'conn'):
            # One reusable HTTP connection per worker, spread across all three nodes.
            port = next(ports)
            state.conn = HTTPConnection('127.0.0.1',port,timeout=15)
            connections.append(state.conn)
        state.conn.request('GET',path,headers={'Idempotency-Key':f'{suffix}-{i}'})
        response = state.conn.getresponse()
        data = response.read()
        assert response.status == 200,(response.status,data[:160])
        assert data == raw
        return 1000*(perf_counter()-start)

    try:
        with ThreadPoolExecutor(48) as pool:
            list(pool.map(download,range(-1200,0)))
            for r in range(5):
                before = waits()
                start = perf_counter()
                samples = sorted(pool.map(download,range(r*1200,(r+1)*1200)))
                elapsed = perf_counter()-start
                print(json.dumps(dict(round=r+1,qps=round(len(samples)/elapsed,1),
                    p50_ms=round(samples[599],2),p99_ms=round(samples[ceil(.99*len(samples))-1],2),
                    global_row_waits=waits()-before)),flush=True)
            list(pool.map(download,[42]*48))
            if baseline:
                download(6000)
            else:
                # A shared lock permits parallel reads but blocks the previous exclusive work-row update.
                with subprocess.Popen(MYSQL,stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True) as holder:
                    try:
                        holder.stdin.write(f'START TRANSACTION; SELECT id FROM works WHERE id={wid} FOR SHARE;\n')
                        holder.stdin.flush()
                        assert holder.stdout.readline().strip()==str(wid)
                        pool.submit(download,6000).result(timeout=3)
                    finally:
                        holder.stdin.write('ROLLBACK;\n')
                        holder.stdin.close()
        assert call(8767,f'/preview/{wid}')==json.loads(raw)
        expected = 1200+6000+1
        item = owner.work(wid)
        assert item['downloads']==expected
        stats = owner.api('/api/studio')
        for bucket in [stats['totals'],stats['daily'][-1]]:
            assert bucket['downloads']==expected and bucket['previews']==1
        for days in [0,1,7,30]:
            row, = rankings(owner,gameId=item['gameId'],metric='downloads',days=days)
            assert row['score']==expected
        if baseline:
            print('Legacy replay, preview and totals passed')
        else:
            check_shards(wid)
    finally:
        for connection in connections:
            connection.close()
        owner.api('/withdraw',obj)
    call(8768,path,key=f'{suffix}-42',status=404)


def check_shards(wid):
    assert sql(f'SELECT downloads FROM works WHERE id={wid}')=='0'
    assert sql(f'SELECT COUNT(*) FROM work_traffic WHERE work={wid}')=='0'
    buckets = int(sql(f'SELECT COUNT(DISTINCT bucket) FROM traffic_shards WHERE work={wid}'))
    assert 1 < buckets <= 64
    print(f'{buckets} buckets, shared-lock concurrency, retry, preview and totals passed')



if __name__=='__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--baseline',action='store_true',help='Test the old server without requiring V10 shards')
    run(parser.parse_args().baseline)
