"""Build a private, relocatable Grafana/Prometheus configuration under .local."""
import json
from pathlib import Path
import sys

base = Path(__file__).resolve().parent
container = sys.argv[1] == 'docker'
out = base.parent/('.local/compose' if container else '.local/obs')
lab = sys.argv[1] == 'lab'
ports = [8766,8767,8768] if lab or container else [8765]
targets = ['127.0.0.1:'+str(p) for p in ports]
prom = out/'prom' if container else out
prom.mkdir(parents=True,exist_ok=True)
if container:
    targets = [f'app{i}:18765' for i in range(1,4)]
rules = '/etc/gwl/alerts.yml' if container else str(base/'alerts.yml')
token = '/etc/gwl/token' if container else str(out/'token')
boards = '/etc/gwl' if container else str(out/'dashboards')
datasource = 'http://prometheus:9090' if container else 'http://127.0.0.1:19090'
for name in ['dashboards','provisioning/dashboards','provisioning/datasources',
             'provisioning/plugins','provisioning/alerting','plugins','logs']:
    (out/name).mkdir(parents=True,exist_ok=True)
(prom/'prometheus.yml').write_text(f'''global:
  scrape_interval: 5s
  evaluation_interval: 5s
rule_files: [{json.dumps(rules)}]
scrape_configs:
  - job_name: gwl
    scrape_timeout: 4s
    metrics_path: /actuator/prometheus
    authorization:
      credentials_file: {json.dumps(token)}
    static_configs:
      - targets: {json.dumps(targets)}
''')
(out/'provisioning/datasources/gwl.yaml').write_text(f'''apiVersion: 1
datasources:
  - name: GWL Prometheus
    uid: gwl-prom
    type: prometheus
    access: proxy
    url: {datasource}
    isDefault: true
    editable: false
    jsonData:
      timeInterval: 5s
      httpMethod: POST
''')
(out/'provisioning/dashboards/gwl.yaml').write_text(f'''apiVersion: 1
providers:
  - name: GWL
    type: file
    disableDeletion: true
    options:
      path: {json.dumps(boards)}
''')
panels=[]
y=0
def section(name):
    global y
    panels.append(dict(type='row',title=name,collapsed=False,panels=[],gridPos=dict(x=0,y=y,w=24,h=1)))
    y+=1

def row(*charts,stat=False):
    global y
    height=4 if stat else 8
    width=24//len(charts)
    for i,(title,unit,queries) in enumerate(charts):
        targets=[dict(expr=q,legendFormat=legend,refId=chr(65+j),instant=stat,range=not stat)
                 for j,(legend,q) in enumerate(queries.items())]
        opts=dict(reduceOptions=dict(calcs=['lastNotNull']),graphMode='none',colorMode='value') if stat else dict(
            legend=dict(displayMode='list',placement='bottom',showLegend=True),tooltip=dict(mode='multi'))
        panels.append(dict(title=title,type='stat' if stat else 'timeseries',options=opts,
            gridPos=dict(x=i*width,y=y,w=width,h=height),targets=targets,
            datasource=dict(type='prometheus',uid='gwl-prom'),
            fieldConfig=dict(defaults=dict(unit=unit,min=0,noValue='—'),overrides=[])))
    y+=height

http='http_server_requests_seconds_'
exclude='uri!~"/actuator.*|/assets/.*"'
def latency(q):
    return f'histogram_quantile({q}, sum by(le)(rate({http}bucket{{{exclude}}}[1m])))'
def rates(prefix,names):
    return {label:f'sum(rate(gwl_{prefix}_{key}_total[1m]))' for label,key in names.items()}
row(('可抓取实例','short',{'UP':'sum(up{job="gwl"})'}),
    ('业务请求 / 秒','reqps',{'QPS':f'sum(rate({http}count{{{exclude}}}[1m]))'}),
    ('HTTP P99','s',{'P99':latency(.99)}),
    ('在线连接','short',{'WS':'sum(gwl_socket_sessions)'}),
    ('需人工补偿','short',{'任务':'max(gwl_recovery_tasks{state="parked"})'}),
    ('告警中','short',{'告警':'count(ALERTS{alertstate="firing"}) or vector(0)'}),stat=True)
section('01   请求与 JVM')
row(('请求耗时 · 1 分钟','s',{'P50':latency(.5),'P95':latency(.95),'P99':latency(.99)}),
    ('业务响应 / 秒','reqps',{'{{status}}':f'sum by(status)(rate({http}count{{{exclude}}}[1m]))'}),
    ('JVM 堆使用量','bytes',{'{{instance}}':'sum by(instance)(jvm_memory_used_bytes{area="heap"})'}))
