package local.gwl;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

@Service
@Profile("live")
class DanmakuRecovery {
    private final JdbcTemplate db;
    private final ObjectMapper mapper;
    private final TransactionTemplate tx;
    private final StringRedisTemplate redis;
    private final LiveRooms rooms;
    private final String topic;
    DanmakuRecovery(JdbcTemplate db,ObjectMapper mapper,TransactionTemplate tx,StringRedisTemplate redis,
                    LiveRooms rooms,@Value("${gwl.live.topic}") String topic) {
        this.db=db; this.mapper=mapper; this.tx=tx; this.redis=redis; this.rooms=rooms; this.topic=topic;
    }

    @KafkaListener(topics="${gwl.live.topic}.dead",groupId="${gwl.live.topic}.ledger")
    void store(List<ConsumerRecord<String,String>> records) {
        var rows=new ArrayList<Object[]>();
        for(var r:records) {
            DeadLetter d=decode(r);
            boolean invalid=d.cause().equals("invalid");
            rows.add(new Object[]{topic,d.route(),d.partition(),d.offset(),d.room(),d.payload(),d.cause(),
                    invalid?"invalid":"pending",invalid});
        }
        // Re-reading the dead topic must never reset a terminal or manually dismissed task.
        db.batchUpdate("""
            INSERT INTO danmaku_failures(source_topic,route,source_partition,source_offset,room,payload,cause,state,next_at)
            VALUES(?,?,?,?,?,?,?,?,IF(?,NULL,NOW(3)+INTERVAL 5 SECOND)) ON DUPLICATE KEY UPDATE id=id
            """,rows);
    }

    private DeadLetter decode(ConsumerRecord<String,String> r) {
        try {
            Story.check(r.value()!=null && r.value().length()<=65536,"死信长度无效");
            var d=mapper.readValue(r.value(),DeadLetter.class);
            Story.check(d!=null && ("history".equals(d.route()) || "broadcast".equals(d.route()))
                && d.partition()>=0 && d.offset()>=0 && (d.route()+":"+d.partition()+":"+d.offset()).equals(r.key())
                && (d.room()==null || d.room().matches("[0-9]{1,19}:[0-9]{1,10}")),"死信来源无效");
            if("invalid".equals(d.cause()) && d.payload()==null) return d;
            Story.check("constraint".equals(d.cause()) || "redis".equals(d.cause()) || "database".equals(d.cause()),
                    "死信原因无效");
            DanmakuEvent.parse(d.room(),d.payload());
            return d;
        } catch(java.io.IOException | IllegalArgumentException e) {
            // Never emit another dead letter for a malformed dead letter.
            return new DeadLetter("envelope",r.partition(),r.offset(),null,null,"invalid");
        }
    }

    record Task(long id,String route,String room,String payload,int attempts) {}

    @Scheduled(fixedDelay=1000)
    void compensate() {
        for(int i=0;i<20;i++) {
            var selected=new AtomicReference<Task>();
            try {
                if(!Boolean.TRUE.equals(tx.execute(status->processOne(selected)))) break;
            } catch(DataAccessException failure) {
                // The failed transaction has rolled back. Another node may already own this row.
                Task task=selected.get();
                if(task==null) throw failure;
                failed(task,"database");
                break;
            }
        }
    }

    private boolean processOne(AtomicReference<Task> selected) {
        var tasks=db.query("""
            SELECT id,route,room,payload,attempts FROM danmaku_failures
            WHERE state='pending' AND next_at<=NOW(3) AND source_topic=?
            ORDER BY next_at,id LIMIT 1 FOR UPDATE SKIP LOCKED
            """,(rs,n)->new Task(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getInt(5)),topic);
        if(tasks.isEmpty()) return false;
        Task task=tasks.getFirst();
        selected.set(task);
        DanmakuEvent event;
        try { event=DanmakuEvent.parse(task.room(),task.payload()); }
        catch(IllegalArgumentException invalid) {
            db.update("""
                UPDATE danmaku_failures SET state='invalid',outcome='invalid',next_at=NULL,payload=NULL WHERE id=?
                """,task.id());
            return true;
        }
        String problem=recover(task,event);
        if(problem==null) {
            db.update("""
                UPDATE danmaku_failures SET state='recovered',attempts=attempts+1,outcome=?,next_at=NULL,payload=NULL WHERE id=?
                """,task.route().equals("history")?"stored":"refreshed",task.id());
        } else failed(task,problem);
        return !"redis".equals(problem);
    }

    private void failed(Task task,String problem) {
        int attempt=task.attempts()+1;
        boolean stop=attempt>=3;
        db.update("""
            UPDATE danmaku_failures SET state=?,attempts=?,outcome=?,
              next_at=IF(?,NULL,TIMESTAMPADD(SECOND,?,NOW(3)))
            WHERE id=? AND state='pending' AND attempts=?
            """,stop?"parked":"pending",attempt,problem,stop,attempt==1?30:120,task.id(),task.attempts());
    }

    private String recover(Task task,DanmakuEvent event) {
        var b=event.bullet();
        // Do not fabricate missing authors or replay a historical event into a live room.
        var valid=db.query("""
            SELECT w.active,JSON_LENGTH(CONVERT(v.story USING utf8mb4),'$.turns'),u.banned
            FROM work_versions v JOIN works w ON w.id=v.work JOIN users u ON u.id=?
            WHERE v.work=? AND v.version_no=? FOR SHARE
            """,(r,n)->r.getBoolean(1) && r.getInt(2)>b.line() && !r.getBoolean(3),b.user(),event.work(),event.version());
        if(valid.isEmpty()) return "missing";
        if(!valid.getFirst()) return "unavailable";
        if(task.route().equals("history")) db.update(DanmakuEvent.INSERT,event.row());
        var found=db.query("""
            SELECT deleted FROM danmaku WHERE id=? AND work=? AND version_no=? AND line_no=?
            AND user_id=? AND room_seq=? AND BINARY body=BINARY ? FOR SHARE
            """,(r,n)->r.getBoolean(1),b.id(),event.work(),event.version(),b.line(),b.user(),b.seq(),b.text());
        if(found.isEmpty()) return "notStored";
        if(task.route().equals("history") || found.getFirst()) return null;
        try {
            redis.convertAndSend(rooms.channel(task.room()),"{\"refresh\":"+b.line()+"}");
            return null;
        } catch(DataAccessException unavailable) { return "redis"; }
    }
}
