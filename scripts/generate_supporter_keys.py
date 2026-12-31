#!/usr/bin/env python3
"""Generate offline supporter keys.

The plaintext keys are written outside the repository (default
~/rx-playa-keys/supporter_keys.txt) and only their truncated SHA-256 hashes
are embedded into the APK asset. Keep the plaintext file private: it is the
only place the keys exist in readable form.
"""
import argparse
import hashlib
import secrets
from pathlib import Path

ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
GROUPS = 4
GROUP_LEN = 4
KEY_LEN = GROUPS * GROUP_LEN
HASH_BYTES = 16


def generate_key() -> str:
    raw = "".join(secrets.choice(ALPHABET) for _ in range(KEY_LEN))
    return "-".join(raw[i:i + GROUP_LEN] for i in range(0, KEY_LEN, GROUP_LEN))


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--count", type=int, default=10_000)
    parser.add_argument("--keys-out", default=str(Path.home() / "rx-playa-keys" / "supporter_keys.txt"))
    parser.add_argument("--asset", default="app/src/main/assets/supporter_key_hashes.bin")
    args = parser.parse_args()

    keys = set()
    while len(keys) < args.count:
        keys.add(generate_key())
    ordered = sorted(keys)

    keys_path = Path(args.keys_out).expanduser()
    keys_path.parent.mkdir(parents=True, exist_ok=True)
    keys_path.write_text("\n".join(ordered) + "\n")
    keys_path.chmod(0o600)

    asset_path = Path(args.asset)
    asset_path.parent.mkdir(parents=True, exist_ok=True)
    with asset_path.open("wb") as out:
        for key in ordered:
            normalized = key.replace("-", "").encode("ascii")
            out.write(hashlib.sha256(normalized).digest()[:HASH_BYTES])

    print(f"generated {len(ordered)} keys")
    print(f"plaintext: {keys_path}")
    print(f"asset: {asset_path} ({asset_path.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
