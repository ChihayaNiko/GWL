package local.gwl;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.*;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.stereotype.Service;
import org.springframework.util.backoff.FixedBackOff;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.LongAdder;
import static org.springframework.http.HttpStatus.*;

record Bullet(String id,long seq,int line,long user,String nickname,String text) {}

@Configuration
@Profile("live")
class StreamConfig {
    @Bean NewTopic accepted(@Value("${gwl.live.topic}") String topic) {
        return TopicBuilder.name(topic).partitions(6).replicas(1).build();
    }
    @Bean DefaultErrorHandler retryBatch() {
        return new DefaultErrorHandler(new FixedBackOff(1000,FixedBackOff.UNLIMITED_ATTEMPTS));
    }
}

@Service
@Profile("live")
class DanmakuPipeline {
    private final JdbcTemplate db;
    private final StringRedisTemplate redis;
    private final KafkaTemplate<String,String> kafka;
    private final ObjectMapper json;
    private final LiveRooms rooms;
    private final String topic;
    private final LongAdder accepted=new LongAdder(), replayed=new LongAdder(), throttled=new LongAdder();
    DanmakuPipeline(JdbcTemplate db,StringRedisTemplate redis,KafkaTemplate<String,String> kafka,
                    ObjectMapper json,LiveRooms rooms,@Value("${gwl.live.topic}") String topic) {
        this.db=db; this.redis=redis; this.kafka=kafka; this.json=json; this.rooms=rooms; this.topic=topic;
    }
    Map<String,Long> metrics() {
        return Map.of("accepted",accepted.sum(),"replayed",replayed.sum(),"throttled",throttled.sum());
    }

    // Reserve a sequence and a short producer lease atomically. Retries reuse both id and sequence.
    private static final DefaultRedisScript<Long> RESERVE=new DefaultRedisScript<>("""
        local digest=redis.call('HGET',KEYS[1],'digest')
        if digest then
          if digest~=ARGV[1] then return -1 end
          local seq=tonumber(redis.call('HGET',KEYS[1],'seq'))
          if redis.call('HEXISTS',KEYS[1],'done')==1 then return -seq-10 end
          if redis.call('SET',KEYS[2],ARGV[2],'NX','EX',20) then return seq end
          return 0
        end
        if not redis.call('SET',KEYS[3],'1','NX','PX',500) then return -2 end
        local seq=redis.call('INCR',KEYS[4])
        redis.call('HSET',KEYS[1],'digest',ARGV[1],'seq',seq)
        redis.call('EXPIRE',KEYS[1],86400)
        redis.call('SET',KEYS[2],ARGV[2],'EX',20)
        return seq
        """,Long.class);
    private static final DefaultRedisScript<Long> FINISH=new DefaultRedisScript<>("""
        if redis.call('GET',KEYS[2])~=ARGV[1] then return 0 end
        redis.call('HSET',KEYS[1],'done',1)
        return redis.call('DEL',KEYS[2])
        """,Long.class);

    Map<String,Object> send(Identity u,long work,int version,int line,String text,String requestId) {
        String room=work+":"+version;
        String digest=Accounts.digest(room+":"+line+":"+text);
        String intent=u.id()+":"+requestId;
        String id=UUID.nameUUIDFromBytes((intent+":"+digest).getBytes(StandardCharsets.UTF_8)).toString();
        String key=topic+":request:"+intent, lease=UUID.randomUUID().toString();
        String seqKey=topic+":seq:"+room;
        var keys=List.of(key,key+":lease",topic+":cooldown:"+u.id(),seqKey);
        try {
            if(!Boolean.TRUE.equals(redis.hasKey(seqKey))) {
                Long last=db.queryForObject("SELECT COALESCE(MAX(room_seq),0) FROM danmaku WHERE work=? AND version_no=?",Long.class,work,version);
                redis.opsForValue().setIfAbsent(seqKey,Long.toString(last));
            }
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(6);
            while(System.nanoTime()<deadline) {
                long seq=Objects.requireNonNull(redis.execute(RESERVE,keys,digest,lease));
                if(seq==-1) throw new ResponseStatusException(CONFLICT,"请求标识与之前的内容不一致");
                if(seq==-2) {
                    throttled.increment();
                    throw new ResponseStatusException(TOO_MANY_REQUESTS,"请稍后再发一条");
                }
                if(seq==0) { Thread.sleep(50); continue; }
                if(seq<0) { replayed.increment(); return Map.of("id",id,"seq",-seq-10); }
                var bullet=new Bullet(id,seq,line,u.id(),u.nickname(),text);
                kafka.send(topic,room,json.writeValueAsString(bullet)).get(12,TimeUnit.SECONDS);
                redis.execute(FINISH,keys.subList(0,2),lease);
                accepted.increment();
                return Map.of("id",id,"seq",seq);
            }
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch(ExecutionException | TimeoutException | java.io.IOException | DataAccessException |
                org.apache.kafka.common.KafkaException | org.springframework.kafka.KafkaException e) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE,"弹幕服务暂不可用，请保留原请求重试",e);
        }
        throw new ResponseStatusException(SERVICE_UNAVAILABLE,"弹幕还在处理中，请稍后重试");
    }

    @KafkaListener(topics="${gwl.live.topic}",groupId="${gwl.live.topic}.history")
    void history(List<ConsumerRecord<String,String>> batch) throws java.io.IOException {
        List<Object[]> rows=new ArrayList<>();
        for(var record:batch) {
            var b=json.readValue(record.value(),Bullet.class);
            String[] room=record.key().split(":");
            rows.add(new Object[]{b.id(),Long.parseLong(room[0]),Integer.parseInt(room[1]),b.line(),
                    b.seq(),b.user(),b.nickname(),b.text()});
        }
        db.batchUpdate("""
            INSERT INTO danmaku(id,work,version_no,line_no,room_seq,user_id,nickname,body)
            VALUES(?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE id=id
            """,rows);
    }

    @KafkaListener(topics="${gwl.live.topic}",groupId="${gwl.live.topic}.broadcast")
    void broadcast(List<ConsumerRecord<String,String>> batch) {
        redis.executePipelined((RedisCallback<Object>) connection->{
            for(var record:batch) connection.publish(rooms.channel(record.key()).getBytes(StandardCharsets.UTF_8),
                    record.value().getBytes(StandardCharsets.UTF_8));
            return null;
        });
    }
    void remove(String room,String id) {
        redis.convertAndSend(rooms.channel(room),"{\"deleted\":\""+id+"\"}");
    }
}
