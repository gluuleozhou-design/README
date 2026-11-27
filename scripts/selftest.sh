#!/usr/bin/env bash
#
# End-to-end proof that the Wraith injection foundation actually works.
#
# It performs a REAL cross-process injection with no Minecraft involved:
#
#   1. builds the agent jar and injector distribution (via Gradle, unless already built),
#   2. compiles a dummy client jar that publishes dev.wraith.agent.InjectedEntry,
#   3. launches a separate "target" JVM (Idle) and lets it start,
#   4. runs `injector inject --pid <target> --client <dummy-client.jar>`,
#      which attaches via the Java Attach API, loads the agent, grafts the client jar onto the
#      target's classloader, and invokes InjectedEntry inside the live target,
#   5. verifies the agent's handshake reported success AND the injected code wrote its marker file
#      from inside the target process.
#
# Exit code 0 means the whole attach -> agent -> client pipeline ran in a foreign JVM.

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

WORK="${WRAITH_SELFTEST_WORK:-$(mktemp -d)}"
echo "== Wraith injector self-test =="
echo "repo:  $ROOT"
echo "work:  $WORK"
mkdir -p "$WORK"

# 1. Build artifacts if missing.
AGENT_JAR="$(ls agent/build/libs/wraith-agent-*.jar 2>/dev/null | head -1 || true)"
INJECTOR_BIN="injector/build/install/injector/bin/injector"
if [[ -z "$AGENT_JAR" || ! -x "$INJECTOR_BIN" ]]; then
  echo "-- building :agent and :injector"
  gradle -q :agent:jar :injector:installDist
  AGENT_JAR="$(ls agent/build/libs/wraith-agent-*.jar | head -1)"
fi
echo "agent: $AGENT_JAR"

# 2. Compile the dummy client jar (publishes dev.wraith.agent.InjectedEntry).
echo "-- building dummy client jar"
CLIENT_CLASSES="$WORK/client-classes"
mkdir -p "$CLIENT_CLASSES"
javac -d "$CLIENT_CLASSES" scripts/selftest/src/InjectedEntry.java
CLIENT_JAR="$WORK/dummy-client.jar"
( cd "$CLIENT_CLASSES" && jar cf "$CLIENT_JAR" . )
echo "client: $CLIENT_JAR"

# 3. Launch the target JVM.
echo "-- launching target JVM"
TARGET_CLASSES="$WORK/target-classes"
mkdir -p "$TARGET_CLASSES"
javac -d "$TARGET_CLASSES" scripts/selftest/src/Idle.java
MARKER="$WORK/injected-marker.txt"
rm -f "$MARKER"
java -Dwraith.selftest.marker="$MARKER" -cp "$TARGET_CLASSES" Idle > "$WORK/target.out" 2>&1 &
TARGET_PID=$!
trap 'kill "$TARGET_PID" 2>/dev/null || true' EXIT

# Wait for the target to be up.
for _ in $(seq 1 50); do
  grep -q "IDLE-UP" "$WORK/target.out" 2>/dev/null && break
  sleep 0.1
done
echo "target pid: $TARGET_PID"
cat "$WORK/target.out"

# 4. Inject.
echo "-- injecting into pid $TARGET_PID"
set +e
INJECTOR_OPTS="-Dwraith.agent.jar=$AGENT_JAR" \
  "$INJECTOR_BIN" inject --pid "$TARGET_PID" --client "$CLIENT_JAR"
INJECT_RC=$?
set -e

# 5. Verify.
echo "-- verifying"
FAIL=0
if [[ $INJECT_RC -ne 0 ]]; then
  echo "FAIL: injector exited $INJECT_RC"; FAIL=1
fi
if [[ -f "$MARKER" ]]; then
  echo "PASS: injected code wrote its marker from inside the target JVM:"
  sed 's/^/    /' "$MARKER"
else
  echo "FAIL: marker file not written (injected code did not run in target)"; FAIL=1
fi

kill "$TARGET_PID" 2>/dev/null || true
echo
if [[ $FAIL -eq 0 ]]; then
  echo "== SELF-TEST PASSED: real cross-process injection works =="
  exit 0
else
  echo "== SELF-TEST FAILED =="
  exit 1
fi
