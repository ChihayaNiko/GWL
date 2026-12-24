-- V5 traffic and works.downloads remain the historical baseline. Never backfill
-- them into this table: legacy downloads may have no corresponding daily row.
CREATE TABLE traffic_shards (
    work BIGINT NOT NULL,
    activity_day DATE NOT NULL,
    bucket TINYINT UNSIGNED NOT NULL,
    previews BIGINT NOT NULL DEFAULT 0,
    downloads BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY(work,activity_day,bucket),
    INDEX traffic_day(activity_day,work),
    FOREIGN KEY(work) REFERENCES works(id),
    CHECK (bucket < 64)
) ENGINE=InnoDB;
