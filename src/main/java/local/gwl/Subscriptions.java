package local.gwl;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;
import java.util.Map;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api")
class Subscriptions {
    private final JdbcTemplate db;
    Subscriptions(JdbcTemplate db) { this.db=db; }

    @GetMapping("/subscriptions")
    Map<String,?> list(@AuthenticationPrincipal Identity user) {
        var items=db.query("""
            SELECT w.id,w.active,v.title,c.current_version,s.seen_version,COALESCE(u.nickname,w.author),g.name
            FROM work_subscriptions s JOIN works w ON w.id=s.work
            JOIN work_catalog c ON c.work=s.work JOIN games g ON g.id=c.game_id
            JOIN work_versions v ON v.work=c.work AND v.version_no=c.current_version
            LEFT JOIN users u ON u.principal=w.owner WHERE s.user_id=?
            ORDER BY w.active DESC,(c.current_version>s.seen_version) DESC,s.created_at DESC,w.id DESC
            """,(r,n)->Map.of("id",r.getLong(1),"active",r.getBoolean(2),"title",r.getString(3),
                "version",r.getInt(4),"seenVersion",r.getInt(5),"updated",r.getBoolean(2)&&r.getInt(4)>r.getInt(5),
                "author",r.getString(6),"game",r.getString(7)),user.id());
        return Map.of("items",items);
    }

    @PostMapping("/works/{id}/subscription")
    @Transactional
    public Map<String,?> change(@AuthenticationPrincipal Identity user,@PathVariable long id,
                               HttpServletRequest request) throws IOException {
        var input=Api.body(request,"action");
        String action=input.get("action").textValue();
        if("unsubscribe".equals(action)) {
            if(db.update("DELETE FROM work_subscriptions WHERE work=? AND user_id=?",id,user.id())==0)
                throw new ResponseStatusException(CONFLICT,"尚未订阅");
            return Map.of();
        }
        Story.check("subscribe".equals(action)||"read".equals(action),"未知订阅操作");
        record Current(String owner,int version) {}
        var current=db.query("""
                SELECT w.owner,c.current_version FROM works w JOIN work_catalog c ON c.work=w.id
                WHERE w.id=? AND w.active FOR UPDATE
                """,(r,n)->new Current(r.getString(1),r.getInt(2)),id).stream().findFirst()
                .orElseThrow(()->new ResponseStatusException(NOT_FOUND,"作品不可用"));
        Story.check(!current.owner().equals(user.principal()),"不能订阅自己的作品");
        boolean subscribed=!db.queryForList("SELECT seen_version FROM work_subscriptions WHERE user_id=? AND work=? FOR UPDATE",
                Integer.class,user.id(),id).isEmpty();
        if("subscribe".equals(action)) {
            if(subscribed) throw new ResponseStatusException(CONFLICT,"已经订阅");
            db.update("INSERT INTO work_subscriptions(user_id,work,seen_version) VALUES(?,?,?)",user.id(),id,current.version());
        } else {
            var v=input.get("version");
            Story.check(v.isInt()&&v.intValue()>0&&v.intValue()<=current.version(),"版本号无效");
            if(!subscribed) throw new ResponseStatusException(CONFLICT,"尚未订阅");
            db.update("UPDATE work_subscriptions SET seen_version=GREATEST(seen_version,?) WHERE user_id=? AND work=?",
                    v.intValue(),user.id(),id);
        }
        return Map.of();
    }
}
