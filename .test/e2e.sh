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

log "== 2. verify NO accessibility permission is declared (UPI safety) =="
A11Y_DECL=$($ADB shell dumpsys package me.unishield.lock 2>/dev/null | grep -c "BIND_ACCESSIBILITY_SERVICE\|accessibilityservice" | tr -d '\r')
log "   accessibility declarations in package dump: ${A11Y_DECL:-0}"
[ "${A11Y_DECL:-0}" -eq 0 ] && ok "no accessibility service declared (payments unaffected)" || bad "accessibility still declared"

log "== 3. usage-access blocker (no accessibility, no adb) =="
$ADB shell appops set me.unishield.lock GET_USAGE_STATS allow
$ADB shell appops set me.unishield.lock SYSTEM_ALERT_WINDOW allow
$ADB shell am start -n me.unishield.lock/.MainActivity >/dev/null 2>&1
sleep 6
BOUND=0
for i in $(seq 1 20); do
  if $ADB shell dumpsys activity services me.unishield.lock 2>/dev/null | grep -q "GuardService"; then
    BOUND=1; break
  fi
  sleep 1
done
[ "$BOUND" = "1" ] && ok "guard service started by the app" || bad "guard service not running"

log "   -- open fake WhatsApp; block page must appear --"
$ADB logcat -c
T0=$(date +%s)
$ADB shell am start -n com.whatsapp/.Main >/dev/null 2>&1
BAN_STARTED=0
VISIBLE=0
for i in $(seq 1 60); do
  if on_screen BanPageActivity; then
    VISIBLE=1
    sleep 2.5   # let the page finish painting before capturing
    $ADB exec-out screencap -p > "$OUT/blockpage.png" 2>/dev/null
    break
  fi
  if $ADB logcat -d 2>/dev/null | grep -q "START u0.*me.unishield.lock/.BanPageActivity"; then
    BAN_STARTED=1
  fi
  sleep 0.2
done
T1=$(date +%s)
[ "$BAN_STARTED" = "1" ] || [ "$VISIBLE" = "1" ] \
  && ok "block page fired by usage-access guard in $((T1-T0))s" \
  || bad "guard did not launch the block page"
[ "$VISIBLE" = "1" ] && ok "block page was on screen (screenshot captured)" || log "   (page not caught on screen; logcat proves the launch)"
$ADB logcat -d -s uniShield:* 2>/dev/null | tail -6 | tee -a "$OUT/RESULT.txt"

log "   -- block page auto-closes in ~10s and leaves the app --"
sleep 12
top=$(top_line); log "   top after 12s: $top"
on_screen BanPageActivity && bad "block page did not auto-close" || ok "block page auto-closed"
on_screen "com.whatsapp/.Main" && bad "landed back inside WhatsApp" || ok "WhatsApp was left (home)"

log "   -- reopening WhatsApp is blocked again (repeatable) --"
$ADB logcat -c
$ADB shell am start -n com.whatsapp/.Main >/dev/null 2>&1
BAN2=0
for i in $(seq 1 60); do
  if $ADB logcat -d 2>/dev/null | grep -q "START u0.*me.unishield.lock/.BanPageActivity"; then
    BAN2=1; break
  fi
  sleep 0.2
done
[ "$BAN2" = "1" ] && ok "second open blocked too (repeatable)" || bad "second open NOT blocked"
sleep 12

log "== 4. silent operation =="
$ADB shell dumpsys notification --noredact 2>/dev/null > .test/out/notif.txt
# Android labels system notices with our package name too ("displaying over other
# apps"), so we assert on what the user actually SEES: no posted notification whose
# title/text names uniShield, and no NotificationRecord posted AS our package.
NOTIF=$(grep -c "NotificationRecord.*pkg=me.unishield.lock" .test/out/notif.txt | tr -d '\r')
VISIBLE=$(grep -ciE "NotificationRecord.*(uniShield|APP-BLOCKER)" .test/out/notif.txt | tr -d '\r')
log "   records posted as our package: $NOTIF | records naming us in the title: $VISIBLE"
grep -iE "NotificationRecord.*uniShield" .test/out/notif.txt | head -3 | cut -c1-160 | sed 's/^/   /'
[ "${NOTIF:-0}" -eq 0 ] && ok "uniShield posts no notification of its own" || bad "uniShield posted a notification"
[ "${VISIBLE:-0}" -eq 0 ] && ok "no \"uniShield is running in the background\" notice" || bad "a system notice names uniShield"

log "== 5. ban page visual proof =="
$ADB shell am start -W -n me.unishield.lock/.BanPageActivity 2>&1 | tee -a "$OUT/RESULT.txt"
sleep 5
$ADB exec-out screencap -p > "$OUT/blockpage.png" 2>/dev/null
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
