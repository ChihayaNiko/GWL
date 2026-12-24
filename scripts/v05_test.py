"""V0.4/0.5 acceptance tests. Run with python3 scripts/v05_test.py.

Use GWL_DB=gwl_test GWL_PORT=8766 ./Start.command in a separate terminal.
Only random synthetic accounts and their own works are used. Rows remain in
the test DB for inspection. A successful run hides all its published works.
"""
from datetime import datetime
import json
import secrets

from smoke import Browser, ROOT, check_hidden, grant_test_admin, request


def register(label, suffix):
    client = Browser()
    user = client.api('/api/register', dict(
        email=f'{label}-{suffix}@example.com', nickname=label + suffix,
        password=secrets.token_hex(16)))['user']
    return client, user


def items(client, path):
    return client.api(path)['items']


def timestamp(row):
    return datetime.fromisoformat(row['createdAt'].replace('Z', '+00:00'))


def inbox(client):
    rows = items(client, '/api/notifications')
    assert len({r['id'] for r in rows}) == len(rows)
    dates = [timestamp(r) for r in rows]
    assert dates == sorted(dates, reverse=True)
    return rows


def expect_notice(client, actor, work, previous):
    rows = inbox(client)
    assert rows[1:] == previous, rows
    event = rows[0]
    assert event['actorId'] == actor['id'] and event['workId'] == work
    assert event['seen'] is False and event['text'].strip()
    return rows


def check_game(guest, name, expected_ids):
    games = [g for g in items(guest, '/api/games') if g['name'] == name]
    if not expected_ids:
        assert not any(g['count'] for g in games)
        return
    game, = games
    assert game['count'] == len(expected_ids) and type(game['id']) is int
    rows = [r for r in items(guest, '/list') if r['gameId'] == game['id']]
    assert {r['id'] for r in rows} == expected_ids
    assert all(r['game'] == name for r in rows)


def check_history(guest, wid, first, second):
    versions = items(guest, f'/api/works/{wid}/versions')
    assert [v['version'] for v in versions] == [2, 1]
    assert timestamp(versions[0]) >= timestamp(versions[1])
    for v, payload in zip(versions, (second, first)):
        assert v['title'] == json.loads(payload['file'])['title']
        assert v['rights'] == payload['rights'] and v['note'] == payload['note']
    before = guest.work(wid)['downloads']
    for action in ('preview', 'download'):
        path = f'/{action}/{wid}'
        for suffix, payload in [('', second), ('?version=1', first), ('?version=2', second)]:
            assert request(path + suffix)[0] == payload['file'].encode()
        request(path + '?version=0', status=400)
        request(path + '?version=3', status=404)
    assert guest.work(wid)['downloads'] == before + 3


def check_unavailable(guest, wid, count):
    check_hidden(guest, wid)
    guest.api(f'/api/works/{wid}/versions', status=404)
    guest.api(f'/api/works/{wid}/comments', status=404)
    for version in range(1, count + 1):
        for action in ('preview', 'download'):
            request(f'/{action}/{wid}?version={version}', status=404)


def check_comments(guest, owner, author, reader, fan, wid, other):
    path = f'/api/works/{wid}/comments'
    comment = dict(text='灯塔的光会照到哪里？', parentId=0)
    guest.api(path, comment, 401)
    for change in [dict(text=' '), dict(text='字' * 501), dict(parentId=-1),
                   dict(parentId='0'), dict(parentId=True), dict(userId=author['id'])]:
        reader.api(path, comment | change, 400)
    assert items(guest, path) == []
    before = inbox(owner)
    cid = reader.api(path, comment)['id']
    owner_events = expect_notice(owner, fan, wid, before)
    reply = dict(text='照到下一座岛。', parentId=cid)
    reader.api(f'/api/works/{other}/comments', reply, 400)
    prior = inbox(reader)
    rid = owner.api(path, reply)['id']
    expect_notice(reader, author, wid, prior)
    assert inbox(owner) == owner_events
    reader.api(path, reply | dict(parentId=rid), 400)
    root, child = items(guest, path)
    assert timestamp(root) <= timestamp(child)
    assert root['parentId'] is None and child['parentId'] == cid
    for row, user, text, ident in [(root, fan, comment['text'], cid),
                                   (child, author, reply['text'], rid)]:
        assert row['id'] == ident and row['text'] == text
        assert row['userId'] == user['id'] and row['nickname'] == user['nickname']
        assert row['avatar'] == user['avatar'] and 'email' not in row
    assert guest.work(wid)['commentCount'] == 2
    delete = f'/api/comments/{cid}/delete'
    guest.api(delete, {}, 401)
    owner.api(delete, {}, 403)
    assert owner.api(f'/api/comments/{rid}/delete', {}) == {}
    assert items(guest, path) == [root] and guest.work(wid)['commentCount'] == 1
    with grant_test_admin(author):
        assert owner.api(delete, {}) == {}
    assert items(guest, path) == [] and guest.work(wid)['commentCount'] == 0