row(('接口 P99 · 最慢五项','s',{'{{uri}}':f'topk(5,histogram_quantile(0.99,sum by(le,uri)(rate({http}bucket{{{exclude}}}[1m]))))'}),
    ('进程 CPU','percentunit',{'{{instance}}':'process_cpu_usage'}),
    ('数据库连接池','short',{'使用中':'sum(hikaricp_connections_active)','等待':'sum(hikaricp_connections_pending)','上限':'sum(hikaricp_connections_max)'}))
section('02   剧情读取与共享存储')
row(('正文读取 / 秒','ops',rates('cache',{'L1':'l1_hits','L2':'l2_hits','负缓存':'negative_hits','回源':'body_loads'})),
    ('缓存保护 / 秒','ops',rates('cache',{'租约等待':'lease_waits','拒绝':'rejected','Redis 失败':'redis_failures'})),
    ('MySQL 全局行锁等待 / 秒','ops',{'等待':'max(rate(gwl_mysql_row_waits[1m]))'}))
row(('依赖可用性 · 最低值','short',{'MySQL':'min(gwl_mysql_up)','Redis':'min(gwl_redis_up)'}),
    ('Redis 内存','bytes',{'使用量':'max(gwl_redis_memory_bytes)'}),
    ('Redis 缓存熔断实例','short',{'熔断':'sum(gwl_cache_redis_circuit_open)'}))
row(('读取成功 / 秒（含重试）','ops',{'{{action}}':'sum by(action)(rate(gwl_read_success_total[1m]))'}),
    ('读取排队线程','short',{'{{instance}}':'gwl_read_waiting'}),
    ('Redis 客户端','short',{'连接数':'max(gwl_redis_clients)'}))
section('03   弹幕入口、Kafka 与死信补偿')
row(('弹幕请求 / 秒','ops',rates('pipeline',{'接受':'accepted','重放':'replayed','限流':'throttled'})),
    ('Kafka 消费者最大读取积压','short',{'{{client_id}}':'max by(client_id)(kafka_consumer_fetch_manager_records_lag_max)'}),
    ('Kafka 消费批次 / 秒','ops',{'{{result}}':'sum by(result)(rate(spring_kafka_listener_seconds_count[1m]))'}))
row(('死信任务 · 共享库去重','short',{'{{state}}':'max by(state)(gwl_recovery_tasks)'}),
    ('最久逾期任务','s',{'逾期':'max(gwl_recovery_overdue_seconds)'}),
    ('Kafka 已分配分区','short',{'{{client_id}}':'sum by(client_id)(kafka_consumer_coordinator_assigned_partitions)'}))
row(('首条消息至批处理完成 · 均值','s',{'{{route}}':'sum by(route)(rate(gwl_batch_age_seconds_sum[1m])) / sum by(route)(rate(gwl_batch_age_seconds_count[1m]))'}),
    ('确认写入死信 / 秒','ops',{'{{route}}':'sum by(route)(rate(gwl_dead_confirmed_total[1m]))'}))
section('04   WebSocket 分发')
row(('连接分布','short',{'{{instance}}':'gwl_socket_sessions'}),
    ('写出 / 秒','ops',rates('socket',{'弹幕':'sent_items','帧':'sent_frames'})),
    ('连接异常 / 秒','ops',rates('socket',{'丢弃':'dropped','过期':'expired','发送失败':'send_errors'})))
for i,panel in enumerate(panels,1):
    panel['id']=i
    if panel['type']=='stat':
        if i in (1,5,6):
            colors=('red','green') if i==1 else ('green','orange' if i==5 else 'red')
            panel['fieldConfig']['defaults']['thresholds']=dict(mode='absolute',steps=[
                dict(value=None,color=colors[0]),dict(value=len(ports) if i==1 else 1,color=colors[1])])
        else:
            panel['fieldConfig']['defaults']['color']=dict(mode='fixed',fixedColor='blue')
dashboard=dict(uid='gwl-overview',title='GWL · 创意工坊运行监控',schemaVersion=39,version=1,
               time={'from':'now-15m','to':'now'},refresh='5s',panels=panels,timezone='browser')
(out/'dashboards/gwl.json').write_text(json.dumps(dashboard,ensure_ascii=False,indent=2))
