package local.gwl;

import io.micrometer.core.instrument.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import jakarta.annotation.*;
import java.util.*;
import java.util.concurrent.*;

// One bounded background sampler. Prometheus scrapes never borrow a DB connection.
@Component
@ConditionalOnProperty(name="GWL_MONITOR_TOKEN")
class DependencyMetrics {
    private final ScheduledExecutorService executor=Executors.newScheduledThreadPool(2,
            Thread.ofPlatform().daemon().name("gwl-sampler-",0).factory());
    private final Map<String,Double> values=new ConcurrentHashMap<>();
    private final JdbcTemplate db;
    private final StringRedisTemplate redis;
    private final String topic;
    private final boolean checkRedis;
    private static final List<String> STATES=List.of("pending","parked","invalid");

    DependencyMetrics(MeterRegistry registry,JdbcTemplate db,StringRedisTemplate redis,
                      @Value("${gwl.live.topic}") String topic,@Value("${gwl.cache.redis}") boolean cache,
                      org.springframework.core.env.Environment env) {
        this.db=db; this.redis=redis; this.topic=topic;
        checkRedis=cache || env.matchesProfiles("live");
        for(String state:STATES)
            Gauge.builder("gwl.recovery.tasks",()->values.getOrDefault(state,Double.NaN))
                .tag("state",state).register(registry);
        for(String name:List.of("mysql.up","mysql.row.waits","recovery.overdue.seconds",
                "redis.up","redis.memory.bytes","redis.clients","redis.evictions")) {
            if(!checkRedis && name.startsWith("redis")) continue;
            Gauge.builder("gwl."+name,()->values.getOrDefault(name,Double.NaN)).register(registry);
        }
    }

    @PostConstruct void start() {
        executor.scheduleWithFixedDelay(this::mysql,0,10,TimeUnit.SECONDS);
        if(checkRedis) executor.scheduleWithFixedDelay(this::redis,0,10,TimeUnit.SECONDS);
    }
    @PreDestroy void stop() { executor.shutdownNow(); }

    void mysql() {
        try {
            var stats=new HashMap<String,Double>();
            STATES.forEach(s->stats.put(s,0d));
            stats.put("recovery.overdue.seconds",0d);
            db.query("""
                SELECT state,COUNT(*),GREATEST(0,TIMESTAMPDIFF(SECOND,MIN(next_at),NOW()))
                FROM danmaku_failures WHERE source_topic=? AND state IN ('pending','parked','invalid')
                GROUP BY state
                """,rs->{
                    stats.put(rs.getString(1),rs.getDouble(2));
                    if(rs.getString(1).equals("pending")) stats.put("recovery.overdue.seconds",rs.getDouble(3));
                },topic);
            db.query("SHOW GLOBAL STATUS LIKE 'Innodb_row_lock_waits'",rs->{
                stats.put("mysql.row.waits",rs.getDouble(2));
            });
            values.putAll(stats);
            values.put("mysql.up",1d);
        } catch(RuntimeException e) { values.put("mysql.up",0d); }
    }

    void redis() {
        try {
            Properties info=redis.execute((RedisCallback<Properties>) c->c.serverCommands().info());
            values.put("redis.memory.bytes",Double.parseDouble(info.getProperty("used_memory")));
            values.put("redis.clients",Double.parseDouble(info.getProperty("connected_clients")));
            values.put("redis.evictions",Double.parseDouble(info.getProperty("evicted_keys")));
            values.put("redis.up",1d);
        } catch(RuntimeException e) { values.put("redis.up",0d); }
    }
}
