"""Bounded local-only end-to-end fan-out test. Requires websockets >= 15."""
import asyncio, argparse, json, uuid, time, http.client, math
from websockets.asyncio.client import connect
from live_test import account, call, ROOT

ports=(8766,8767,8768)
clock=time.perf_counter

def guard():
    if not __debug__: raise RuntimeError('Assertions must be enabled')
    for port in ports:
        conn=http.client.HTTPConnection('127.0.0.1',port,timeout=4)
        conn.request('GET','/api/me')
        assert conn.getresponse().getheader('X-GWL-Test')=='1'
        conn.close()

def percentile(a,p):
    return round(sorted(a)[math.ceil(len(a)*p)-1]*1000,2) if a else None

async def run(n,writers,rounds):
    guard()
    authors=[account()[0] for _ in range(writers)]
    owner=authors[0]
    work=owner.api('/publish',dict(file=(ROOT/'example.gwl').read_text(),rights='original'))['id']
    path=f'/api/works/{work}/danmaku'
    assert call(8767,path+'?version=1&line=0')['enabled']
    sockets=[]
    frames=duplicates=closed=0
    sent={}
    acks=[]
    latencies=[]
    complete=asyncio.Event()
    async def join(i):
        port=ports[i%3]
        ws=await connect(f'ws://127.0.0.1:{port}/ws/danmaku/{work}/1',origin=f'http://127.0.0.1:{port}',
                         proxy=None,compression=None,open_timeout=15,close_timeout=2)
        sockets.append(ws)
        assert 'online' in json.loads(await asyncio.wait_for(ws.recv(),10))
    async def receive(ws):
        nonlocal frames,duplicates,closed
        seen=set()
        try:
            async for payload in ws:
                now=clock()
                items=json.loads(payload).get('items',[])
                if items: frames+=1
                for item in items:
                    if item['id'] in seen: duplicates+=1;continue
                    seen.add(item['id'])
                    latencies.append(now-sent[item['text']])
                    if len(latencies)==n*writers*rounds:complete.set()
        finally: closed+=1
    async def send(i,r):
        data=dict(line=0,version=1,text=f'合成弹幕 {r}-{i}',requestId=str(uuid.uuid4()))
        start=sent[data['text']]=clock()
        await asyncio.to_thread(call,ports[(i+r)%3],path,authors[i].cookie,data)
        acks.append(clock()-start)
    readers=[]
    try:
        for j in range(0,n,40):await asyncio.gather(*(join(i) for i in range(j,min(j+40,n))))
        readers=[asyncio.create_task(receive(ws)) for ws in sockets]
        await asyncio.sleep(1)
        start=clock()
        for r in range(rounds):
            if r:await asyncio.sleep(.6)
            await asyncio.gather(*(send(i,r) for i in range(writers)))
        try:await asyncio.wait_for(complete.wait(),10)
        except TimeoutError:pass
        elapsed=clock()-start
        await asyncio.sleep(.4)
        print(json.dumps(dict(connections=n,accepted=len(acks),received=len(latencies),
            expected=n*len(acks),frames=frames,duplicates=duplicates,early_closes=closed,
            elapsed_s=round(elapsed,3),ack_p99_ms=percentile(acks,.99),
            p50_ms=percentile(latencies,.5),p95_ms=percentile(latencies,.95),p99_ms=percentile(latencies,.99))))
        assert complete.is_set() and not duplicates and not closed
    finally:
        await asyncio.gather(*(ws.close() for ws in sockets),return_exceptions=True)
        await asyncio.gather(*readers,return_exceptions=True)
        owner.api('/withdraw',dict(id=work))

if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('--connections',type=int,default=120)
    parser.add_argument('--writers',type=int,default=12)
    parser.add_argument('--rounds',type=int,default=3)
    args=parser.parse_args()
    if not (1<=args.connections<=1500 and 1<=args.writers<=30 and 1<=args.rounds<=10):
        parser.error('Use 1–1500 connections, 1–30 writers and 1–10 rounds')
    asyncio.run(run(args.connections,args.writers,args.rounds))
