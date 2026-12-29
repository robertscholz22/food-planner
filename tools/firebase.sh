#!/usr/bin/env bash
# Firebase emulator (project demo-family, never the cloud), from MyHealth's tools/firestore-emu.sh.
#   tools/firebase.sh serve   keep it running; the Android emulator reaches it at 10.0.2.2
#   tools/firebase.sh test    run FamilyEmulatorTest against a running or fresh one
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
FT_DIR="$HOME/.local/share/firebase-tools"; FT_VERSION="15.36.0"
FIREBASE="$FT_DIR/node_modules/.bin/firebase"
[ -x "$FIREBASE" ] || npm install --prefix "$FT_DIR" "firebase-tools@$FT_VERSION" --no-fund --no-audit
WORK="$ROOT/build/firebase"; mkdir -p "$WORK"
echo "rules_version = '2'; service cloud.firestore { match /databases/{db}/documents { match /{d=**} { allow read, write: if false; } } }" > "$WORK/firestore.rules"
cat > "$WORK/firebase.json" <<'JSON'
{ "firestore": { "rules": "firestore.rules" },
  "emulators": { "auth": { "host": "0.0.0.0", "port": 9099 }, "firestore": { "host": "0.0.0.0", "port": 8080 }, "ui": { "enabled": false }, "singleProjectMode": true } }
JSON
TEST="cd '$ROOT' && FIREBASE_EMULATOR_HOST=127.0.0.1 ./gradlew -q :app:testDebugUnitTest --tests '*FamilyEmulatorTest' --rerun"
cd "$WORK"
case "${1:-test}" in
  serve) exec "$FIREBASE" emulators:start --only auth,firestore --project demo-family ;;
  test) if curl -s -o /dev/null 127.0.0.1:8080; then bash -c "$TEST"; else "$FIREBASE" emulators:exec --only auth,firestore --project demo-family "$TEST"; fi
    grep -ho '<testsuite [^>]*' "$ROOT"/app/build/test-results/testDebugUnitTest/*FamilyEmulatorTest.xml | sed 's/ timestamp.*//' ;;
esac
