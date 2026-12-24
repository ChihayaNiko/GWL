"""Run python3 scripts/v06_test.py against GWL_DB=gwl_test GWL_PORT=8766.

Only synthetic accounts and their own works receive interactions. Unique game
names isolate ranking assertions even on a reused database. Successful runs
withdraw all fixtures. Account and event records remain in the test database.
"""
from datetime import datetime, timedelta, timezone
import json
import secrets
from urllib.parse import urlencode

from smoke import Browser, ROOT, check_hidden, request


BEIJING = timezone(timedelta(hours=8))
ZERO = dict(previews=0, downloads=0, hearts=0, stars=0, comments=0)


def register(label, suffix):
    browser = Browser()
    user = browser.api('/api/register', dict(
        email=f'{label}-{suffix}@example.com', nickname=label + suffix,
        password=secrets.token_hex(16)))['user']
    return browser, user['id']


def studio(client, works, totals, followers=0, days=None, work_id=None):
    query = {}
    if days is not None:
        query['days'] = days
    if work_id is not None:
        query['workId'] = work_id
    result = client.api('/api/studio' + ('?' + urlencode(query) if query else ''))
    assert set(result) == {'totals', 'items', 'daily'}
    assert result['items'] == works, result['items']
    count = len(works) if work_id is None else 1
    assert result['totals'] == dict(totals, works=count, followers=followers), result['totals']
    today = datetime.now(BEIJING).date()
    expected = [dict(ZERO, date=(today - timedelta(days=i)).isoformat())
                for i in reversed(range(days or 7))]
    # All fixtures are new. Only today's bucket can contain their activity.
    expected[-1].update(totals)
    assert result['daily'] == expected, (query, result['daily'][-2:], expected[-2:])


def rankings(client, **params):
    path = '/api/rankings' + ('?' + urlencode(params) if params else '')
    rows = client.api(path)['items']
    assert len(rows) <= 50 and len({r['id'] for r in rows}) == len(rows)
    assert sorted(rows, key=lambda r: (r['score'], r['id']), reverse=True) == rows
    for row in rows:
        assert set(row) == {'id', 'score', 'downloads', 'hearts', 'stars', 'comments'}
        hot = row['downloads'] + 2 * row['hearts'] + 3 * row['stars'] + 2 * row['comments']
        metric = params.get('metric', 'hot')
        assert row['score'] == (hot if metric == 'hot' else row[metric])
        assert row['score'] > 0
    return rows


def recommendations(client, exclude=(), include=(), work_id=None):
    path = '/api/recommendations'
    if work_id is not None:
        path += f'?workId={work_id}'
    rows = client.api(path)['items']
    ids = {row['id'] for row in rows}
    assert len(ids) == len(rows) <= 6
    assert ids.isdisjoint(exclude) and set(include) <= ids, (path, rows, exclude, include)
    visible = {r['id'] for r in client.api('/list')['items']}
    assert ids <= visible
    for row in rows:
        assert set(row) == {'id', 'reason'} and isinstance(row['reason'], str)
        assert row['reason'].strip()
    return ids


def invalid_inputs(guest, owner):
    guest.api('/api/studio', status=401)
    for query in ('days=0', 'days=1', 'days=8', 'days=abc', 'workId=0', 'workId=-1'):
        owner.api('/api/studio?' + query, status=400)
    for query in ('days=-1', 'days=90', 'days=abc', 'metric=previews', 'gameId=0', 'gameId=-1'):
        guest.api('/api/rankings?' + query, status=400)
    for value in ('0', '-1', 'abc'):
        guest.api('/api/recommendations?workId=' + value, status=400)
    guest.api('/api/recommendations?workId=999999999999', status=404)


