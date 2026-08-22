#!/usr/bin/env bash
# Dev harness for the Recruits mod (Forge 1.20.1, ForgeGradle 6) — no IDE required.
# Build, launch a live client/server, wait for it to come up, triage the log, shut it down.
#
#   scripts/dev.sh compile             # javac only, fastest feedback loop
#   scripts/dev.sh build               # full build incl. reobf jar
#   scripts/dev.sh client [--wait N] [--headless]   # launch dev client, wait until title screen
#   scripts/dev.sh server [--wait N]   # launch dedicated dev server in background, wait until "Done"
#   scripts/dev.sh smoke               # compile + boot client + stop; exit 0 only if it booted clean
#   scripts/dev.sh logs client|server [-f]
#   scripts/dev.sh errors [client|server]
#   scripts/dev.sh status
#   scripts/dev.sh stop [client|server|all]
set -euo pipefail

REPO_ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

LOG_DIR="$REPO_ROOT/logs"
HEADLESS_DISPLAY="${RECRUITS_DISPLAY:-:77}"
HEADLESS_RES="${RECRUITS_RES:-1280x720x24}"
RUN_DIR="$REPO_ROOT/run"
GRADLE="$REPO_ROOT/gradlew"

CLIENT_READY='Sound engine started'
SERVER_READY='Done \([0-9.]+s\)! For help'
FAIL_RE='BUILD FAILED|FAILURE: Build failed|Exception in thread|Crash report|The game crashed|Fatal errors were detected|finished with non-zero exit value|Failed to start the minecraft server'

die() { printf 'dev.sh: %s\n' "$*" >&2; exit 1; }
info() { printf '==> %s\n' "$*"; }

log_file() { printf '%s/%s.log' "$LOG_DIR" "$1"; }
pid_file() { printf '%s/%s.pid' "$LOG_DIR" "$1"; }

# Kill a process and every descendant, children first.
kill_tree() {
    local pid=$1 child
    while read -r child; do
        [ -n "$child" ] && kill_tree "$child"
    done < <(pgrep -P "$pid" 2>/dev/null || true)
    kill -TERM "$pid" 2>/dev/null || true
}

is_running() {
    local pf; pf="$(pid_file "$1")"
    [ -f "$pf" ] || return 1
    local pid; pid="$(cat "$pf")"
    [ -n "$pid" ] && kill -0 "$pid" 2>/dev/null
}

# Any gradle running against THIS project holds the lock, including one this
# script did not start (e.g. a run launched by hand in another terminal).
descends_from() {  # descends_from <pid> <ancestor>
    local pid=$1 ancestor=$2 hops=0
    while [ -n "$pid" ] && [ "$pid" -gt 1 ] && [ "$hops" -lt 20 ]; do
        [ "$pid" = "$ancestor" ] && return 0
        pid="$(ps -o ppid= -p "$pid" 2>/dev/null | tr -d ' ')"
        hops=$((hops + 1))
    done
    return 1
}

ours() {  # is this pid one of, or a child of, a run dev.sh started?
    local pid=$1 what tracked
    for what in client server; do
        tracked="$(cat "$(pid_file "$what")" 2>/dev/null || true)"
        [ -n "$tracked" ] && descends_from "$pid" "$tracked" && return 0
    done
    return 1
}

foreign_gradle() {
    local pid
    for pid in $(pgrep -f "GradleWrapperMain|gradle-launcher" 2>/dev/null || true); do
        # a shell whose command line merely mentions gradle is not a gradle run
        case "$(readlink -f "/proc/$pid/exe" 2>/dev/null)" in *java*) ;; *) continue ;; esac
        [ "$(readlink -f "/proc/$pid/cwd" 2>/dev/null)" = "$REPO_ROOT" ] || continue
        ours "$pid" && continue
        printf '%s' "$pid"
        return 0
    done
    return 1
}

require_no_gradle() {
    # ForgeGradle takes an exclusive project lock: a second gradle task would block forever.
    local what pid
    if pid="$(foreign_gradle)"; then
        die "another gradle run for this project is active (pid $pid) — stop it first, or it will deadlock the build"
    fi
    for what in client server; do
        if is_running "$what"; then
            die "a dev $what is already running (pid $(cat "$(pid_file "$what")")) — 'scripts/dev.sh stop $what' first"
        fi
    done
}

