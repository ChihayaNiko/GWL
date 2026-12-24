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
            SELECT w.id,w.owner,w.rights,w.story,
            w.downloads + (SELECT COALESCE(SUM(downloads),0) FROM traffic_shards WHERE work=w.id) AS downloads,
            g.id AS gameId,g.name AS game,c.current_version AS version,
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
        // Only the first successful request reaches this point, in the same transaction as its receipt.
        // A physical connection serializes its own transactions. Map nearby connection IDs
        // to distinct stripes across nodes, keeping the number of rows per day bounded.
        int views=download?0:1, downloads=download?1:0;
        db.update("""
                INSERT INTO traffic_shards(work,activity_day,bucket,previews,downloads)
                VALUES(?,DATE(UTC_TIMESTAMP()+INTERVAL 8 HOUR),MOD(CONNECTION_ID(),64),?,?)
                ON DUPLICATE KEY UPDATE previews=previews+?,downloads=downloads+?
                """,id,views,downloads,views,downloads);
    }

    void hide(long id) { db.update("UPDATE works SET active=0,removed=0,moderation_reason='' WHERE id=?",id); }

    void toggle(String key,long work) {
        if(db.update("DELETE FROM stars WHERE token=? AND work=?",key,work)==0)
            db.update("INSERT INTO stars(token,work,activity_day) VALUES(?,?,DATE(UTC_TIMESTAMP()+INTERVAL 8 HOUR))",key,work);
    }

    void report(String key,long id,String reason,String detail) {
        db.update("""
                INSERT INTO reports(work,token,reason,detail,created_at,reported_version)
                SELECT work,?,?,?,CURRENT_TIMESTAMP(6),current_version FROM work_catalog WHERE work=?
                """,key,reason,detail,id);
    }
}
