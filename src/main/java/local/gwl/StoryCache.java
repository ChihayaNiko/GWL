package local.gwl;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.benmanes.caffeine.cache.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.LongAdder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.springframework.http.HttpStatus.*;

@Service
class StoryCache {
    record Snapshot(int version,byte[] bytes,JsonNode story) {}
    private record Meta(boolean active,int version,String digest) {}
    private final StoryRedis redis;
    private final JdbcTemplate db;
    private final LongAdder metadata=new LongAdder(), negative=new LongAdder(), local=new LongAdder(),
        shared=new LongAdder(), loads=new LongAdder(), invalid=new LongAdder(), waits=new LongAdder(),
        rejected=new LongAdder();
    private final Semaphore sources=new Semaphore(4,true);
    private final Cache<String,Boolean> known=Caffeine.newBuilder().maximumSize(16384)
            .expireAfterWrite(Duration.ofMinutes(10)).build();
    private final Cache<String,Snapshot> snapshots=Caffeine.newBuilder()
            .maximumWeight(64L*1024*1024)
            .weigher((String key,Snapshot value)->1024+value.bytes().length*4+value.story().get("turns").size()*512)
            .expireAfter(Expiry.creating((key,value)->jitter(90,150))).build();

    StoryCache(JdbcTemplate db,StoryRedis redis) { this.db=db; this.redis=redis; }

    static Duration jitter(int min,int max) {
        return Duration.ofSeconds(ThreadLocalRandom.current().nextInt(min,max+1));
    }

    private static ResponseStatusException absent() { return new ResponseStatusException(NOT_FOUND,"作品版本不可用"); }

    void checkReference(long id,Integer version) {
        Story.check(version==null || version>0,"版本号无效");
        if(id<=0 || id>=1000000000000L) throw absent();
        String ref=id+":"+(version==null?0:version);
        if(known.getIfPresent(ref)==null && redis.missing(ref)) {
            negative.increment();
            throw absent();
        }
    }

    Snapshot read(long id,Integer version) {
        checkReference(id,version);
        return loadVisible(id,version);
    }

    Snapshot loadVisible(long id,Integer version) {
        String ref=id+":"+(version==null?0:version);
        // Never authorize a read using cached state. Share the work lock with other downloads.
        metadata.increment();
        var row=db.query("""
            SELECT w.active,v.version_no,LOWER(HEX(v.story_hash))
            FROM works w JOIN work_catalog c ON w.id=c.work
            LEFT JOIN work_versions v ON v.work=w.id AND v.version_no=COALESCE(?,c.current_version)
            WHERE w.id=? FOR SHARE OF w
            """,(r,n)->new Meta(r.getBoolean(1),r.getInt(2),r.getString(3)),version,id)
            .stream().findFirst().orElse(null);
        if(row==null || row.digest()==null) {
            redis.rememberMissing(ref);
            throw absent();
        }
        if(!row.active()) throw absent();
        known.put(ref,true);
        String key="body:"+id+":"+row.version()+":"+row.digest();
        var hit=snapshots.getIfPresent(key);
        if(hit!=null) { local.increment(); return hit; }
        // Atomic per key. Concurrent callers share a single successful rebuild on this node.
        return snapshots.get(key,k->fetch(k,id,row));
    }

    void published(long id,int version) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                redis.published(id+":"+version);
                if(version==1) redis.published(id+":0");
            }
        });
    }

    private Snapshot cached(String key,Meta meta) {
        String raw=redis.get(key);
        if(raw==null) return null;
        if(raw.length()>Story.LIMIT || !meta.digest().equals(Accounts.digest(raw))) {
            if(redis.discard(key,raw)) invalid.increment();
            return null;
        }
        shared.increment();
        return new Snapshot(meta.version(),raw.getBytes(UTF_8),Story.parse(raw));
    }

    private Snapshot fetch(String key,long id,Meta meta) {
        if(!redis.available()) return source(key,id,meta);
        var hit=cached(key,meta);
        if(hit!=null) return hit;
        String token=UUID.randomUUID().toString();
        Boolean acquired=redis.acquire(key,token);
        if(acquired==null) return source(key,id,meta);
        if(acquired) {
            try {
                hit=cached(key,meta);
                return hit!=null?hit:source(key,id,meta);
            } finally { redis.release(key,token); }
        }
        waits.increment();
        // Never wait for a complete lease while holding a database connection.
        for(int delay:new int[]{10,20,40,80,100}) {
            try { Thread.sleep(delay); }
            catch(InterruptedException e) { Thread.currentThread().interrupt(); throw busy(); }
            hit=cached(key,meta);
            if(hit!=null) return hit;
            if(!redis.available()) break;
        }
        return source(key,id,meta);
    }

    private ResponseStatusException busy() {
        rejected.increment();
        return new ResponseStatusException(SERVICE_UNAVAILABLE,"剧情加载繁忙，请稍后重试");
    }

    private Snapshot source(String key,long id,Meta meta) {
        try {
            if(!sources.tryAcquire(300,TimeUnit.MILLISECONDS)) throw busy();
        } catch(InterruptedException e) { Thread.currentThread().interrupt(); throw busy(); }
        try {
            loads.increment();
            byte[] bytes=db.queryForList("""
                SELECT story FROM work_versions WHERE work=? AND version_no=? AND story_hash=UNHEX(?)
                """,byte[].class,id,meta.version(),meta.digest()).stream().findFirst().orElseThrow(StoryCache::absent);
            String raw=new String(bytes,UTF_8);
            var parsed=Story.parse(raw);
            redis.put(key,raw);
            return new Snapshot(meta.version(),bytes,parsed);
        } finally { sources.release(); }
    }

    Map<String,Object> metrics() {
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("metadataReads",metadata.sum()); result.put("negativeHits",negative.sum());
        result.put("l1Hits",local.sum()); result.put("l2Hits",shared.sum());
        result.put("bodyLoads",loads.sum()); result.put("corruptEntries",invalid.sum());
        result.put("leaseWaits",waits.sum()); result.put("rejected",rejected.sum());
        result.put("localEntries",snapshots.estimatedSize());
        redis.metrics(result);
        return result;
    }
}

@RestController
class StoryCacheMetrics {
    private final StoryCache cache;
    StoryCacheMetrics(StoryCache cache) { this.cache=cache; }
    @GetMapping("/api/admin/cache")
    Map<String,Object> metrics() { return cache.metrics(); }
}
