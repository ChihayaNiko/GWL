package local.gwl;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.springframework.http.HttpStatus.*;

@Service
class AdminService {
    private final JdbcTemplate db;
    AdminService(JdbcTemplate db) { this.db=db; }

    Map<String,Object> overview() {
        return db.queryForMap("""
                SELECT (SELECT COUNT(*) FROM users) AS users,
                    (SELECT COUNT(*) FROM users WHERE banned) AS banned,
                    (SELECT COUNT(*) FROM works WHERE active) AS active,
                    (SELECT COUNT(*) FROM works WHERE removed) AS removed,
                    (SELECT COUNT(*) FROM reports WHERE status='pending') AS pending,
                    (SELECT COUNT(*) FROM reports WHERE status='pending' AND reason='版权侵权') AS claims
                """);
    }

    List<Map<String,Object>> users() {
        return db.query("""
                SELECT id,nickname,role,banned,ban_reason FROM users ORDER BY id DESC
                """,(rs,n)->Map.of("id",rs.getLong(1),"nickname",rs.getString(2),"role",rs.getString(3),
                        "banned",rs.getBoolean(4),"reason",rs.getString(5)));
    }

    List<Map<String,Object>> works() {
        return db.query("""
                SELECT w.id,v.title,COALESCE(u.nickname,w.author),w.rights,w.active,w.removed,
                       w.moderation_reason,c.current_version
                FROM works w JOIN work_catalog c ON c.work=w.id
                JOIN work_versions v ON v.work=w.id AND v.version_no=c.current_version
                LEFT JOIN users u ON u.principal=w.owner ORDER BY w.id DESC
                """,(rs,n)->Map.of("id",rs.getLong(1),"title",rs.getString(2),"author",rs.getString(3),
                        "rights",rs.getString(4),"active",rs.getBoolean(5),
                        "status",rs.getBoolean(5)?"active":rs.getBoolean(6)?"removed":"withdrawn",
                        "reason",rs.getString(7),"version",rs.getInt(8)));
    }

    List<Map<String,Object>> reports(String principal) {
        String sql="""
                SELECT r.id,r.work,v.title,r.reason,r.detail,r.status,r.decision,
                       COALESCE(u.nickname,'旧版访客') AS reporter,r.created_at,v.rights,r.reported_version
                FROM reports r JOIN work_catalog c ON c.work=r.work
                JOIN work_versions v ON v.work=r.work AND v.version_no=COALESCE(r.reported_version,c.current_version)
                LEFT JOIN users u ON u.principal=r.token
                """;
        if(principal!=null) sql+=" WHERE r.token=?";
        return db.query(sql+" ORDER BY r.id DESC",(rs,n)->{
            Map<String,Object> row=new LinkedHashMap<>();
            for(String key:List.of("id","work","title","reason","detail","status","decision","reporter","rights"))
                row.put(key,rs.getObject(key));
            var time=rs.getTimestamp("created_at");
            row.put("createdAt",time==null?null:time.toInstant().toString());
            row.put("version",rs.getObject("reported_version"));
            return row;
        },principal==null?new Object[0]:new Object[]{principal});
    }

    List<Map<String,Object>> logs() {
        return db.query("""
                SELECT id,actor,action,target,reason,created_at FROM admin_logs ORDER BY id DESC
                """,(rs,n)->Map.of("id",rs.getLong(1),"actor",rs.getString(2),"action",rs.getString(3),
                        "target",rs.getString(4),"reason",rs.getString(5),
                        "createdAt",rs.getTimestamp(6).toInstant().toString()));
    }

    private void validate(Identity actor,String action,String reason,String first,String second) {
        if(!"ADMIN".equals(actor.role())) throw new ResponseStatusException(FORBIDDEN,"需要管理员权限");
        Story.check(action.equals(first) || action.equals(second),"不支持的管理操作");
        Story.check(!reason.isBlank() && reason.codePointCount(0,reason.length())<=300
                && !reason.replace("\n","").matches("(?s).*[<>\\p{C}].*"),"请填写 1–300 字纯文本理由");
    }

    private void log(Identity actor,String action,String target,String reason) {
        db.update("INSERT INTO admin_logs(actor,action,target,reason) VALUES(?,?,?,?)",
                actor.nickname()+" #"+actor.id(),action,target,reason);
    }

    @Transactional
    public void user(Identity actor,long id,String action,String reason) {
        validate(actor,action,reason,"ban","unban");
        boolean ban=action.equals("ban");
        record Account(String role,boolean banned) {}
        var account=db.query("SELECT role,banned FROM users WHERE id=? FOR UPDATE",
                (rs,n)->new Account(rs.getString(1),rs.getBoolean(2)),id).stream().findFirst()
                .orElseThrow(()->new ResponseStatusException(NOT_FOUND,"用户不存在"));
        if(account.role().equals("ADMIN")) throw new ResponseStatusException(FORBIDDEN,"不可操作管理员");
        if(account.banned()==ban) throw new ResponseStatusException(CONFLICT,"用户状态已变更");
        db.update("UPDATE users SET banned=?,ban_reason=? WHERE id=?",ban,ban?reason:"",id);
        if(ban) db.update("DELETE FROM login_sessions WHERE user_id=?",id);
        log(actor,action,"user:"+id,reason);
    }

    @Transactional
    public void work(Identity actor,long id,String action,String reason) {
        validate(actor,action,reason,"remove","restore");
        boolean remove=action.equals("remove");
        if(!changeWork(id,remove,reason))
            throw new ResponseStatusException(CONFLICT,"作品状态已变更，作者撤回的作品不可恢复");
        log(actor,action,"work:"+id,reason);
    }

    private boolean changeWork(long id,boolean remove,String reason) {
        var status=db.queryForList("""
                SELECT CASE WHEN active THEN 'active' WHEN removed THEN 'removed' ELSE 'withdrawn' END
                FROM works WHERE id=? FOR UPDATE
                """,String.class,id).stream().findFirst()
                .orElseThrow(()->new ResponseStatusException(NOT_FOUND,"作品不存在"));
        if(!status.equals(remove?"active":"removed")) return false;
        db.update("UPDATE works SET active=?,removed=?,moderation_reason=? WHERE id=?",!remove,remove,reason,id);
        return true;
    }

    @Transactional
    public void report(Identity actor,long id,String action,String reason) {
        validate(actor,action,reason,"remove","dismiss");
        record Complaint(long work,String status) {}
        var report=db.query("SELECT work,status FROM reports WHERE id=? FOR UPDATE",
                (rs,n)->new Complaint(rs.getLong(1),rs.getString(2)),id).stream().findFirst()
                .orElseThrow(()->new ResponseStatusException(NOT_FOUND,"举报不存在"));
        if(!report.status().equals("pending")) throw new ResponseStatusException(CONFLICT,"该举报已处理");
        // Multiple complaints can concern one work. Never convert a withdrawal to a reversible removal.
        if(action.equals("remove")) changeWork(report.work(),true,reason);
        db.update("UPDATE reports SET status=?,decision=? WHERE id=?",action,reason,id);
        log(actor,action,"report:"+id+" work:"+report.work(),reason);
    }
}
