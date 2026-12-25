"""Read-only end-to-end smoke test for the local metrics stack."""
from pathlib import Path
from urllib.request import Request, urlopen
from urllib.error import HTTPError
from urllib.parse import urlencode
import json
import sys
import time

if not __debug__: raise SystemExit("Do not use -O")
lab=sys.argv[1:] == ['lab']
ports=[8766,8767,8768] if lab else [8765]
directory=Path(__file__).resolve().parents[1]/'.local/obs'
key=(directory/'token').read_text().strip()
def get(port,path,headers=None):
    with urlopen(Request(f'http://127.0.0.1:{port}'+path,headers=headers or {}),timeout=8) as response:
        return response.read().decode()

def query(expr):
    data=json.loads(get(19090,'/api/v1/query?'+urlencode({'query':expr})))
    assert data['status']=='success',expr
    return data['data']['result']

for port in ports:
    for headers in [{},{'Authorization':'Bearer wrong'}]:
        try: get(port,'/actuator/prometheus',headers)
        except HTTPError as e: assert e.code in (401,403)
        else: raise AssertionError('metrics accessible without token')
    headers={'Authorization':'Bearer '+key}
    assert json.loads(get(port,'/actuator/health',headers))=={'status':'UP'}
    raw=get(port,'/actuator/prometheus',headers)
    for metric in ['http_server_requests_seconds_bucket','gwl_cache_body_loads_total',
                   'gwl_mysql_up','gwl_recovery_tasks','jvm_memory_used_bytes','hikaricp_connections_active']:
        assert metric in raw,metric
    assert key not in raw
    if lab: assert 'gwl_socket_sessions' in raw and 'kafka_consumer_fetch_manager_records_lag_max' in raw
for _ in range(25):
    live=query('up{job="gwl"} == 1')
    if {r['metric']['instance'] for r in live}=={f'127.0.0.1:{p}' for p in ports}: break
    time.sleep(1)
else: raise AssertionError('Prometheus targets down')
assert len(query('gwl_mysql_up == 1'))==len(ports)
assert json.loads(get(13000,'/api/datasources/uid/gwl-prom/health'))['status']=='OK'
dash=json.loads(get(13000,'/api/dashboards/uid/gwl-overview'))['dashboard']
exprs=[t['expr'] for panel in dash['panels'] for t in panel.get('targets',[])]
assert len(exprs)>=35
for expr in exprs: query(expr)
rules=json.loads(get(19090,'/api/v1/rules'))['data']['groups'][0]['rules']
assert len(rules)>=9 and all(r['health']=='ok' for r in rules),[(r['name'],r['health']) for r in rules]
print(f'OK: {len(ports)} targets, authenticated scrape, Grafana datasource, {len(exprs)} queries, {len(rules)} rules')
