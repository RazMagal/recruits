#!/usr/bin/env bash
# Repeatable in-game test scenarios for Recruits.
#
#   scripts/scenario.sh load     # from the title screen, load the recruits-dev world
#   scripts/scenario.sh basic    # quiet world + one of each unit type in front of you
#   scripts/scenario.sh patrol   # a recruit patrol and a pillager patrol, to watch them fight
#   scripts/scenario.sh ranged   # rocketeer/mortarman/saboteur plus a target, for projectile work
#   scripts/scenario.sh npcfaction [N]  # noble + villagers → NPC faction forms, claims, builds N structures (default all); overhead shot
#   scripts/scenario.sh overhead [H]    # spectator camera H blocks up looking down (default 45), screenshot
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
    # a first-launch telemetry/notice popup can sit in front of the menu; its Done button
    # is bottom-right — clicking there is harmless on the plain title screen
    "$GAME" click 0.68 0.92
    sleep 1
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
    npcfaction)
        n="${2:--1}"
        load_world
        quiet_world
        # a fresh patch of land each run so earlier factions' claims do not get in the way
        sx=$(( (RANDOM % 40 - 20) * 100 )); sz=$(( (RANDOM % 40 - 20) * 100 ))
        cmd "/gamemode creative"
        cmd "/tp @s $sx -59 $sz 0 0"
        sleep 6
        cmd "/kill @e[type=minecraft:villager,distance=..120]"
        cmd "/kill @e[type=recruits:villager_noble,distance=..120]"
        before="$(grep -c "created NPC faction" "$LOG" || true)"
        cmd "/summon recruits:villager_noble ~ ~ ~8"
        for i in 1 2 3 4 5 6 7 8; do cmd "/summon minecraft:villager ~$((i % 3 - 1)) ~ ~$((7 + i % 4))"; done
        info "waiting for the NPC faction AI tick (runs once a minute)…"
        waited=0
        while [ "$waited" -lt 150 ]; do
            now="$(grep -c "created NPC faction" "$LOG" || true)"
            [ "$now" -gt "$before" ] && break
            sleep 5; waited=$((waited + 5))
        done
        [ "$now" -gt "$before" ] || die "no NPC faction formed within ${waited}s — check logs/client.log"
        # the mod logs the real scoreboard team id as [team=...]; use it verbatim
        team="$(grep -E "created NPC faction .* \[team=" "$LOG" | tail -1 | sed -E "s/.*\[team=([^]]+)\].*/\1/")"
        display="$(grep "created NPC faction" "$LOG" | tail -1 | sed -E "s/.*created NPC faction '([^']+)'.*/\1/")"
        [ -n "$team" ] || die "could not read the new faction's team id from the log"
        info "faction '$display' (team $team) formed after ${waited}s"
        sleep 3
        if [ "$n" = "-1" ]; then
            cmd "/recruits admin settlementManager buildAll $team"
            cmd "/recruits admin settlementManager buildAll $team"
            cmd "/recruits admin settlementManager buildAll $team"
        else
            for _ in $(seq 1 "$n"); do cmd "/recruits admin settlementManager build $team"; done
        fi
        cmd "/recruits admin settlementManager info $team"
        grep -E "NPC Faction .* (built|registered|claimed)|no site|Error" "$LOG" | tail -70
        "$0" overhead 60
        # front of the town hall: origin + facing from the build log
        hall="$(grep "built TOWN_HALL" "$LOG" | tail -1)"
        if [ -n "$hall" ]; then
            hx="$(sed -E 's/.*at \[(-?[0-9]+), (-?[0-9]+), (-?[0-9]+)\].*/\1/' <<<"$hall")"
            hy="$(sed -E 's/.*at \[(-?[0-9]+), (-?[0-9]+), (-?[0-9]+)\].*/\2/' <<<"$hall")"
            hz="$(sed -E 's/.*at \[(-?[0-9]+), (-?[0-9]+), (-?[0-9]+)\].*/\3/' <<<"$hall")"
            facing="$(sed -E 's/.*facing ([a-z]+).*/\1/' <<<"$hall")"
            case "$facing" in
                north) cmd "/tp @s $((hx + 5)) $((hy + 2)) $((hz - 9)) 0 8" ;;
                south) cmd "/tp @s $((hx + 5)) $((hy + 2)) $((hz + 22)) 180 8" ;;
                east)  cmd "/tp @s $((hx + 22)) $((hy + 2)) $((hz + 5)) 90 8" ;;
                west)  cmd "/tp @s $((hx - 9)) $((hy + 2)) $((hz + 5)) -90 8" ;;
            esac
            cmd "/gamemode creative"
            sleep 4
            "$GAME" shot "$SHOTS/hall-front.png"
        fi
        ;;
    overhead)
        h="${2:-45}"
        cmd "/gamemode spectator"
        cmd "/tp @s ~ ~$h ~ 0 90"
        sleep 4
        mkdir -p "$SHOTS"
        "$GAME" shot "$SHOTS/overhead.png"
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
