#!/bin/bash
# LARES  |  Copyright (c) 2026 Yannie D. Forest. All rights reserved.
# NO LICENCE IS GRANTED. See LICENCE.txt.
#
# Run by the cloud build inside an Android emulator: install the app, start it
# in a test mode, and wait for its page to report what it holds.
# From 0.15 a code is set for the emulator's lock screen first, and given each
# time Lares asks for it. With "store" after the app, only the device's own
# store is tried: for older Androids, whose web view is too old for the page.
#   emulator_selftest.sh <app.apk> [store]
set -uo pipefail
APK="$1"
ONLY="${2:-}"
APP_ID="$(python3 -c "import json;print(json.load(open('app.json')).get('app_id','com.yannieforest.nexus'))" 2>/dev/null || echo com.yannieforest.nexus)"
SUMMARY="${GITHUB_STEP_SUMMARY:-/dev/null}"
adb wait-for-device
echo "Installing $(du -h "$APK" | cut -f1) app ($APP_ID)..."
adb install -r "$APK" || { echo "::error::the app did not install on the emulator"; exit 1; }
adb shell svc power stayon true
# Android 7 has no such command; there the store is tried without a question
adb shell locksettings set-pin 1234 || echo "This Android takes no code from here."
adb logcat -c
if [ "$ONLY" = store ]; then WHAT=nexus_vaulttest; DONE="LARES_SELFTEST VAULT"; else WHAT=nexus_selftest; DONE="LARES_SELFTEST PAGE"; fi
adb shell am start -n "$APP_ID/com.yannieforest.nexus.MainActivity" --ez "$WHAT" true
SEEN=0
for i in $(seq 1 150); do
  adb logcat -d -s NexusPage:V LaresVault:V AndroidRuntime:E > selftest.log 2>&1 || true
  if grep -q "$DONE" selftest.log; then break; fi
  # each time Lares asks for the code, the right one is given
  NOW=$(grep -c "LaresVault: asks" selftest.log || true)
  if [ "${NOW:-0}" -gt "$SEEN" ]; then
    SEEN=$NOW
    sleep 2
    adb exec-out screencap -p > asks.png 2> /dev/null || true
    adb shell input text 1234
    adb shell input keyevent 66
  fi
  sleep 1
done
adb logcat -d -s NexusPage:V LaresVault:V AndroidRuntime:E > selftest.log 2>&1 || true
echo "---------------- what the app said ----------------"
tail -40 selftest.log
echo "---------------------------------------------------"
if [ "$ONLY" = store ]; then
  line=$(grep "$DONE" selftest.log | tail -1)
  [ -n "$line" ] || { echo "::error::the store was not tried to its end on this Android"; exit 1; }
  echo "${line#*LARES_SELFTEST VAULT }" | python3 -c '
import json, sys
r = json.loads(sys.stdin.read().strip())
look = r.get("look") or {}
def good(s): return r.get(s + "opened") is True and r.get(s + "opened again") is True and r.get(s + "changed refused") is True and r.get(s + "forgotten") == "changed"
asks = look.get("by") in ("code", "finger")
ok = look.get("on") is True and good("quiet ") and (good("asked ") or not asks)
print("### The device\x27s own store on Android %s: %s" % (r.get("android"), "passed" if ok else "FAILED"))
print("* It answers: %s; its keys in hardware: %s; how it can ask: %s" % (look.get("on"), look.get("hard"), look.get("by")))
print("* Sealed, opened, a changed one refused, forgotten: %s" % ("yes" if good("quiet ") else "NO"))
print("* The same after the code of the lock screen: %s" % ("yes" if good("asked ") else "NO" if asks else "this Android could not ask here"))
if not ok: print("* What was said: %s" % json.dumps(r))
sys.exit(0 if ok else 1)' >> "$SUMMARY" || { echo "::error::the store on this Android did not do what it should: $line"; exit 1; }
  exit 0
fi
line=$(grep "LARES_SELFTEST PAGE" selftest.log | tail -1)
if [ -z "$line" ] || ! adb shell pidof "$APP_ID" > /dev/null 2>&1; then
  grep -E "FATAL|AndroidRuntime" selftest.log | head -5 | while IFS= read -r l; do echo "::error::$l"; done
  echo "::error::the app's page did not load on the emulator (see the log above)"
  exit 1
fi
json="${line#*LARES_SELFTEST PAGE }"
echo "$json" | python3 -c '
import json, sys
r = json.loads(sys.stdin.read().strip())
c = r.get("crypto") or {}
need = ("secure", "subtle", "storage", "aes", "raw", "ecdsa", "pkcs8", "reimport", "spki", "ecdh", "hkdf", "argon", "noscript", "nofetch", "walk", "sheet", "quiet", "here")
yes = lambda k: "yes" if c.get(k) is True else "NO"
cok = c.get("done") is True and all(c.get(k) is True for k in need)
ok = r.get("title") == "Lares" and r.get("sound") and r.get("drawing") and r.get("app") == "android" and cok
print("### Android emulator test %s" % ("passed: the page loaded inside the app, with what the sign-in needs" if ok else "FAILED"))
print("* Title %s; sounds %s; drawings %s; the app is reachable from the page: %s; %s characters" % (r.get("title"), r.get("sound"), r.get("drawing"), r.get("app"), r.get("chars")))
print("* What the sign-in needs, at %s: a secure context %s; the browser\x27s cryptography %s; storage %s; PBKDF2 and AES-GCM %s (100,000 rounds in %s ms); "
      "a key of 32 bytes %s; ECDSA P-256 %s, its key exported %s, taken back %s, its public half %s%s"
      % (c.get("href", "?"), yes("secure"), yes("subtle"), yes("storage"), yes("aes"), c.get("ms", "?"), yes("raw"), yes("ecdsa"),
         yes("pkcs8"), yes("reimport"), yes("spki"), ("; error: " + c["error"]) if c.get("error") else ""))
print("* From 0.12: ECDH %s; HKDF %s; Argon2id\x27s known answer %s (19 MB worked through twice in %s ms); a worker of its own: %s" % (yes("ecdh"), yes("hkdf"), yes("argon"), c.get("argonms", "?"), yes("worker")))
print("* The page\x27s own rules: a script put into it does not run %s; no address is asked %s" % (yes("noscript"), yes("nofetch")))
print("* A household made at the door, and something kept in a room and read again: %s, with %s, holding the keys %s, in %s ms" % (yes("walk"), c.get("kdf", "?"), c.get("held", "?"), c.get("walkms", "?")))
print("* From 0.13, a recovery sheet made in the app, and the space opened again by the ten words and the sheet together: %s, in %s ms" % (yes("sheet"), c.get("sheetms", "?")))
st = c.get("store") or {}
print("* From 0.15, the device\x27s own store: %s; its keys in hardware: %s; it can ask by: %s; someone who opens straight away, their key sealed by it: %s, in %s ms" % ("answers" if st.get("on") else "NONE", st.get("hard"), st.get("by"), yes("quiet"), c.get("storems", "?")))
print("* The code of the lock screen asked for beside the passkey: %s%s" % (yes("here"), "" if c.get("here") else " (" + str(c.get("heresaid") or c.get("error") or "not reached") + ")"))
sys.exit(0 if ok else 1)' >> "$SUMMARY" || { echo "::error::the page on the emulator did not hold what it should: $json"; exit 1; }
if grep -q "page: " selftest.log; then
  echo "::warning::the page reported script errors on the emulator: $(grep "page: " selftest.log | head -2 | tr '\n' ' ')"
fi
exit 0
