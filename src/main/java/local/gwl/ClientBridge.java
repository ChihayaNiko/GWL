package local.gwl;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;
import java.net.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/works/{id}")
class ClientBridge {
    private final JdbcTemplate db;
    private static final URI PLAYER=URI.create("http://127.0.0.1:4173/api/reading");
    ClientBridge(JdbcTemplate db) { this.db=db; }

    private record Snapshot(int version,byte[] bytes,JsonNode story) {}

    private Snapshot snapshot(long id,Integer version) {
        Story.check(version==null || version>0,"版本号无效");
        return db.query("""
            SELECT v.version_no,v.story FROM work_versions v
            JOIN work_catalog c ON v.work=c.work JOIN works w ON w.id=c.work
            WHERE w.active AND w.id=? AND v.version_no=COALESCE(?,c.current_version)
            """,(r,n)->{
                byte[] raw=r.getBytes(2);
                return new Snapshot(r.getInt(1),raw,Story.parse(new String(raw,UTF_8)));
            },id,version).stream().findFirst().orElseThrow(()->new ResponseStatusException(NOT_FOUND,"作品版本不可用"));
    }

    @GetMapping("/compatibility")
    Map<String,Object> check(@PathVariable long id,@RequestParam(required=false) Integer version) {
        var data=snapshot(id,version);
        var result=new LinkedHashMap<String,Object>();
        result.put("id",id);
        result.put("version",data.version());
        result.put("storyVersion",data.story().get("version"));
        for(String key:List.of("title","format","kind","mode","cursor")) result.put(key,data.story().get(key));
        result.put("bytes",data.bytes().length);
        result.put("lines",data.story().get("turns").size());
        result.put("compatible",true);
        result.put("reason","GWL v1 分享剧情，可只读回放，无需原作。尚未连接本机客户端。");
        return result;
    }

    // In GalWithoutLimit, compatible means the ability to resume a private save.
    // A public story must instead come back as one read-only turn with identical dialogue.
    static boolean matches(JsonNode story,JsonNode reply) {
        for(String key:List.of("title","kind","mode","cursor"))
            if(!story.get(key).equals(reply.get(key))) return false;
        return reply.path("compatible").isBoolean() && !reply.get("compatible").asBoolean()
                && reply.path("turns").isArray() && reply.get("turns").size()==1
                && story.get("turns").equals(reply.at("/turns/0/lines"));
    }

    private static void verify(Snapshot data) throws IOException {
        var connection=(HttpURLConnection) PLAYER.toURL().openConnection(Proxy.NO_PROXY);
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(1500);
            connection.setReadTimeout(5000);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type","application/json");
            connection.setDoOutput(true);
            String encoded=Base64.getEncoder().encodeToString(data.bytes());
            byte[] payload=("{\"action\":\"gwl-preview\",\"file\":\""+encoded+"\"}").getBytes(UTF_8);
            connection.setFixedLengthStreamingMode(payload.length);
            try(var out=connection.getOutputStream()) { out.write(payload); }
            if(connection.getResponseCode()!=200)
                throw new ResponseStatusException(UNPROCESSABLE_ENTITY,"本机客户端未接受该剧情，请检查客户端版本");
            try(var in=connection.getInputStream()) {
                byte[] response=in.readNBytes(4*Story.LIMIT+1);
                if(response.length>4*Story.LIMIT || !matches(data.story(),Story.decode(new String(response,UTF_8))))
                    throw new ResponseStatusException(UNPROCESSABLE_ENTITY,"客户端返回的剧情与所选版本不符");
            }
        } finally { connection.disconnect(); }
    }

    @PostMapping("/client")
    Map<String,Object> play(@PathVariable long id,HttpServletRequest req) throws IOException {
        var version=Api.body(req,"version").get("version");
        Story.check(version.isInt(),"请指定作品版本");
        Snapshot data=snapshot(id,version.intValue());
        try {
            verify(data);
        } catch(IOException e) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE,"未连接到本机 GalWithoutLimit，请先启动客户端或下载后手动打开");
        } catch(IllegalArgumentException e) {
            throw new ResponseStatusException(UNPROCESSABLE_ENTITY,"客户端响应不是有效的 GWL 回放");
        }
        var story=data.story();
        return Map.of("title",story.get("title"),"version",data.version(),"cursor",story.get("cursor"),"turns",story.get("turns"));
    }
}