# A headless X server so the game can run (and be driven) without taking over the
# real desktop. Xvfb has no DRI, so GL goes through llvmpipe: fine for logic, AI,
# networking and GUI work, slow for anything framerate-sensitive.
start_xvfb() {
    if [ -f "$LOG_DIR/xvfb.pid" ] && kill -0 "$(cat "$LOG_DIR/xvfb.pid")" 2>/dev/null; then
        return 0
    fi
    command -v Xvfb >/dev/null || die "Xvfb not installed (sudo apt install xvfb)"
    Xvfb "$HEADLESS_DISPLAY" -screen 0 "$HEADLESS_RES" -nolisten tcp > "$LOG_DIR/xvfb.log" 2>&1 &
    echo $! > "$LOG_DIR/xvfb.pid"
    local waited=0
    until xdpyinfo -display "$HEADLESS_DISPLAY" >/dev/null 2>&1; do
        sleep 0.5
        waited=$((waited + 1))
        [ "$waited" -gt 20 ] && die "Xvfb did not come up on $HEADLESS_DISPLAY"
    done
    info "headless display $HEADLESS_DISPLAY up (${HEADLESS_RES})"
}

stop_xvfb() {
    [ -f "$LOG_DIR/xvfb.pid" ] || return 0
    local pid; pid="$(cat "$LOG_DIR/xvfb.pid")"
    kill "$pid" 2>/dev/null || true
    rm -f "$LOG_DIR/xvfb.pid" "$LOG_DIR/display"
}

# Options the game reads at startup. pauseOnLostFocus=false is the important one:
# without it the client freezes the moment automation moves focus elsewhere.
write_options() {
    mkdir -p "$RUN_DIR"
    [ -f "$RUN_DIR/options.txt" ] && grep -q 'pauseOnLostFocus:false' "$RUN_DIR/options.txt" && return 0
    cat > "$RUN_DIR/options.txt" <<'OPTS'
version:3465
pauseOnLostFocus:false
overrideWidth:1280
overrideHeight:720
renderDistance:8
simulationDistance:8
graphicsMode:0
ao:false
particles:2
entityShadows:false
maxFps:60
enableVsync:false
narrator:0
guiScale:2
fov:0.0
autoJump:false
tutorialStep:none
skipMultiplayerWarning:true
onboardAccessibility:false
darkMojangStudiosBackground:true
OPTS
    info "wrote run/options.txt (pauseOnLostFocus off, low render distance)"
}

start_run() {
    local what=$1 task=$2 ready=$3 timeout=$4 headless=${5:-0}
    require_no_gradle
    mkdir -p "$LOG_DIR"
    write_options
    if [ "$headless" = 1 ]; then
        start_xvfb
        export DISPLAY="$HEADLESS_DISPLAY"
        export LIBGL_ALWAYS_SOFTWARE=1
        printf '%s\n' "$HEADLESS_DISPLAY" > "$LOG_DIR/display"
    else
        rm -f "$LOG_DIR/display"
    fi
    local log; log="$(log_file "$what")"
    : > "$log"

    if [ "$what" = server ]; then
        mkdir -p "$RUN_DIR"
        # Dedicated server refuses to boot without an accepted EULA. Idempotent.
        printf 'eula=true\n' > "$RUN_DIR/eula.txt"
    fi

    info "starting $task (log: ${log#"$REPO_ROOT"/})"
    "$GRADLE" "$task" > "$log" 2>&1 &
    local pid=$!
    echo "$pid" > "$(pid_file "$what")"

    local waited=0
    while [ "$waited" -lt "$timeout" ]; do
        if grep -qE "$ready" "$log" 2>/dev/null; then
            info "$what is up after ${waited}s (pid $pid)"
            return 0
        fi
        if grep -qE "$FAIL_RE" "$log" 2>/dev/null; then
            info "$what FAILED after ${waited}s — first offending lines:"
            grep -nE "$FAIL_RE" "$log" | head -5
            return 1
        fi
        if ! kill -0 "$pid" 2>/dev/null; then
            info "$what process exited after ${waited}s without becoming ready — tail:"
            tail -20 "$log"
            rm -f "$(pid_file "$what")"
            return 1
        fi
        sleep 3
        waited=$((waited + 3))
    done
    info "$what did not report ready within ${timeout}s (still running, pid $pid) — tail:"
    tail -10 "$log"
    return 1
}

