#!/usr/bin/env python3
"""Deploy the built plugin JARs when it is safe to restart the server."""

import argparse
import hashlib
import re
import shutil
import subprocess
import sys
import time
from pathlib import Path


SERVERCTL = "/root/plugin/serverctl.py"
VOLUME_DIR = Path(
    "/var/lib/pterodactyl/volumes/b2726169-96e4-4e38-b13d-64c9b0ac887c"
)
LOG_PATH = VOLUME_DIR / "logs" / "latest.log"
PLUGIN_DIR = VOLUME_DIR / "plugins"
PLAYER = "vanes430"

JARS = (
    (
        Path("/root/plugin/eventcore/build/libs/eventcore-0.1.0.jar"),
        PLUGIN_DIR / "EventCore.jar",
    ),
    (
        Path("/root/plugin/pvpbattleground/build/libs/pvpbattleground-0.1.0.jar"),
        PLUGIN_DIR / "PvPBattleGround.jar",
    ),
    (
        Path("/root/plugin/risinglava/build/libs/risinglava-0.1.0.jar"),
        PLUGIN_DIR / "RisingLava.jar",
    ),
)


def print_stream(stream, file=sys.stdout):
    """Relay subprocess output without altering its contents."""
    if stream:
        print(stream, end="" if stream.endswith("\n") else "\n", file=file)


def check_server_state():
    """Return True for running, False for offline/stopped, or None on error."""
    max_transient_retries = 5
    transient_retries = 0

    while True:
        try:
            result = subprocess.run(
                ["python3", SERVERCTL, "status"],
                capture_output=True,
                text=True,
                check=False,
            )
        except OSError as exc:
            print(
                f"ERROR: Could not execute server status command: {exc}",
                file=sys.stderr,
            )
            return None

        print_stream(result.stdout)
        print_stream(result.stderr, file=sys.stderr)
        if result.returncode != 0:
            print(
                f"ERROR: Server status command exited with code {result.returncode}.",
                file=sys.stderr,
            )
            return None

        output = result.stdout + "\n" + result.stderr
        match = re.search(
            r"\bstate\s*:\s*(running|offline|stopped|starting|stopping)\b",
            output,
            re.IGNORECASE,
        )
        if match is None:
            print(
                "ERROR: Could not parse server state (expected state : running, "
                "offline, stopped, starting, or stopping).",
                file=sys.stderr,
            )
            return None

        state = match.group(1).lower()
        if state in {"starting", "stopping"}:
            if transient_retries >= max_transient_retries:
                print(
                    f"ERROR: Server remained in transient state '{state}' after "
                    f"{max_transient_retries} retries.",
                    file=sys.stderr,
                )
                return None
            transient_retries += 1
            print(
                f"Server is {state}; retrying status in 3 seconds "
                f"({transient_retries}/{max_transient_retries})."
            )
            time.sleep(3)
            continue

        return state == "running"


def check_player_online():
    """Inspect only events after the last startup completion marker."""
    try:
        lines = LOG_PATH.read_text(encoding="utf-8", errors="replace").splitlines()
    except OSError as exc:
        print(f"ERROR: Could not read player log {LOG_PATH}: {exc}", file=sys.stderr)
        return None

    startup_markers = [
        index for index, line in enumerate(lines) if "Done (" in line
    ]
    if not startup_markers:
        print(
            f"ERROR: No 'Done (' startup line found in {LOG_PATH}; refusing to "
            "determine player safety.",
            file=sys.stderr,
        )
        return None

    # Events before the most recent startup are deliberately ignored.
    lines = lines[startup_markers[-1] + 1 :]
    event_pattern = re.compile(
        r"vanes430 (joined the game|left the game|lost connection)"
    )
    online = False
    for line in lines:
        for match in event_pattern.finditer(line):
            online = match.group(1) == "joined the game"
    return online


def sha256_file(path):
    """Calculate a file's SHA-256 digest incrementally."""
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def deploy_jars():
    """Overwrite each destination JAR and verify source/destination hashes."""
    for source, _ in JARS:
        if not source.is_file():
            print(f"ERROR: Missing source JAR: {source}", file=sys.stderr)
            return False

    if not PLUGIN_DIR.is_dir():
        print(f"ERROR: Plugin destination directory is missing: {PLUGIN_DIR}", file=sys.stderr)
        return False

    for source, destination in JARS:
        try:
            source_hash = sha256_file(source)
            print(f"Source SHA-256: {source} = {source_hash}")

            # copyfile overwrites directly and creates no backup file.
            shutil.copyfile(source, destination)

            if not destination.is_file():
                print(f"ERROR: Missing destination JAR: {destination}", file=sys.stderr)
                return False
            destination_hash = sha256_file(destination)
            print(f"Destination SHA-256: {destination} = {destination_hash}")
            if source_hash != destination_hash:
                print(
                    f"ERROR: SHA-256 mismatch for {source} and {destination}.",
                    file=sys.stderr,
                )
                return False
            print(f"Verified: {source.name} -> {destination.name}")
        except OSError as exc:
            print(f"ERROR: JAR deployment failed for {source}: {exc}", file=sys.stderr)
            return False
    return True


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--force",
        action="store_true",
        help="deploy and restart even when vanes430 is online",
    )
    args = parser.parse_args()

    server_running = check_server_state()
    if server_running is None:
        return 1

    if server_running:
        player_online = check_player_online()
        if player_online is None and not args.force:
            return 1
        if player_online and not args.force:
            print(
                f"ERROR: Player '{PLAYER}' is currently online. Deployment and "
                "restart were skipped; use --force to override this safety check."
            )
            return 1
        if args.force:
            print(
                f"Force flag supplied; proceeding despite the online-player safety check "
                f"for '{PLAYER}'."
            )
    else:
        print("Server is offline/stopped; proceeding with deployment.")

    if not deploy_jars():
        return 1

    print("Restarting server now.")
    try:
        result = subprocess.run(
            ["python3", SERVERCTL, "restart"], check=False
        )
    except OSError as exc:
        print(f"ERROR: Could not execute server restart command: {exc}", file=sys.stderr)
        return 1
    return result.returncode


if __name__ == "__main__":
    sys.exit(main())
