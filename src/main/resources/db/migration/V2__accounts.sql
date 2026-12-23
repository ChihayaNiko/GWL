-- The principal is a permanent ownership key. It cannot authenticate requests.
CREATE TABLE users (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 principal CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
 email VARCHAR(254) CHARACTER SET ascii COLLATE ascii_general_ci NOT NULL UNIQUE,
 nickname VARCHAR(24) COLLATE utf8mb4_0900_as_ci NOT NULL UNIQUE,
 password_hash VARCHAR(100) CHARACTER SET ascii NOT NULL,
 bio VARCHAR(240) NOT NULL DEFAULT '',
 avatar VARCHAR(8) NOT NULL DEFAULT '🌙',
 role ENUM('USER','ADMIN') NOT NULL DEFAULT 'USER',
 created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 FOREIGN KEY(principal) REFERENCES sessions(token)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE login_sessions (
 digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
 user_id BIGINT NOT NULL,
 expires_at TIMESTAMP NOT NULL,
 INDEX(expires_at),
 FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;
CREATE INDEX works_owner ON works(owner);
