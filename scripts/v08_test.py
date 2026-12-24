"""V0.7/0.8 HTTP acceptance suite for GWL_DB=gwl_test GWL_PORT=8766.

Run with python3 scripts/v08_test.py. Uses smoke's temporary admin fixture and
unique synthetic accounts. No local game connection or player request.
"""
from datetime import datetime
import json
import secrets

from smoke import Browser, ROOT, check_hidden, grant_test_admin, request


def account(label, suffix):
    browser = Browser()
    login = dict(email=f'{label}-{suffix}@example.com', password=secrets.token_hex(16))
    user = browser.api('/api/register', login | dict(nickname=label + suffix))['user']
    return browser, user, login


def rows(browser, path):
    return browser.api(path)['items']


def lookup(browser, path, ident):
    row, = [r for r in rows(browser, path) if r['id'] == ident]
    return row


def iso(row):
    return datetime.fromisoformat(row['createdAt'].replace('Z', '+00:00'))


def check_compatibility(guest, wid, version, raw, latest=False):
    path = f'/api/works/{wid}/compatibility'
    info = guest.api(path if latest else f'{path}?version={version}')
    story = json.loads(raw)
    expected = dict(id=wid, version=version, title=story['title'], format='gwl',
                    storyVersion=1, kind='story', mode=story['mode'], cursor=story['cursor'],
                    bytes=len(raw.encode()), lines=len(story['turns']), compatible=True)
    assert isinstance(info['reason'], str)
    assert {k: info[k] for k in expected} == expected, info
    assert info['compatible'] is True and 'turns' not in info


def subscriptions(guest, owner, author, reader, wid, first):
    base = f'/api/works/{wid}'
    path = base + '/subscription'
    subscribe = dict(action='subscribe')
    guest.api('/api/subscriptions', status=401)
    guest.api(path, subscribe, 401)
    owner.api(path, subscribe, 400)
    reader.api(path, dict(action='invalid'), 400)
    assert rows(reader, '/api/subscriptions') == []
    reader.api(path, dict(action='read', version=1), 409)
    reader.api(path, dict(action='unsubscribe'), 409)
    assert reader.api(path, subscribe) == {}
    reader.api(path, subscribe, 409)
    assert rows(owner, '/api/subscriptions') == []
    story = json.loads(first['file'])

    def check(version, seen, title):
        sub, = rows(reader, '/api/subscriptions')
        assert sub == dict(id=wid, version=version, seenVersion=seen, title=title,
                           updated=version > seen, active=True, author=author['nickname'],
                           game=first['game']), sub

    check(1, 1, story['title'])
    check_compatibility(guest, wid, 1, first['file'], latest=True)
    follow = f"/api/users/{author['id']}/follow"
    for version in (2, 3):
        if version == 3:
            reader.api(follow, {})
        prior = rows(reader, '/api/notifications')
        title = f'第{version}次归航'
        raw = json.dumps(story | dict(cursor=version - 1, title=title, mode='side'),
                         ensure_ascii=False, indent=version) + '\n'
        update = dict(file=raw, rights='licensed', note=title)
        assert owner.api(base + '/versions', update) == {'version': version}
        # A subscription alone and a subscription plus follow both give one event.
        notices = rows(reader, '/api/notifications')
        assert notices[1:] == prior and len(notices) == len(prior) + 1, notices
        event = notices[0]
        assert event['workId'] == wid and event['actorId'] == author['id']
        assert event['seen'] is False and event['text'].strip()
        check(version, 1, title)
        check_compatibility(guest, wid, version, raw, latest=True)
        check_compatibility(guest, wid, version, raw)
    check_compatibility(guest, wid, 1, first['file'])
    for value in ('0', '-1', 'bad'):
        guest.api(base + '/compatibility?version=' + value, status=400)
    guest.api(base + '/compatibility?version=4', status=404)
    for value in (0, 4, '2', True):
        reader.api(path, dict(action='read', version=value), 400)
    reader.api(path, dict(action='read'), 400)
    check(3, 1, title)
    for seen in (2, 3):
        assert reader.api(path, dict(action='read', version=seen)) == {}
        check(3, seen, title)
    reader.api(follow, {})
    reader.api(path, dict(action='unsubscribe'))
    assert rows(reader, '/api/subscriptions') == []
    reader.api(path, subscribe)
    check(3, 3, title)
    assert owner.work(wid)['downloads'] == 0
    assert owner.api('/api/studio')['totals']['previews'] == 0


