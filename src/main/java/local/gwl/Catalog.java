package local.gwl;

import com.fasterxml.jackson.databind.node.TextNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static local.gwl.Story.*;

@Repository
class Catalog {
    private final JdbcTemplate db;
    Catalog(JdbcTemplate db) { this.db=db; }

    static String game(String text) {
        return clean(TextNode.valueOf(text.strip()),60);
    }

    static List<String> tags(String text) {
        if(text.isBlank()) return List.of();
        var values=Arrays.stream(text.split("[,，]",-1))
                .map(s->clean(TextNode.valueOf(s.strip()),16)).distinct().toList();
        check(values.size()<=6,"最多添加 6 个标签");
        return values;
    }

    static String note(String text,boolean required) {
        String value=text.strip();
        check(!required || !value.isEmpty(),"请填写本次更新内容");
        check(value.codePointCount(0,value.length())<=300 && !value.replace("\n","").matches("(?s).*[<>\\p{C}].*"),
                "版本说明最多 300 字，不能包含标记");
        return value;
    }

    // Called inside the startup transaction for both legacy rows and a fresh install.
    void importMissing() {
        var ids=db.queryForList("""
            SELECT w.id FROM works w LEFT JOIN work_catalog c ON w.id=c.work
            WHERE c.work IS NULL ORDER BY w.id FOR UPDATE
            """,Long.class);
        for(long id:ids) {
            var row=db.queryForMap("SELECT owner,rights,story FROM works WHERE id=?",id);
            String story=new String((byte[]) row.get("story"),UTF_8);
            String title=parse(story).get("title").asText();
            String game="未分类", tags="";
            if("demo".equals(row.get("owner"))) {
                switch(title) {
                    case "星海尽头的灯塔","潮汐邮局" -> { game="远星湾物语"; tags="海岸,重逢"; }
                    case "落日末班车","雪落旧山站" -> { game="下一站，昨日"; tags="列车,回忆"; }
                    default -> { game="风吹过的夏天"; tags="日常,治愈"; }
                }
            }
            create(id,game,tags,title,story,row.get("rights").toString(),"初始版本");
        }
    }

    void create(long id,String name,String tags,String title,String story,String rights,String note) {
        classify(id,name,tags);
        snapshot(id,1,title,story,rights,note);
    }

    void classify(long id,String name,String text) {
        String normalized=game(name);
        var values=tags(text);
        db.update("INSERT INTO games(name) VALUES(?) ON DUPLICATE KEY UPDATE id=id",normalized);
        long game=db.queryForObject("SELECT id FROM games WHERE name=?",Long.class,normalized);
        db.update("""
            INSERT INTO work_catalog(work,game_id,current_version) VALUES(?,?,1)
            ON DUPLICATE KEY UPDATE game_id=?
            """,id,game,game);
        db.update("DELETE FROM work_tags WHERE work=?",id);
        for(int i=0;i<values.size();i++)
            db.update("INSERT INTO work_tags(work,position_no,tag) VALUES(?,?,?)",id,i,values.get(i));
    }

    private void snapshot(long id,int version,String title,String story,String rights,String note) {
        db.update("INSERT INTO work_versions(work,version_no,title,story,rights,note) VALUES(?,?,?,?,?,?)",
                id,version,title,story.getBytes(UTF_8),rights,note);
    }

    // WorkService holds the active work row lock across the whole append.
    int append(long id,String title,String story,String rights,String note) {
        db.update("UPDATE work_catalog SET current_version=current_version+1 WHERE work=?",id);
        int version=db.queryForObject("SELECT current_version FROM work_catalog WHERE work=?",Integer.class,id);
        snapshot(id,version,title,story,rights,note);
        db.update("UPDATE works SET story=?,rights=? WHERE id=?",story.getBytes(UTF_8),rights,id);
        return version;
    }

    List<Map<String,Object>> games() {
        return db.query("""
            SELECT g.id,g.name,COUNT(*) AS total FROM games g
            JOIN work_catalog c ON c.game_id=g.id JOIN works w ON w.id=c.work
            WHERE w.active GROUP BY g.id,g.name ORDER BY total DESC,g.id
            """,(rs,n)->Map.of("id",rs.getLong(1),"name",rs.getString(2),"count",rs.getLong(3)));
    }

    List<Map<String,Object>> versions(long id) {
        return db.query("""
            SELECT v.version_no,v.title,v.rights,v.note,v.created_at FROM work_versions v
            JOIN works w ON w.id=v.work WHERE w.active AND w.id=? ORDER BY v.version_no DESC
            """,(rs,n)->Map.of("version",rs.getInt(1),"title",rs.getString(2),
                "rights",rs.getString(3),"note",rs.getString(4),"createdAt",rs.getTimestamp(5).toInstant().toString()),id);
    }

    Optional<byte[]> historical(long id,int version) {
        return db.queryForList("""
            SELECT v.story FROM work_versions v JOIN works w ON w.id=v.work
            WHERE w.active AND v.work=? AND v.version_no=? FOR UPDATE
            """,byte[].class,id,version).stream().findFirst();
    }
}
