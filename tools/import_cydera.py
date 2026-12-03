"""Copie dans CYlvain le temps fait dans le vrai Cydera, lu sur le serveur de classement.

Cydera (téléphone) envoie ses jours au serveur quand on l'ouvre ; ce script lit ton profil public
(`GET /u/<id>`) et ajoute les jours demandés en ajouts manuels dans sessions/cydera.csv. Avec le
détail par matière s'il est public dans Cydera, sinon une ligne « Cydera » par jour.
Un jour déjà importé n'est jamais réimporté (pas de double compte).
Usage : python3 tools/import_cydera.py 2026-12-03 [2026-12-04 ...]
"""
import csv
import json
import os
import sys
import urllib.request
from datetime import datetime
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from chrono_cydera import classement as cl  # noqa: E402
from chrono_cydera.store import HEADER, Store  # noqa: E402

DEVICE = "cydera"           # fichier écrit seulement par ce script (règle : un fichier = un écrivain)

days = sys.argv[1:]
if not days:
    sys.exit(__doc__)
st = Store()
compte = cl.load_compte()
if not compte:
    sys.exit("Pas connecté au classement.")
req = urllib.request.Request(f"{cl.server_url(st)}/u/{compte['id']}", headers={"user-agent": "chrono-cydera"})
prof = json.loads(urllib.request.urlopen(req, timeout=15).read().decode())
totals = {d["day"]: d["secs"] for d in prof.get("days", [])}
subjects = {d["day"]: d["subjects"] for d in prof.get("subjects", [])}

path = st.sessions_dir / f"{DEVICE}.csv"
done = set()
if path.exists():
    with open(path, newline="", encoding="utf-8") as f:
        done = {r["start_iso"][:10] for r in csv.DictReader(f)}
sem = st.current_semester_id()
part = st.parts()[0]
rows = []
for day in days:
    if day in done:
        print(f"{day} : déjà importé, ignoré")
        continue
    parts = subjects.get(day) or ({"Cydera": totals[day]} if totals.get(day) else {})
    if not parts:
        print(f"{day} : rien sur le serveur (ouvre Cydera pour qu'il envoie ses temps)")
        continue
    t = datetime.fromisoformat(day + "T12:00:00")
    for subj, secs in parts.items():
        rows.append([f"cydera-{day}-{len(rows)}", t.isoformat(), t.isoformat(), int(secs), sem,
                     st.category_of(sem, subj), subj, part, "manual", "import_cydera", DEVICE])
        print(f"{day} : {subj} {int(secs) // 60} min")
if rows:
    new = not path.exists()
    with open(path, "a", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        if new:
            w.writerow(HEADER)
        w.writerows(rows)
        f.flush()
        os.fsync(f.fileno())
    print("Importé. CYlvain l'envoie au classement dans la minute.")
