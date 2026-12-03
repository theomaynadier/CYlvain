"""Inscription au classement Cydera en ligne de commande (même effet que l'onglet Classement).
Usage : python3 tools/classement_login.py [identifiant ENT]
Le mot de passe ENT est demandé sans écho : il sert seulement à lire l'identité de la boîte CY
(preuve d'accès, comme Cydera), il n'est ni gardé ni affiché. L'app en cours détecte le compte toute seule."""
import getpass
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from chrono_cydera import classement as cl, messagerie  # noqa: E402
from chrono_cydera.store import Store  # noqa: E402

user = (sys.argv[1] if len(sys.argv) > 1 else input("Identifiant ENT : ")).strip()
url = cl.server_url(Store())
try:
    print("Connexion à la messagerie CY…")
    c = cl.inscrire(url, user, getpass.getpass("Mot de passe ENT (rien ne s'affiche) : "))
    if c.pop("verification", False):
        print(f"Code envoyé à {c['email']} (valable 15 min).")
        c.update(cl.verify(url, c["email"], input("Code reçu : ").strip(), c["prenom"], c["nom"], c["proof"]))
except (cl.Erreur, messagerie.Erreur) as e:
    sys.exit(f"Erreur : {e}")
cl.save_compte({k: c[k] for k in ("email", "prenom", "nom", "id", "token") if k in c} | {"verified": bool(c.get("verified"))})
print(f"Connecté au classement : {c['prenom']} {c['nom']} ({c['email']}). Tes temps partent dans la minute.")
