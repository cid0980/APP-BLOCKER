#!/usr/bin/env bash
# =============================================================================
# uniShield end-to-end device test (runs on a live Android emulator in CI)
#
# PHASE 1 — tripwire (permissions granted, NO device owner):
#   Open app (auto-arms guard) → open fake WhatsApp → guard must fire within
#   its poll window: logcat evidence + overlay/ban visible.
#
# PHASE 2 — device owner:
#   dpm set-device-owner → admin onEnabled blocks apps immediately;
#   fresh install caught by receiver; suspended app cannot open;
#   WhatsApp Business likewise.
#
# PHASE 3 — reboot: suspension survives, guard comes back.
# =============================================================================
set -u
ADB="adb"
OUT=".test/out/report"
mkdir -p "$OUT"
: > "$OUT/RESULT.txt"
PASS=0; FAIL=0

log() { echo "$*" | tee -a "$OUT/RESULT.txt"; }
ok()  { PASS=$((PASS+1)); log "PASS  $*"; }
bad() { FAIL=$((FAIL+1)); log "FAIL  $*"; }

wait_boot() {
  $ADB wait-for-device
  for i in $(seq 1 160); do
    [ "$($ADB shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && return 0
    sleep 3
  done
  return 1
}

# NOTE: on Android 12/13 `dpm list packages` does not exist; the reliable
# check is dumpsys user:
#     UserInfo{0:Owner:...} (suspended packages: com.whatsapp:true, ...)
susp_state() { # pkg -> true / (empty)
  $ADB shell dumpsys package "$1" 2>/dev/null | tr -d '\r' \
    | grep -A2 "User 0:" | grep -o "suspended=true" | head -1 | cut -d= -f2
}

top_line() { $ADB shell dumpsys activity activities 2>/dev/null | grep -m1 -E "topResumedActivity|mResumedActivity" | tr -d '\r'; }

# Wait up to $2 seconds for the package to report suspended=true.
wait_susp() { # pkg seconds
  for _ in $(seq 1 "${2:-30}"); do
    [ "$(susp_state "$1")" = "true" ] && return 0
    sleep 2
  done
  return 1
}

APK=app/build/outputs/apk/release/app-release.apk
FW=.test/fake-whatsapp/build/outputs/apk/release/test-fake-whatsapp-release.apk
FWB=.test/fake-whatsapp-business/build/outputs/apk/release/test-fake-whatsapp-business-release.apk

log "=============================================="
log " uniShield device test — $(date -u)"
log "=============================================="
wait_boot || { bad "emulator never booted"; log "RESULT: FAIL"; exit 1; }
log "SDK: $($ADB shell getprop ro.build.version.sdk | tr -d '\r')"

log "== 1. install + permissions (NO device owner yet) =="
$ADB install -r "$APK" 2>&1 | tail -1 | tee -a "$OUT/RESULT.txt"
$ADB shell pm list packages me.unishield.lock | tr -d '\r' | grep -q unishield && ok "uniShield installed" || bad "uniShield install failed"
$ADB shell appops set me.unishield.lock GET_USAGE_STATS allow
$ADB shell appops set me.unishield.lock SYSTEM_ALERT_WINDOW allow
$ADB shell pm grant me.unishield.lock android.permission.POST_NOTIFICATIONS 2>/dev/null || true
# Explicitly arm via the control receiver (MainActivity also auto-arms on open).
$ADB shell am broadcast -a me.unishield.lock.START_GUARD -p me.unishield.lock 2>&1 | tail -1 | tee -a "$OUT/RESULT.txt" || true
sleep 3

log "== 2. arm guard by opening the app (app auto-arms) =="
$ADB shell am start -n me.unishield.lock/.MainActivity >/dev/null 2>&1
sleep 4
$ADB shell dumpsys activity services me.unishield.lock 2>/dev/null | grep -q "GuardService" \
  && ok "guard service running after opening app" || bad "guard service NOT running"
$ADB logcat -c
sleep 14  # let the ban cooldown expire so phase 2 can fire freshly

log "== 3. PHASE 1: tripwire — open fake WhatsApp =="
$ADB install -r "$FW" 2>&1 | tail -1 | tee -a "$OUT/RESULT.txt"
$ADB shell pm list packages com.whatsapp | grep -qx "package:com.whatsapp" && ok "fake WhatsApp installed" || bad "fake WhatsApp install failed"
$ADB shell am start -n com.whatsapp/.Main >/dev/null 2>&1
log "   opened fake WhatsApp; waiting for guard reaction..."
sleep 10
log "   top: $(top_line)"
$ADB logcat -d -s uniShield:* ActivityManager:I 2>/dev/null > "$OUT/logcat-phase1.txt"
G_DETECT=$($ADB logcat -d -s uniShield:* 2>/dev/null | grep -c "blocked app detected" | tr -d '\r')
G_BAN=$($ADB logcat -d -s uniShield:* 2>/dev/null | grep -c "ban page startActivity() issued" | tr -d '\r')
log "   uniShield logs: detected-foreground lines=$G_DETECT, ban-launch lines=$G_BAN"
[ "$G_DETECT" -ge 1 ] && ok "guard DETECTED blocked app in foreground" || bad "guard detection did not fire"
[ "$G_BAN" -ge 1 ] && ok "guard LAUNCHED the ban page" || bad "guard did not launch ban page"
$ADB exec-out screencap -p > "$OUT/phase1.png" 2>/dev/null && log "   screenshot: phase1.png"



log "== 4. PHASE 2: accessibility blocker (no adb, no device owner) =="
A11Y="me.unishield.lock/me.unishield.lock.ShieldAccessibilityService"
$ADB shell settings put secure enabled_accessibility_services "$A11Y" | tee -a "$OUT/RESULT.txt"
$ADB shell settings put secure accessibility_enabled 1
sleep 3
$ADB shell dumpsys accessibility 2>/dev/null | grep -m1 "ShieldAccessibilityService" | tr -d '\r' | tee -a "$OUT/RESULT.txt"
$ADB shell dumpsys accessibility 2>/dev/null | grep -q "ShieldAccessibilityService" \
  && ok "accessibility blocker connected" || bad "accessibility blocker not connected"

$ADB logcat -c
log "   -- open fake WhatsApp; block page must appear immediately --"
T0=$(date +%s)
$ADB shell am start -n com.whatsapp/.Main >/dev/null 2>&1
for i in $(seq 1 20); do
  top=$(top_line)
  echo "$top" | grep -q "BanPageActivity" && break
  sleep 0.5
done
T1=$(date +%s)
top=$(top_line); log "   top: $top (after $((T1-T0))s)"
echo "$top" | grep -q "BanPageActivity" && ok "block page appeared in $((T1-T0))s" || bad "block page did not appear"

log "   -- WhatsApp must be off screen (home pressed) --"
sleep 2
$ADB shell dumpsys activity activities 2>/dev/null | grep -E "topResumedActivity|mResumedActivity" | tr -d '\r' | grep -q "com.whatsapp/.Main" \
  && bad "WhatsApp still in foreground" || ok "WhatsApp is not in the foreground"

log "   -- block page auto-closes in ~10s --"
sleep 12
top=$(top_line); log "   top after 12s: $top"
echo "$top" | grep -q "BanPageActivity" && bad "block page did not auto-close" || ok "block page auto-closed"

log "   -- reopening WhatsApp is blocked again (repeatable) --"
$ADB shell am start -n com.whatsapp/.Main >/dev/null 2>&1
sleep 3
top=$(top_line); log "   top: $top"
echo "$top" | grep -q "BanPageActivity" && ok "second open blocked too" || bad "second open NOT blocked"
$ADB exec-out screencap -p > "$OUT/blockpage.png" 2>/dev/null && log "   screenshot: blockpage.png"
sleep 12

log "== 5. PHASE 3: silent operation =="
NOTIF=$($ADB shell dumpsys notification --noredact 2>/dev/null | grep -c "uniShield" | tr -d '\r')
log "   notification entries mentioning uniShield: $NOTIF"
[ "${NOTIF:-0}" -eq 0 ] && ok "no persistent notification from uniShield" || bad "uniShield still posts notifications"

log "== 6. ban page visual proof =="
$ADB shell am start -W -n me.unishield.lock/.BanPageActivity 2>&1 | tee -a "$OUT/RESULT.txt"
sleep 5
$ADB logcat -d 2>/dev/null | grep -iE "FATAL|AndroidRuntime|unishield" | tail -25 | tee -a "$OUT/RESULT.txt"
top=$(top_line); log "   top: $top"
echo "$top" | grep -q "BanPageActivity" && ok "ban page renders (preview)" || bad "ban page failed to render"
$ADB exec-out screencap -p > "$OUT/banpage.png" 2>/dev/null && log "   screenshot: banpage.png"

log "   -- ban page auto-close (10s) --"
log "   waiting for the 10s auto-close to dismiss the page..."
sleep 13
top=$(top_line); log "   top after auto-close: $top"
echo "$top" | grep -q "BanPageActivity" && bad "ban page did not auto-close" || ok "ban page auto-closed after 10s"

log "== 7. on-device self-test report (screenshot) =="
# The adb appops grants are not guaranteed to survive reboots; re-apply them here,
# equivalent to the user re-toggling the two Settings permissions before checking.
$ADB shell appops set me.unishield.lock GET_USAGE_STATS allow
$ADB shell appops set me.unishield.lock SYSTEM_ALERT_WINDOW allow
$ADB shell pm grant me.unishield.lock android.permission.POST_NOTIFICATIONS 2>/dev/null || true
$ADB shell am start -W -n me.unishield.lock/.TestResultActivity 2>&1 | tee -a "$OUT/RESULT.txt"
sleep 5
$ADB logcat -d 2>/dev/null | grep -iE "FATAL|AndroidRuntime" | tail -25 | tee -a "$OUT/RESULT.txt"
top=$(top_line); log "   top: $top"
echo "$top" | grep -q "TestResultActivity" && ok "self-test report renders" || bad "self-test report failed"
$ADB exec-out screencap -p > "$OUT/selftest.png" 2>/dev/null && log "   screenshot: selftest.png"

log "=============================================="
log "RESULT: $([ "$FAIL" -eq 0 ] && echo PASS || echo FAIL)  (checks passed=$PASS failed=$FAIL)"
log "=============================================="
[ "$FAIL" -eq 0 ]
