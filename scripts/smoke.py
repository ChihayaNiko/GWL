"""Run against GWL_DB=gwl_test GWL_PORT=8766 ./Start.command only.

Each run uses unique synthetic accounts and addresses only its own works and
reports. It leaves the test records for inspection, without resetting the DB.
"""
from contextlib import contextmanager
import http.client
import json
import os
from pathlib import Path
import re
import secrets
import subprocess

ROOT = Path(__file__).resolve().parents[1]
ORIGIN = 'http://127.0.0.1:8766'
AVATARS = {'🌙', '⭐', '🌊', '🌸', '🍃', '☀️'}


def request(path, cookie='', data=None, status=200, origin=ORIGIN):
    headers = {'Origin': origin, 'Content-Type': 'application/json'}
    if cookie:
        headers['Cookie'] = cookie
    body = None if data is None else json.dumps(data, ensure_ascii=False).encode()
    conn = http.client.HTTPConnection('127.0.0.1', 8766, timeout=10)
    try:
        conn.request('GET' if data is None else 'POST', path, body, headers)
        response = conn.getresponse()
        raw = response.read()
        assert response.status == status, (path, status, response.status, raw[:160])
        if status >= 400 and origin == ORIGIN:
            error = json.loads(raw)['error']
            assert isinstance(error, str) and error.strip(), path
        return raw, response.headers
    finally:
        conn.close()


def new_cookie(headers, previous='', logout=False):
    value = headers['Set-Cookie']
    assert value and 'httponly' in value.lower()
    cookie = value.split(';')[0]
    if logout and cookie == 'gwl=':
        assert 'max-age=0' in value.lower()
        return ''
    assert cookie.startswith('gwl=') and len(cookie) > 4 and cookie != previous
    return cookie


class Browser:
    def __init__(self):
        self.home, headers = request('/')
        self.cookie = new_cookie(headers)

    def api(self, path, data=None, status=200):
        body, headers = request(path, self.cookie, data, status)
        result = json.loads(body)
        if status == 200 and path in ('/api/register', '/api/login', '/api/logout', '/api/password'):
            previous = self.cookie
            self.cookie = new_cookie(headers, previous, logout=path == '/api/logout')
            assert self.api('/api/me') == result
            request('/publish', previous, {}, 401)
        return result

    def work(self, work_id):
        return next(row for row in self.api('/list')['items'] if row['id'] == work_id)


def check_assets(home):
    assets = re.findall(r'''(?:src|href)=["'](/assets/[^"']+\.(?:js|css))["']''', home.decode())
    assert {Path(asset).suffix for asset in assets} == {'.js', '.css'}, assets
    for asset in assets:
        body, headers = request(asset)
        mime = 'javascript' if asset.endswith('.js') else 'text/css'
        assert body and mime in headers['Content-Type'], asset


def check_rejections(owner, payload):
    story = json.loads(payload['file'])
    before = owner.api('/list')
    for change in ({'rights': ''}, {'author': '冒名'}, {'file': story}):
        owner.api('/publish', payload | change, 400)
    for change in (
        {'kind': 'save'}, {'kind': 'script'}, {'format': 'other'}, {'version': True},
        {'mode': 'save'}, {'cursor': -1}, {'cursor': len(story['turns'])},
        {'title': ' '}, {'turns': []}, {'attachments': []},
        {'source': story['source'] | {'image': 'x.png'}},
        {'turns': [{'speaker': '我', 'text': '你好', 'music': 'song.mp3'}]},
        {'turns': [{'speaker': '我', 'text': '<script>'}]},
    ):
        owner.api('/publish', payload | {'file': json.dumps(story | change)}, 400)
    for bad in ('{', '{"kind":"story",' + payload['file'][1:], payload['file'] + '{}',
                payload['file'] + ' ' * 1048576):
        owner.api('/publish', payload | {'file': bad}, 400)
    assert owner.api('/list') == before


def check_hidden(browser, work_id):
    for action in ('download', 'preview'):
        request(f'/{action}/{work_id}', status=404)
    assert all(row['id'] != work_id for row in browser.api('/list')['items'])


@contextmanager
def grant_test_admin(user):
    # admin.sh always uses the project-local MySQL instance. Ensure the server
    # registered this exact account there before changing any numeric ID.
    env = dict(os.environ, GWL_DB='gwl_test')
    env['PATH'] = '/opt/homebrew/opt/mysql@8.4/bin:/usr/local/opt/mysql@8.4/bin:' + env['PATH']
    uid = str(user['id'])
    assert uid.isdecimal()
    email = subprocess.check_output(
        ['mysql', f'--defaults-file={ROOT}/.local/admin.cnf', 'gwl_test', '-NBe',
         f'SELECT email FROM users WHERE id={uid}'], text=True, env=env)
    assert email.strip() == user['email'], 'Test server and admin.sh use different databases'

    def role(action):
        subprocess.run(['scripts/admin.sh', action, uid], check=True, cwd=ROOT, env=env)

    role('grant')
    try:
        yield
    finally:
        role('revoke')


