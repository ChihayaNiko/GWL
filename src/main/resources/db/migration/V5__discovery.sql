-- Legacy reactions deliberately retain a NULL date. They count only in all-time totals.
ALTER TABLE stars ADD COLUMN activity_day DATE NULL, ADD INDEX star_day(work,activity_day);
ALTER TABLE work_hearts ADD COLUMN activity_day DATE NULL, ADD INDEX heart_day(work,activity_day);

CREATE TABLE work_traffic (
 work BIGINT NOT NULL,
 activity_day DATE NOT NULL,
 previews BIGINT NOT NULL DEFAULT 0,
 downloads BIGINT NOT NULL DEFAULT 0,
 PRIMARY KEY(work,activity_day),
 INDEX(activity_day),
 FOREIGN KEY(work) REFERENCES works(id)
) ENGINE=InnoDB;
