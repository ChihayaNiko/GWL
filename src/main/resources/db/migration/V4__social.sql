CREATE TABLE work_comments (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 work BIGINT NOT NULL,
 user_id BIGINT NOT NULL,
 parent_id BIGINT NULL,
 body VARCHAR(500) NOT NULL,
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 INDEX(work,created_at,id),
 FOREIGN KEY(work) REFERENCES works(id),
 FOREIGN KEY(user_id) REFERENCES users(id),
 FOREIGN KEY(parent_id) REFERENCES work_comments(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE work_hearts (
 work BIGINT NOT NULL,
 user_id BIGINT NOT NULL,
 PRIMARY KEY(work,user_id),
 FOREIGN KEY(work) REFERENCES works(id),
 FOREIGN KEY(user_id) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE user_follows (
 follower BIGINT NOT NULL,
 author BIGINT NOT NULL,
 PRIMARY KEY(follower,author),
 FOREIGN KEY(follower) REFERENCES users(id),
 FOREIGN KEY(author) REFERENCES users(id),
 CHECK(follower <> author)
) ENGINE=InnoDB;

CREATE TABLE notifications (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 recipient BIGINT NOT NULL,
 actor BIGINT NOT NULL,
 work BIGINT NULL,
 body VARCHAR(256) NOT NULL,
 seen BOOLEAN NOT NULL DEFAULT FALSE,
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 INDEX(recipient,created_at,id),
 FOREIGN KEY(recipient) REFERENCES users(id),
 FOREIGN KEY(actor) REFERENCES users(id),
 FOREIGN KEY(work) REFERENCES works(id),
 CHECK(recipient <> actor)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
