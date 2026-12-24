package local.gwl;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/admin/dead-letters")
class RecoveryAdmin {
    private final JdbcTemplate db;
    private final ObjectProvider<DanmakuRecovery> worker;
    RecoveryAdmin(JdbcTemplate db,ObjectProvider<DanmakuRecovery> worker) { this.db=db; this.worker=worker; }

    @GetMapping
    Map<String,?> list(@RequestParam(defaultValue="false") boolean resolved,
                       @RequestParam(required=false) Long before) {
        var items=db.queryForList("""
            SELECT id,route,room,source_partition AS partitionNo,source_offset AS offsetNo,
                   cause,state,attempts,outcome,created_at AS createdAt,next_at AS nextAt
            FROM danmaku_failures WHERE id<? AND (state IN ('recovered','dismissed'))=?
            ORDER BY id DESC LIMIT 100
            """,before==null?Long.MAX_VALUE:before,resolved);
        return Map.of("items",items,"enabled",worker.getIfAvailable()!=null);
    }

    @PostMapping("/{id}")
    @Transactional
    public Map<String,?> handle(@PathVariable long id,@AuthenticationPrincipal Identity actor,
                              HttpServletRequest req) throws IOException {
        var body=Api.body(req,"action","reason");
        String reason=Story.clean(body.get("reason"),300).strip();
        String action=body.get("action").textValue();
        Story.check(action.equals("retry") || action.equals("discard"),"操作无效");
        int changed;
        if(action.equals("retry")) {
            if(worker.getIfAvailable()==null) throw new ResponseStatusException(SERVICE_UNAVAILABLE,"未启动弹幕补偿服务");
            changed=db.update("""
                UPDATE danmaku_failures SET state='pending',next_at=NOW(3),outcome='manual'
                WHERE id=? AND state='parked' AND payload IS NOT NULL
                """,id);
        } else {
            changed=db.update("""
                UPDATE danmaku_failures SET state='dismissed',next_at=NULL,payload=NULL
                WHERE id=? AND state IN ('pending','parked','invalid')
                """,id);
        }
        if(changed==0) throw new ResponseStatusException(CONFLICT,"当前任务状态不允许此操作，请刷新后重试");
        db.update("INSERT INTO admin_logs(actor,action,target,reason) VALUES(?,?,?,?)",
            actor.nickname()+" #"+actor.id(),"dead-"+action,"dead:"+id,reason);
        return Map.of();
    }
}
