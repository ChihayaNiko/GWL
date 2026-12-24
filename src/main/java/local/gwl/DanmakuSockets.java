package local.gwl;

import com.fasterxml.jackson.databind.*;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.socket.*;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.LongAdder;
import java.util.regex.Pattern;

import static java.util.concurrent.TimeUnit.*;

@Configuration(proxyBeanMethods=false)
@Profile("live")
@EnableWebSocket
class DanmakuSockets extends AbstractWebSocketHandler implements WebSocketConfigurer, HandshakeInterceptor {
    private static final Pattern PATH = Pattern.compile("/ws/danmaku/([1-9][0-9]{0,18})/([1-9][0-9]{0,9})");
    private final ObjectMapper mapper;
    private final ObjectProvider<LiveRooms> live;
    private final int batchSize, capacity;
    private final long delay;
    private final ConcurrentMap<String,Room> rooms = new ConcurrentHashMap<>();
    private final ConcurrentMap<WebSocketSession,Peer> peers = new ConcurrentHashMap<>();
    private final LongAdder sentFrames = new LongAdder(), sentItems = new LongAdder(),
            dropped = new LongAdder(), expired = new LongAdder(), sendErrors = new LongAdder();

    DanmakuSockets(ObjectMapper mapper, ObjectProvider<LiveRooms> live,
                   @Value("${gwl.ws.batch-ms:60}") int millis,
                   @Value("${gwl.ws.batch-size:30}") int size,
                   @Value("${gwl.ws.queue-size:512}") int capacity) {
        this.mapper = mapper;
        this.live = live;
        if (millis < 0 || size < 1 || capacity < 1) throw new IllegalArgumentException("Invalid gwl.ws settings");
        this.delay = MILLISECONDS.toNanos(millis);
        this.batchSize = millis == 0 ? 1 : size;
        this.capacity = capacity;
    }

