#!/usr/bin/env python3
"""Drive the running Minecraft dev client from the shell (X11 / XTEST).

The Forge dev client is a normal X window, so it can be focused, typed into and
clicked exactly like a user would. No IDE, no mods, no sudo — python-xlib only.

  scripts/game.py window                    # print id + geometry of the game window
  scripts/game.py focus [--size 1280x720]   # float, resize and focus it (i3)
  scripts/game.py key escape e t f2 ...     # tap keys (--hold 1.5 to hold them)
  scripts/game.py type "hello world"        # type literal text
  scripts/game.py cmd "/gamemode creative"  # open chat, type a command, Enter
  scripts/game.py click 0.5 0.42            # click at a fraction of the window (0..1)
  scripts/game.py move 0.5 0.5              # move the pointer without clicking
  scripts/game.py shot /path/out.png        # screenshot just the game window
  scripts/game.py sleep 2

Chat state: every 'cmd' ends with Enter, which closes chat again, so commands
can be chained. If input ever gets stuck, 'scripts/game.py reset' clears it.

Fractions are used for clicks so a sequence keeps working when the window is
resized. Screens are addressed by what is on them, not by pixel coordinates.
"""
import os
import re
import subprocess
import sys
import time

from Xlib import X, XK, display as xdisplay
from Xlib.ext import xtest

WINDOW_RE = re.compile(r"minecraft", re.I)

SPECIAL = {
    "escape": "Escape", "esc": "Escape", "enter": "Return", "return": "Return",
    "tab": "Tab", "space": "space", "backspace": "BackSpace", "delete": "Delete",
    "up": "Up", "down": "Down", "left": "Left", "right": "Right",
    "shift": "Shift_L", "ctrl": "Control_L", "alt": "Alt_L",
    "slash": "slash", "plus": "plus", "minus": "minus",
    **{f"f{i}": f"F{i}" for i in range(1, 13)},
}


def repo_root():
    return os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def dpy():
    """Open the display the dev client is actually on.

    scripts/dev.sh writes logs/display when it starts the client headlessly, so
    the same commands drive a headless run and a visible one unchanged. An
    explicit DISPLAY in the environment still wins.
    """
    marker = os.path.join(repo_root(), "logs", "display")
    if "RECRUITS_DISPLAY" in os.environ:
        os.environ["DISPLAY"] = os.environ["RECRUITS_DISPLAY"]
    elif os.path.exists(marker):
        with open(marker) as fh:
            headless = fh.read().strip()
        if headless:
            os.environ["DISPLAY"] = headless
    return xdisplay.Display()


def find_window(d):
    """Return (window, geometry) for the Minecraft client window."""
    root = d.screen().root
    stack = [root]
    while stack:
        win = stack.pop()
        try:
            name = win.get_wm_name() or ""
            cls = win.get_wm_class() or ()
            children = win.query_tree().children
        except Exception:
            continue
        stack.extend(children)
        if not WINDOW_RE.search(name) and not any(WINDOW_RE.search(c) for c in cls):
            continue
        geo = win.get_geometry()
        if geo.width < 100 or geo.height < 100:
            continue
        coords = win.translate_coords(root, 0, 0)
        return win, (-coords.x, -coords.y, geo.width, geo.height)
    return None, None


def need_window(d):
    win, geo = find_window(d)
    if win is None:
        sys.exit("game.py: no Minecraft window found — is the dev client running? "
                 "(scripts/dev.sh client)")
    return win, geo


def log_path():
    return os.path.join(repo_root(), "logs", "client.log")


def log_size():
    try:
        return os.path.getsize(log_path())
    except OSError:
        return 0


def log_since(pos):
    try:
        with open(log_path(), errors="replace") as fh:
            fh.seek(pos)
            return fh.read()
    except OSError:
        return ""


def unstick(d):
    """Get back to plain in-game state whatever screen is currently up.

    Escape either closes an open GUI (leaving us in-game) or opens the pause menu.
    Singleplayer logs "Saving and pausing game..." in the second case, so the log
    tells us which happened and whether a second Escape is needed.
    """
    for _ in range(3):
        pos = log_size()
        tap(d, "Escape")
        time.sleep(0.7)
        if "Saving and pausing game" in log_since(pos):
            tap(d, "Escape")      # we opened the pause menu — close it again
            time.sleep(0.5)
            return
        return


