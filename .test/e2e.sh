#!/usr/bin/env bash
# =============================================================================
# uniShield end-to-end device test  (runs on a live Android emulator)
#
# Phase 1 — tripwire mode (no device owner):
#   Fake WhatsApp is launched → guard service must slam the ban page over it.
#
# Phase 2 — device-owner mode (the real deal):
#   Fresh install of the fake app → InstallReceiver must suspend it.
#   Launch attempt → must NOT reach foreground.
#   Reboot → suspension must survive.
#
# Every check writes PASS/FAIL lines to .test/out/report/RESULT.txt and a
# screenshot is captured as visual proof.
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
check_eq() { if [ "$2" = "$3" ]; then ok "$1 (=$3)"; else bad "$1 (expected '$2', got '$3')"; fi; }

wait_boot() {
  $ADB wait-for-device
  for i in $(seq 1 160); do
    [ "$($ADB shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && return 0
    sleep 3
  done
  return 1
}

top_activity() {
  $ADB shell dumpsys activity activities 2>/dev/null \
    | grep -m1 -E "topResumedActivity|mResumedActivity" | tr -d '\r'
}

is_suspended() { # pkg
  $ADB shell dpm list packages --suspended 2>/dev/null | tr -d '\r' | grep -q "$1"
}

log "=============================================="
log " uniShield device test started $(date -u)"
log "=============================================="

log "== 1. boot =="
wait_boot || { bad "emulator never booted"; log "RESULT: FAIL"; exit 1; }
API=$($ADB shell getprop ro.build.version.sdk | tr -d '\r')
log "API level: $API"

log "== 2. install uniShield + fake WhatsApp =="
$ADB install -r app/build/outputs/apk/release/app-release.apk 2>&1 | tail -1 | tee -a "$OUT/RESULT.txt"
check_eq "uniShield installed" "package:me.unishield.lock" \
  "$($ADB shell pm list packages me.unishield.lock | tr -d '\r')"
$ADB install -r .test/out/fake-whatsapp.apk 2>&1 | tail -1 | tee -a "$OUT/RESULT.txt"
check_eq "fake WhatsApp installed" "package:com.whatsapp" \
  "$($ADB shell pm list packages com.whatsapp | tr -d '\r')"

log "== 3. grant usage access + overlay (needed for tripwire mode) =="
$ADB shell appops set me.unishield.lock GET_USAGE_STATS allow 2>&1 | tee -a "$OUT/RESULT.txt"
$ADB shell appops set me.unishield.lock SYSTEM_ALERT_WINDOW allow 2>&1 | tee -a "$OUT/RESULT.txt"
$ADB shell am start -n me.unishield.lock/.MainActivity >/dev/null 2>&1
sleep 2

log "== 4. PHASE 1: tripwire with NO device owner =="
# start the guard service by tapping Start in the app UI
$ADB shell am start-service -n me.unishield.lock/.GuardService 2>&1 | tee -a "$OUT/RESULT.txt" || \
  $ADB shell am start-foreground-service -n me.unishield.lock/.GuardService >/dev/null 2>&1
sleep 2
running=$($ADB shell dumpsys activity services me.unishield.lock 2>/dev/null | grep -c "GuardService" | tr -d '\r')
log "service instances in dumpsys: $running"

log "-- launching fake WhatsApp --"
$ADB shell am start -n com.whatsapp/.Main >/dev/null 2>&1
sleep 5
top=$(top_activity)
log "top activity: $top"
if echo "$top" | grep -q "me.unishield.lock"; then
  ok "ban page replaced WhatsApp (tripwire works)"
else
  bad "ban page did NOT appear over WhatsApp"
fi
$ADB exec-out screencap -p > "$OUT/phase1-banpage.png" 2>/dev/null && log "screenshot: phase1-banpage.png"

log "== 5. PHASE 2: device owner =="
do_out=$($ADB shell dpm set-device-owner me.unishield.lock/.AdminReceiver 2>&1 | tr -d '\r')
log "dpm output: $do_out"
if echo "$do_out" | grep -qi "Success"; then
  ok "became device owner"
else
  bad "could not become device owner"
fi

log "-- fresh install must be auto-blocked by the receiver --"
$ADB shell pm uninstall com.whatsapp >/dev/null 2>&1
$ADB install -r .test/out/fake-whatsapp.apk >/dev/null 2>&1
sleep 4
if is_suspended com.whatsapp; then
  ok "InstallReceiver suspended the fresh install"
else
  bad "fresh install was NOT suspended"
fi

log "-- launch attempt on suspended app --"
$ADB shell am start -n com.whatsapp/.Main >/dev/null 2>&1
sleep 3
top=$(top_activity)
log "top activity: $top"
if echo "$top" | grep -q "com.whatsapp"; then
  bad "suspended app reached the foreground"
else
  ok "suspended app cannot open"
fi

log "-- WhatsApp Business path --"
$ADB install -r .test/out/fake-whatsapp-business.apk >/dev/null 2>&1
sleep 4
if is_suspended com.whatsapp.w4b; then
  ok "WhatsApp Business suspended too"
else
  bad "WhatsApp Business was NOT suspended"
fi

log "== 6. reboot persistence =="
$ADB reboot
sleep 15
wait_boot || bad "reboot failed"
if is_suspended com.whatsapp; then
  ok "suspension survived reboot"
else
  bad "suspension LOST after reboot"
fi

log "== 7. ban page screenshot (final) =="
$ADB shell am start -n me.unishield.lock/.BanPageActivity >/dev/null 2>&1
sleep 3
$ADB exec-out screencap -p > "$OUT/banpage.png" 2>/dev/null && log "screenshot: banpage.png"
top=$(top_activity)
log "top activity on ban page: $top"
echo "$top" | grep -q "me.unishield.lock" && ok "ban page renders" || bad "ban page failed to render"

log "=============================================="
log "RESULT: $([ "$FAIL" -eq 0 ] && echo PASS || echo FAIL)  (checks passed=$PASS failed=$FAIL)"
log "=============================================="
[ "$FAIL" -eq 0 ]
