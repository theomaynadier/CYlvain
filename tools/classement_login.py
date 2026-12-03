"""Inscription au classement Cydera en ligne de commande (même effet que l'onglet Classement).
Usage : python3 tools/classement_login.py prenom.nom@etu.cyu.fr
Le code reçu par mail est demandé au clavier. L'app en cours le détecte toute seule."""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from chrono_cydera import classement as cl  # noqa: E402
from chrono_cydera.store import Store  # noqa: E402

email = (sys.argv[1] if len(sys.argv) > 1 else input("Adresse CY : ")).strip().lower()
url = cl.server_url(Store())
try:
    r = cl.start(url, email)
    if not r.get("token"):
        print(f"Code envoyé à {email} (valable 15 min).")
        r = cl.verify(url, email, input("Code reçu : ").strip())
except cl.Erreur as e:
    sys.exit(f"Erreur : {e}")
cl.save_compte({"email": email, "id": r["id"], "token": r["token"], "verified": bool(r.get("verified"))})
print("Connecté au classement. Tes temps partent dans la minute.")
