package local.gwl;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

/** Optional L2. Cache failures must not change authorization or traffic accounting. */
@Component
class StoryRedis {
    private final StringRedisTemplate redis;
    private final boolean enabled;
    private final String prefix;
    private final AtomicLong blockedUntil=new AtomicLong();
    private final LongAdder failures=new LongAdder();
    private static final DefaultRedisScript<Long> DELETE_IF_EQUAL=new DefaultRedisScript<>("""
        if redis.call('GET',KEYS[1]) == ARGV[1] then return redis.call('DEL',KEYS[1]) end
        return 0
        """,Long.class);

    StoryRedis(StringRedisTemplate redis,@Value("${gwl.cache.redis}") boolean enabled,
               @Value("${gwl.cache.namespace}") String prefix) {
        this.redis=redis; this.enabled=enabled; this.prefix=prefix;
    }

    boolean available() { return enabled && System.currentTimeMillis()>=blockedUntil.get(); }

    private <T> T attempt(Supplier<T> action) {
        if(!available()) return null;
        try { return action.get(); }
        catch(DataAccessException e) {
            failures.increment();
            blockedUntil.set(System.currentTimeMillis()+5000);
            return null;
        }
    }

    // Bound the number of keys even for random IDs. A collision can cost a miss, never a false 404.
    private String slot(String ref) { return prefix+"missing:"+Math.floorMod(ref.hashCode(),8192); }

    boolean missing(String ref) {
        return ref.equals(attempt(()->redis.opsForValue().get(slot(ref))));
    }

    void rememberMissing(String ref) {
        attempt(()->redis.opsForValue().setIfAbsent(slot(ref),ref,StoryCache.jitter(6,10)));
    }

    void published(String ref) {
        if(!enabled) return;
        // Always try invalidation, even during a local circuit break. Protect against a late miss.
        try { redis.opsForValue().set(slot(ref),"+",Duration.ofSeconds(12)); }
        catch(DataAccessException e) { failures.increment(); }
    }

    String get(String key) { return attempt(()->redis.opsForValue().get(prefix+key)); }

    void put(String key,String raw) {
        attempt(()->{ redis.opsForValue().set(prefix+key,raw,StoryCache.jitter(1200,1800)); return true; });
    }

    Boolean acquire(String key,String token) {
        return attempt(()->redis.opsForValue().setIfAbsent(prefix+"lock:"+key,token,Duration.ofSeconds(5)));
    }

    boolean discard(String key,String observed) {
        return Long.valueOf(1).equals(attempt(()->redis.execute(DELETE_IF_EQUAL,List.of(prefix+key),observed)));
    }

    void release(String key,String token) {
        attempt(()->redis.execute(DELETE_IF_EQUAL,List.of(prefix+"lock:"+key),token));
    }

    void metrics(Map<String,Object> values) {
        values.put("redisEnabled",enabled);
        values.put("redisCircuitOpen",enabled && !available());
        values.put("redisFailures",failures.sum());
    }
}
