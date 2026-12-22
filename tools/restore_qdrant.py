#!/usr/bin/env python3
"""Restores the movie vectors from the team's Qdrant snapshot and creates the user_profiles collection.

The snapshot (357 MB) is not in Git; get the file from the team, then from the repository root:

    docker compose up -d qdrant
    python3 tools/restore_qdrant.py path/to/movies-46923-2026-10-11.snapshot

Only needs Python 3 (no packages). An existing, non-empty 'movies' collection is left untouched.
"""

import argparse
import hashlib
import json
import os
import sys
import urllib.error
import urllib.request
import uuid
from pathlib import Path

EXPECTED_SHA256 = "9f98db41930a8d70f11692afb74e6b5dac5638cefb2d86b9dd6f03d30c3bf975"
EXPECTED_POINTS = 46_923
DIMENSION = 1024


def call(url, method="GET", body=None, headers=None, timeout=60):
    request = urllib.request.Request(url, data=body, method=method, headers=headers or {})
    with urllib.request.urlopen(request, timeout=timeout) as response:
        return json.load(response)


def collection(base, name):
    try:
        return call(f"{base}/collections/{name}")["result"]
    except urllib.error.HTTPError as error:
        if error.code == 404:
            return None
        raise


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for block in iter(lambda: source.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


class MultipartFile:
    """Streams one file as multipart/form-data without reading it into memory."""

    def __init__(self, path):
        boundary = uuid.uuid4().hex
        self.head = (f"--{boundary}\r\n"
                     f'Content-Disposition: form-data; name="snapshot"; filename="{path.name}"\r\n'
                     "Content-Type: application/octet-stream\r\n\r\n").encode()
        self.tail = f"\r\n--{boundary}--\r\n".encode()
        self.path = path
        self.headers = {
            "Content-Type": f"multipart/form-data; boundary={boundary}",
            "Content-Length": str(len(self.head) + path.stat().st_size + len(self.tail)),
        }

    def __iter__(self):
        yield self.head
        with self.path.open("rb") as source:
            yield from iter(lambda: source.read(1 << 20), b"")
        yield self.tail


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("snapshot", type=Path)
    parser.add_argument("--url", default=os.getenv("QDRANT_URL", "http://localhost:6335"))
    args = parser.parse_args()
    base = args.url.rstrip("/")

    existing = collection(base, "movies")
    if existing and existing.get("points_count"):
        print(f"'movies' already has {existing['points_count']} points; not restoring over it.")
    else:
        if not args.snapshot.is_file():
            sys.exit(f"Snapshot not found: {args.snapshot}")
        print("Checking SHA-256 ...")
        if sha256(args.snapshot) != EXPECTED_SHA256:
            sys.exit("Checksum mismatch: the file is incomplete or not the expected snapshot.")
        print("Uploading and restoring, this takes a few minutes ...")
        body = MultipartFile(args.snapshot)
        call(f"{base}/collections/movies/snapshots/upload?priority=snapshot&wait=true",
             "POST", body, body.headers, timeout=1800)

    points = collection(base, "movies")["points_count"]
    if points != EXPECTED_POINTS:
        sys.exit(f"'movies' has {points} points, expected {EXPECTED_POINTS}.")

    if collection(base, "user_profiles") is None:
        call(f"{base}/collections/user_profiles", "PUT",
             json.dumps({"vectors": {"dense": {"size": DIMENSION, "distance": "Cosine"}}}).encode(),
             {"Content-Type": "application/json"})
        print("Created 'user_profiles'.")
    print(f"Done: {points} movies ready.")


if __name__ == "__main__":
    main()
