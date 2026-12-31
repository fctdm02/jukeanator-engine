-- The name of the person who will sing a karaoke song, asked for when it is queued. NULL for all
-- other songs, and when no name was given.
ALTER TABLE song_queue
    ADD COLUMN singer_name VARCHAR(40) NULL;