def main():
    if not __debug__:
        raise SystemExit('Assertions required. Run without -O.')
    body, headers = request('/api/me')
    if headers.get('X-GWL-Test') != '1' or json.loads(body) != {'user': None}:
        raise SystemExit('Refusing writes. Require GWL_DB=gwl_test GWL_PORT=8766.')
    suffix = secrets.token_hex(6)
    guest = Browser()
    owner, author = register('author', suffix)
    reader, fan = register('reader', suffix)
    profile = f"/api/users/{author['id']}"
    follow = profile + '/follow'
    social = profile + '/social'
    for path in ('/api/following', '/api/notifications'):
        guest.api(path, status=401)
        assert items(reader, path) == []
    guest.api('/api/notifications/read', {}, 401)
    guest.api(follow, {}, 401)
    owner.api(follow, {}, 400)
    assert reader.api(follow, {}) == {}
    assert reader.api(social) == dict(following=True, followers=1, followingCount=0)
    assert guest.api(social) == dict(following=False, followers=1, followingCount=0)
    assert guest.api(f"/api/users/{fan['id']}/social")['followingCount'] == 1
    assert items(reader, '/api/following') == [{k: author[k] for k in ('id', 'nickname', 'avatar')}]
    owner_events = expect_notice(owner, fan, None, [])
    assert inbox(reader) == []

    game = '海岸' + suffix
    edit = dict(game='群岛' + suffix, tags='重逢,远行')
    raw = (ROOT / 'example.gwl').read_bytes().decode()
    first = dict(file=raw, rights='original', game=game, tags='灯塔,海风', note='初版')
    story = json.loads(raw)
    revised = story | dict(title='归航' + suffix, mode='side', cursor=1)
    second = dict(file=json.dumps(revised, ensure_ascii=False, indent=4) + '\n',
                  rights='licensed', note='改为支线，调整对白起点')
    invalid = [dict(game=' '), dict(game='字' * 61), dict(tags='字' * 17),
               dict(tags='甲,乙,丙,丁,戊,己,庚'), dict(tags=['海风'])]
    for change in invalid + [dict(note='字' * 301)]:
        owner.api('/publish', first | change, 400)
    check_game(guest, game, set())
    obj = owner.api('/publish', first)
    wid = obj['id']
    reader_events = expect_notice(reader, author, wid, [])
    assert inbox(owner) == owner_events
    check_game(guest, game, {wid})
    row = guest.work(wid)
    assert row['tags'] == ['灯塔', '海风'] and row['version'] == 1
    assert row['hearts'] == row['likes'] == row['commentCount'] == 0
    assert row['liked'] is False and row['starred'] is False

    base = f'/api/works/{wid}'
    versions = base + '/versions'
    for path, data in [(base + '/edit', edit), (versions, second)]:
        guest.api(path, data, 401)
        reader.api(path, data, 403)
        request(path, owner.cookie, data, 403, 'https://invalid.example')
    for change in invalid:
        owner.api(base + '/edit', edit | change, 400)
    for change in [dict(note=' '), dict(note='字' * 301), dict(rights='unknown'),
                   dict(file=json.dumps(story | dict(kind='save'))), dict(file='{}')]:
        owner.api(versions, second | change, 400)
    assert guest.work(wid) == row and len(items(guest, versions)) == 1
    assert owner.api(versions, second) == {'version': 2}
    reader_events = expect_notice(reader, author, wid, reader_events)
    assert owner.api(base + '/edit', edit) == {}
    check_game(guest, game, set())
    check_game(guest, edit['game'], {wid})
    current = guest.work(wid)
    assert current['tags'] == ['重逢', '远行'] and current['version'] == 2
    assert current['title'] == revised['title'] and current['mode'] == 'side'
    assert current['rights'] == 'licensed'
    check_history(guest, wid, first, second)

    like = base + '/like'
    guest.api(like, {}, 401)
    assert reader.api(like, {}) == dict(liked=True, hearts=1)
    expect_notice(owner, fan, wid, owner_events)
    assert not guest.work(wid)['liked'] and guest.work(wid)['hearts'] == 1
    reader.api('/star', obj)
    row = reader.work(wid)
    assert row['liked'] and row['starred'] and row['likes'] == row['hearts'] == 1
    assert reader.api(like, {}) == dict(liked=False, hearts=0)
    row = reader.work(wid)
    assert not row['liked'] and row['starred'] and row['likes'] == 1 and row['hearts'] == 0
    reader.api('/star', obj)
    assert guest.work(wid)['likes'] == 0

    assert reader.api('/api/notifications/read', {}) == {}
    seen = [event | dict(seen=True) for event in reader_events]
    assert inbox(reader) == seen and not any(event['seen'] for event in inbox(owner))
    assert reader.api(follow, {}) == {}
    assert not items(reader, '/api/following')
    assert reader.api(social) == dict(following=False, followers=0, followingCount=0)
    other = owner.api('/publish', first | edit | dict(note=''))
    check_game(guest, edit['game'], {wid, other['id']})
    assert inbox(reader) == seen
    check_comments(guest, owner, author, reader, fan, wid, other['id'])

    owner.api('/withdraw', obj)
    check_unavailable(guest, wid, 2)
    owner.api(versions, second, 404)
    reader.api(like, {}, 404)
    check_game(guest, edit['game'], {other['id']})
    reader.api('/report', other | dict(reason='版权侵权', detail='测试下架后不可读'))
    with grant_test_admin(author):
        report = next(r for r in items(owner, '/api/reports') if r['work'] == other['id'])
        owner.api(f"/api/reports/{report['id']}", dict(action='remove'))
    check_unavailable(guest, other['id'], 1)
    check_game(guest, edit['game'], set())
    print('V0.4 / V0.5 HTTP + MySQL checks passed')


if __name__ == '__main__':
    main()
