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



log "== 4. PHASE 2: device owner enforcement =="
# Install WhatsApp Business BEFORE ownership so the boot apply covers both apps.
$ADB install -r "$FWB" >/dev/null 2>&1
do_out=$($ADB shell dpm set-device-owner me.unishield.lock/.AdminReceiver 2>&1 | tr -d '\r')
log "   dpm: $do_out"
echo "$do_out" | grep -qi "Success" && ok "device owner set" || bad "device owner not set"

# A already-running app process can't see the new device-owner state, so a
# reboot is the real-world step that arms enforcement (BootReceiver +
# service onCreate applyMode). Same as the README instructs.
log "   -- reboot to arm device-owner enforcement (real-world step) --"
$ADB reboot
sleep 20
wait_boot || bad "reboot failed"
sleep 25
$ADB shell am start -n me.unishield.lock/.MainActivity >/dev/null 2>&1
sleep 10
$ADB logcat -d -s uniShield:* 2>/dev/null | tail -15 | tee -a "$OUT/RESULT.txt"
wait_susp com.whatsapp 30 || true
st=$(susp_state com.whatsapp); stb=$(susp_state com.whatsapp.w4b)
log "   after device-owner boot: wa=${st:-false} w4b=${stb:-false}"
[ "${st:-}" = "true" ] && ok "WhatsApp suspended after ownership boot" || bad "WhatsApp NOT suspended after ownership boot"
[ "${stb:-}" = "true" ] && ok "WhatsApp Business suspended after ownership boot" || bad "WhatsApp Business NOT suspended"

log "   -- suspended app cannot reach foreground --"
$ADB shell am start -n com.whatsapp/.Main >/dev/null 2>&1
sleep 3
top=$(top_line); log "   top: $top"
echo "$top" | grep -qE "com\.whatsapp/\.Main( |\}|$)" && bad "suspended app reached foreground" || ok "suspended app cannot open"

log "   -- fresh install must be auto-blocked (receiver OR self-heal) --"
$ADB shell pm uninstall com.whatsapp 2>&1 | tee -a "$OUT/RESULT.txt"
sleep 1
$ADB install -r "$FW" 2>&1 | tail -1 | tee -a "$OUT/RESULT.txt"
T0=$(date +%s)
if wait_susp com.whatsapp 40; then
  T1=$(date +%s)
  ok "fresh install auto-blocked in $((T1-T0))s"
else
  bad "fresh install NOT blocked within 40s"
fi
log "   receiver evidence:"
$ADB logcat -d -s uniShield:* 2>/dev/null | grep -E "blocked com.whatsapp|suspend request" | tail -5 | tee -a "$OUT/RESULT.txt"

log "== 5. PHASE 3: reboot persistence =="
$ADB reboot
sleep 20
wait_boot || bad "reboot failed"
wait_susp com.whatsapp 40 && WA_OK=1 || WA_OK=0
wait_susp com.whatsapp.w4b 20 && W4B_OK=1 || W4B_OK=0
st=$(susp_state com.whatsapp); stb=$(susp_state com.whatsapp.w4b)
log "   after reboot: wa=${st:-false} w4b=${stb:-false}"
[ "$WA_OK" = "1" ] && ok "suspension survived reboot" || bad "suspension LOST after reboot"
[ "$W4B_OK" = "1" ] && ok "WhatsApp Business still suspended" || bad "WhatsApp Business not suspended"

log "   -- guard auto-restart after reboot --"
sleep 30
$ADB shell dumpsys activity services me.unishield.lock 2>/dev/null | grep -q "GuardService" \
  && ok "guard auto-restarted after reboot" || bad "guard did not restart"

log "   -- overlay/tripwire layer after reboot (open blocked app) --"
$ADB logcat -c
$ADB shell am start -n com.whatsapp/.Main >/dev/null 2>&1
sleep 8
$ADB logcat -d -s uniShield:* 2>/dev/null | tail -8 | tee -a "$OUT/RESULT.txt"
G_DETECT2=$($ADB logcat -d -s uniShield:* 2>/dev/null | grep -c "blocked app detected" | tr -d '\r')
if [ "${G_DETECT2:-0}" -ge 1 ]; then
  ok "guard still detecting blocked app after reboot"
else
  # expected when the app is suspended: it cannot launch, so nothing to detect
  top=$($ADB shell dumpsys activity activities 2>/dev/null | grep -m1 -E "topResumedActivity" | tr -d '\r')
  echo "$top" | grep -qE "com\.whatsapp/\.Main( |\})" \
    && bad "blocked app opened after reboot and guard was silent" \
    || ok "blocked app cannot open at all (suspension active, nothing to detect)"
fi

log "== 6. ban page visual proof =="
$ADB shell am start -W -n me.unishield.lock/.MainActivity --ez preview_ban true 2>&1 | tee -a "$OUT/RESULT.txt"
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
