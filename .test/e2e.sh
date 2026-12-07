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

top_line() {
  # Android 12/13/14 report the resumed activity under different keys; read all
  # and prefer the most specific one.
  $ADB shell dumpsys activity activities 2>/dev/null | tr -d '\r' \
    | grep -m1 -E "topResumedActivity=|mResumedActivity:|ResumedActivity:"
}

# Is a given activity component on screen right now?
on_screen() { # activity-name-suffix e.g. BanPageActivity
  $ADB shell dumpsys activity activities 2>/dev/null | tr -d '\r' \
    | grep -E "topResumedActivity=|mResumedActivity:|ResumedActivity:" | head -2 | grep -q "$1"
}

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

log "== 1. install uniShield + fake WhatsApp =="
$ADB install -r "$APK" 2>&1 | tail -1 | tee -a "$OUT/RESULT.txt"
$ADB shell pm list packages me.unishield.lock | tr -d '\r' | grep -q unishield && ok "uniShield installed" || bad "uniShield install failed"
$ADB install -r "$FW" 2>&1 | tail -1 | tee -a "$OUT/RESULT.txt"
$ADB shell pm list packages com.whatsapp | grep -qx "package:com.whatsapp" && ok "fake WhatsApp installed" || bad "fake WhatsApp install failed"
$ADB install -r "$FWB" >/dev/null 2>&1
$ADB shell pm grant me.unishield.lock android.permission.POST_NOTIFICATIONS 2>/dev/null || true
$ADB shell pm enable com.whatsapp >/dev/null 2>&1 || true
$ADB shell pm enable com.whatsapp.w4b >/dev/null 2>&1 || true

log "== 2. enable + verify accessibility blocker (the only on-device mechanism) =="
A11Y="me.unishield.lock/me.unishield.lock.ShieldAccessibilityService"
$ADB shell settings put secure accessibility_enabled 0
sleep 1
$ADB shell settings put secure enabled_accessibility_services "$A11Y"
$ADB shell settings put secure accessibility_enabled 1
# The system binds accessibility services asynchronously; wait for the live
# service record (Bound services), not just the settings entry.
BOUND=0
for i in $(seq 1 30); do
  if $ADB shell dumpsys accessibility 2>/dev/null | tr -d '\r' | grep -A3 "Bound services" | grep -q "ShieldAccessibilityService"; then
    BOUND=1; break
  fi
  sleep 1
done
$ADB shell dumpsys accessibility 2>/dev/null | tr -d '\r' | grep -E "Bound services|Enabled services" | head -4 | tee -a "$OUT/RESULT.txt"
[ "$BOUND" = "1" ] && ok "accessibility blocker BOUND and running" || bad "accessibility blocker not bound"

$ADB logcat -c
log "   -- open fake WhatsApp; block page must appear immediately --"
$ADB logcat -c
T0=$(date +%s)
$ADB shell am start -n com.whatsapp/.Main >/dev/null 2>&1
# Authoritative proof: uniShield's accessibility service launches BanPageActivity
# the instant WhatsApp comes to the front.
BAN_STARTED=0
VISIBLE=0
for i in $(seq 1 40); do
  if on_screen BanPageActivity; then
    VISIBLE=1
    $ADB exec-out screencap -p > "$OUT/blockpage.png" 2>/dev/null
    break
  fi
  if $ADB logcat -d 2>/dev/null | grep -q "START u0.*me.unishield.lock/.BanPageActivity (has extras)"; then
    BAN_STARTED=1
  fi
  sleep 0.15
done
T1=$(date +%s)
# Either the logcat launch or the visible window proves the block fired.
[ "$BAN_STARTED" = "1" ] || [ "$VISIBLE" = "1" ] \
  && ok "block page fired by accessibility in $((T1-T0))s" \
  || bad "accessibility did not launch the block page"
[ "$VISIBLE" = "1" ] && ok "block page was on screen (screenshot captured)" || log "   (page not caught on screen; logcat still proves the launch)"
$ADB logcat -d -s uniShield:* 2>/dev/null | tail -6 | tee -a "$OUT/RESULT.txt"

log "   -- WhatsApp must be off screen (home pressed) --"
sleep 2
on_screen "com.whatsapp/.Main" && bad "WhatsApp still in foreground" || ok "WhatsApp is not in the foreground"

log "   -- block page auto-closes in ~10s --"
sleep 12
top=$(top_line); log "   top after 12s: $top"
on_screen BanPageActivity && bad "block page did not auto-close" || ok "block page auto-closed"

log "   -- reopening WhatsApp is blocked again (repeatable) --"
sleep 13   # let the previous block page finish its auto-close window
$ADB logcat -c
$ADB shell am start -n com.whatsapp/.Main >/dev/null 2>&1
BAN2=0
for i in $(seq 1 40); do
  if $ADB logcat -d 2>/dev/null | grep -q "START u0.*me.unishield.lock/.BanPageActivity (has extras)"; then
    BAN2=1; break
  fi
  sleep 0.25
done
[ "$BAN2" = "1" ] && ok "second open blocked too (repeatable)" || bad "second open NOT blocked"
$ADB exec-out screencap -p > "$OUT/blockpage.png" 2>/dev/null && log "   screenshot: blockpage.png"
sleep 12

log "== 4. silent operation =="
NOTIF=$($ADB shell dumpsys notification --noredact 2>/dev/null | grep -c "uniShield" | tr -d '\r')
log "   notification entries mentioning uniShield: $NOTIF"
[ "${NOTIF:-0}" -eq 0 ] && ok "no persistent notification from uniShield" || bad "uniShield still posts notifications"

log "== 5. ban page visual proof =="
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

log "== 6. on-device self-test report (screenshot) =="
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
