package local.gwl;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@Service
class SocialService {
    private final JdbcTemplate db;
    SocialService(JdbcTemplate db) { this.db=db; }

    private static ResponseStatusException missing(String name) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND,name+"不存在");
    }

    // The catalog contains all active works. Batch the indexed counts in one round trip.
    void enrich(List<Map<String,Object>> items,Identity user) {
        if(items.isEmpty()) return;
        var byId=new HashMap<Long,Map<String,Object>>();
        for(var item:items) {
            item.put("hearts",0L);
            item.put("liked",false);
            item.put("commentCount",0L);
            byId.put(((Number)item.get("id")).longValue(),item);
        }
        db.query("""
                SELECT w.id,
                  (SELECT COUNT(*) FROM work_hearts WHERE work=w.id),
                  EXISTS(SELECT 1 FROM work_hearts WHERE work=w.id AND user_id=?),
                  (SELECT COUNT(*) FROM work_comments WHERE work=w.id)
                FROM works w WHERE w.active
                """,rs->{
            var item=byId.get(rs.getLong(1));
            if(item!=null) {
                item.put("hearts",rs.getLong(2));
                item.put("liked",rs.getBoolean(3));
                item.put("commentCount",rs.getLong(4));
            }
        },user==null?0L:user.id());
    }

    @Transactional(readOnly=true)
    List<Map<String,Object>> comments(long work) {
        if(db.queryForList("SELECT id FROM works WHERE id=? AND active",Long.class,work).isEmpty())
            throw missing("作品");
        return db.query("""
                SELECT c.id,c.user_id,u.nickname,u.avatar,c.body,c.parent_id,c.created_at
                FROM work_comments c JOIN users u ON u.id=c.user_id
                WHERE c.work=? ORDER BY c.created_at,c.id
                """,(rs,n)->{
            Map<String,Object> row=new LinkedHashMap<>();
            row.put("id",rs.getLong("id"));
            row.put("userId",rs.getLong("user_id"));
            row.put("nickname",rs.getString("nickname"));
            row.put("avatar",rs.getString("avatar"));
            row.put("text",rs.getString("body"));
            row.put("parentId",rs.getObject("parent_id"));
            row.put("createdAt",rs.getTimestamp("created_at").toInstant().toString());
            return row;
        },work);
    }

    // Seeded works may have no registered author.
    private long lockWork(long work) {
        return db.queryForList("""
                SELECT COALESCE((SELECT id FROM users WHERE principal=w.owner),0)
                FROM works w WHERE w.id=? AND w.active FOR UPDATE
                """,Long.class,work).stream().findFirst().orElseThrow(()->missing("作品"));
    }

    @Transactional
    long comment(Identity user,long work,String text,long parent) {
        Story.check(!text.isBlank() && text.codePointCount(0,text.length())<=500
                && text.codePoints().noneMatch(c->Character.getType(c)==Character.SURROGATE
                    || (Character.isISOControl(c) && c!='\n' && c!='\r')),"评论需为 1–500 字纯文本");
        long author=lockWork(work);
        long replyTo=0;
        if(parent!=0) {
            replyTo=db.queryForList("""
                    SELECT user_id FROM work_comments
                    WHERE id=? AND work=? AND parent_id IS NULL FOR UPDATE
                    """,Long.class,parent,work).stream().findFirst()
                    .orElseThrow(()->new IllegalArgumentException("只能回复本作品的一级评论"));
        }
        db.update("INSERT INTO work_comments(work,user_id,parent_id,body) VALUES(?,?,?,?)",
                work,user.id(),parent==0?null:parent,text);
        long id=db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        if(author!=replyTo) inform(user,author,work,"评论了你的作品");
        inform(user,replyTo,work,"回复了你的评论");
        return id;
    }

    @Transactional
    void delete(Identity user,long id) {
        long owner=db.queryForList("SELECT user_id FROM work_comments WHERE id=? FOR UPDATE",Long.class,id)
                .stream().findFirst().orElseThrow(()->missing("评论"));
        if(owner!=user.id() && !"ADMIN".equals(user.role()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"只能删除自己的评论");
        db.update("DELETE FROM work_comments WHERE id=?",id);
    }

    @Transactional
    Map<String,?> like(Identity user,long work) {
        long author=lockWork(work);
        boolean liked=db.update("DELETE FROM work_hearts WHERE work=? AND user_id=?",work,user.id())==0;
        if(liked) {
            db.update("INSERT INTO work_hearts(work,user_id,activity_day) VALUES(?,?,DATE(UTC_TIMESTAMP()+INTERVAL 8 HOUR))",work,user.id());
            inform(user,author,work,"赞了你的作品");
        }
        return Map.of("liked",liked,"hearts",db.queryForObject(
                "SELECT COUNT(*) FROM work_hearts WHERE work=?",Long.class,work));
    }

    Map<String,?> social(Identity user,long id) {
        return db.query("""
                SELECT EXISTS(SELECT 1 FROM user_follows WHERE follower=? AND author=u.id),
                  (SELECT COUNT(*) FROM user_follows WHERE author=u.id),
                  (SELECT COUNT(*) FROM user_follows WHERE follower=u.id)
                FROM users u WHERE u.id=?
                """,(rs,n)->Map.of("following",rs.getBoolean(1),"followers",rs.getLong(2),
                    "followingCount",rs.getLong(3)),user==null?0L:user.id(),id)
                .stream().findFirst().orElseThrow(()->missing("用户"));
    }

    @Transactional
    void follow(Identity user,long id) {
        Story.check(user.id()!=id,"不能关注自己");
        // Lock both endpoints in a consistent order for reciprocal follows.
        if(db.queryForList("SELECT id FROM users WHERE id IN (?,?) ORDER BY id FOR UPDATE",
                Long.class,user.id(),id).size()!=2) throw missing("用户");
        if(db.update("DELETE FROM user_follows WHERE follower=? AND author=?",user.id(),id)==0) {
            db.update("INSERT INTO user_follows(follower,author) VALUES(?,?)",user.id(),id);
            inform(user,id,null,"关注了你");
        }
    }

    List<Map<String,Object>> following(Identity user) {
        return db.queryForList("""
                SELECT u.id,u.nickname,u.avatar FROM user_follows f JOIN users u ON u.id=f.author
                WHERE f.follower=? ORDER BY u.nickname,u.id
                """,user.id());
    }

    private void inform(Identity actor,long recipient,Long work,String action) {
        if(recipient==0 || recipient==actor.id()) return;
        db.update("INSERT INTO notifications(recipient,actor,work,body) VALUES(?,?,?,?)",
                recipient,actor.id(),work,actor.nickname()+action);
    }

    @Transactional
    void published(Identity author,long workId,String title,boolean update) {
        String message=author.nickname()+(update?"更新了":"发布了")+"《"+title+"》";
        db.update("""
                INSERT INTO notifications(recipient,actor,work,body)
                SELECT audience.uid,?,?,? FROM (
                    SELECT follower AS uid FROM user_follows WHERE author=?
                    UNION
                    SELECT user_id AS uid FROM work_subscriptions WHERE work=? AND ?
                ) audience WHERE audience.uid<>?
                """,author.id(),workId,message,author.id(),workId,update,author.id());
    }

    List<Map<String,Object>> notifications(Identity user) {
        return db.query("""
                SELECT n.id,n.body,w.id AS work_id,n.actor,n.seen,n.created_at
                FROM notifications n LEFT JOIN works w ON w.id=n.work AND w.active
                WHERE n.recipient=? ORDER BY n.created_at DESC,n.id DESC
                """,(rs,n)->{
            Map<String,Object> row=new LinkedHashMap<>();
            row.put("id",rs.getLong("id"));
            row.put("text",rs.getString("body"));
            row.put("workId",rs.getObject("work_id"));
            row.put("actorId",rs.getLong("actor"));
            row.put("seen",rs.getBoolean("seen"));
            row.put("createdAt",rs.getTimestamp("created_at").toInstant().toString());
            return row;
        },user.id());
    }

    void read(Identity user) {
        db.update("UPDATE notifications SET seen=TRUE WHERE recipient=? AND NOT seen",user.id());
    }
}