def main():
    if not __debug__:
        raise SystemExit('Run without -O so that acceptance assertions are enabled.')
    body, headers = request('/api/me')
    if headers.get('X-GWL-Test') != '1':
        raise SystemExit('Refusing to write. Start GWL_DB=gwl_test GWL_PORT=8766 ./Start.command')
    assert json.loads(body) == {'user': None}
    owner, reader, guest = Browser(), Browser(), Browser()
    assert len({owner.cookie, reader.cookie, guest.cookie}) == 3
    check_assets(guest.home)
    raw = (ROOT / 'example.gwl').read_bytes()
    payload = dict(file=raw.decode(), rights='original')
    complaint = dict(reason='版权侵权', detail='测试举报')
    for path, data in [('/publish', payload), ('/star', {'id': 1}),
                       ('/withdraw', {'id': 1}), ('/report', complaint | {'id': 1})]:
        guest.api(path, data, 401)
    request('/publish', data=payload, status=401)

    suffix = secrets.token_hex(6)
    credentials = dict(email=f'author-{suffix}@example.com', password=secrets.token_hex(10))
    author = credentials | dict(nickname='作者' + suffix)
    reviewer = dict(email=f'reader-{suffix}@example.com', password=secrets.token_hex(10),
                    nickname='读者' + suffix)
    for change in [dict(email='bad'), dict(nickname=' '), dict(nickname='字' * 25),
                   dict(password='123456789'), dict(password='界' * 25)]:
        owner.api('/api/register', author | change, 400)
    user = owner.api('/api/register', author)['user']
    assert set(user) == {'id', 'email', 'nickname', 'avatar', 'role', 'bio'}
    assert type(user['id']) is int and user['id'] > 0 and user['role'] == 'USER'
    assert user['nickname'] == author['nickname'] and user['email'] == author['email']
    assert user['avatar'] in AVATARS and isinstance(user['bio'], str)
    reader.api('/api/register', reviewer | dict(email=author['email'].upper()), 409)
    reader.api('/api/register', reviewer | dict(nickname=author['nickname']), 409)
    other = reader.api('/api/register', reviewer)['user']
    assert other['email'] == reviewer['email']
    assert user['id'] != other['id'] and other['role'] == 'USER'
    owner.api('/api/reports', status=403)
    request('/publish', owner.cookie, payload, 403, 'https://invalid.example')
    check_rejections(owner, payload)

    obj = owner.api('/publish', payload)
    work_id = obj['id']
    assert owner.work(work_id)['mine']
    profile = dict(nickname='星河' + suffix, bio='这是测试简介🌙', avatar='🌊')
    for change, status in [(dict(bio='字' * 241), 400), (dict(avatar='x'), 400),
                           (dict(nickname=other['nickname']), 409)]:
        owner.api('/api/profile', profile | change, status)
    user.update(profile)
    assert owner.api('/api/profile', profile) == {'user': user}
    public = guest.api(f"/api/users/{user['id']}")['user']
    assert public == {k: v for k, v in user.items() if k != 'email'}
    row = guest.work(work_id)
    assert row['authorId'] == user['id'] and row['author'] == profile['nickname']
    assert not row['mine'] and not row['starred'] and row['rights'] == 'original'
    assert request(f'/preview/{work_id}')[0] == raw
    assert guest.work(work_id)['downloads'] == 0
    download, headers = request(f'/download/{work_id}')
    assert download == raw and '.gwl' in headers['Content-Disposition']
    reader.api('/withdraw', obj, 403)
    reader.api('/star', obj)
    row = reader.work(work_id)
    assert row['starred'] and not row['mine'] and row['downloads'] == row['likes'] == 1
    assert not owner.work(work_id)['starred']
    reader.api('/star', obj)
    assert not reader.work(work_id)['starred'] and owner.work(work_id)['likes'] == 0

    second = Browser()
    assert second.api('/api/login', credentials) == {'user': user}
    new_password = secrets.token_hex(12)
    owner.api('/api/password', dict(currentPassword=credentials['password'], newPassword='short'), 400)
    changed = dict(currentPassword=credentials['password'], newPassword=new_password)
    assert owner.api('/api/password', changed) == {'user': user}
    assert second.api('/api/me') == {'user': None}
    assert owner.api('/api/logout', {}) == {'user': None}
    owner.api('/withdraw', obj, 401)
    owner.api('/api/login', credentials, 401)
    assert owner.api('/api/login', credentials | dict(password=new_password)) == {'user': user}
    assert owner.work(work_id)['mine']

    reader.api('/report', obj | dict(reason='未知', detail='测试'), 400)
    reader.api('/report', obj | complaint)
    reader.api('/api/logout', {})
    with grant_test_admin(other):
        login = {key: reviewer[key] for key in ('email', 'password')}
        assert reader.api('/api/login', login)['user']['role'] == 'ADMIN'

        def moderate(work, action):
            reports = reader.api('/api/reports')['items']
            report = next(r for r in reports if r['work'] == work and r['status'] == 'pending')
            assert report['title'] == row['title'] and report['reason'] == complaint['reason']
            assert report['detail'] == complaint['detail']
            path = f"/api/reports/{report['id']}"
            owner.api(path, dict(action=action), 403)
            reader.api(path, dict(action='invalid'), 400)
            assert reader.api(path, dict(action=action)) == {}
            assert not any(r['id'] == report['id'] and r['status'] == 'pending'
                           for r in reader.api('/api/reports')['items'])

        moderate(work_id, 'remove')
        check_hidden(guest, work_id)
        licensed = owner.api('/publish', payload | dict(rights='licensed'))
        assert guest.work(licensed['id'])['rights'] == 'licensed'
        guest.api('/report', licensed | complaint, 401)
        reader.api('/report', licensed | complaint)
        moderate(licensed['id'], 'dismiss')
        assert request(f"/preview/{licensed['id']}")[0] == raw
        owner.api('/withdraw', licensed)
        check_hidden(guest, licensed['id'])
    reader.api('/api/reports', status=403)
    print('HTTP + MySQL checks passed')


if __name__ == '__main__':
    main()
