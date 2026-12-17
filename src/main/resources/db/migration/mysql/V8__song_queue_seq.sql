-- song_queue gets its own id counter (Hibernate's sequence-emulation table, like
-- persistent_identity_seq), so SongQueueEntryJpaEntity can reserve 50 ids per trip instead of
-- one per row: SongQueueRepositoryJpaImpl.storeAggregateRoot re-inserts the whole queue on every
-- change. Hibernate's pooled optimizer hands out the 50 ids just below the value it reads, so start
-- well above every id already in use (existing song_queue rows came from the shared counter).
CREATE TABLE song_queue_seq (
    next_val BIGINT NOT NULL
) ENGINE=InnoDB;

INSERT INTO song_queue_seq (next_val)
SELECT GREATEST(
           COALESCE((SELECT MAX(persistent_identity) FROM song_queue), 0),
           (SELECT MAX(next_val) FROM persistent_identity_seq)
       ) + 100;
