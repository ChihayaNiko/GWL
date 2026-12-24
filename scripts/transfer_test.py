"""Exercise concurrent writes on three local gwl_test instances with synthetic data."""
from concurrent.futures import ThreadPoolExecutor
from http.client import HTTPConnection
import json
from secrets import token_hex

from smoke import ROOT
from v08_test import account

PORTS = (8766, 8767, 8768)


def call(port, path, cookie='', data=None, key=None, status=200):
    headers = {'Origin': f'http://127.0.0.1:{port}', 'Content-Type': 'application/json', 'Cookie': cookie}
    if key is not None:
        headers['Idempotency-Key'] = key
    conn = HTTPConnection('127.0.0.1', port, timeout=30)
    try:
        body = None if data is None else json.dumps(data, ensure_ascii=False).encode()
        conn.request('GET' if data is None else 'POST', path, body, headers)
        res = conn.getresponse()
        if path == '/api/me':
            assert res.getheader('X-GWL-Test') == '1', 'Requires gwl_test'
        raw = res.read()
        assert res.status == status, (port, path, res.status, raw[:160])
        return raw if status == 200 and path.startswith('/download/') else json.loads(raw)
    finally:
        conn.close()


def race(fn):
    with ThreadPoolExecutor(12) as pool:
        return list(pool.map(lambda i: fn(PORTS[i % len(PORTS)], i), range(24)))


def test():
    if not __debug__: raise RuntimeError("Run without -O")
    for port in PORTS:
        call(port, '/api/me')
    owner, author, _ = account('tx', token_hex(4))
    fan, _, _ = account('rx', token_hex(4))
    fan.api(f"/api/users/{author['id']}/follow", {})
    raw = (ROOT / 'example.gwl').read_text()
    form = dict(file=raw, rights='original')
    key = token_hex(16)
    call(8766, '/publish', owner.cookie, form, 'invalid key', 400)
    call(8766, '/publish', owner.cookie, form | dict(game='', tags='', note=''), key, 400)
    ids = race(lambda port, _: call(port, '/publish', owner.cookie, form, key)['id'])
    assert len(set(ids)) == 1
    wid = ids[0]
    call(8767, '/publish', owner.cookie, form | dict(rights='licensed'), key, 409)
    download = f'/download/{wid}'
    token = token_hex(16)
    assert call(8766, download + '?requestId=' + token) == raw.encode()
    versions = f'/api/works/{wid}/versions'
    update = form | dict(note='第二版', file=raw+'\n')
    key = token_hex(16)
    assert race(lambda p, _: call(p, versions, owner.cookie, update, key)) == [{'version': 2}] * 24
    call(8768, versions, owner.cookie, update | dict(note='不同'), key, 409)
    assert len(fan.api('/api/notifications')['items']) == 2
    assert call(8767, download, key=token) == raw.encode()
    call(8768, download+'?version=2', key=token, status=409)
    keys = [token_hex(16) for _ in range(6)]
    assert race(lambda p, i: call(p, download+'?version=2', key=keys[i//4])) == [update['file'].encode()]*24
    call(8766, download)
    assert owner.work(wid)['downloads'] == 8
    # Different intents on the same work must serialize into contiguous versions.
    numbers = race(lambda p, i: call(p, versions, owner.cookie, update, token_hex(16))['version'])
    assert sorted(numbers) == list(range(3, 27))
    assert len(owner.api(versions)['items']) == 26
    owner.api('/withdraw', dict(id=wid))
    call(8767, download, key=token, status=404)
    print('Three-node publish, version, notification and download races passed')


if __name__ == '__main__':
    test()
