package local.gwl;

import org.springframework.jdbc.core.*;
import org.springframework.stereotype.Repository;
import java.util.Optional;

@Repository
class UserRepository {
    private final JdbcTemplate db;
    UserRepository(JdbcTemplate db) { this.db=db; }

    private static final RowMapper<Identity> USER=(rs,n)->new Identity(
            rs.getLong("id"),rs.getString("principal"),rs.getString("email"),
            rs.getString("nickname"),rs.getString("bio"),rs.getString("avatar"),rs.getString("role"));

    Optional<Identity> authenticated(String digest) {
        return db.query("""
            SELECT u.* FROM login_sessions s JOIN users u ON u.id=s.user_id
            WHERE s.digest=? AND NOT u.banned AND s.expires_at>CURRENT_TIMESTAMP
            """,USER,digest).stream().findFirst();
    }

    Optional<Identity> byId(long id) {
        return db.query("SELECT * FROM users WHERE id=?",USER,id).stream().findFirst();
    }

    record Credentials(long id,String hash,boolean banned) {}

    Optional<Credentials> credentials(String email) {
        return db.query("SELECT id,password_hash,banned FROM users WHERE email=? FOR UPDATE",
                (rs,n)->new Credentials(rs.getLong(1),rs.getString(2),rs.getBoolean(3)),email).stream().findFirst();
    }

    long create(String email,String name,String hash,String key,String legacy) {
        db.update("INSERT INTO sessions(token) VALUES(?)",key);
        db.update("INSERT INTO users(principal,email,nickname,password_hash) VALUES(?,?,?,?)",key,email,name,hash);
        long id=db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        // A legacy cookie can only claim an unassigned guest, never an account principal.
        if(legacy.matches("[a-f0-9]{64}") && !db.queryForList("""
                SELECT token FROM sessions WHERE token=?
                AND NOT EXISTS (SELECT 1 FROM users WHERE principal=?) FOR UPDATE
                """,String.class,legacy,legacy).isEmpty()) {
            db.update("UPDATE works SET owner=? WHERE owner=?",key,legacy);
            db.update("UPDATE stars SET token=? WHERE token=?",key,legacy);
            db.update("UPDATE reports SET token=? WHERE token=?",key,legacy);
            db.update("DELETE FROM sessions WHERE token=?",legacy);
        }
        return id;
    }

    void profile(long id,String nickname,String bio,String avatar) {
        db.update("UPDATE users SET nickname=?,bio=?,avatar=? WHERE id=?",nickname,bio,avatar,id);
    }

    void changePassword(long id,String hash) {
        db.update("UPDATE users SET password_hash=? WHERE id=?",hash,id);
        db.update("DELETE FROM login_sessions WHERE user_id=?",id);
    }

    void expire(String digest) {
        db.update("DELETE FROM login_sessions WHERE digest=? OR expires_at<=CURRENT_TIMESTAMP",digest);
    }

    void addSession(long id,String digest) {
        db.update("INSERT INTO login_sessions VALUES(?,?,CURRENT_TIMESTAMP + INTERVAL 30 DAY)",digest,id);
    }
}
