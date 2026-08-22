#!/usr/bin/env bash
# Repeatable in-game test scenarios for Recruits.
#
#   scripts/scenario.sh load     # from the title screen, load the recruits-dev world
#   scripts/scenario.sh basic    # quiet world + one of each unit type in front of you
#   scripts/scenario.sh patrol   # a recruit patrol and a pillager patrol, to watch them fight
#   scripts/scenario.sh ranged   # rocketeer/mortarman/saboteur plus a target, for projectile work
#   scripts/scenario.sh clear    # remove every recruit/pillager entity again
#   scripts/scenario.sh shot NAME  # screenshot into logs/shots/NAME.png
#
# Requires a client started with scripts/dev.sh client [--headless].
set -euo pipefail

REPO_ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

GAME="$REPO_ROOT/scripts/game.sh"
LOG="$REPO_ROOT/logs/client.log"
SHOTS="$REPO_ROOT/logs/shots"

die() { printf 'scenario.sh: %s\n' "$*" >&2; exit 1; }
info() { printf '==> %s\n' "$*"; }

line_of() { grep -n "$1" "$LOG" 2>/dev/null | tail -1 | cut -d: -f1; }

in_world() {
    local login stop
    login="$(line_of 'logged in with entity id')"
    stop="$(line_of 'Stopping singleplayer server')"
    [ -n "$login" ] && [ "${login:-0}" -gt "${stop:-0}" ]
}

wait_in_world() {
    local waited=0
    while [ "$waited" -lt 90 ]; do
        in_world && return 0
        sleep 3
        waited=$((waited + 3))
    done
    return 1
}

cmd() { "$GAME" cmd "$@"; }

load_world() {
    if in_world; then
        info "already in a world"
        return 0
    fi
    [ -f "$LOG" ] || die "no client log — start one with scripts/dev.sh client --headless"
    info "title screen -> Singleplayer"
    "$GAME" click 0.5 0.49          # Singleplayer
    sleep 2
    "$GAME" click 0.5 0.28          # first world in the list (recruits-dev)
    sleep 1
    "$GAME" click 0.31 0.82         # Play Selected World
    wait_in_world || die "world did not load — screenshot with scripts/game.sh shot to see where it stopped"
    sleep 3
    info "in world"
}

quiet_world() {
    cmd "/gamerule doMobSpawning false"
    cmd "/gamerule doDaylightCycle false"
    cmd "/gamerule sendCommandFeedback true"
    cmd "/time set day"
    cmd "/weather clear"
    cmd "/kill @e[type=minecraft:slime]"
}

case "${1:-help}" in
    load)
        load_world
        ;;
    basic)
        load_world
        quiet_world
        cmd "/recruits admin unitsManager setUnitsCount talhanation 200"
        cmd "/summon recruits:recruit ~ ~ ~4"
        cmd "/summon recruits:recruit_shieldman ~2 ~ ~4"
        cmd "/summon recruits:bowman ~-2 ~ ~4"
        cmd "/summon recruits:crossbowman ~4 ~ ~4"
        cmd "/summon recruits:horseman ~-4 ~ ~4"
        cmd "/summon recruits:nomad ~6 ~ ~4"
        cmd "/summon recruits:patrol_leader ~ ~ ~6"
        info "basic squad spawned in front of the player"
        ;;
    ranged)
        load_world
        quiet_world
        cmd "/recruits admin unitsManager setUnitsCount talhanation 200"
        cmd "/summon recruits:rocketeer ~ ~ ~4"
        cmd "/summon recruits:mortarman ~3 ~ ~4"
        cmd "/summon recruits:saboteur ~-3 ~ ~4"
        cmd "/give @s recruits:rock 64"
        cmd "/summon minecraft:zombie ~ ~ ~25"
        info "ranged trio spawned with a zombie 25 blocks out as a target"
        ;;
    patrol)
        load_world
        quiet_world
        cmd "/recruits spawn recruitPatrol small"
        cmd "/recruits spawn pillagerPatrol small"
        info "two patrols spawned — watch pathing/combat, then check scripts/dev.sh errors client"
        ;;
    clear)
        cmd "/kill @e[type=!minecraft:player,distance=..200]"
        info "entities within 200 blocks removed"
        ;;
    shot)
        name="${2:?usage: scripts/scenario.sh shot NAME}"
        mkdir -p "$SHOTS"
        "$GAME" shot "$SHOTS/$name.png"
        ;;
    help|-h|--help)
        sed -n '2,11p' "$0"
        ;;
    *)
        die "unknown scenario '$1' (try: scripts/scenario.sh help)"
        ;;
esac
