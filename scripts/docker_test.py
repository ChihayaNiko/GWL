"""Read-only acceptance checks for the local GWL Compose project."""
import http.client
import json
import time
from urllib.parse import urlencode

if not __debug__:
    raise SystemExit('Run without -O')


def read(port, path, headers=None, expected=200, method='GET'):
    c = http.client.HTTPConnection('127.0.0.1', port, timeout=6)
    try:
        h = {'Host': f'localhost:{port}' if port == 18765 else f'127.0.0.1:{port}'}
        c.request(method, path, headers=h | (headers or {}))
        r = c.getresponse()
        assert r.status == expected, (port, path, r.status)
        return r.read()
    finally:
        c.close()


def verify():
    assert b'GWL' in read(18765, '/')
    assert json.loads(read(18765, '/api/me')) == {'user': None}
    read(18765, '/api/me', {'Host': 'other.test'}, 403)
    read(18765, '/api/login', {'Origin': 'https://other.test', 'Content-Type': 'application/json'}, 403, 'POST')
    read(18765, '/actuator/prometheus', expected=404)
    def query(expr):
        return json.loads(read(19091, '/api/v1/query?' + urlencode({'query': expr})))['data']['result']
    for metric in ['up{job="gwl"} == 1', 'gwl_mysql_up == 1', 'gwl_redis_up == 1', 'gwl_socket_sessions >= 0']:
        instances = {s['metric']['instance'] for s in query(metric)}
        assert instances == {f'app{i}:18765' for i in range(1,4)}, (metric,instances)
    assert json.loads(read(13001, '/api/datasources/uid/gwl-prom/health'))['status'] == 'OK'
    dash = json.loads(read(13001, '/api/dashboards/uid/gwl-overview'))['dashboard']
    assert len(dash['panels']) >= 32


if __name__ == '__main__':
    deadline = time.monotonic() + 60
    while True:
        try:
            verify()
            print('OK: gateway, host/origin checks, three app targets, MySQL, Redis, live sockets, Grafana')
            break
        except (AssertionError, OSError, http.client.HTTPException, ValueError):
            if time.monotonic() > deadline:
                raise
            time.sleep(2)