stop_run() {
    local what=$1
    if ! is_running "$what"; then
        rm -f "$(pid_file "$what")"
        info "no $what running"
        return 0
    fi
    local pid; pid="$(cat "$(pid_file "$what")")"
    info "stopping $what (pid $pid)"
    kill_tree "$pid"
    local waited=0
    while kill -0 "$pid" 2>/dev/null && [ "$waited" -lt 20 ]; do
        sleep 1
        waited=$((waited + 1))
    done
    if kill -0 "$pid" 2>/dev/null; then
        info "$what ignored SIGTERM, sending SIGKILL"
        pkill -KILL -P "$pid" 2>/dev/null || true
        kill -KILL "$pid" 2>/dev/null || true
    fi
    rm -f "$(pid_file "$what")"
}

show_errors() {
    local what=$1 log
    log="$(log_file "$what")"
    [ -f "$log" ] || { info "no $what log yet"; return 0; }
    info "$what: exceptions / crashes"
    grep -nE "$FAIL_RE|^[[:space:]]+at [a-z]|Caused by:|\[ERROR\]|/ERROR\]" "$log" | head -60 || info "none found"
}

cmd="${1:-help}"
shift || true

case "$cmd" in
    compile)
        require_no_gradle
        "$GRADLE" compileJava "$@"
        ;;
    build)
        require_no_gradle
        "$GRADLE" build "$@"
        ;;
    data)
        require_no_gradle
        "$GRADLE" runData "$@"
        ;;
    client|server)
        timeout=420
        headless=0
        while [ $# -gt 0 ]; do
            case "$1" in
                --wait) timeout="${2:?--wait needs seconds}"; shift 2 ;;
                --headless) headless=1; shift ;;
                *) die "$cmd: unexpected argument '$1'" ;;
            esac
        done
        if [ "$cmd" = client ]; then
            start_run client runClient "$CLIENT_READY" "$timeout" "$headless"
        else
            start_run server runServer "$SERVER_READY" "$timeout" "$headless"
        fi
        ;;
    smoke)
        require_no_gradle
        "$GRADLE" compileJava
        rc=0
        start_run client runClient "$CLIENT_READY" 420 1 || rc=1
        stop_run client
        [ "$rc" -eq 0 ] && info "SMOKE OK — mod compiles and the client reaches the title screen"
        exit "$rc"
        ;;
    logs)
        what="${1:-client}"; shift || true
        log="$(log_file "$what")"
        [ -f "$log" ] || die "no log at $log"
        if [ "${1:-}" = "-f" ]; then tail -f "$log"; else tail -50 "$log"; fi
        ;;
    errors)
        if [ $# -gt 0 ]; then show_errors "$1"; else show_errors client; show_errors server; fi
        ;;
    status)
        if pid="$(foreign_gradle)"; then
            printf 'gradle  running outside dev.sh (pid %s) — builds will block\n' "$pid"
        fi
        [ -f "$LOG_DIR/display" ] && printf 'display %s (headless)\n' "$(cat "$LOG_DIR/display")"
        for what in client server; do
            if is_running "$what"; then
                printf '%-7s running (pid %s)\n' "$what" "$(cat "$(pid_file "$what")")"
            else
                printf '%-7s stopped\n' "$what"
            fi
        done
        ;;
    stop)
        what="${1:-all}"
        case "$what" in
            all) stop_run client; stop_run server; stop_xvfb ;;
            client|server) stop_run "$what" ;;
            *) die "stop: expected client|server|all" ;;
        esac
        ;;
    help|-h|--help)
        sed -n '2,16p' "$0"
        ;;
    *)
        die "unknown command '$cmd' (try: scripts/dev.sh help)"
        ;;
esac
