"""Writes backend/src/main/resources/seed/credits.tsv.gz (top cast and directors per movie).

The backend loads it on startup when movie_cast and movie_crew are empty (CreditSeeder).
Columns: movie tmdb_id, person tmdb_id, kind (C = cast, D = director), cast order, name, character.

    python tools/seed_credits.py data/processed/movies_with_mysql_ids.jsonl
"""
import gzip
import io
import json
import sys
from pathlib import Path

OUTPUT = Path(__file__).resolve().parents[1] / "backend/src/main/resources/seed/credits.tsv.gz"
TOP_CAST = 10


def clean(value, limit):
    return " ".join((value or "").split())[:limit]


def rows(movie):
    cast = sorted(movie.get("cast") or [], key=lambda item: item.get("order", 10**6))[:TOP_CAST]
    for kind, people in (("C", cast), ("D", movie.get("directors") or [])):
        seen = set()
        for person in people:
            person_id, name = person.get("tmdb_id"), clean(person.get("name"), 255)
            if not person_id or not name or person_id in seen:
                continue
            seen.add(person_id)
            order = person.get("order", "") if kind == "C" else ""
            character = clean(person.get("character"), 500) if kind == "C" else ""
            yield (movie["tmdb_id"], person_id, kind, order, name, character)


def main():
    source = Path(sys.argv[1])
    count = 0
    # mtime=0 keeps the output byte-identical between runs, so Git only sees real changes.
    with source.open(encoding="utf-8") as lines, OUTPUT.open("wb") as raw:
        with io.TextIOWrapper(gzip.GzipFile(filename="", mode="wb", fileobj=raw, mtime=0),
                              encoding="utf-8", newline="\n") as out:
            for line in lines:
                if not line.strip():
                    continue
                movie = json.loads(line)
                if not movie.get("tmdb_id"):
                    continue
                for row in rows(movie):
                    out.write("\t".join(map(str, row)) + "\n")
                    count += 1
    print(f"{count} credits -> {OUTPUT} ({OUTPUT.stat().st_size / 1e6:.1f} MB)")


if __name__ == "__main__":
    main()
