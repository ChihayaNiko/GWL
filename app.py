import json, re, secrets, sqlite3, sys, unicodedata
from pathlib import Path
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer as Server
from http.cookies import SimpleCookie
from contextlib import closing

ROOT=Path(__file__).resolve().parent
DB=ROOT/'community.sqlite'
LIMIT=1048576

def check(ok,msg='字段或类型不符合 GWL v1'):
    if not ok: raise ValueError(msg)

def unique(pairs):
    obj=dict(pairs)
    check(len(obj)==len(pairs),'JSON 含重复字段')
    return obj

def decode(raw):
    try: return json.loads(raw.decode('utf8'),object_pairs_hook=unique)
    except (UnicodeError,json.JSONDecodeError,RecursionError): raise ValueError('请使用 UTF-8 纯 JSON，检查编码和嵌套')

def shape(o,keys):
    check(type(o)==dict and set(o)==set(keys.split()),'仅允许这些字段 '+keys)

def clean(s,n):
    check(type(s)==str and 0<len(s)<=n and s.strip(),'文字为空或过长，上限 %d 字'%n)
    check(not any(unicodedata.category(c).startswith('C') for c in s),'含控制或不可见字符')
    check(not re.search(r'[<>]|(?:data|javascript|https?|file)\s*:|[a-z0-9+/]{100}',s,re.I),'不允许标记、链接或疑似编码素材')
    return s

def parse(raw):
    check(len(raw)<=LIMIT,'文件超过 1 MiB')
    o=decode(raw)
    check(isinstance(o,dict) and o.get('kind')=='story','仅接收 story，私人 save 禁止分享')
    shape(o,'format version kind title mode source turns cursor')
    check(o['format']=='gwl' and type(o['version'])==int and o['version']==1 and o['mode'] in ('side','after'))
    clean(o['title'],80)
    shape(o['source'],'scene summary')
    clean(o['source']['scene'],160)
    clean(o['source']['summary'],500)
    turns=o['turns']
    check(type(turns)==list and 1<=len(turns)<=2000,'需 1–2000 条对白')
    for t in turns:
        shape(t,'speaker text')
        clean(t['speaker'],40)
        clean(t['text'],2000)
    check(type(o['cursor'])==int and 0<=o['cursor']<len(turns),'cursor 必须指向有效对白')
    return o

def samples():
    rows=[
    ('青野','潮汐邮局','海岸线 · 终章之后','退潮时，沙滩上出现了一间只寄往昨天的邮局。','请问，昨天的信还来得及寄吗？','只要你还记得昨天的海是什么颜色。','我写下了蓝色。信纸慢慢浮起一层浪花。'),
    ('七月白','云端放映室','旧影院 · 第二幕','屋顶的露天影院开场了，今晚的银幕是一整片云。','今天放什么？','看风把云吹成什么样子吧。','云里驶出一列火车，车窗后是十二岁的我们。'),
    ('弥生','萤火之森','林中小径 · 夏夜','沿着发光的小径，我又一次走到了那棵老树下。','你把灯藏在哪儿了？','嘘，等眼睛习惯黑暗。','树叶间亮起无数盏小灯，像一场倒着下的雨。'),
    ('青野','落日末班车','西站 · 结局之后','毕业十年后，我们又坐上了那趟没有终点的电车。','下一站叫什么？','站牌已经褪色了。','她在玻璃的雾气上写下了我们母校的名字。'),
    ('风间','雪落旧山站','北岭 · 第四幕','大雪封山的夜里，废弃的车站响起了报站声。','这里还有人等车吗？','有啊，每年初雪我都在。','候车室里多了一杯冒着热气的茶。'),
    ('七月白','花期未满','庭院 · 尾声','春天结束前，我们约好再去看一次那片花田。','还差一朵就开齐了。','那我们明天再来。','那朵花一天比一天饱满。我们见了整整一个夏天。'),
    ('风间','星海尽头的灯塔','远星湾 · 灯塔终章','约定的最后一夜，沉寂七年的灯塔再次亮起。你收到了一封来自星海彼岸的信。','如果星光也会迟到，你还会等吗？','当然。我把灯一直开着呢。','光束划过海面，远方有颗星星闪了两下。','是我们约好的暗号。','欢迎回家。')]
    return [(a,dict(format='gwl',version=1,kind='story',title=t,mode='after' if i in (0,3,5,6) else 'side',source=dict(scene=sc,summary=su),turns=[dict(speaker=['澪','我','旁白','我','澪'][j],text=x) for j,x in enumerate(lines)],cursor=0)) for i,(a,t,sc,su,*lines) in enumerate(rows)]

def dump(x): return json.dumps(x,ensure_ascii=False,indent=2).encode()

def init():
    with closing(sqlite3.connect(DB)) as db,db:
        db.executescript("""
        CREATE TABLE IF NOT EXISTS works(id INTEGER PRIMARY KEY,owner TEXT,author TEXT,rights TEXT,story BLOB,active INTEGER DEFAULT 1,downloads INTEGER DEFAULT 0);
        CREATE TABLE IF NOT EXISTS stars(user TEXT,work INTEGER,PRIMARY KEY(user,work));
        CREATE TABLE IF NOT EXISTS reports(id INTEGER PRIMARY KEY,work INTEGER,user TEXT,reason TEXT,detail TEXT,status TEXT DEFAULT 'pending');
        CREATE TABLE IF NOT EXISTS sessions(token TEXT PRIMARY KEY);
        """)
        if not db.execute('SELECT 1 FROM works').fetchone():
            for a,s in samples():
                db.execute("INSERT INTO works(owner,author,rights,story) VALUES('demo',?,'original',?)",(a,dump(parse(dump(s)))))