    @Override public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(this,"/ws/danmaku/{id}/{version}").addInterceptors(this);
    }

    @Override public boolean beforeHandshake(ServerHttpRequest req, ServerHttpResponse res,
                                             WebSocketHandler handler, Map<String,Object> attrs) {
        var uri = req.getURI();
        var origins = req.getHeaders().get("Origin");
        if (!List.of(uri.getScheme()+"://"+uri.getRawAuthority()).equals(origins)) {
            res.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }
        var path = PATH.matcher(uri.getRawPath());
        if (path.matches()) {
            try {
                String key = Long.parseLong(path.group(1))+":"+Integer.parseInt(path.group(2));
                if (live.getObject().active(key)) {
                    attrs.put("room",key);
                    return true;
                }
            } catch (NumberFormatException ignored) { /* out of range */ }
        }
        res.setStatusCode(HttpStatus.NOT_FOUND);
        return false;
    }

    @Override public void afterHandshake(ServerHttpRequest req, ServerHttpResponse res,
                                         WebSocketHandler handler, Exception error) {}

    private static final class Room {
        final Set<Peer> members = ConcurrentHashMap.newKeySet();
        volatile long online;
        Room(long online) { this.online = online; }
    }

    @Override public void afterConnectionEstablished(WebSocketSession socket) {
        String key = (String)socket.getAttributes().get("room");
        LiveRooms service = live.getObject();
        service.join(key);
        try {
            rooms.compute(key, (k,existing) -> {
                Room room = existing == null ? new Room(service.online(k)) : existing;
                Peer peer = new Peer(socket,k,room);
                peers.put(socket,peer);
                room.members.add(peer);
                return room;
            });
        } catch (RuntimeException failure) {
            service.leave(key);
            throw failure;
        }
        Peer peer = peers.get(socket);
        if (peer != null) peer.writer.start();
        if (!socket.isOpen()) disconnect(socket,CloseStatus.NORMAL);
    }

    @Override public void afterConnectionClosed(WebSocketSession socket,CloseStatus status) {
        disconnect(socket,status);
    }

    @Override public void handleTransportError(WebSocketSession socket,Throwable error) {
        disconnect(socket,CloseStatus.SERVER_ERROR);
    }

    @Override public void handleMessage(WebSocketSession socket,WebSocketMessage<?> message) {
        Peer peer = peers.get(socket);
        if (peer == null) return;
        if (message instanceof PongMessage) peer.lastPong = System.nanoTime();
        else disconnect(socket,CloseStatus.POLICY_VIOLATION);
    }

    private void disconnect(WebSocketSession socket,CloseStatus status) {
        Peer peer = peers.remove(socket);
        if (peer == null) return;
        peer.stopped = true;
        if (peer.writer != Thread.currentThread()) peer.writer.interrupt();
        rooms.computeIfPresent(peer.key,(k,room) -> {
            room.members.remove(peer);
            return room.members.isEmpty() ? null : room;
        });
        try {
            if (socket.isOpen()) socket.close(status);
        } catch (IOException ignored) {
            // A remote close may have won the race.
        } finally {
            live.getObject().leave(peer.key);
        }
    }

    @PreDestroy void shutdown() {
        peers.keySet().forEach(s -> disconnect(s,CloseStatus.GOING_AWAY));
    }

    @Scheduled(fixedDelay=3000)
    void heartbeat() { tick(System.nanoTime()); }

    void tick(long now) {
        var service = live.getObject();
        rooms.forEach((key,room) -> {
            boolean active = service.active(key);
            long count = service.online(key);
            boolean changed = room.online != count;
            room.online = count;
            for (Peer peer : room.members) {
                if (!active) disconnect(peer.socket,CloseStatus.POLICY_VIOLATION);
                else if (now-peer.lastPong > SECONDS.toNanos(45)) {
                    expired.increment();
                    disconnect(peer.socket,CloseStatus.SESSION_NOT_RELIABLE);
                } else {
                    if (now-peer.lastPing >= SECONDS.toNanos(15)) {
                        peer.lastPing = now;
                        peer.ping = true;
                        peer.queue.offer(WAKE);
                    }
                    if (changed) peer.queue.offer(WAKE);
                }
            }
        });
    }

    void broadcast(String key,String json) {
        Room room = rooms.get(key);
        if (room == null) return;
        JsonNode item;
        try {
            item = mapper.readTree(json);
        } catch (IOException invalid) { return; }
        if (item == null || !item.isObject()) return;
        for (Peer peer : room.members) peer.enqueue(item);
    }

    Map<String,Long> metrics() {
        return Map.of("sessions",(long)peers.size(),"rooms",(long)rooms.size(),
                "sentFrames",sentFrames.sum(),"sentItems",sentItems.sum(),
                "dropped",dropped.sum(),"expired",expired.sum(),"sendErrors",sendErrors.sum());
    }

    private static final JsonNode WAKE = com.fasterxml.jackson.databind.node.MissingNode.getInstance();

    private final class Peer {
        final WebSocketSession socket;
        final String key;
        final Room room;
        final BlockingQueue<JsonNode> queue = new ArrayBlockingQueue<>(capacity);
        final Thread writer = Thread.ofVirtual().name("danmaku-writer").unstarted(this::write);
        volatile boolean stopped, ping;
        volatile long lastPong = System.nanoTime();
        long lastPing = lastPong;

        Peer(WebSocketSession socket,String key,Room room) {
            this.socket = socket;
            this.key = key;
            this.room = room;
        }

        void enqueue(JsonNode item) {
            while (!queue.offer(item)) {
                var old = queue.poll();
                if (old != null && old != WAKE) dropped.increment();
            }
        }

        void send(Object value) throws IOException {
            socket.sendMessage(new TextMessage(mapper.writeValueAsBytes(value)));
            sentFrames.increment();
        }

        void write() {
            try {
                long shown = room.online;
                send(Map.of("online",shown));
                while (!stopped) {
                    if (ping) {
                        ping = false;
                        socket.sendMessage(new PingMessage());
                    }
                    if (shown != room.online) {
                        shown = room.online;
                        send(Map.of("online",shown));
                    }
                    JsonNode item = queue.take();
                    if (item == WAKE) continue;
                    if (item.has("deleted") || item.has("refresh")) {
                        send(item);
                        continue;
                    }
                    long deadline = System.nanoTime()+delay;
                    List<JsonNode> batch = new ArrayList<>();
                    batch.add(item);
                    // Preserve moderation event order even across batch boundaries.
                    JsonNode control = null;
                    while (batch.size() < batchSize) {
                        long left = deadline-System.nanoTime();
                        if (left <= 0) break;
                        var next = queue.poll(left,NANOSECONDS);
                        if (next == null || next == WAKE) break;
                        if (next.has("deleted") || next.has("refresh")) {
                            control = next;
                            break;
                        }
                        batch.add(next);
                    }
                    shown = room.online;
                    send(Map.of("items",batch,"online",shown));
                    sentItems.add(batch.size());
                    if (control != null) send(control);
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (IOException | RuntimeException failure) {
                if (!stopped) sendErrors.increment();
            } finally {
                disconnect(socket,CloseStatus.SERVER_ERROR);
            }
        }
    }
}