def check_ban(admin, operator, reader, user, login, suffix):
    users = '/api/admin/users'
    path = f"{users}/{user['id']}"
    second = Browser()
    second.api('/api/login', login)
    ban = dict(action='ban', reason='测试封禁' + suffix)
    admin.api(f"{users}/{operator['id']}", ban, 403)
    reader.api(path, ban, 403)
    for bad in (dict(action='delete'), dict(reason=' '), dict(reason='字' * 301)):
        admin.api(path, ban | bad, 400)
    baseline = admin.api('/api/admin/overview')['banned']
    assert admin.api(path, ban) == {}
    admin.api(path, ban, 409)
    assert admin.api('/api/admin/overview')['banned'] == baseline + 1
    entry = lookup(admin, users, user['id'])
    assert entry['banned'] is True and entry['reason'] == ban['reason']
    assert entry['nickname'] == user['nickname'] and entry['role'] == 'USER'
    for session in (reader, second):
        assert session.api('/api/me') == {'user': None}
        session.api('/api/subscriptions', status=401)
    reader.api('/api/login', login, 403)
    unban = dict(action='unban', reason='测试解封' + suffix)
    assert admin.api(path, unban) == {}
    assert admin.api('/api/admin/overview')['banned'] == baseline
    assert lookup(admin, users, user['id'])['banned'] is False
    assert second.api('/api/me') == {'user': None}
    assert reader.api('/api/login', login)['user']['id'] == user['id']
    return [(body['reason'], body['action'], f"user:{user['id']}") for body in (ban, unban)]


