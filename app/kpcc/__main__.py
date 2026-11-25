"""Command line: python3 -m kpcc <command>

  serve                      run the backend (default)
  launch-player --screen N   resolve display + exec Chromium kiosk (used by systemd)
  reset-password [--user U]  set an administrator password
  backup create|list|restore NAME [--config]
  check                      environment self-test (paths, browser, displays, VA-API)
  demo                       (re)create demo content
"""
from __future__ import annotations

import argparse
import getpass
import json
import sys


def main(argv=None):
    ap = argparse.ArgumentParser(prog="kpcc-signage", description="KPCC Signage")
    sub = ap.add_subparsers(dest="cmd")
    s = sub.add_parser("serve")
    s.add_argument("--host")
    s.add_argument("--port", type=int)
    s.add_argument("--no-demo", action="store_true")
    lp = sub.add_parser("launch-player")
    lp.add_argument("--screen", type=int, default=1)
    rp = sub.add_parser("reset-password")
    rp.add_argument("--user", default="admin")
    rp.add_argument("--password")
    b = sub.add_parser("backup")
    b.add_argument("action", choices=["create", "list", "restore"])
    b.add_argument("name", nargs="?")
    b.add_argument("--config", action="store_true", help="also restore kpcc.json")
    sub.add_parser("check")
    sub.add_parser("demo")
    args = ap.parse_args(argv)
    cmd = args.cmd or "serve"

    from .config import Config
    config = Config()

    if cmd == "launch-player":
        from .player import launch
        return launch(args.screen, config)

    from .server import App
    app = App(config)

    if cmd == "serve":
        app.init(demo=not getattr(args, "no_demo", False))
        app.serve(getattr(args, "host", None), getattr(args, "port", None))
        return 0
    if cmd == "reset-password":
        pw = args.password or getpass.getpass("New password: ")
        app.auth.reset_password(args.user, pw)
        print(f"Password for '{args.user}' updated; existing sessions were signed out.")
        return 0
    if cmd == "backup":
        if args.action == "create":
            print(json.dumps(app.backups.create("manual"), indent=2))
        elif args.action == "list":
            for bk in app.backups.list():
                print(f"{bk['name']}\t{bk['size'] / 1024:.0f} KB")
        else:
            if not args.name:
                print("backup restore needs a backup name (see: backup list)")
                return 2
            print(json.dumps(app.backups.restore(args.name, args.config)))
        return 0
    if cmd == "demo":
        app.db.set_setting("demo_installed", False)
        from .demo import install_demo
        print(json.dumps(install_demo(app), indent=2))
        return 0
    if cmd == "check":
        return check(app)
    return 0


def check(app) -> int:
    from .player import browser_version, find_browser
    from .system import hardware_video_check
    ok = True

    def line(status, label, detail=""):
        nonlocal ok
        ok &= status != "FAIL"
        print(f"  [{status:^4}] {label}{(' — ' + detail) if detail else ''}")

    print("KPCC Signage self-check")
    c = app.config
    line("OK", "Base directory", str(c.base))
    probs = c.ensure_media_dirs()
    line("FAIL" if probs else "OK", "Media folder", probs[0] if probs else str(c.media_root))
    line("OK", "Database", f"{c.db_path} (schema v{app.db.value('PRAGMA user_version')})")
    b = find_browser(c.get("browser", "auto"))
    line("OK" if b else "FAIL", "Browser", f"{b} {browser_version(b) or ''}" if b else
         "not found — sudo snap install chromium")
    st = app.displays.state(max_age=0)
    line("OK" if st["monitors"] else "WARN", f"Displays via {st['backend']}",
         ", ".join(f"{m['connector']} {m['display_name']} {(m.get('current_mode') or {}).get('id', 'off')}"
                   for m in st["monitors"]) or "; ".join(st.get("errors", [])))
    if st.get("mirrored"):
        line("WARN", "Display layout", "displays are MIRRORED — signage will show on all of them; use Extend")
    hw = hardware_video_check()
    if not hw["vainfo_installed"]:
        line("WARN", "VA-API", "vainfo not installed (sudo apt install vainfo)")
    else:
        dec = ", ".join(f"{k}: {'yes' if v else 'no'}" for k, v in hw["decode"].items())
        line("OK" if hw.get("ok") else "WARN", f"VA-API driver {hw.get('driver') or '?'}", dec)
    import shutil
    for tool in ("ffmpeg", "ffprobe"):
        line("OK" if shutil.which(tool) else "WARN", tool, "found" if shutil.which(tool) else
             "missing — video thumbnails/metadata disabled (sudo apt install ffmpeg)")
    line("OK", "Player control", app.player.mode)
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main() or 0)
