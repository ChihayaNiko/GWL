package local.gwl;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.security.SecureRandom;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static local.gwl.Story.*;
import static org.springframework.http.HttpStatus.*;

@SpringBootApplication
@RestController
public class Workshop implements ApplicationRunner {
    private final JdbcTemplate db;
    private final SecureRandom random = new SecureRandom();

    public Workshop(JdbcTemplate db) { this.db=db; }
    public static void main(String[] args) { SpringApplication.run(Workshop.class,args); }

    @Override @Transactional
    public void run(ApplicationArguments args) throws IOException {
        if (db.queryForObject("SELECT COUNT(*) FROM works",Long.class)==0) {
            for (JsonNode row : decode(resource("demo.json"))) {
                String story=row.get(1).toString();
                parse(story);
                insert("demo",row.get(0).asText(),"original",story);
            }
        }
    }

    private String resource(String name) throws IOException {
        return new ClassPathResource(name).getContentAsString(UTF_8);
    }

    private String session(String token) {
        return token.matches("[0-9a-f]{64}") && db.queryForObject(
                "SELECT COUNT(*) FROM sessions WHERE token=?",Integer.class,token)==1 ? token : "";
    }

    @GetMapping(value="/",produces="text/html;charset=UTF-8")
    public String home(@CookieValue(defaultValue="") String gwl,HttpServletResponse response) throws IOException {
        String user=session(gwl);
        if (user.isEmpty()) {
            byte[] bytes=new byte[32];
            random.nextBytes(bytes);
            user=HexFormat.of().formatHex(bytes);
            db.update("INSERT INTO sessions VALUES (?)",user);
        }
        response.addHeader("Set-Cookie",ResponseCookie.from("gwl",user).httpOnly(true)
                .sameSite("Strict").path("/").maxAge(31536000).build().toString());
        return resource("static/index.html");
    }

    @GetMapping({"/ui.js","/art.js","/style.css"})
    public ResponseEntity<String> asset(HttpServletRequest req) throws IOException {
        String path=req.getServletPath();
        return ResponseEntity.ok().header("Content-Type",path.endsWith(".css")?
                "text/css;charset=UTF-8":"text/javascript;charset=UTF-8").body(resource("static"+path));
    }

    @GetMapping("/list")
    public Map<String,?> list(@CookieValue(defaultValue="") String gwl) {
        String user=session(gwl);
        var items=db.query("""
            SELECT w.*, (SELECT COUNT(*) FROM stars WHERE work=w.id) AS likes,
            EXISTS(SELECT 1 FROM stars WHERE work=w.id AND token=?) AS starred
            FROM works w WHERE active ORDER BY id DESC
            """,(rs,n)->{
            JsonNode s=parse(new String(rs.getBytes("story"),UTF_8));
            Map<String,Object> row=new LinkedHashMap<>();
            for(String key:List.of("id","author","rights","downloads","likes")) row.put(key,rs.getObject(key));
            row.put("mine",rs.getString("owner").equals(user));
            row.put("starred",rs.getBoolean("starred"));
            for(String key:List.of("title","mode","source")) row.put(key,s.get(key));
            row.put("size",s.get("turns").size());
            return row;
        },user);
        return Map.of("items",items);
    }

    @GetMapping("/{action:download|preview}/{id}")
    @Transactional
    public ResponseEntity<byte[]> read(@PathVariable String action,@PathVariable long id) {
        var rows=db.queryForList("SELECT story FROM works WHERE id=? AND active FOR UPDATE",byte[].class,id);
        if(rows.isEmpty()) throw new ResponseStatusException(NOT_FOUND);
        byte[] data=rows.get(0);
        parse(new String(data,UTF_8));
        if(action.equals("preview")) return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(data);
        db.update("UPDATE works SET downloads=downloads+1 WHERE id=?",id);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header("Content-Disposition","attachment; filename=\"story-"+id+".gwl\"").body(data);
    }

    private void insert(String owner,String author,String rights,String story) {
        db.update("INSERT INTO works(owner,author,rights,story) VALUES(?,?,?,?)",
                owner,author,rights,story.getBytes(UTF_8));
    }

    @PostMapping("/{action:publish|withdraw|star|report}")
    @Transactional
    public Map<String,?> post(@PathVariable String action,@CookieValue(defaultValue="") String gwl,
                              HttpServletRequest req) throws IOException {
        String user=session(gwl);
        if(user.isEmpty()) throw new ResponseStatusException(FORBIDDEN);
        byte[] bytes=req.getInputStream().readNBytes(3*LIMIT+1);
        check(bytes.length<=3*LIMIT,"请求过大");
        JsonNode o;
        try { o=decode(UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()); }
        catch(CharacterCodingException e) { throw new IllegalArgumentException("请使用 UTF-8"); }
        if(action.equals("publish")) {
            fields(o,"author","rights","file");
            String rights=o.get("rights").asText();
            check(Set.of("original","licensed").contains(rights),"请确认版权");
            check(o.get("file").isTextual(),"请上传剧情文本");
            String story=o.get("file").textValue();
            parse(story);
            insert(user,clean(o.get("author"),32),rights,story);
            return Map.of("id",db.queryForObject("SELECT LAST_INSERT_ID()",Long.class));
        }
        if(action.equals("report")) fields(o,"id","reason","detail");
        else fields(o,"id");
        long id=o.get("id").longValue();
        check(o.get("id").isIntegralNumber() && o.get("id").canConvertToLong() && id>0 && id<1000000000000L,"作品编号无效");
        var owners=db.queryForList("SELECT owner FROM works WHERE id=? AND active FOR UPDATE",String.class,id);
        if(owners.isEmpty()) throw new ResponseStatusException(NOT_FOUND);
        switch(action) {
            case "withdraw" -> {
                if(!user.equals(owners.get(0))) throw new ResponseStatusException(FORBIDDEN);
                db.update("UPDATE works SET active=0 WHERE id=?",id);
            }
            case "star" -> {
                if(db.update("DELETE FROM stars WHERE token=? AND work=?",user,id)==0)
                    db.update("INSERT INTO stars VALUES(?,?)",user,id);
            }
            case "report" -> {
                String reason=o.get("reason").asText();
                check(Set.of("版权侵权","违规内容","其他").contains(reason),"请选择举报原因");
                db.update("INSERT INTO reports(work,token,reason,detail) VALUES(?,?,?,?)",
                        id,user,reason,clean(o.get("detail"),500));
            }
        }
        return Map.of();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(BAD_REQUEST)
    public Map<String,String> invalid(IllegalArgumentException e) { return Map.of("error",e.getMessage()); }
}