def i3(*args):
    # No window manager exists on the headless display; i3-msg simply fails there.
    try:
        subprocess.run(["i3-msg", *args], check=False,
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    except FileNotFoundError:
        pass


def focus(d, size=None):
    win, _ = need_window(d)
    wid = hex(win.id)
    if size:
        w, h = size.split("x")
        i3(f'[id="{wid}"] floating enable, resize set {w} {h}, move position center')
    i3(f'[id="{wid}"] focus')
    win.raise_window()
    d.set_input_focus(win, X.RevertToParent, X.CurrentTime)
    d.sync()
    time.sleep(0.5)  # focus is asynchronous; keys sent too early are lost
    return win


def keycode(d, name):
    keysym = XK.string_to_keysym(SPECIAL.get(name.lower(), name))
    if keysym == 0 and len(name) == 1:
        keysym = ord(name)
    if keysym == 0:
        sys.exit(f"game.py: unknown key '{name}'")
    code = d.keysym_to_keycode(keysym)
    if code == 0:
        sys.exit(f"game.py: no keycode for '{name}'")
    shift = d.keycode_to_keysym(code, 0) != keysym
    return code, shift


def tap(d, name, hold=0.05):
    code, shift = keycode(d, name)
    shift_code = d.keysym_to_keycode(XK.XK_Shift_L)
    if shift:
        # Hold Shift and let it register BEFORE the key, or the char callback can fire
        # unshifted (e.g. ":" comes out ";" or drops entirely).
        xtest.fake_input(d, X.KeyPress, shift_code)
        d.sync()
        time.sleep(0.02)
    xtest.fake_input(d, X.KeyPress, code)
    d.sync()
    time.sleep(hold)
    xtest.fake_input(d, X.KeyRelease, code)
    d.sync()
    if shift:
        time.sleep(0.01)
        xtest.fake_input(d, X.KeyRelease, shift_code)
        d.sync()
    time.sleep(0.05)


def type_text(d, text):
    for ch in text:
        tap(d, "space" if ch == " " else ch, hold=0.03)
        time.sleep(0.02)


def pointer(d, fx, fy):
    win, (x, y, w, h) = need_window(d)
    px, py = int(x + fx * w), int(y + fy * h)
    d.screen().root.warp_pointer(px, py)
    d.sync()
    time.sleep(0.15)
    return px, py


def ensure_input(d):
    """Make sure keystrokes will reach the game.

    Minecraft only accepts input once it holds the X input focus. Never click to
    obtain it: in-game clicks act on whatever the CROSSHAIR is aimed at, not on
    the cursor position, so a "harmless" click can punch a block, hit a recruit or
    open its GUI. Focus, verify, retry — no clicking.
    """
    win = focus(d)
    for _ in range(4):
        try:
            focused = d.get_input_focus().focus
        except Exception:
            focused = None
        if focused is not None and focused != X.PointerRoot:
            fid = getattr(focused, "id", 0)
            if fid == win.id or is_descendant_window(d, fid, win.id):
                return win
        time.sleep(0.25)
        win = focus(d)
    return win


def is_descendant_window(d, wid, ancestor_id):
    """Focus often lands on a child of the top-level window."""
    try:
        win = d.create_resource_object("window", wid)
        for _ in range(8):
            parent = win.query_tree().parent
            if parent is None:
                return False
            if parent.id == ancestor_id:
                return True
            win = parent
    except Exception:
        return False
    return False


def click(d, fx, fy, button=1):
    pointer(d, fx, fy)
    xtest.fake_input(d, X.ButtonPress, button)
    d.sync()
    time.sleep(0.08)
    xtest.fake_input(d, X.ButtonRelease, button)
    d.sync()
    time.sleep(0.25)


def shot(d, path):
    _, (x, y, w, h) = need_window(d)
    os.makedirs(os.path.dirname(os.path.abspath(path)) or ".", exist_ok=True)
    subprocess.run(["maim", "-g", f"{w}x{h}+{x}+{y}", path], check=True,
                   stderr=subprocess.DEVNULL, env={**os.environ})
    print(path)


def main(argv):
    if not argv or argv[0] in ("-h", "--help", "help"):
        print(__doc__)
        return 0
    d = dpy()
    cmd, rest = argv[0], argv[1:]

    if cmd == "window":
        win, (x, y, w, h) = need_window(d)
        print(f"id={hex(win.id)} geometry={w}x{h}+{x}+{y} name={win.get_wm_name()!r}")
    elif cmd == "focus":
        size = None
        if rest and rest[0] == "--size":
            size = rest[1]
        focus(d, size)
        print("focused")
    elif cmd == "key":
        hold = 0.05
        if "--hold" in rest:
            i = rest.index("--hold")
            hold = float(rest[i + 1])
            rest = rest[:i] + rest[i + 2:]
        focus(d)
        for name in rest:
            tap(d, name, hold=hold)
    elif cmd == "type":
        focus(d)
        type_text(d, " ".join(rest))
    elif cmd == "cmd":
        text = " ".join(rest)
        for attempt in (1, 2):
            ensure_input(d)
            if attempt == 1:
                # close any chat/GUI left open by a previous command so this one can't
                # get typed into a stale input line
                tap(d, "Escape")
                time.sleep(0.3)
            pos = log_size()
            # For a command, open chat with the "/" key: it both opens the chat and
            # inserts the leading slash, so the slash can never be dropped by a race.
            if text.startswith("/"):
                tap(d, "slash")
                time.sleep(0.8)
                type_text(d, text[1:])
            else:
                tap(d, "t")
                time.sleep(0.8)
                type_text(d, text)
            time.sleep(0.2)
            tap(d, "Return")
            time.sleep(0.6)
            # Almost every command answers in chat; no answer means the keystrokes
            # went somewhere else (a GUI was up, or focus was lost).
            for _ in range(6):
                if "[CHAT]" in log_since(pos):
                    sys.exit(0)
                time.sleep(0.3)
            if attempt == 1:
                print(f"game.py: no chat response to {text!r}, unsticking and retrying",
                      file=sys.stderr)
                unstick(d)
        # Some commands are legitimately silent (e.g. /gamemode when already in that mode),
        # so after one unstick+retry we assume it went through rather than abort a scenario.
        print(f"game.py: warning: {text!r} produced no chat response (sent twice)", file=sys.stderr)
        sys.exit(0)
    elif cmd == "click":
        focus(d)
        click(d, float(rest[0]), float(rest[1]),
              button=int(rest[2]) if len(rest) > 2 else 1)
    elif cmd == "move":
        focus(d)
        pointer(d, float(rest[0]), float(rest[1]))
    elif cmd == "reset":
        ensure_input(d)
        unstick(d)
        print("input reset")
    elif cmd == "shot":
        shot(d, rest[0] if rest else "logs/shot.png")
    elif cmd == "sleep":
        time.sleep(float(rest[0]))
    else:
        sys.exit(f"game.py: unknown command '{cmd}' (try --help)")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
