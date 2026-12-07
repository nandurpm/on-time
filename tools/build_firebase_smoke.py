#!/usr/bin/env python3
"""Build a one-device debug APK without committing or echoing Firebase client values."""
import json
import os
import re
import subprocess
import sys
from pathlib import Path

def config(path):
    data = json.loads(path.read_text(encoding="utf-8"))
    project = data["project_info"]
    if project["project_id"] != "on-time-bf87a":
        raise ValueError
    matches = [item for item in data["client"] if
               item["client_info"]["android_client_info"]["package_name"] == "dev.ontime"]
    if len(matches) != 1 or len(matches[0]["api_key"]) != 1:
        raise ValueError
    client = matches[0]
    sender = project["project_number"]
    app = client["client_info"]["mobilesdk_app_id"]
    key = client["api_key"][0]["current_key"]
    if not re.fullmatch(r"[0-9]+", sender):
        raise ValueError
    if not re.fullmatch(rf"1:{sender}:android:[a-f0-9]+", app):
        raise ValueError
    if not re.fullmatch(r"[A-Za-z0-9_-]+", key):
        raise ValueError
    return dict(FIREBASE_PROJECT_ID=project["project_id"], FIREBASE_APP_ID=app,
                FIREBASE_SENDER_ID=sender, FIREBASE_API_KEY=key,
                FIREBASE_BROADCAST_ENABLED="false")

def main():
    if len(sys.argv) != 2:
        print("Usage: build_firebase_smoke.py /path/to/google-services.json", file=sys.stderr)
        return 2
    try:
        settings = config(Path(sys.argv[1]))
    except (OSError, ValueError, KeyError, TypeError):
        print("Expected the ON TIME Firebase Android client config for dev.ontime.", file=sys.stderr)
        return 2
    root = Path(__file__).resolve().parents[1]
    command = [str(root / "gradlew"), "testDebugUnitTest", "lintDebug", "assembleDebug"]
    if os.name == "nt":
        command[0] += ".bat"
    return subprocess.run(command, cwd=root, env=os.environ | settings, check=False).returncode

if __name__ == "__main__":
    raise SystemExit(main())