def resolve(i,action):
    check(action in ('remove','dismiss'))
    with closing(sqlite3.connect(DB)) as db,db:
        row=db.execute("UPDATE reports SET status=? WHERE id=? AND status='pending' RETURNING work",(action,i)).fetchone()
        check(row,'没有这条待处理举报')
        if action=='remove': db.execute('UPDATE works SET active=0 WHERE id=?',row)

class Handler(BaseHTTPRequestHandler):
    def reply(self,data,status=200,mime='application/json',headers=None):
        if type(data)!=bytes: data=dump(data)
        self.send_response(status)
        self.send_header('Content-Type',mime)
        self.send_header('Content-Length',str(len(data)))
        self.send_header('Cache-Control','no-store')
        self.send_header('X-Content-Type-Options','nosniff')
        self.send_header('Content-Security-Policy',"default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'; object-src 'none'; base-uri 'none'; form-action 'self'")
        for k,v in (headers or {}).items(): self.send_header(k,v)
        self.end_headers()
        self.wfile.write(data)

    def handle_request(self):
        host='127.0.0.1:%s'%self.server.server_port
        if self.headers.get('Host')!=host: return self.reply({},403)
        try:
            with closing(sqlite3.connect(DB)) as db,db:
                db.row_factory=sqlite3.Row
                result=self.route(db,host)
            self.reply(*result)
        except ValueError as e: self.reply({'error':str(e)},400)

    do_GET=do_POST=handle_request

    def route(self,db,host):
        p=self.path
        cookies=SimpleCookie(self.headers.get('Cookie',''))
        u=cookies['gwl'].value if 'gwl' in cookies else ''
        if not db.execute('SELECT 1 FROM sessions WHERE token=?',(u,)).fetchone(): u=''
        if self.command=='GET':
            if p=='/':
                if not u:
                    u=secrets.token_hex(32)
                    db.execute('INSERT INTO sessions VALUES(?)',(u,))
                return (ROOT/'index.html').read_bytes(),200,'text/html; charset=utf-8',{'Set-Cookie':f'gwl={u}; HttpOnly; SameSite=Strict; Path=/; Max-Age=31536000'}
            if p in ('/ui.js','/art.js','/style.css'):
                return (ROOT/p[1:]).read_bytes(),200,'text/css' if p.endswith('css') else 'text/javascript'
            if p=='/list':
                items=[]
                for r in db.execute('SELECT *, (SELECT count(*) FROM stars WHERE work=w.id) AS likes, EXISTS(SELECT 1 FROM stars WHERE work=w.id AND user=?) AS starred FROM works w WHERE active ORDER BY id DESC',(u,)):
                    s=parse(r['story'])
                    items.append(dict(id=r['id'],author=r['author'],mine=r['owner']==u,rights=r['rights'],likes=r['likes'],starred=r['starred'],downloads=r['downloads'],title=s['title'],mode=s['mode'],source=s['source'],size=len(s['turns'])))
                return {'items':items},
            m=re.fullmatch('/(download|preview)/([0-9]{1,12})',p)
            if m:
                i=int(m[2])
                row=db.execute('SELECT story FROM works WHERE id=? AND active',(i,)).fetchone()
                if row:
                    parse(row[0])
                    if m[1]=='preview': return row[0],
                    db.execute('UPDATE works SET downloads=downloads+1 WHERE id=?',(i,))
                    return row[0],200,'application/octet-stream',{'Content-Disposition':f'attachment; filename="story-{i}.gwl"'}
            return {},404
        if not u or self.headers.get('Origin')!='http://'+host or self.headers.get_content_type()!='application/json': return {},403
        n=int(self.headers.get('Content-Length','0'))
        check(0<n<=LIMIT*3,'请求大小异常')
        o=decode(self.rfile.read(n))
        db.execute('BEGIN IMMEDIATE')
        if p=='/publish':
            shape(o,'author rights file')
            check(o['rights'] in ('original','licensed'),'请确认版权')
            check(type(o['file'])==str)
            raw=o['file'].encode()
            parse(raw)
            i=db.execute('INSERT INTO works(owner,author,rights,story) VALUES(?,?,?,?)',(u,clean(o['author'],32),o['rights'],raw)).lastrowid
            return {'id':i},
        shape(o,'id reason detail' if p=='/report' else 'id')
        i=o['id']
        check(type(i)==int and 0<i<10**12)
        row=db.execute('SELECT owner FROM works WHERE id=? AND active',(i,)).fetchone()
        if not row: return {},404
        if p=='/withdraw':
            if row[0]!=u: return {},403
            db.execute('UPDATE works SET active=0 WHERE id=?',(i,))
        elif p=='/star':
            if not db.execute('DELETE FROM stars WHERE user=? AND work=?',(u,i)).rowcount:
                db.execute('INSERT INTO stars VALUES(?,?)',(u,i))
        elif p=='/report':
            check(o['reason'] in ('版权侵权','违规内容','其他'))
            db.execute('INSERT INTO reports(work,user,reason,detail) VALUES(?,?,?,?)',(i,u,o['reason'],clean(o['detail'],500)))
        else: return {},404
        return {},

if __name__=='__main__':
    init()
    if len(sys.argv)==1:
        print('http://127.0.0.1:8765',flush=True)
        Server(('127.0.0.1',8765),Handler).serve_forever()
    elif sys.argv[1]=='reports':
        with closing(sqlite3.connect(DB)) as db:
            for row in db.execute('SELECT r.id,work,author,reason,detail,status FROM reports r JOIN works w ON w.id=r.work'): print(*row)
    else: resolve(int(sys.argv[2]),sys.argv[1])
