CREATE TABLE danmaku (
 id CHAR(36) CHARACTER SET ascii PRIMARY KEY,
 work BIGINT NOT NULL,
 version_no INT NOT NULL,
 line_no INT NOT NULL,
 room_seq BIGINT NOT NULL,
 user_id BIGINT NOT NULL,
 nickname VARCHAR(24) NOT NULL,
 body VARCHAR(80) NOT NULL,
 deleted BOOLEAN NOT NULL DEFAULT FALSE,
 created_at TIMESTAMP(6) DEFAULT CURRENT_TIMESTAMP(6),
 INDEX history(work,version_no,line_no,deleted,room_seq),
 INDEX room_order(work,version_no,room_seq),
 FOREIGN KEY(work,version_no) REFERENCES work_versions(work,version_no),
 FOREIGN KEY(user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE danmaku_reports (
 message_id CHAR(36) CHARACTER SET ascii NOT NULL,
 reporter BIGINT NOT NULL,
 reason VARCHAR(200) NOT NULL,
 pending BOOLEAN NOT NULL DEFAULT TRUE,
 PRIMARY KEY(message_id,reporter),
 INDEX(pending,message_id),
 FOREIGN KEY(message_id) REFERENCES danmaku(id),
 FOREIGN KEY(reporter) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE danmaku_mutes (
 user_id BIGINT PRIMARY KEY,
 until_at TIMESTAMP NOT NULL,
 FOREIGN KEY(user_id) REFERENCES users(id)
) ENGINE=InnoDB;
