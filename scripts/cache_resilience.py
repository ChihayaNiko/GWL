"""Launch disposable Redis and a fourth gwl_test node. Requires the test cluster on 8766."""
import json
import os
import socket
import subprocess
import tempfile
import time
from contextlib import ExitStack
from concurrent.futures import ThreadPoolExecutor
from hashlib import sha256
from secrets import token_hex
from smoke import ROOT, grant_test_admin
from transfer_test import call
from v08_test import account


def free_port():
    with socket.socket() as sock:
        sock.bind(('127.0.0.1',0))
        return sock.getsockname()[1]


def stop(p):
    if p.poll() is None:
        p.terminate()
        try:
            p.wait(timeout=10)
        except subprocess.TimeoutExpired:
            p.kill()
            p.wait()


def run():
    if not __debug__:
        raise SystemExit('Run without -O')
    call(8766,'/api/me')
    owner,user,_=account('outage',token_hex(4))
    sample=json.loads((ROOT/'example.gwl').read_text())
    def create(n):
        raw=json.dumps(sample|dict(title='故障演练'+str(n)+token_hex(3)),ensure_ascii=False)
        wid=owner.api('/publish',dict(file=raw,rights='original'))['id']
        stack.callback(owner.api,'/withdraw',dict(id=wid))
        return wid,raw.encode()

    with ExitStack() as stack:
        tmp=stack.enter_context(tempfile.TemporaryDirectory())
        log=stack.enter_context(open(ROOT/'.local/cache-resilience.log','w'))
        stack.enter_context(grant_test_admin(user))
        rp=free_port()
        def cli(*args):
            return subprocess.check_output(['redis-cli','-h','127.0.0.1','-p',str(rp),'--raw',*args],
                                           stderr=subprocess.DEVNULL)
        def start():
            proc=subprocess.Popen(['redis-server','--bind','127.0.0.1','--port',str(rp),'--dir',tmp,
                                   '--save','','--appendonly','no'],stdout=log,stderr=log)
            stack.callback(stop,proc)
            for _ in range(50):
                if proc.poll() is not None:
                    raise RuntimeError('Disposable Redis failed')
                try:
                    if f'process_id:{proc.pid}\r\n'.encode() in cli('info','server'):
                        return proc
                except subprocess.CalledProcessError:
                    pass
                time.sleep(.1)
            raise RuntimeError('Redis startup timeout')
        redis=start()
        port=free_port()
        env=dict(os.environ,GWL_PORT=str(port),GWL_DB='gwl_test',GWL_CACHE_REDIS='true',
                 GWL_REDIS_PORT=str(rp),SPRING_PROFILES_ACTIVE='default')
        node=subprocess.Popen(['bash','-c','source scripts/java21.sh; source .local/env; exec java -Xmx320m -jar target/workshop-0.9.0.jar'],
                              env=env,cwd=ROOT,stdout=log,stderr=log)
        stack.callback(stop,node)
        for _ in range(100):
            if node.poll() is not None:
                raise RuntimeError('See .local/cache-resilience.log')
            try:
                call(port,'/api/me')
                break
            except OSError:
                time.sleep(.2)
        else:
            raise RuntimeError('App startup timeout')
        def metrics():
            return call(port,'/api/admin/cache',owner.cookie)
        def fetch(pair):
            wid,data=pair
            assert call(port,f'/download/{wid}')==data
        def key(pair):
            wid,data=pair
            return f'gwl_test:story:v1:body:{wid}:1:{sha256(data).hexdigest()}'
        first=create(1)
        cli('SET',key(first),'{"kind":"save"}')
        fetch(first)
        print('Repair metrics',metrics(),flush=True)
        assert metrics()['corruptEntries'] == 1
        assert cli('GET',key(first))==first[1]+b'\n'
        assert 1190<=int(cli('TTL',key(first)))<=1800
        # A dead lock holder must not block a request until lease expiry, or lose its own token.
        leased=create(5)
        lock=key(leased).replace(':body:',':lock:body:')
        cli('SET',lock,'another-node','EX','10')
        fetch(leased)
        assert cli('GET',lock)==b'another-node\n' and metrics()['leaseWaits']==1
        # Distinct cold bodies all miss at once. Exercise bounded rebuild and randomized TTLs.
        burst=[create(i) for i in range(6,30)]
        before=metrics()['bodyLoads']
        with ThreadPoolExecutor(24) as pool:
            list(pool.map(fetch,burst))
        ttl=[int(cli('TTL',key(pair))) for pair in burst]
        assert all(1190<=t<=1800 for t in ttl) and len(set(ttl))>1
        assert metrics()['bodyLoads']==before+len(burst)
        print('24 cold keys, Redis TTL range in seconds',min(ttl),max(ttl))
        stop(redis)
        fetch(first)
        assert metrics()['l1Hits']==1
        fetch(create(2))
        assert metrics()['redisCircuitOpen']
        failures=metrics()['redisFailures']
        fetch(create(3))
        assert metrics()['redisFailures']==failures
        start()
        time.sleep(5.5)
        recovered=create(4)
        fetch(recovered)
        assert cli('GET',key(recovered))==recovered[1]+b'\n'
        assert not metrics()['redisCircuitOpen']
        print('Corruption repair, TTL, L1, Redis outage, circuit break, MySQL fallback and recovery passed')


if __name__=='__main__':
    run()
