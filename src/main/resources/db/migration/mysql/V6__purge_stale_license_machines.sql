-- One-time purge of stale license server machines (master mode). Removes every license_machine
-- row that has not sent a heartbeat in the last three years (or never sent one), unless a license
-- was issued to it in the last three years: a machine provisioned but not yet heard from must keep
-- its paid-through quarter. Customers are kept, even when left with no machines. Nothing else
-- references license_machine. On non-master instances the table is empty and this is a no-op.
DELETE FROM license_machine
 WHERE (last_heartbeat_at IS NULL
        OR last_heartbeat_at < DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 3 YEAR))
   AND (last_license_issued_at IS NULL
        OR last_license_issued_at < DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 3 YEAR));
