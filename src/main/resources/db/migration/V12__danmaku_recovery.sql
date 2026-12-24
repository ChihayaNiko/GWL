CREATE TABLE danmaku_failures (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 source_topic VARCHAR(249) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 route VARCHAR(16) CHARACTER SET ascii NOT NULL,
 source_partition INT NOT NULL,
 source_offset BIGINT NOT NULL,
 room VARCHAR(32) CHARACTER SET ascii,
 payload TEXT,
 cause VARCHAR(32) NOT NULL,
 state ENUM('pending','parked','invalid','recovered','dismissed') NOT NULL,
 attempts INT NOT NULL DEFAULT 0,
 next_at TIMESTAMP(3) NULL,
 outcome VARCHAR(64) NOT NULL DEFAULT '',
 created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 UNIQUE KEY original_event(source_topic,route,source_partition,source_offset),
 INDEX due_messages(state,next_at,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
