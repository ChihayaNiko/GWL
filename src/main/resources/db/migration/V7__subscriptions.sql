CREATE TABLE work_subscriptions (
 user_id BIGINT NOT NULL,
 work BIGINT NOT NULL,
 seen_version INT NOT NULL,
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 PRIMARY KEY(user_id,work),
 FOREIGN KEY(user_id) REFERENCES users(id),
 FOREIGN KEY(work,seen_version) REFERENCES work_versions(work,version_no)
) ENGINE=InnoDB;
