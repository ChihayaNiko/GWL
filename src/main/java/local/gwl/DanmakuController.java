package local.gwl;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
class DanmakuController {
    private final JdbcTemplate db;
    private final ObjectProvider<DanmakuPipeline> pipeline;
    private final ObjectProvider<DanmakuSockets> sockets;
    DanmakuController(JdbcTemplate db,ObjectProvider<DanmakuPipeline> pipeline,ObjectProvider<DanmakuSockets> sockets) {
        this.db=db; this.pipeline=pipeline; this.sockets=sockets;
    }
    private void check(long id,int version,int line) {
        Story.check(id>0 && version>0 && line>=0 && line<2000,"版本或对白位置无效");
        int count=db.query("""
            SELECT JSON_LENGTH(CONVERT(v.story USING utf8mb4),'$.turns') FROM work_versions v
            JOIN works w ON v.work=w.id WHERE w.active AND v.work=? AND v.version_no=?
            """,(r,n)->r.getInt(1),id,version).stream().findFirst()
            .orElseThrow(()->new ResponseStatusException(NOT_FOUND,"作品版本不可用"));
        Story.check(line<count,"对白位置超出范围");
    }
    @GetMapping("/api/works/{id}/danmaku")
    Map<String,Object> history(@PathVariable long id,@RequestParam int version,@RequestParam int line) {
        if(pipeline.getIfAvailable()==null) return Map.of("enabled",false,"items",List.of());
        check(id,version,line);
        var rows=db.query("""
            SELECT id,room_seq,line_no,user_id,nickname,body FROM danmaku
            WHERE work=? AND version_no=? AND line_no=? AND NOT deleted ORDER BY room_seq DESC LIMIT 100
            """,(r,n)->new Bullet(r.getString(1),r.getLong(2),r.getInt(3),r.getLong(4),r.getString(5),r.getString(6)),id,version,line);
        Collections.reverse(rows);
        return Map.of("enabled",true,"items",rows);
    }
    @PostMapping("/api/works/{id}/danmaku")
    Map<String,Object> send(@AuthenticationPrincipal Identity u,@PathVariable long id,HttpServletRequest req) throws IOException {
        var pipe=pipeline.getIfAvailable();
        if(pipe==null) throw new ResponseStatusException(SERVICE_UNAVAILABLE,"当前未启用弹幕服务");
        var body=Api.body(req,"version","line","text","requestId");
        Story.check(body.get("version").isInt() && body.get("line").isInt(),"请使用整数位置");
        int version=body.get("version").intValue(),line=body.get("line").intValue();
        String text=Story.clean(body.get("text"),80).strip();
        String key=body.get("requestId").textValue();
        Story.check(UUID.fromString(key).toString().equals(key),"请求编号无效");
        check(id,version,line);
        if(db.queryForObject("SELECT EXISTS(SELECT 1 FROM danmaku_mutes WHERE user_id=? AND until_at>NOW())",Boolean.class,u.id()))
            throw new ResponseStatusException(FORBIDDEN,"弹幕禁言中");
        return pipe.send(u,id,version,line,text,key);
    }
    @GetMapping("/api/admin/danmaku")
    Map<String,?> queue() {
        return Map.of("items",db.queryForList("""
            SELECT d.id,d.user_id AS user,d.nickname,d.body AS text,r.reason FROM danmaku_reports r
            JOIN danmaku d ON d.id=r.message_id WHERE r.pending AND NOT d.deleted ORDER BY d.created_at LIMIT 200
            """));
    }
    @GetMapping("/api/admin/danmaku/metrics")
    Map<String,Long> metrics() {
        if(pipeline.getIfAvailable()==null) return Map.of();
        var values=new TreeMap<>(sockets.getObject().metrics());
        values.putAll(pipeline.getObject().metrics());
        return values;
    }
    @PostMapping("/api/danmaku/{id}/{action:report|delete|mute|dismiss}")
    @Transactional
    public Map<String,?> moderate(@PathVariable UUID id,@PathVariable String action,
                    @AuthenticationPrincipal Identity actor,HttpServletRequest req) throws IOException {
        String reason=Story.clean(Api.body(req,"reason").get("reason"),200);
        record Entry(long user,String room,String role) {}
        var item=db.query("""
            SELECT d.user_id,CONCAT(d.work,':',d.version_no),u.role FROM danmaku d
            JOIN users u ON u.id=d.user_id WHERE d.id=? AND NOT d.deleted FOR UPDATE
            """,(r,n)->new Entry(r.getLong(1),r.getString(2),r.getString(3)),id.toString()).stream().findFirst()
            .orElseThrow(()->new ResponseStatusException(NOT_FOUND,"弹幕尚未入库或已删除"));
        if(action.equals("report")) {
            db.update("""
                INSERT INTO danmaku_reports(message_id,reporter,reason) VALUES(?,?,?)
                ON DUPLICATE KEY UPDATE reason=?
                """,id.toString(),actor.id(),reason,reason);
            return Map.of();
        }
        if(!actor.role().equals("ADMIN") && !(action.equals("delete") && item.user()==actor.id()))
            throw new ResponseStatusException(FORBIDDEN,"没有管理权限");
        if(action.equals("mute")) {
            if(item.role().equals("ADMIN")) throw new ResponseStatusException(FORBIDDEN,"无法禁言管理员");
            db.update("""
                INSERT INTO danmaku_mutes VALUES(?,NOW()+INTERVAL 1 HOUR)
                ON DUPLICATE KEY UPDATE until_at=NOW()+INTERVAL 1 HOUR
                """,item.user());
        } else {
            db.update("UPDATE danmaku_reports SET pending=FALSE WHERE message_id=?",id.toString());
            if(action.equals("delete")) {
                db.update("UPDATE danmaku SET deleted=TRUE WHERE id=?",id.toString());
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
                    @Override public void afterCommit() {
                        pipeline.ifAvailable(pipe->pipe.remove(item.room(),id.toString()));
                    }
                });
            }
        }
        db.update("INSERT INTO admin_logs(actor,action,target,reason) VALUES(?,?,?,?)",
            actor.nickname()+" #"+actor.id(),"danmaku-"+action,id.toString(),reason);
        return Map.of();
    }
}
