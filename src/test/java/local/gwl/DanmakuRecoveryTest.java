package local.gwl;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.dao.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import com.fasterxml.jackson.databind.ObjectMapper;
import static org.mockito.Mockito.*;

class DanmakuRecoveryTest {
    private final String raw="""
        {"id":"1aad9f71-7214-4580-8182-ae113b59cc7e","seq":3,"line":0,"user":1,"nickname":"夏","text":"很好"}
        """;
    private ConsumerRecord<String,String> record(String value) {
        return new ConsumerRecord<>("test",1,5,"7:1",value);
    }
    @Test void validatesBeforeEitherSink() {
        assertEquals(7L,DanmakuEvent.parse("7:1",raw).work());
        for(String bad:List.of("not-json","{}",raw.replace(":3,",":0,"),raw.replace("很好","<script>"),
                raw.replace(":0,",":\"0\","),raw.replace("\"text\"","\"deleted\":true,\"text\"")))
            assertThrows(IllegalArgumentException.class,()->DanmakuEvent.parse("7:1",bad));
        assertThrows(IllegalArgumentException.class,()->DanmakuEvent.parse("7:1:1",raw));
        assertThrows(IllegalArgumentException.class,()->DanmakuEvent.parse(null,null));
    }

    @SuppressWarnings("unchecked")
    final KafkaTemplate<String,String> kafka=mock(KafkaTemplate.class);
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final ObjectMapper mapper=new ObjectMapper();
    final StringRedisTemplate redis=mock(StringRedisTemplate.class);
    final io.micrometer.core.instrument.MeterRegistry meters=new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
    final DanmakuDelivery delivery=new DanmakuDelivery(db,redis,kafka,mapper,mock(LiveRooms.class),"test",meters);

    @Test void failedDeadLetterPublishMustEscapeListener() {
        when(kafka.send(eq("test.dead"),anyString(),anyString()))
            .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("offline")));
        assertThrows(IllegalStateException.class,()->delivery.history(List.of(record("{"))));
        verifyNoInteractions(db);
        assertEquals(0,meters.find("gwl.dead.confirmed").counters().size());
    }

    @Test void transientDatabaseFailureRetriesBeforeDeadLettering() {
        when(db.batchUpdate(anyString(),anyList()))
            .thenThrow(new DataAccessResourceFailureException("offline")).thenReturn(new int[]{1});
        delivery.history(List.of(record(raw)));
        verify(db,times(2)).batchUpdate(anyString(),anyList());
        verifyNoInteractions(kafka);
    }

    @Test void redisFailureIsIsolatedFromHistory() {
        when(redis.executePipelined(any(org.springframework.data.redis.core.RedisCallback.class)))
            .thenThrow(new DataAccessResourceFailureException("offline"));
        when(kafka.send(eq("test.dead"),anyString(),anyString())).thenReturn(CompletableFuture.completedFuture(null));
        delivery.broadcast(List.of(record(raw)));
        assertEquals(1,meters.get("gwl.dead.confirmed").tag("route","broadcast").counter().count());
        verify(redis,times(3)).executePipelined(any(org.springframework.data.redis.core.RedisCallback.class));
        verify(kafka).send(eq("test.dead"),anyString(),contains("broadcast"));
        verifyNoInteractions(db);
    }
}