def main():
    if not __debug__:
        raise SystemExit('Assertions required. Run without -O.')
    body, headers = request('/api/me')
    if headers.get('X-GWL-Test') != '1' or json.loads(body) != {'user': None}:
        raise SystemExit('Refusing writes. Require GWL_DB=gwl_test GWL_PORT=8766.')

    suffix = secrets.token_hex(6)
    guest = Browser()
    owner, uid = register('creator', suffix)
    reader, _ = register('reader', suffix)
    peer, _ = register('writer', suffix)
    invalid_inputs(guest, owner)
    studio(owner, [], ZERO)
    studio(reader, [], ZERO, days=90)
    game, elsewhere, tag = '海岸' + suffix, '雪山' + suffix, '星' + suffix
    raw = (ROOT / 'example.gwl').read_bytes()
    story = json.loads(raw)
    payload = dict(file=raw.decode(), rights='original', game=game, tags=tag, note='初版')

    def publish(client, **changes):
        return client.api('/publish', payload | changes)['id']

    a = publish(owner)
    b = publish(owner)
    own = publish(reader)
    related = publish(peer, game=elsewhere)
    game_id = guest.work(a)['gameId']
    other_id = guest.work(related)['gameId']
    assert game_id != other_id
    assert not rankings(guest, gameId=game_id)
    assert recommendations(guest)
    assert recommendations(reader, exclude=[own])
    recommendations(guest, work_id=a, exclude=[a], include=[b, related])
    reader.api(f'/api/studio?workId={a}', status=404)

    revised = story | dict(title='第二封来信' + suffix, cursor=1)
    version = json.dumps(revised, ensure_ascii=False, indent=4).encode()
    update = dict(file=version.decode(), rights='licensed', note='新标题与对白起点')
    assert owner.api(f'/api/works/{a}/versions', update) == {'version': 2}
    a_item = dict(ZERO, id=a, game=game, title=revised['title'], version=2)
    b_item = dict(ZERO, id=b, game=game, title=story['title'], version=1)
    studio(owner, [b_item, a_item], ZERO)
    guest.api(f'/api/works/{a}/versions')
    for action in ('preview', 'download'):
        request(f'/{action}/{a}?version=3', status=404)
        request(f'/{action}/{a}?version=0', status=400)
    studio(owner, [b_item, a_item], ZERO)

    assert request(f'/preview/{a}?version=1')[0] == raw
    assert request(f'/preview/{a}', owner.cookie)[0] == version
    assert request(f'/preview/{a}?version=2', reader.cookie)[0] == version
    assert not rankings(guest, gameId=game_id)
    assert request(f'/download/{a}?version=1', reader.cookie)[0] == raw
    assert request(f'/download/{a}', owner.cookie)[0] == version
    for _ in range(2):
        assert request(f'/download/{b}')[0] == raw
    assert request(f'/download/{related}')[0] == raw
    assert guest.work(a)['downloads'] == 2
    assert guest.work(b)['downloads'] == 2

    follow = f'/api/users/{uid}/follow'
    reader.api(follow, {})
    recommendations(reader, exclude=[own], include=[a, b])
    like = f'/api/works/{a}/like'
    reader.api(like, {})
    recommendations(reader, exclude=[own, a], include=[b, related])
    reader.api('/star', dict(id=a))
    cid = reader.api(f'/api/works/{a}/comments', dict(text='等待下一封信。', parentId=0))['id']
    a_counts = dict(previews=3, downloads=2, hearts=1, stars=1, comments=1)
    b_counts = dict(ZERO, downloads=2)
    works = [b_item | b_counts, a_item | a_counts]
    studio(owner, works, dict(a_counts, downloads=4), followers=1)
    studio(owner, works, a_counts, followers=1, days=30, work_id=a)
    studio(owner, works, b_counts, followers=1, days=90, work_id=b)
    studio(reader, [dict(ZERO, id=own, title=story['title'], game=game, version=1)], ZERO)

    a_rank = dict(id=a, score=9, downloads=2, hearts=1, stars=1, comments=1)
    b_rank = dict(id=b, score=2, downloads=2, hearts=0, stars=0, comments=0)
    assert rankings(guest) == rankings(reader, days=7, metric='hot')
    for days in (0, 1, 7, 30):
        assert rankings(guest, days=days, gameId=game_id) == [a_rank, b_rank]
        assert rankings(guest, days=days, metric='downloads', gameId=game_id) == [
            b_rank, dict(a_rank, score=2)]
        for metric in ('hearts', 'stars', 'comments'):
            assert rankings(guest, days=days, metric=metric, gameId=game_id) == [
                dict(a_rank, score=1)]
    assert rankings(guest, gameId=other_id) == [dict(b_rank, id=related, downloads=1, score=1)]

    reader.api(like, {})
    recommendations(reader, exclude=[own, a], include=[b, related])
    assert not rankings(guest, gameId=game_id, metric='hearts')
    assert rankings(guest, gameId=game_id)[0] == dict(a_rank, hearts=0, score=7)
    reader.api('/star', dict(id=a))
    assert not rankings(guest, gameId=game_id, metric='stars')
    assert rankings(guest, gameId=game_id)[0] == dict(a_rank, hearts=0, stars=0, score=4)
    reader.api(f'/api/comments/{cid}/delete', {})
    reader.api(follow, {})
    assert not rankings(guest, gameId=game_id, metric='comments')
    for days in (0, 1):
        assert rankings(guest, gameId=game_id, days=days) == [b_rank, dict(b_rank, id=a)]
    remaining = dict(ZERO, downloads=2, previews=3)
    studio(owner, [works[0], a_item | remaining], dict(remaining, downloads=4))

    owner.api('/withdraw', dict(id=a))
    check_hidden(guest, a)
    owner.api(f'/api/studio?workId={a}', status=404)
    guest.api(f'/api/recommendations?workId={a}', status=404)
    recommendations(guest, exclude=[a])
    recommendations(guest, work_id=b, exclude=[a, b])
    for days in (0, 7):
        assert rankings(guest, days=days, gameId=game_id) == [b_rank]
    studio(owner, [works[0]], b_counts)
    owner.api('/withdraw', dict(id=b))
    studio(owner, [], ZERO)
    reader.api('/withdraw', dict(id=own))
    peer.api('/withdraw', dict(id=related))
    print('V0.6 studio, rankings and recommendations checks passed')


if __name__ == '__main__':
    main()
