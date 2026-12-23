#!/bin/bash
# LARES  |  Copyright (c) 2026 Yannie D. Forest. All rights reserved.
# NO LICENCE IS GRANTED. See LICENCE.txt.
#
# Run by the cloud build inside an Android emulator: install the app, start it
# in a test mode, and wait for its page to report what it holds.
#   emulator_selftest.sh <app.apk>
set -uo pipefail
APK="$1"
APP_ID="$(python3 -c "import json;print(json.load(open('app.json')).get('app_id','com.yannieforest.nexus'))" 2>/dev/null || echo com.yannieforest.nexus)"
SUMMARY="${GITHUB_STEP_SUMMARY:-/dev/null}"
adb wait-for-device
echo "Installing $(du -h "$APK" | cut -f1) app ($APP_ID)..."
adb install -r "$APK" || { echo "::error::the app did not install on the emulator"; exit 1; }
adb logcat -c
adb shell am start -n "$APP_ID/com.yannieforest.nexus.MainActivity" --ez nexus_selftest true
for i in $(seq 1 45); do
  if adb logcat -d -s NexusPage:I | grep -c "LARES_SELFTEST PAGE" > /dev/null; then break; fi
  sleep 4
done
adb logcat -d -s NexusPage:V AndroidRuntime:E > selftest.log 2>&1 || true
echo "---------------- what the app said ----------------"
tail -40 selftest.log
echo "---------------------------------------------------"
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
need = ("secure", "subtle", "storage", "aes", "raw", "ecdsa", "pkcs8", "reimport", "spki", "ecdh", "hkdf", "argon", "noscript", "nofetch", "walk", "sheet")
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
sys.exit(0 if ok else 1)' >> "$SUMMARY" || { echo "::error::the page on the emulator did not hold what it should: $json"; exit 1; }
if grep -q "page: " selftest.log; then
  echo "::warning::the page reported script errors on the emulator: $(grep "page: " selftest.log | head -2 | tr '\n' ' ')"
fi
exit 0
