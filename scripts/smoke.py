"""Run only with the dedicated test server on 8766."""
import http.client, json, subprocess, os
from pathlib import Path
os.chdir(Path(__file__).resolve().parents[1])
os.environ['GWL_DB']='gwl_test'
def request(path, cookie='', data=None, status=200, origin='http://127.0.0.1:8766'):
    conn=http.client.HTTPConnection('127.0.0.1',8766,timeout=5)
    conn.request('GET' if data is None else 'POST',path,None if data is None else json.dumps(data),
                 {'Origin':origin,'Content-Type':'application/json','Cookie':cookie})
    response=conn.getresponse()
    body=response.read()
    conn.close()
    assert response.status==status,(path,response.status,body[:150])
    if path=='/': return response.getheader('Set-Cookie').split(';')[0]
    return body

a,b=request('/'),request('/')
assert a!=b
for name in ('ui.js','art.js','style.css'):
    assert request('/'+name)==Path('src/main/resources/static',name).read_bytes()
raw=Path('example.gwl').read_bytes()
data=dict(file=raw.decode(),author='测试🌙',rights='original')
request('/publish',a,data,403,'https://invalid.example')
request('/publish','',data,403)
request('/publish',a,data|dict(rights=''),400)
for bad in ['save','script']:
    request('/publish',a,data|dict(file=data['file'].replace('"story"',json.dumps(bad))),400)
def publish():
    return json.loads(request('/publish',a,data))
obj=publish()
i=obj['id']
assert request(f'/preview/{i}')==request(f'/download/{i}')==raw
request('/withdraw',b,obj,403)
request('/star',b,obj)
row=json.loads(request('/list',b))['items'][0]
assert row['starred'] and not row['mine'] and row['downloads']==1 and row['likes']==1
request('/star',b,obj)
assert not json.loads(request('/list',b))['items'][0]['starred']
request('/report',b,obj|dict(reason='版权侵权',detail='测试'))
reports=subprocess.check_output(['scripts/admin.sh','reports']).decode().splitlines()
rid=next(r.split()[0] for r in reports if r.split()[1]==str(i))
subprocess.run(['scripts/admin.sh','remove',rid],check=True)
request(f'/download/{i}',status=404)
obj=publish()
request('/withdraw',a,obj)
request('/preview/'+str(obj['id']),status=404)
print('HTTP + MySQL checks passed')
