-- Web/Mobile user activity now records where it came from: the client's IP address (behind nginx,
-- the real client address via server.forward-headers-strategy) and User-Agent header. Both stay
-- NULL for Swing UI activity and for rows written before this migration. Rows are also recorded
-- for visitors who are not signed in (username '(anonymous)') and with no location (location_id
-- NULL, e.g. signing in on master). The activity administration page (/admin/activity.html)
-- reads across all locations newest first, hence the occurred_at index.
ALTER TABLE user_activity
    ADD COLUMN client_address VARCHAR(45) NULL AFTER activity_id,
    ADD COLUMN user_agent VARCHAR(512) NULL AFTER client_address;

CREATE INDEX idx_user_activity_occurred_at ON user_activity (occurred_at);
