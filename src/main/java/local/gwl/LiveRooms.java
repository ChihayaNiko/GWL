package local.gwl;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.time.Duration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.connection.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;

@Configuration
@Profile("live")
@EnableScheduling
class RoomConfig {
    @Bean(destroyMethod="shutdownNow")
    ExecutorService roomDispatcher() {
        return new ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(4096),
            Thread.ofPlatform().daemon().name("room-dispatch").factory(),new ThreadPoolExecutor.DiscardOldestPolicy());
    }
    @Bean RedisMessageListenerContainer roomContainer(RedisConnectionFactory factory,ExecutorService roomDispatcher) {
        var container=new RedisMessageListenerContainer();
        container.setConnectionFactory(factory);
        // One dispatcher preserves the order of received frames.
        container.setTaskExecutor(roomDispatcher);
        container.setSubscriptionExecutor(task -> Thread.ofVirtual().start(task));
        return container;
    }
}

@Component
@Profile("live")
class LiveRooms {
    private final RedisMessageListenerContainer container;
    private final StringRedisTemplate redis;
    private final JdbcTemplate db;
    private final String prefix;
    private final String instance=UUID.randomUUID().toString();
    private final Map<String,Integer> local=new HashMap<>();
    private final MessageListener listener;

    LiveRooms(RedisMessageListenerContainer container, StringRedisTemplate redis,JdbcTemplate db,
              ObjectProvider<DanmakuSockets> sockets,@Value("${gwl.live.topic}") String topic) {
        this.container=container;
        this.redis=redis;
        this.db=db;
        prefix=topic+":room:";
        listener=(message,pattern)->sockets.getObject().broadcast(
            new String(message.getChannel(),StandardCharsets.UTF_8).substring(prefix.length()),
            new String(message.getBody(),StandardCharsets.UTF_8));
    }
    String channel(String room) { return prefix+room; }
    boolean active(String room) {
        var parts=room.split(":");
        return db.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM works w JOIN work_versions v ON v.work=w.id
              WHERE w.id=? AND v.version_no=? AND w.active)
            """,Boolean.class,Long.parseLong(parts[0]),Integer.parseInt(parts[1]));
    }
    synchronized void join(String room) {
        if(!local.containsKey(room)) container.addMessageListener(listener,new ChannelTopic(channel(room)));
        local.merge(room,1,Integer::sum);
        dirty.add(room);
    }
    synchronized void leave(String room) {
        if(!local.containsKey(room)) return;
        if(local.merge(room,-1,Integer::sum)==0) {
            local.remove(room);
            container.removeMessageListener(listener,new ChannelTopic(channel(room)));
        }
        dirty.add(room);
    }
    private final Set<String> dirty=new HashSet<>();
    private final Map<String,Long> counts=new java.util.concurrent.ConcurrentHashMap<>();
    synchronized long online(String room) { return Math.max(local.getOrDefault(room,0),counts.getOrDefault(room,0L)); }

    // Each node renews its count. A crashed process ages out without a global scan.
    @Scheduled(fixedDelay=1500)
    void refresh() {
        Map<String,Integer> snapshot;
        synchronized(this) {
            snapshot=new HashMap<>(local);
            dirty.forEach(r->snapshot.putIfAbsent(r,0));
            dirty.clear();
        }
        snapshot.forEach((room,n)->{
            String key=channel(room)+":nodes";
            long now=System.currentTimeMillis();
            var z=redis.opsForZSet();
            z.removeRangeByScore(key,0,now-10000);
            String old=previous.remove(room);
            String member=instance+":"+n;
            if(old!=null && !old.equals(member)) z.remove(key,old);
            if(n==0) { counts.remove(room); return; }
            z.add(key,member,now);
            previous.put(room,member);
            redis.expire(key,Duration.ofSeconds(15));
            counts.put(room,z.range(key,0,-1).stream().mapToLong(v->Long.parseLong(v.substring(37))).sum());
        });
    }
    private final Map<String,String> previous=new HashMap<>();
}
