#!/bin/bash
# Watchdog for the JukeANator master application (installed as /usr/local/sbin/jukeanator-watchdog,
# run every minute by jukeanator-watchdog.timer; see "Step 16: Watchdog" in MasterConfig.md).
#
# Each run:
#   - if the service is stopped or failed, starts it (which also starts MySQL) and emails root;
#   - if the service is running but http://127.0.0.1:8080/ has not answered 200 for FAIL_LIMIT runs
#     in a row (the application hangs), restarts it and emails root.
# It does nothing while a deploy is running (deploy lock held), while the service is starting or
# stopping, during the first GRACE_SECONDS after a start, or while the watchdog is paused.
#
# Usage (as root):
#   jukeanator-watchdog                 run one check (what the timer does)
#   jukeanator-watchdog pause [HOURS]   pause before stopping the app on purpose (default 2 hours;
#                                       the pause ends on its own, and at reboot)
#   jukeanator-watchdog resume          end a pause now
#   jukeanator-watchdog status          show the pause and the current failure count
set -uo pipefail

SERVICE=jukeanator.service
HEALTH_URL=http://127.0.0.1:8080/
FAIL_LIMIT=3
GRACE_SECONDS=300
MAIL_COOLDOWN_SECONDS=1800
DEPLOY_LOCK=/run/jukeanator-deploy.lock
PAUSE_FILE=/run/jukeanator-watchdog.pause
FAIL_FILE=/run/jukeanator-watchdog.failures
MAIL_STAMP=/run/jukeanator-watchdog.last-mail
MAIL_FROM=support@jukeanator.com
MAIL_TO=root@localhost

log() { echo "$*"; }

# Email root (forwarded to the owner), at most once per MAIL_COOLDOWN_SECONDS.
alert() {
  local subject=$1 body=$2 now last
  now=$(date +%s)
  last=$(cat "$MAIL_STAMP" 2>/dev/null || echo 0)
  if [ $((now - last)) -lt "$MAIL_COOLDOWN_SECONDS" ]; then
    log "Alert email skipped (one was sent less than $((MAIL_COOLDOWN_SECONDS / 60)) minutes ago): $subject"
    return
  fi
  echo "$now" > "$MAIL_STAMP"
  {
    echo "$body"
    echo
    echo "Last application log lines:"
    journalctl -u "$SERVICE" -n 40 --no-pager -o short-iso
  } | mail -r "$MAIL_FROM" -s "$subject" "$MAIL_TO" || log "Could not send the alert email"
}

paused_until() {
  # Prints the pause end (epoch seconds) if a pause is active, nothing otherwise.
  local until
  [ -f "$PAUSE_FILE" ] || return 0
  until=$(cat "$PAUSE_FILE" 2>/dev/null)
  if [[ "$until" =~ ^[0-9]+$ ]] && [ "$until" -gt "$(date +%s)" ]; then
    echo "$until"
  else
    rm -f "$PAUSE_FILE"
  fi
}

case "${1:-check}" in
  pause)
    hours=${2:-2}
    [[ "$hours" =~ ^[0-9]+$ ]] && [ "$hours" -ge 1 ] || { echo "Usage: $0 pause [HOURS]" >&2; exit 2; }
    echo $(( $(date +%s) + hours * 3600 )) > "$PAUSE_FILE"
    echo "Watchdog paused until $(date -d @"$(cat "$PAUSE_FILE")" '+%Y-%m-%d %H:%M %Z'). Run '$0 resume' when done."
    exit 0 ;;
  resume)
    rm -f "$PAUSE_FILE" "$FAIL_FILE"
    echo "Watchdog resumed."
    exit 0 ;;
  status)
    until=$(paused_until)
    if [ -n "$until" ]; then echo "Paused until $(date -d @"$until" '+%Y-%m-%d %H:%M %Z')"; else echo "Active (not paused)"; fi
    echo "Consecutive failed health checks: $(cat "$FAIL_FILE" 2>/dev/null || echo 0)"
    echo "Service: $(systemctl is-active "$SERVICE")"
    exit 0 ;;
  check) ;;
  *) echo "Usage: $0 [check | pause [HOURS] | resume | status]" >&2; exit 2 ;;
esac

until=$(paused_until)
if [ -n "$until" ]; then
  log "Paused until $(date -d @"$until" '+%Y-%m-%d %H:%M %Z'); nothing checked"
  exit 0
fi

# A deploy restarts the application itself; stay out of its way.
exec 9>"$DEPLOY_LOCK"
if ! flock -n 9; then
  log "Deploy in progress; nothing checked"
  exit 0
fi
exec 9>&-

state=$(systemctl show "$SERVICE" -p ActiveState --value)
case "$state" in
  activating|deactivating|reloading)
    log "Service is $state; nothing checked"
    exit 0 ;;
  inactive|failed)
    log "Service is $state; starting it"
    rm -f "$FAIL_FILE"
    systemctl reset-failed "$SERVICE" 2>/dev/null || true
    if systemctl start "$SERVICE"; then
      alert "JukeANator was down and has been restarted (app.jukeanator.com)" \
        "The watchdog found $SERVICE $state at $(date '+%Y-%m-%d %H:%M:%S %Z') and started it again. MySQL: $(systemctl is-active mysql)."
    else
      alert "JukeANator is DOWN and could not be started (app.jukeanator.com)" \
        "The watchdog found $SERVICE $state at $(date '+%Y-%m-%d %H:%M:%S %Z') and 'systemctl start' failed. MySQL: $(systemctl is-active mysql). It will try again in a minute."
    fi
    exit 0 ;;
esac

# Running: give a fresh start time to come up before judging it.
started=$(systemctl show "$SERVICE" -p ActiveEnterTimestampMonotonic --value)
now_mono=$(awk '{printf "%d", $1 * 1000000}' /proc/uptime)
if [ -n "$started" ] && [ "$started" -gt 0 ] && [ $(( (now_mono - started) / 1000000 )) -lt "$GRACE_SECONDS" ]; then
  exit 0
fi

code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 "$HEALTH_URL" || true)
if [ "$code" = "200" ]; then
  if [ -f "$FAIL_FILE" ]; then
    log "Application answering again after $(cat "$FAIL_FILE") failed check(s)"
    rm -f "$FAIL_FILE"
  fi
  exit 0
fi

failures=$(( $(cat "$FAIL_FILE" 2>/dev/null || echo 0) + 1 ))
echo "$failures" > "$FAIL_FILE"
log "Health check failed ($HEALTH_URL answered '${code:-nothing}'); $failures of $FAIL_LIMIT"
if [ "$failures" -ge "$FAIL_LIMIT" ]; then
  log "Application not answering; restarting $SERVICE"
  rm -f "$FAIL_FILE"
  alert "JukeANator stopped answering and is being restarted (app.jukeanator.com)" \
    "$HEALTH_URL answered '${code:-nothing}' on $FAIL_LIMIT checks in a row (one a minute), so the watchdog restarted $SERVICE at $(date '+%Y-%m-%d %H:%M:%S %Z'). The log lines below are from before the restart."
  systemctl restart "$SERVICE" || log "Restart failed"
fi
exit 0
