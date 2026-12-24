package local.gwl;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.springframework.http.HttpStatus.*;

@Repository
class Transfers {
    private final JdbcTemplate db;
    Transfers(JdbcTemplate db) { this.db=db; }

    record Receipt(String hash,Long result) {
        boolean replay() { return result!=null; }
    }
    record Snapshot(int version,byte[] bytes) {}

    // The outer request has only string fields. Keep exact file bytes significant.
    Receipt upload(Identity user,String operation,String key,JsonNode body) {
        if(key==null) return new Receipt(null,null);
        var fields=new TreeMap<String,JsonNode>();
        body.fields().forEachRemaining(e->fields.put(e.getKey(),e.getValue()));
        return claim(user.id()+":"+operation,key,fields.toString());
    }

    // The upsert acquires an exclusive lock until WorkService commits all side effects.
    // The losing request reads the winning result, or claims the key after a rollback.
    Receipt claim(String scope,String key,String payload) {
        if(key==null) return new Receipt(null,null);
        Story.check(key.matches("[A-Za-z0-9._:-]{1,128}"),"请求标识格式无效");
        String hash=Accounts.digest(scope+":"+key), digest=Accounts.digest(payload);
        db.update("""
            INSERT INTO transfer_receipts(key_hash,payload_hash) VALUES(UNHEX(?),UNHEX(?))
            ON DUPLICATE KEY UPDATE key_hash=key_hash
            """,hash,digest);
        return db.queryForObject("""
            SELECT HEX(payload_hash),result_id FROM transfer_receipts WHERE key_hash=UNHEX(?) FOR UPDATE
            """,(rs,n)->{
            if(!digest.equalsIgnoreCase(rs.getString(1)))
                throw new ResponseStatusException(CONFLICT,"此请求标识已用于不同内容");
            return new Receipt(hash,rs.getObject(2,Long.class));
        },hash);
    }

    void finish(Receipt receipt,long result) {
        if(receipt.hash()!=null)
            db.update("UPDATE transfer_receipts SET result_id=? WHERE key_hash=UNHEX(?)",result,receipt.hash());
    }

    // Share the visibility lock between readers. Withdrawal still needs exclusive access.
    Snapshot snapshot(long id,Integer version) {
        return db.query("""
            SELECT v.version_no,v.story FROM work_catalog c JOIN works w ON w.id=c.work
            JOIN work_versions v ON v.work=c.work AND v.version_no=COALESCE(?,c.current_version)
            WHERE c.work=? AND w.active FOR SHARE OF w
            """,(rs,n)->new Snapshot(rs.getInt(1),rs.getBytes(2)),version,id)
            .stream().findFirst().orElseThrow(()->new ResponseStatusException(NOT_FOUND));
    }
}
