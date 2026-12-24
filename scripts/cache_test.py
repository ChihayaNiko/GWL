"""Exercise the cache on three isolated gwl_test nodes, with synthetic stories only."""
from concurrent.futures import ThreadPoolExecutor
import json
from secrets import token_hex
from transfer_test import call, PORTS, ROOT
from smoke import grant_test_admin
from v08_test import account


def run():
    if not __debug__:
        raise SystemExit('Run without -O')
    for port in PORTS:
        call(port,'/api/me')
    owner,user,_=account('cache',token_hex(4))
    metrics='/api/admin/cache'
    call(8767,metrics,status=401)
    call(8768,metrics,owner.cookie,status=403)
    with grant_test_admin(user):
        def totals():
            nodes=[call(p,metrics,owner.cookie) for p in PORTS]
            assert all(n['redisEnabled'] for n in nodes)
            return {key:sum(n[key] for n in nodes) for key in
                    ('bodyLoads','metadataReads','negativeHits','l1Hits','l2Hits')}
        story=json.loads((ROOT/'example.gwl').read_text())
        raw=json.dumps(story|dict(title='缓存测试'+token_hex(4)),ensure_ascii=False)
        form=dict(file=raw,rights='original')
        wid=owner.api('/publish',form)['id']
        base=f'/api/works/{wid}'
        info=base+'/compatibility'
        try:
            before=totals()
            with ThreadPoolExecutor(24) as pool:
                rows=list(pool.map(lambda i:call(PORTS[i%3],info),range(48)))
            assert all(item['version']==1 and item['title']==json.loads(raw)['title'] for item in rows)
            after=totals()
            delta={k:after[k]-before[k] for k in after}
            print('48 cold reads:',delta)
            assert delta['bodyLoads']==1 and delta['l2Hits']>=2
            key=token_hex(16)
            for p in PORTS:
                assert call(p,f'/download/{wid}',key=key)==raw.encode()
                assert call(p,f'/preview/{wid}?version=1')==json.loads(raw)
            assert owner.work(wid)['downloads']==1
            warm=totals()
            assert warm['l1Hits']-after['l1Hits']>=6
            for p in PORTS:
                call(p,info+'?version=2',status=404)
            missing=totals()
            assert missing['metadataReads']-warm['metadataReads']==1
            assert missing['negativeHits']-warm['negativeHits']==2
            raw2=json.dumps(story|dict(title='新版本'+token_hex(4)),ensure_ascii=False)
            owner.api(base+'/versions',dict(file=raw2,rights='original',note='测试'))
            for p in PORTS:
                assert call(p,info+'?version=2')['title']==json.loads(raw2)['title']
                assert call(p,info)['version']==2
                assert call(p,f'/download/{wid}',key=key)==raw.encode()
            assert owner.work(wid)['downloads']==1
        finally:
            owner.api('/withdraw',dict(id=wid))
        for p in PORTS:
            call(p,info,status=404)
            call(p,f'/download/{wid}',key=key,status=404)
        print('Cross-node cold load, hot hits, negative caching, publication, replay, withdrawal passed')


if __name__=='__main__':
    run()
