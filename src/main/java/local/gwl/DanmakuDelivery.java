package local.gwl;

import io.micrometer.core.instrument.MeterRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.*;
import org.springframework.data.redis.core.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.concurrent.*;
import static java.nio.charset.StandardCharsets.UTF_8;

record DanmakuEvent(long work,int version,Bullet bullet) {
    static DanmakuEvent parse(String room,String raw) {
        Story.check(room!=null && room.matches("[1-9][0-9]{0,18}:[1-9][0-9]{0,9}")
                && raw!=null && raw.length()<=8192,"无效的消息或房间");
        var parts=room.split(":");
        var node=Story.decode(raw);
        Story.fields(node,"id","seq","line","user","nickname","text");
        for(String name:List.of("seq","user")) {
            var field=node.get(name);
            Story.check(field.isIntegralNumber() && field.canConvertToLong() && field.longValue()>0,"编号无效");
        }
        var line=node.get("line");
        Story.check(line.isInt() && line.intValue()>=0 && line.intValue()<2000,"对白位置无效");
        String id=node.get("id").asText();
        Story.check(UUID.fromString(id).toString().equals(id) && node.get("nickname").isTextual(),"消息格式无效");
        return new DanmakuEvent(Long.parseLong(parts[0]),Integer.parseInt(parts[1]),
                new Bullet(id,node.get("seq").longValue(),line.intValue(),node.get("user").longValue(),
                        Accounts.nickname(node.get("nickname").textValue()),Story.clean(node.get("text"),80)));
    }

    static final String INSERT="""
        INSERT INTO danmaku(id,work,version_no,line_no,room_seq,user_id,nickname,body)
        VALUES(?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE id=id
        """;
    Object[] row() {
        return new Object[]{bullet.id(),work,version,bullet.line(),bullet.seq(),bullet.user(),bullet.nickname(),bullet.text()};
    }
}

record DeadLetter(String route,int partition,long offset,String room,String payload,String cause) {}

@Service
@Profile("live")
class DanmakuDelivery {
    private final JdbcTemplate db;
    private final StringRedisTemplate redis;
    private final KafkaTemplate<String,String> kafka;
    private final ObjectMapper json;
    private final LiveRooms rooms;
    private final String topic;
    private final MeterRegistry meters;

    DanmakuDelivery(JdbcTemplate db,StringRedisTemplate redis,KafkaTemplate<String,String> kafka,
                    ObjectMapper json,LiveRooms rooms,@Value("${gwl.live.topic}") String topic,MeterRegistry meters) {
        this.meters=meters;
        this.db=db; this.redis=redis; this.kafka=kafka; this.json=json; this.rooms=rooms; this.topic=topic;
    }

    @KafkaListener(topics="${gwl.live.topic}",groupId="${gwl.live.topic}.history")
    void history(List<ConsumerRecord<String,String>> batch) { accept("history",batch); }

    @KafkaListener(topics="${gwl.live.topic}",groupId="${gwl.live.topic}.broadcast")
    void broadcast(List<ConsumerRecord<String,String>> batch) { accept("broadcast",batch); }

    private record Entry(ConsumerRecord<String,String> record,DanmakuEvent event) {}

    private void accept(String route,List<ConsumerRecord<String,String>> batch) {
        var valid=new ArrayList<Entry>();
        var failed=new ArrayList<DeadLetter>();
        for(var r:batch) {
            try { valid.add(new Entry(r,DanmakuEvent.parse(r.key(),r.value()))); }
            catch(IllegalArgumentException bad) {
                // Do not propagate arbitrary or oversized input to the operational database.
                String room=r.key()!=null && r.key().matches("[0-9]{1,19}:[0-9]{1,10}")?r.key():null;
                failed.add(new DeadLetter(route,r.partition(),r.offset(),room,null,"invalid"));
            }
        }
        if(!valid.isEmpty()) deliver(route,valid,failed);
        if(!failed.isEmpty()) {
            publish(failed);
            meters.counter("gwl.dead.confirmed","route",route).increment(failed.size());
        }
        if(!batch.isEmpty()) {
            long timestamp=batch.getFirst().timestamp();
            if(timestamp>0) meters.timer("gwl.batch.age","route",route)
                .record(Math.max(0,System.currentTimeMillis()-timestamp),TimeUnit.MILLISECONDS);
        }
    }

    private void deliver(String route,List<Entry> entries,List<DeadLetter> failed) {
        for(int attempt=0;attempt<3;attempt++) {
            try {
                if(route.equals("history")) {
                    db.batchUpdate(DanmakuEvent.INSERT,entries.stream().map(e->e.event().row()).toList());
                } else {
                    redis.executePipelined((RedisCallback<Object>) conn->{
                        for(var e:entries) conn.publish(rooms.channel(e.record().key()).getBytes(UTF_8),
                                e.record().value().getBytes(UTF_8));
                        return null;
                    });
                }
                return;
            } catch(DataIntegrityViolationException badRow) {
                // Retrying a successful prefix is safe because the history primary key is immutable.
                if(entries.size()>1) {
                    int mid=entries.size()/2;
                    deliver(route,entries.subList(0,mid),failed);
                    deliver(route,entries.subList(mid,entries.size()),failed);
                    return;
                }
                fail(route,entries,failed,"constraint");
                return;
            } catch(DataAccessException failure) {
                if(attempt==2) {
                    fail(route,entries,failed,route.equals("history")?"database":"redis");
                    return;
                }
                try { Thread.sleep(attempt==0?100:400); }
                catch(InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
            }
        }
    }

    private void fail(String route,List<Entry> entries,List<DeadLetter> failed,String cause) {
        for(var e:entries) {
            var r=e.record();
            failed.add(new DeadLetter(route,r.partition(),r.offset(),r.key(),r.value(),cause));
        }
    }

    private void publish(List<DeadLetter> failed) {
        var writes=new ArrayList<CompletableFuture<?>>();
        try {
            for(var d:failed) {
                String key=d.route()+":"+d.partition()+":"+d.offset();
                writes.add(kafka.send(topic+".dead",key,json.writeValueAsString(d)));
            }
            CompletableFuture.allOf(writes.toArray(CompletableFuture[]::new)).get(12,TimeUnit.SECONDS);
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("死信写入中断",e);
        } catch(ExecutionException | TimeoutException | java.io.IOException e) {
            throw new IllegalStateException("死信未确认，保留原消费进度",e);
        }
    }
}
