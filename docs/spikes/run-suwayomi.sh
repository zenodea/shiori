#!/usr/bin/env bash
set -Eeuo pipefail

VERSION="v2.4.2366"
JAR_NAME="Suwayomi-Server-${VERSION}.jar"
JAR_SHA256="af9feb20af9d7ebe9e30769e6c6ebc7fc7ab1c447388d42e0280b1da5fe07bfd"
JAR_URL="https://github.com/Suwayomi/Suwayomi-Server/releases/download/${VERSION}/${JAR_NAME}"
SCRATCH_DIR="${SHIORI_SPIKE_DIR:-${TMPDIR:-/tmp}/shiori-spike}"
DATA_DIR="${SHIORI_SUWAYOMI_DATA:-${SCRATCH_DIR}/run-data}"
JAR_PATH="${SCRATCH_DIR}/${JAR_NAME}"
PID_FILE="${SCRATCH_DIR}/run-suwayomi.pid"
PORT_FILE="${SCRATCH_DIR}/run-suwayomi.port"
LOG_FILE="${SCRATCH_DIR}/run-suwayomi.log"

fail() { printf 'run-suwayomi: %s\n' "$*" >&2; exit 1; }

command -v curl >/dev/null 2>&1 || fail 'curl is required'
command -v python3 >/dev/null 2>&1 || fail 'python3 is required to choose a free loopback port'

if [[ -n "${JAVA_HOME:-}" && -x "${JAVA_HOME}/bin/java" ]]; then
  JAVA="${JAVA_HOME}/bin/java"
else
  JAVA="$(command -v java || true)"
fi
[[ -n "$JAVA" && -x "$JAVA" ]] || fail 'Java 21 or later is required (set JAVA_HOME or add java to PATH)'

mkdir -p "$SCRATCH_DIR" "$DATA_DIR"
if [[ ! -f "$JAR_PATH" ]]; then
  printf 'Downloading %s into %s\n' "$JAR_NAME" "$SCRATCH_DIR"
  curl -fL --retry 2 "$JAR_URL" -o "$JAR_PATH"
fi

if command -v shasum >/dev/null 2>&1; then
  actual_sha="$(shasum -a 256 "$JAR_PATH" | awk '{print $1}')"
elif command -v sha256sum >/dev/null 2>&1; then
  actual_sha="$(sha256sum "$JAR_PATH" | awk '{print $1}')"
else
  fail 'shasum or sha256sum is required to verify the downloaded JAR'
fi
[[ "$actual_sha" == "$JAR_SHA256" ]] || fail "SHA-256 mismatch for $JAR_PATH (got $actual_sha)"

ready() {
  local base_url="$1" status
  status="$(curl -sS --max-time 2 -o "${SCRATCH_DIR}/readiness.json" -w '%{http_code}' \
    -H 'Content-Type: application/json' \
    --data '{"query":"{ __typename }"}' \
    "${base_url}/api/graphql" 2>/dev/null || true)"
  [[ "$status" == '200' ]] && grep -q '"data"' "${SCRATCH_DIR}/readiness.json"
}

# Be idempotent when called again while this script's server is still alive.
if [[ -f "$PID_FILE" && -f "$PORT_FILE" ]]; then
  old_pid="$(<"$PID_FILE")"
  old_port="$(<"$PORT_FILE")"
  if kill -0 "$old_pid" 2>/dev/null && ready "http://127.0.0.1:${old_port}"; then
    printf 'Suwayomi %s is ready at http://127.0.0.1:%s (PID %s)\n' "$VERSION" "$old_port" "$old_pid"
    printf 'Log: %s\nStop: kill %s\n' "$LOG_FILE" "$old_pid"
    exit 0
  fi
  rm -f "$PID_FILE" "$PORT_FILE"
fi

if [[ -n "${SHIORI_PORT:-}" ]]; then
  PORT="$SHIORI_PORT"
else
  # Bind port 0 briefly to ask the OS for an unused loopback port. The socket is
  # released before Java starts, so another local process could theoretically race us.
  PORT="$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1]); s.close()')"
fi
[[ "$PORT" =~ ^[0-9]+$ ]] || fail "invalid port: $PORT"

"$JAVA" -Xms128m -Xmx768m \
  "-Dsuwayomi.tachidesk.config.server.rootDir=${DATA_DIR}" \
  -Dsuwayomi.tachidesk.config.server.ip=127.0.0.1 \
  "-Dsuwayomi.tachidesk.config.server.port=${PORT}" \
  -Dsuwayomi.tachidesk.config.server.webUIEnabled=false \
  -Dsuwayomi.tachidesk.config.server.initialOpenInBrowserEnabled=false \
  -Dsuwayomi.tachidesk.config.server.systemTrayEnabled=false \
  -jar "$JAR_PATH" >"$LOG_FILE" 2>&1 &
PID=$!
printf '%s\n' "$PID" > "$PID_FILE"
printf '%s\n' "$PORT" > "$PORT_FILE"

for _ in $(seq 1 180); do
  if ready "http://127.0.0.1:${PORT}"; then
    printf 'Suwayomi %s is ready at http://127.0.0.1:%s (PID %s)\n' "$VERSION" "$PORT" "$PID"
    printf 'Log: %s\nStop: kill %s\n' "$LOG_FILE" "$PID"
    exit 0
  fi
  if ! kill -0 "$PID" 2>/dev/null; then
    printf 'Suwayomi exited before GraphQL became ready. Last log lines:\n' >&2
    tail -n 80 "$LOG_FILE" >&2 || true
    rm -f "$PID_FILE" "$PORT_FILE"
    exit 1
  fi
  sleep 1
done

kill -TERM "$PID" 2>/dev/null || true
printf 'Timed out waiting for GraphQL readiness. Last log lines:\n' >&2
tail -n 80 "$LOG_FILE" >&2 || true
rm -f "$PID_FILE" "$PORT_FILE"
exit 1