def moderation(admin, guest, owner, reader, wid, suffix):
    overview = '/api/admin/overview'
    works = '/api/admin/works'
    reports = '/api/admin/reports'
    mine = '/api/my-reports'
    work = f'{works}/{wid}'
    base = f'/api/works/{wid}'
    start = admin.api(overview)
    assert set(start) == {'users', 'banned', 'active', 'removed', 'pending', 'claims'}
    assert all(type(v) is int and v >= 0 for v in start.values())
    item = lookup(admin, works, wid)
    assert item['status'] == 'active' and item['active'] is True
    assert item['rights'] == 'licensed' and item['version'] == 3
    assert item['title'] == owner.work(wid)['title'] and item['author'] == owner.work(wid)['author']
    guest.api(mine, status=401)
    assert not rows(reader, mine)
    claim = dict(id=wid, reason='版权侵权', detail='核验授权范围' + suffix)
    reader.api('/report', claim)
    reader.api('/report', dict(id=wid, reason='其他', detail='测试其他举报' + suffix))
    # A later upload must not rewrite the title or rights under review.
    update = dict(file=(ROOT / 'example.gwl').read_bytes().decode(), rights='original', note='复核期间的修订')
    assert owner.api(base + '/versions', update) == {'version': 4}
    assert not rows(owner, mine)
    queue = admin.api(overview)
    assert queue == start | dict(pending=start['pending'] + 2, claims=start['claims'] + 1)
    my = rows(reader, mine)
    assert len(my) == 2
    reasons = []
    for category, action in [('其他', 'dismiss'), ('版权侵权', 'remove')]:
        report, = [r for r in my if r['reason'] == category]
        rid = report['id']
        assert report['work'] == wid and report['status'] == 'pending'
        assert report['reporter'] and report['title'] == item['title']
        assert report['rights'] == 'licensed' and report['version'] == 3
        assert iso(report)
        if category == '版权侵权':
            assert report['detail'] == claim['detail']
        assert lookup(admin, reports, rid) == report
        assert lookup(admin, '/api/reports', rid)['status'] == 'pending'
        path = f'{reports}/{rid}'
        decision = dict(action=action, reason=category + '处理' + suffix)
        reasons.append((decision['reason'], action, f'report:{rid} work:{wid}'))
        reader.api(path, decision, 403)
        admin.api(path, decision | dict(reason=''), 400)
        admin.api(path, decision | dict(action='invalid'), 400)
        assert admin.api(path, decision) == {}
        admin.api(path, decision, 409)
        resolved = lookup(reader, mine, rid)
        assert resolved['status'] == action and resolved['decision'] == decision['reason']
        assert resolved == lookup(admin, reports, rid)
        if action == 'dismiss':
            assert guest.work(wid)['id'] == wid
            assert admin.api(overview)['claims'] == start['claims'] + 1

    assert admin.api(overview) == start | dict(active=start['active'] - 1,
                                              removed=start['removed'] + 1)
    check_hidden(guest, wid)
    assert lookup(admin, works, wid)['status'] == 'removed'
    guest.api(base + '/compatibility?version=1', status=404)
    admin.api(base + '/subscription', dict(action='subscribe'), 404)
    assert lookup(reader, '/api/subscriptions', wid)['active'] is False
    reader.api(base + '/subscription', dict(action='unsubscribe'))
    assert not rows(reader, '/api/subscriptions')
    for action, label in [('restore', '复核恢复'), ('remove', '人工下架'), ('restore', '重新恢复')]:
        reason = label + suffix
        reasons.append((reason, action, f'work:{wid}'))
        body = dict(action=action, reason=reason)
        owner.api(work, body, 403)
        admin.api(work, body | dict(reason=' '), 400)
        assert admin.api(work, body) == {}
        entry = lookup(admin, works, wid)
        assert entry['active'] is (action == 'restore')
        if action == 'restore':
            assert entry['status'] == 'active' and guest.work(wid)['version'] == 4
            assert request(f'/preview/{wid}?version=1')[0] == (ROOT / 'example.gwl').read_bytes()
        else:
            assert entry['status'] == 'removed' and entry['reason'] == reason
            check_hidden(guest, wid)
    assert admin.api(overview) == start
    owner.api('/withdraw', dict(id=wid))
    assert lookup(admin, works, wid)['status'] == 'withdrawn'
    admin.api(work, dict(action='restore', reason='禁止恢复作者撤回'), 409)
    check_hidden(guest, wid)
    return reasons


def main():
    if not __debug__:
        raise SystemExit('Run without -O to enable assertions.')
    body, headers = request('/api/me')
    if headers.get('X-GWL-Test') != '1' or json.loads(body) != {'user': None}:
        raise SystemExit('Refusing writes. Require GWL_DB=gwl_test GWL_PORT=8766.')
    suffix = secrets.token_hex(6)
    guest = Browser()
    owner, author, _ = account('creator', suffix)
    reader, user, login = account('reader', suffix)
    admin, operator, _ = account('operator', suffix)
    for endpoint in ('users', 'works', 'overview', 'reports', 'logs'):
        guest.api('/api/admin/' + endpoint, status=401)
        reader.api('/api/admin/' + endpoint, status=403)
    first = dict(file=(ROOT / 'example.gwl').read_bytes().decode(), rights='original',
                 game='灯塔' + suffix, tags='海岸', note='首次发布')
    wid = owner.api('/publish', first)['id']
    with grant_test_admin(operator):
        assert lookup(admin, '/api/admin/works', wid)['rights'] == 'original'
        subscriptions(guest, owner, author, reader, wid, first)
        reasons = check_ban(admin, operator, reader, user, login, suffix)
        reasons += moderation(admin, guest, owner, reader, wid, suffix)
        logs = rows(admin, '/api/admin/logs')
        for reason, action, target in reasons:
            event, = [r for r in logs if r['reason'] == reason]
            assert event['id'] and operator['nickname'] in event['actor']
            assert event['action'] == action and event['target'] == target
            assert iso(event)
    admin.api('/api/admin/overview', status=403)
    print('V0.7 moderation + V0.8 subscriptions and compatibility checks passed')


if __name__ == '__main__':
    main()
