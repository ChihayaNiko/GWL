-- Verify shared cache entries without transferring the story blob on every read.
ALTER TABLE work_versions
    ADD COLUMN story_hash BINARY(32) GENERATED ALWAYS AS (UNHEX(SHA2(story,256))) STORED;
