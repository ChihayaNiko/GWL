import unittest, json, tempfile, threading, http.client
import app

class Tests(unittest.TestCase):
 def test_format(self):
    s=app.samples()[0][1]
    self.assertEqual(app.parse(json.dumps(s).encode()),s)
    for patch in [dict(version=True),dict(cursor=-1),dict(cursor=999),dict(kind='save'),dict(script='x'),dict(title=' '),dict(source={}),dict(turns=[]),dict(turns=[{'speaker':'A','text':'<script>'}]),dict(mode='x'),dict(turns=[dict(text='x',speaker='a',image='x')])]:
        with self.subTest(patch=patch), self.assertRaises(ValueError): app.parse(json.dumps(s|patch).encode())
    for raw in [b'\xff',b' '*1048577,b'{"a":1,"a":2}',b'[]',b'['*2000]:
        with self.assertRaises(ValueError): app.parse(raw)
 def test_flow(self):
    with tempfile.TemporaryDirectory() as d:
        app.DB=d+'/test.db'
        app.init()
        with app.Server(('127.0.0.1',0),app.Handler) as server:
            threading.Thread(target=server.serve_forever,daemon=True).start()
            self.addCleanup(server.shutdown)
            host,port=server.server_address
            def req(path='/',data=None,cookie='',status=200):
                c=http.client.HTTPConnection(host,port)
                c.request('GET' if data is None else 'POST',path,data,{'Cookie':cookie,'Origin':f'http://{host}:{port}','Content-Type':'application/json'})
                r=c.getresponse()
                body=r.read()
                c.close()
                self.assertEqual(r.status,status,body[:200])
                return r.getheader('Set-Cookie','').split(';')[0] if path=='/' else body
            a,b=req(),req()
            self.assertNotEqual(a,b)
            story=app.samples()[0][1]|dict(title='新世界')
            def publish(s,rights='original',status=200):
                return req('/publish',json.dumps(dict(file=json.dumps(s),author='风',rights=rights)),a,status)
            publish(story,'',400)
            publish(story|dict(kind='save'),status=400)
            i=json.loads(publish(story))['id']
            self.assertEqual(json.loads(req('/download/'+str(i))),story)
            req('/withdraw',json.dumps(dict(id=i)),b,403)
            req('/star',json.dumps(dict(id=i)),b)
            req('/report',json.dumps(dict(id=i,reason='版权侵权',detail='测试举报')),b)
            self.assertTrue(json.loads(req('/list',cookie=b))['items'][0]['starred'])
            app.resolve(1,'remove')
            req('/download/'+str(i),status=404)
