package local.gwl;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

@Repository
class WorkRepository {
    private final JdbcTemplate db;
    WorkRepository(JdbcTemplate db) { this.db=db; }

    boolean empty() { return db.queryForObject("SELECT COUNT(*) FROM works",Long.class)==0; }

    long insert(String owner,String author,String rights,String story) {
        db.update("INSERT INTO works(owner,author,rights,story) VALUES(?,?,?,?)",
                owner,author,rights,story.getBytes(UTF_8));
        return db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
    }

    List<Map<String,Object>> list(String key) {
        return db.query("""
            SELECT w.*,g.id AS gameId,g.name AS game,c.current_version AS version,
            (SELECT GROUP_CONCAT(tag ORDER BY position_no SEPARATOR ',') FROM work_tags WHERE work=w.id) AS tags,
            u.id AS authorId,COALESCE(u.nickname,w.author) AS displayName,
            (SELECT COUNT(*) FROM stars WHERE work=w.id) AS likes,
            EXISTS(SELECT 1 FROM stars WHERE work=w.id AND token=?) AS starred
            FROM works w LEFT JOIN users u ON u.principal=w.owner
            JOIN work_catalog c ON c.work=w.id JOIN games g ON g.id=c.game_id
            WHERE active ORDER BY w.id DESC
            """,(rs,n)->{
            var s=Story.parse(new String(rs.getBytes("story"),UTF_8));
            Map<String,Object> row=new LinkedHashMap<>();
            for(String field:List.of("id","rights","downloads","likes","authorId","gameId","game","version")) row.put(field,rs.getObject(field));
            String tags=rs.getString("tags");
            row.put("tags",tags==null?List.of():List.of(tags.split(",")));
            row.put("author",rs.getString("displayName"));
            row.put("mine",rs.getString("owner").equals(key));
            row.put("starred",rs.getBoolean("starred"));
            for(String field:List.of("title","mode","source")) row.put(field,s.get(field));
            row.put("size",s.get("turns").size());
            return row;
        },key);
    }

    Optional<byte[]> read(long id) {
        return db.queryForList("SELECT story FROM works WHERE id=? AND active FOR UPDATE",byte[].class,id).stream().findFirst();
    }

    Optional<String> lockOwner(long id) {
        return db.queryForList("SELECT owner FROM works WHERE id=? AND active FOR UPDATE",String.class,id).stream().findFirst();
    }

    void recordTraffic(long id,boolean download) {
        if(download) db.update("UPDATE works SET downloads=downloads+1 WHERE id=?",id);
        int views=download?0:1, downloads=download?1:0;
        db.update("""
                INSERT INTO work_traffic(work,activity_day,previews,downloads)
                VALUES(?,DATE(UTC_TIMESTAMP()+INTERVAL 8 HOUR),?,?)
                ON DUPLICATE KEY UPDATE previews=previews+?,downloads=downloads+?
                """,id,views,downloads,views,downloads);
    }
    void hide(long id) { db.update("UPDATE works SET active=0 WHERE id=?",id); }

    void toggle(String key,long work) {
        if(db.update("DELETE FROM stars WHERE token=? AND work=?",key,work)==0)
            db.update("INSERT INTO stars(token,work,activity_day) VALUES(?,?,DATE(UTC_TIMESTAMP()+INTERVAL 8 HOUR))",key,work);
    }

    void report(String key,long id,String reason,String detail) {
        db.update("INSERT INTO reports(work,token,reason,detail) VALUES(?,?,?,?)",id,key,reason,detail);
    }

    List<Map<String,Object>> reports() {
        return db.query("""
                SELECT r.id,r.work,w.story,r.reason,r.detail,r.status
                FROM reports r JOIN works w ON w.id=r.work ORDER BY r.id DESC
                """,(rs,n)->Map.of("id",rs.getLong("id"),"work",rs.getLong("work"),
                "title",Story.parse(new String(rs.getBytes("story"),UTF_8)).get("title").asText(),
                "reason",rs.getString("reason"),"detail",rs.getString("detail"),"status",rs.getString("status")));
    }

    Optional<Long> resolve(long id,String action) {
        var row=db.queryForList("SELECT work FROM reports WHERE id=? AND status='pending' FOR UPDATE",Long.class,id).stream().findFirst();
        if(row.isPresent()) db.update("UPDATE reports SET status=? WHERE id=?",action,id);
        return row;
    }
}
