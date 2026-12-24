package local.gwl;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.*;
import org.springframework.web.socket.*;

import java.net.URI;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DanmakuSocketsTest {
    final LiveRooms rooms = mock(LiveRooms.class);
    final ObjectMapper mapper = new ObjectMapper();
    final BlockingQueue<WebSocketMessage<?>> frames = new LinkedBlockingQueue<>();
    final WebSocketSession session = mock(WebSocketSession.class);
    DanmakuSockets sockets;

    @BeforeEach void setup() throws Exception {
        when(rooms.active("3:1")).thenReturn(true);
        when(rooms.online("3:1")).thenReturn(7L);
        when(session.getAttributes()).thenReturn(Map.of("room","3:1"));
        when(session.isOpen()).thenReturn(true);
        doAnswer(call -> frames.offer(call.getArgument(0))).when(session).sendMessage(any());
        sockets = create(60,30,512);
    }

    DanmakuSockets create(int delay,int size,int capacity) {
        var beans = new StaticListableBeanFactory(Map.of("rooms", rooms));
        return new DanmakuSockets(mapper, beans.getBeanProvider(LiveRooms.class), delay,size,capacity);
    }

    @AfterEach void shutdown() { sockets.shutdown(); }

    String next() throws Exception {
        return ((TextMessage) Objects.requireNonNull(frames.poll(2, TimeUnit.SECONDS))).getPayload();
    }

    @Test void rejectsAbsentAndForeignOriginAndUnavailableRoom() {
        var req = mock(ServerHttpRequest.class);
        var res = mock(ServerHttpResponse.class);
        var headers = new HttpHeaders();
        when(req.getHeaders()).thenReturn(headers);
        when(req.getURI()).thenReturn(URI.create("http://127.0.0.1:8888/ws/danmaku/3/1"));
        var attrs = new HashMap<String,Object>();
        assertFalse(sockets.beforeHandshake(req,res,sockets,attrs));
        headers.setOrigin("http://127.0.0.1:9999");
        assertFalse(sockets.beforeHandshake(req,res,sockets,attrs));
        headers.setOrigin("http://127.0.0.1:8888");
        assertTrue(sockets.beforeHandshake(req,res,sockets,attrs));
        assertEquals("3:1",attrs.get("room"));
        when(rooms.active("3:1")).thenReturn(false);
        assertFalse(sockets.beforeHandshake(req,res,sockets,attrs));
    }

    @Test void batchesInOrderAndKeepsDeletionSeparate() throws Exception {
        sockets.afterConnectionEstablished(session);
        assertEquals(7,mapper.readTree(next()).path("online").asInt());
        sockets.broadcast("3:2","{\"seq\":999}");
        for(int i=1;i<=31;i++) sockets.broadcast("3:1","{\"seq\":"+i+"}");
        sockets.broadcast("3:1","{\"deleted\":\"x\"}");
        var batch = mapper.readTree(next());
        assertEquals(30,batch.path("items").size());
        assertEquals(7,batch.path("online").asInt());
        assertEquals(1,batch.at("/items/0/seq").asInt());
        assertEquals(31,mapper.readTree(next()).at("/items/0/seq").asInt());
        assertEquals("x",mapper.readTree(next()).path("deleted").asText());
        sockets.broadcast("3:1","{\"refresh\":0}");
        assertEquals(0,mapper.readTree(next()).get("refresh").intValue());
        verify(rooms).online("3:1");
        sockets.handleMessage(session,new TextMessage("reject"));
        sockets.afterConnectionClosed(session,CloseStatus.NORMAL);
        verify(session).close(CloseStatus.POLICY_VIOLATION);
        verify(rooms).join("3:1");
        verify(rooms).leave("3:1");
        assertEquals(0L,sockets.metrics().get("sessions"));
    }

    @Test void slowReceiverDropsOldestAndBaselineSendsIndividualFrames() throws Exception {
        sockets = create(0,30,2);
        var release = new CountDownLatch(1);
        doAnswer(call -> {
            frames.offer(call.getArgument(0));
            release.await(3,TimeUnit.SECONDS);
            return null;
        }).when(session).sendMessage(any());
        sockets.afterConnectionEstablished(session);
        next();
        for(int i=1;i<=3;i++) sockets.broadcast("3:1","{\"seq\":"+i+"}");
        release.countDown();
        assertEquals(2,mapper.readTree(next()).at("/items/0/seq").asInt());
        assertEquals(3,mapper.readTree(next()).at("/items/0/seq").asInt());
        assertEquals(1L,sockets.metrics().get("dropped"));
    }

    @Test void pongExtendsLifetimeAndWithdrawalDisconnects() throws Exception {
        sockets.afterConnectionEstablished(session);
        next();
        long now = System.nanoTime();
        sockets.tick(now + TimeUnit.SECONDS.toNanos(20));
        assertInstanceOf(PingMessage.class,frames.poll(2,TimeUnit.SECONDS));
        sockets.handleMessage(session,new PongMessage());
        when(rooms.active("3:1")).thenReturn(false);
        sockets.tick(now + TimeUnit.SECONDS.toNanos(25));
        verify(rooms).leave("3:1");
        assertEquals(0L,sockets.metrics().get("expired"));
    }

    @Test void sendingFailureReleasesPresenceExactlyOnce() throws Exception {
        doThrow(new java.io.IOException("closed")).when(session).sendMessage(any());
        sockets.afterConnectionEstablished(session);
        org.awaitility.Awaitility.await().atMost(2,TimeUnit.SECONDS)
                .untilAsserted(() -> verify(rooms).leave("3:1"));
        sockets.afterConnectionClosed(session,CloseStatus.NORMAL);
        verify(rooms).leave("3:1");
        assertEquals(1L,sockets.metrics().get("sendErrors"));
        assertEquals(0L,sockets.metrics().get("rooms"));
    }

    @Test void twoSubscribersSharePresenceLookupAndReceiveUpdates() throws Exception {
        var second = mock(WebSocketSession.class);
        when(second.isOpen()).thenReturn(true);
        when(second.getAttributes()).thenReturn(Map.of("room","3:1"));
        sockets.afterConnectionEstablished(session);
        sockets.afterConnectionEstablished(second);
        next();
        verify(second,timeout(2000)).sendMessage(any(TextMessage.class));
        verify(rooms).online("3:1");
        when(rooms.online("3:1")).thenReturn(8L);
        sockets.tick(System.nanoTime());
        assertEquals(8, mapper.readTree(next()).path("online").asInt());
        verify(second,timeout(2000).times(2)).sendMessage(any(TextMessage.class));
        verify(rooms,times(2)).online("3:1");
        sockets.shutdown();
        verify(rooms,times(2)).leave("3:1");
    }

    @Test void idleSessionsExpire() throws Exception {
        sockets.afterConnectionEstablished(session);
        next();
        sockets.tick(System.nanoTime()+TimeUnit.MINUTES.toNanos(2));
        verify(rooms).leave("3:1");
        assertEquals(1L,sockets.metrics().get("expired"));
    }
}
