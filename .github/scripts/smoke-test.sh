#!/usr/bin/env bash
# Smoke test on an Android emulator: install, become the default SMS app, receive SMS,
# "share as SMS" intents, Persian UI, screenshots, and a crash check.
# Usage: smoke-test.sh <apk> <api-level>
set -u
APK="$1"; API="$2"
PKG=com.smscore.app
OUT="smoke/api$API"; mkdir -p "$OUT"
FAILED=0
pass() { echo "PASS: $1" | tee -a "$OUT/result.txt"; }
fail() { echo "::error::API $API: $1"; echo "FAIL: $1" | tee -a "$OUT/result.txt"; FAILED=1; }
note() { echo "NOTE: $1" | tee -a "$OUT/result.txt"; }
shot() { sleep "${2:-3}"; adb exec-out screencap -p > "$OUT/$1.png" || true; }
resumed() { adb shell dumpsys activity activities | grep -E "mResumedActivity|topResumedActivity|ResumedActivity:" | head -1; }

adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell input keyevent 82 || true

echo "Android API $API, device $(adb shell getprop ro.product.model)" > "$OUT/result.txt"

# 1. Install
if adb install -r -g "$APK" > "$OUT/install.txt" 2>&1; then pass "install"; else fail "install ($(tail -1 "$OUT/install.txt"))"; exit 1; fi

# 2. Default SMS app (what the user does in the role dialog) and permissions
echo "--- role before: $(adb shell cmd role get-role-holders android.app.role.SMS 2>&1)"
for attempt in 1 2 3; do
  echo "--- add-role-holder attempt $attempt:"; adb shell cmd role add-role-holder --user 0 android.app.role.SMS "$PKG" 0 2>&1 | head -5
  sleep 3
  adb shell cmd role get-role-holders --user 0 android.app.role.SMS 2>&1 | grep -q "$PKG" && break
done
echo "--- role after: $(adb shell cmd role get-role-holders --user 0 android.app.role.SMS 2>&1)"
if adb shell cmd role get-role-holders --user 0 android.app.role.SMS | grep -q "$PKG"; then pass "default SMS app role"; else
  fail "could not become the default SMS app"
  adb logcat -d | grep -iE "Role|qualif" | grep -iE "sms|smscore" | tail -20
fi
for p in READ_SMS SEND_SMS RECEIVE_SMS RECEIVE_MMS RECEIVE_WAP_PUSH READ_CONTACTS READ_PHONE_STATE POST_NOTIFICATIONS; do
  adb shell pm grant "$PKG" "android.permission.$p" > /dev/null 2>&1 || true
done

# 3. Launch
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null
shot 01_launch 6
if adb shell pidof "$PKG" > /dev/null; then pass "app starts"; else fail "app not running after launch"; fi

# 4. Receive SMS (through the emulator's modem, like a real network SMS)
adb emu sms send 5551234 "Hello from the emulator test" > /dev/null
adb emu sms send 5551234 "Second message, same sender" > /dev/null
adb emu sms send 3000123 "Your code is 482913" > /dev/null
sleep 8
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null
shot 02_after_receiving_sms 4
if adb shell content query --uri content://sms/inbox --projection address 2>/dev/null | grep -q 5551234; then
  pass "incoming SMS saved to the phone's SMS store"
else
  note "could not read the SMS store from the test shell (check screenshot 02)"
fi

# 5. Share as SMS from another app (three common forms)
adb shell am start -W -a android.intent.action.SENDTO -d "smsto:5551234?body=Shared%20text" > /dev/null
shot 03_share_sendto
resumed | grep -q "$PKG" && pass "share: SENDTO smsto:" || fail "share: SENDTO smsto: did not open SMS Core"
adb shell am start -W -a android.intent.action.VIEW -d "sms:5550001,5550002?body=Two%20recipients" > /dev/null
shot 04_share_view_two_recipients
echo "--- resumed: $(resumed)"
resumed | grep -q "$PKG" && pass "share: VIEW sms: with two numbers" || fail "share: VIEW sms: did not open SMS Core"
adb shell am start -W -a android.intent.action.SEND -t vnd.android-dir/mms-sms --es address 5559999 --es sms_body Legacy > /dev/null
shot 05_share_legacy_type
echo "--- resumed: $(resumed)"
resumed | grep -q "$PKG" && pass "share: legacy mms-sms type" || fail "share: legacy mms-sms type did not open SMS Core"
adb shell am start -W -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "Plain share" > /dev/null
shot 06_share_plain_text
adb shell input keyevent 4

# 6. Persian (right-to-left) UI, Android 13+ per-app language
if [ "$API" -ge 33 ]; then
  adb shell cmd locale set-app-locales "$PKG" --locales fa-IR > /dev/null 2>&1 || true
  adb shell am force-stop "$PKG"
  adb shell am start -W -n "$PKG/.MainActivity" > /dev/null
  shot 07_persian_rtl 5
  adb shell cmd locale set-app-locales "$PKG" --locales en-US > /dev/null 2>&1 || true
fi

# 7. Crashes or freezes
adb logcat -d > "$OUT/logcat.txt"
if grep -E "FATAL EXCEPTION" -A3 "$OUT/logcat.txt" | grep -q "$PKG"; then fail "app crashed (see logcat.txt)"; else pass "no crash"; fi
if grep -q "ANR in $PKG" "$OUT/logcat.txt"; then fail "app froze (ANR)"; else pass "no freeze"; fi

cat "$OUT/result.txt"
exit $FAILED
