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



log "== 4. PHASE 2: device owner enforcement =="
do_out=$($ADB shell dpm set-device-owner me.unishield.lock/.AdminReceiver 2>&1 | tr -d '\r')
log "   dpm: $do_out"
echo "$do_out" | grep -qi "Success" && ok "device owner set" || bad "device owner not set"
sleep 5
$ADB logcat -d -s uniShield:* 2>/dev/null | tail -20 | tee -a "$OUT/RESULT.txt"
PROCS=$($ADB shell ps -A 2>/dev/null | grep unishield | tr -d '\r' | tr '\n' ' ')
log "   app process(es): $PROCS"
log "   dumpsys package User0 block:"
$ADB shell dumpsys package com.whatsapp 2>/dev/null | tr -d '\r' | grep -A3 "User 0:" | tee -a "$OUT/RESULT.txt"
st=$(susp_state com.whatsapp)
log "   com.whatsapp suspended state right after ownership: ${st:-missing}"
[ "${st:-}" = "true" ] && ok "app blocked immediately on becoming device owner" || bad "app not blocked after device owner"

log "   -- reopen app (fresh process sees device-owner state) --"
$ADB shell am force-stop me.unishield.lock
sleep 1
$ADB shell am start -W -n me.unishield.lock/.MainActivity 2>&1 | tee -a "$OUT/RESULT.txt"
sleep 8
$ADB logcat -d -s uniShield:* 2>/dev/null | tail -12 | tee -a "$OUT/RESULT.txt"
st=$(susp_state com.whatsapp)
[ "${st:-}" = "true" ] && ok "app blocked after re-arm" || bad "still not blocked after re-arm"

log "   -- fresh install must be auto-suspended by receiver --"
$ADB shell pm uninstall com.whatsapp >/dev/null 2>&1
$ADB install -r "$FW" >/dev/null 2>&1
sleep 5
log "   dumpsys user: $($ADB shell dumpsys user 2>/dev/null | tr -d '\r' | grep -o 'suspended packages: *[^)]*' | head -1)"
st=$(susp_state com.whatsapp)
[ "${st:-}" = "true" ] && ok "fresh install auto-suspended" || bad "fresh install NOT suspended"

log "   -- suspended app cannot reach foreground --"
$ADB shell am start -n com.whatsapp/.Main >/dev/null 2>&1
sleep 3
top=$(top_line); log "   top: $top"
echo "$top" | grep -q "com.whatsapp/.Main}" && bad "suspended app reached foreground" || ok "suspended app cannot open"

log "   -- WhatsApp Business --"
$ADB install -r "$FWB" >/dev/null 2>&1
sleep 5
stb=$(susp_state com.whatsapp.w4b)
[ "${stb:-}" = "true" ] && ok "WhatsApp Business auto-suspended" || bad "WhatsApp Business NOT suspended"

log "== 5. PHASE 3: reboot persistence =="
$ADB reboot
sleep 20
wait_boot || bad "reboot failed"
st=$(susp_state com.whatsapp); stb=$(susp_state com.whatsapp.w4b)
log "   after reboot: wa=${st:-missing} w4b=${stb:-missing}"
[ "${st:-}" = "true" ] && [ "${stb:-}" = "true" ] && ok "suspension survived reboot" || bad "suspension LOST after reboot"

log "   -- guard auto-restart after reboot --"
sleep 30
$ADB shell dumpsys activity services me.unishield.lock 2>/dev/null | grep -q "GuardService" \
  && ok "guard auto-restarted after reboot" || bad "guard did not restart"

log "== 6. ban page visual proof =="
$ADB shell am start -W -n me.unishield.lock/.MainActivity --ez preview_ban true 2>&1 | tee -a "$OUT/RESULT.txt"
sleep 5
$ADB logcat -d 2>/dev/null | grep -iE "FATAL|AndroidRuntime|unishield" | tail -25 | tee -a "$OUT/RESULT.txt"
top=$(top_line); log "   top: $top"
echo "$top" | grep -q "BanPageActivity" && ok "ban page renders (preview)" || bad "ban page failed to render"
$ADB exec-out screencap -p > "$OUT/banpage.png" 2>/dev/null && log "   screenshot: banpage.png"

log "== 7. on-device self-test report (screenshot) =="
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
