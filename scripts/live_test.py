"""Run only with three live gwl_test instances on ports 8766 through 8768."""
from smoke import Browser, request, ROOT, grant_test_admin
import json, uuid, time, http.client, concurrent.futures

def call(port,path,cookie='',data=None,status=200):
    conn=http.client.HTTPConnection('127.0.0.1',port,timeout=15)
    try:
        conn.request('GET' if data is None else 'POST',path,None if data is None else json.dumps(data),
                     {'Origin':f'http://127.0.0.1:{port}','Cookie':cookie,'Content-Type':'application/json'})
        resp=conn.getresponse()
        raw=resp.read()
        assert resp.status==status,(path,status,resp.status,raw[:200])
        return json.loads(raw)
    finally: conn.close()

def account():
    b=Browser()
    name='dm'+uuid.uuid4().hex[:10]
    user=b.api('/api/register',dict(email=name+'@example.com',password=uuid.uuid4().hex,nickname=name))['user']
    return b,user

def test():
    if not __debug__: raise RuntimeError("Run without -O")
    for port in range(8766,8769):
        assert call(port,'/api/me').get('user') is None
        conn=http.client.HTTPConnection('127.0.0.1',port)
        conn.request('GET','/api/me')
        assert conn.getresponse().getheader('X-GWL-Test')=='1'
        conn.close()
    b,u=account()
    mod,admin=account()
    wid=b.api('/publish',dict(file=(ROOT/'example.gwl').read_text(),rights='original'))['id']
    path=f'/api/works/{wid}/danmaku'
    history=path+'?version=1&line=0'
    assert call(8767,history)==dict(enabled=True,items=[])
    payload=dict(text='这句很棒',version=1,line=0,requestId=str(uuid.uuid4()))
    call(8767,path,'',payload,401)
    call(8767,path,b.cookie,payload|dict(line=999),400)
    call(8767,path,b.cookie,payload|dict(text='<img>'),400)
    with concurrent.futures.ThreadPoolExecutor(12) as pool:
        results=list(pool.map(lambda i:call(8766+i%3,path,b.cookie,payload),range(12)))
    assert all(x==results[0] for x in results)
    call(8767,path,b.cookie,payload|dict(text='不同内容'),409)
    for _ in range(60):
        items=call(8768,history)['items']
        if items: break
        time.sleep(.1)
    assert len(items)==1 and items[0]['id']==results[0]['id']
    assert not call(8766,history[:-1]+'1')['items']
    route='/api/danmaku/'+items[0]['id']+'/'
    reason={'reason':'测试审核'}
    mod.api(route+'delete',reason,403)
    mod.api(route+'report',reason)
    with grant_test_admin(admin):
        assert any(i['id']==items[0]['id'] for i in mod.api('/api/admin/danmaku')['items'])
        mod.api(route+'mute',reason)
        call(8767,path,b.cookie,payload|dict(requestId=str(uuid.uuid4())),403)
        mod.api(route+'delete',reason)
    assert not call(8768,history)['items']
    b.api('/withdraw',{'id':wid})
    call(8768,history,status=404)
    print('Three-node danmaku idempotency, history, moderation passed')
if __name__=='__main__': test()
