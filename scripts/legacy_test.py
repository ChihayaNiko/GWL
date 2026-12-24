"""Check one-time guest ownership adoption in the isolated test database."""
import os, secrets, subprocess
from smoke import ROOT, Browser, request, check_hidden

if not __debug__ or request('/api/me')[1].get('X-GWL-Test')!='1':
    raise SystemExit('Only run on the test server')
os.chdir(ROOT)
os.environ['PATH']='/opt/homebrew/opt/mysql@8.4/bin:/usr/local/opt/mysql@8.4/bin:'+os.environ['PATH']
token=secrets.token_hex(32)
def sql(query):
    return subprocess.check_output(['mysql','--defaults-file='+str(ROOT/'.local/admin.cnf'),
            'gwl_test','-NBe',query],text=True).strip()

work=int(sql(f"""
START TRANSACTION;
INSERT INTO sessions(token) VALUES('{token}');
INSERT INTO works(owner,author,rights,story)
    VALUES('{token}','旧署名','original',X'{(ROOT/"example.gwl").read_bytes().hex()}');
SET @work=LAST_INSERT_ID();
INSERT INTO work_catalog(work,game_id,current_version) SELECT @work,MIN(id),1 FROM games;
INSERT INTO work_versions(work,version_no,title,rights,story,note)
    SELECT id,1,'星海尽头的灯塔',rights,story,'初始版本' FROM works WHERE id=@work;
INSERT INTO stars(token,work) VALUES('{token}',@work);
INSERT INTO reports(work,token,reason,detail,status) VALUES(@work,'{token}','其他','旧举报','dismiss');
COMMIT;
SELECT @work;
"""))

def claim():
    browser=Browser()
    browser.cookie='gwl='+token
    suffix=secrets.token_hex(6)
    account=browser.api('/api/register',dict(nickname='旧用户'+suffix,
        email=suffix+'@example.com',password=secrets.token_hex(16)))['user']
    return browser,account

first,user=claim()
row=first.work(work)
assert row['mine'] and row['starred'] and row['authorId']==user['id']
assert sql(f"SELECT count(*) FROM sessions WHERE token='{token}'")=='0'
assert sql(f"SELECT count(*) FROM reports r JOIN users u ON u.principal=r.token WHERE work={work} AND u.id={user['id']}")=='1'
second,_=claim()
assert not second.work(work)['mine'] and not second.work(work)['starred']
second.api('/withdraw',dict(id=work),403)
first.api('/withdraw',dict(id=work))
check_hidden(second,work)
print('Legacy ownership, favorites and report migration passed')
