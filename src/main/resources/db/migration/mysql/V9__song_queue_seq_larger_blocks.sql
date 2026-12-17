-- SongQueueEntryJpaEntity now reserves 1000 song_queue ids per trip instead of 50, so most queue
-- saves commit once instead of about five times. Hibernate's pooled optimizer hands out the 1000
-- ids just below the value it reads, which would overlap ids already handed out from the old
-- 50-id blocks; move the counter a full block past every id already in use.
UPDATE song_queue_seq
SET next_val = GREATEST(next_val,
                        (SELECT COALESCE(MAX(persistent_identity), 0) FROM song_queue)) + 1000;
