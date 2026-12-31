#!/usr/bin/env python3
"""Hand out the next unused supporter key.

The private key list stays outside the repository. Issued keys are moved to
issued_keys.txt with a timestamp and optional donor note so the same key is
never handed out twice.
"""
import argparse
from datetime import datetime
from pathlib import Path

DEFAULT_DIR = Path.home() / "rx-playa-keys"


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--note", default="", help="donor nickname or comment")
    parser.add_argument("--dir", default=str(DEFAULT_DIR))
    args = parser.parse_args()

    folder = Path(args.dir).expanduser()
    keys_path = folder / "supporter_keys.txt"
    issued_path = folder / "issued_keys.txt"

    lines = [line.strip() for line in keys_path.read_text().splitlines() if line.strip()]
    if not lines:
        raise SystemExit("No keys left in supporter_keys.txt")

    key = lines[0]
    keys_path.write_text("\n".join(lines[1:]) + ("\n" if len(lines) > 1 else ""))
    keys_path.chmod(0o600)

    stamp = datetime.now().strftime("%Y-%m-%d %H:%M")
    note = args.note.strip() or "-"
    with issued_path.open("a") as out:
        out.write(f"{stamp}\t{key}\t{note}\n")
    issued_path.chmod(0o600)

    print(key)
    print(f"remaining: {len(lines) - 1}", file=__import__("sys").stderr)


if __name__ == "__main__":
    main()
