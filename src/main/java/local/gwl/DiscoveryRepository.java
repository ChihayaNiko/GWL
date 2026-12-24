package local.gwl;

import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import local.gwl.Discovery.Counts;

@Repository
class DiscoveryRepository {
    private final JdbcTemplate db;
    DiscoveryRepository(JdbcTemplate db) { this.db=db; }

    record Work(long id,String title,String game,long gameId,int version,long authorId,
                String nickname,List<String> tags,boolean reacted,boolean follows,Counts counts) {}

    // Read metadata only. Never parse story blobs or return reader identifiers to the studio.
    List<Work> works(Identity viewer,boolean own,Long game) {
        long uid=viewer==null?0L:viewer.id();
        String key=viewer==null?"":viewer.principal();
        String sql="""
            SELECT w.id,v.title,g.name,c.game_id,c.current_version,u.id,u.nickname,
              (SELECT GROUP_CONCAT(tag ORDER BY position_no) FROM work_tags WHERE work=w.id),
              (EXISTS(SELECT 1 FROM stars WHERE work=w.id AND token=?) OR
               EXISTS(SELECT 1 FROM work_hearts WHERE work=w.id AND user_id=?)),
              EXISTS(SELECT 1 FROM user_follows WHERE follower=? AND author=u.id),
              (SELECT COALESCE(SUM(previews),0) FROM work_traffic WHERE work=w.id)
                + (SELECT COALESCE(SUM(previews),0) FROM traffic_shards WHERE work=w.id),
              w.downloads + (SELECT COALESCE(SUM(downloads),0) FROM traffic_shards WHERE work=w.id),
              (SELECT COUNT(*) FROM work_hearts WHERE work=w.id),
              (SELECT COUNT(*) FROM stars WHERE work=w.id),
              (SELECT COUNT(*) FROM work_comments WHERE work=w.id)
            FROM works w JOIN work_catalog c ON w.id=c.work
            JOIN games g ON c.game_id=g.id
            JOIN work_versions v ON v.work=w.id AND v.version_no=c.current_version
            LEFT JOIN users u ON u.principal=w.owner
            WHERE w.active
            """;
        var args=new ArrayList<Object>(List.of(key,uid,uid));
        if(own) { sql+=" AND w.owner=?"; args.add(key); }
        if(game!=null) { sql+=" AND c.game_id=?"; args.add(game); }
        return db.query(sql+" ORDER BY w.id DESC",(r,n)->{
            String tags=r.getString(8);
            return new Work(r.getLong(1),r.getString(2),r.getString(3),r.getLong(4),r.getInt(5),
                    r.getLong(6),r.getString(7),tags==null?List.of():List.of(tags.split(",")),
                    r.getBoolean(9),r.getBoolean(10),
                    new Counts(r.getLong(11),r.getLong(12),r.getLong(13),r.getLong(14),r.getLong(15)));
        },args.toArray());
    }

    long followers(long user) {
        return db.queryForObject("SELECT COUNT(*) FROM user_follows WHERE author=?",Long.class,user);
    }

    // Use epoch days for legacy comment timestamps even if MySQL runs in another time zone.
    private static final String ACTIVITY="""
        WITH activity AS (
          SELECT work,activity_day AS d,previews,downloads,0 AS hearts,0 AS stars,0 AS comments
            FROM work_traffic WHERE activity_day BETWEEN ? AND ?
          UNION ALL
          SELECT work,activity_day,previews,downloads,0,0,0
            FROM traffic_shards WHERE activity_day BETWEEN ? AND ?
          UNION ALL
          SELECT work,activity_day,0,0,1,0,0 FROM work_hearts WHERE activity_day BETWEEN ? AND ?
          UNION ALL
          SELECT work,activity_day,0,0,0,1,0 FROM stars WHERE activity_day BETWEEN ? AND ?
          UNION ALL
          SELECT work,DATE_ADD('1970-01-01',INTERVAL FLOOR((UNIX_TIMESTAMP(created_at)+28800)/86400) DAY),
            0,0,0,0,1 FROM work_comments WHERE created_at>=FROM_UNIXTIME(?) AND created_at<FROM_UNIXTIME(?)
        )
        """;

    record Bucket(long id,LocalDate day,Counts counts) {}

    List<Bucket> activity(LocalDate start,LocalDate end,String owner,Long work,Long game) {
        boolean daily=owner!=null;
        String group=daily?"a.d":"a.work";
        String sql=ACTIVITY+"SELECT "+group+"""
                , SUM(a.previews), SUM(a.downloads), SUM(a.hearts), SUM(a.stars), SUM(a.comments)
                FROM activity a JOIN works w ON w.id=a.work JOIN work_catalog c ON c.work=a.work
                WHERE w.active
                """;
        var args=new ArrayList<Object>(List.of(start,end,start,end,start,end,start,end,
                start.toEpochDay()*86400-28800,(end.toEpochDay()+1)*86400-28800));
        if(daily) { sql+=" AND w.owner=?"; args.add(owner); }
        if(work!=null) { sql+=" AND w.id=?"; args.add(work); }
        if(game!=null) { sql+=" AND c.game_id=?"; args.add(game); }
        return db.query(sql+" GROUP BY "+group,(r,n)->new Bucket(daily?0:r.getLong(1),
                daily?r.getObject(1,LocalDate.class):null,
                new Counts(r.getLong(2),r.getLong(3),r.getLong(4),r.getLong(5),r.getLong(6))),args.toArray());
    }
}
