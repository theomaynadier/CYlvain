#!/usr/bin/env python3
"""Importe une COPIE de l'ancien ~/Documents/chrono_sessions.csv (jamais modifié).

Écrit ~/ChronoSemestre/CYlvain/sessions/legacy-pc.csv. Ré-exécutable sans risque : le fichier
importé est réécrit en entier avec des ids stables (on peut relancer tant qu'on utilise
encore l'ancien script).
"""
import csv
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from chrono_cydera.store import HEADER, Store  # noqa: E402

SRC = Path(sys.argv[1]) if len(sys.argv) > 1 else Path.home() / "Documents" / "chrono_sessions.csv"


def main():
    store = Store()
    out = store.sessions_dir / "legacy-pc.csv"
    tmp = out.with_suffix(".csv.tmp")
    n = 0
    with open(SRC, newline="", encoding="utf-8") as f, open(tmp, "w", newline="", encoding="utf-8") as g:
        w = csv.writer(g)
        w.writerow(HEADER)
        for i, row in enumerate(csv.DictReader(f)):
            subj = (row.get("subject") or "").strip()
            part = (row.get("part") or "").strip()
            if not subj or not part:
                continue
            w.writerow([f"legacy{i:06d}", row["start_iso"].strip(), row["end_iso"].strip(),
                        int(float(row["duration_sec"])), store.semester_of_subject(subj),
                        row.get("top_category", ""), subj, part, row.get("kind", "work") or "work",
                        row.get("note", ""), "legacy-pc"])
            n += 1
    tmp.replace(out)
    print(f"{n} sessions importées depuis {SRC} -> {out}")


if __name__ == "__main__":
    main()
