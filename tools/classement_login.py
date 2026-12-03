"""Inscription au classement Cydera en ligne de commande (même effet que l'onglet Classement).
Usage : python3 tools/classement_login.py [identifiant ENT]   ou   --env (lit ~/.cours_cyu.env)
Le mot de passe ENT est demandé sans écho : il sert seulement à lire l'identité de la boîte CY
(preuve d'accès, comme Cydera), il n'est ni gardé ni affiché. L'app en cours détecte le compte toute seule."""
import getpass
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from chrono_cydera import classement as cl, messagerie  # noqa: E402
from chrono_cydera.store import Store  # noqa: E402

ENV = Path.home() / ".cours_cyu.env"     # identifiants ENT déjà enregistrés pour cours.cyu.fr (CYU_USER, CYU_PASS)


def load_env() -> dict:
    env = {}
    for line in ENV.read_text().splitlines():
        if "=" in line and not line.lstrip().startswith("#"):
            k, v = line.split("=", 1)
            env[k.strip()] = v.strip().strip("'\"")
    return env


if "--env" in sys.argv:
    env = load_env()
    user, pwd = env.get("CYU_USER", ""), env.get("CYU_PASS", "")
    if not (user and pwd):
        sys.exit(f"CYU_USER / CYU_PASS manquants dans {ENV}")
else:
    user = (sys.argv[1] if len(sys.argv) > 1 else input("Identifiant ENT : ")).strip()
    pwd = getpass.getpass("Mot de passe ENT (rien ne s'affiche) : ")
url = cl.server_url(Store())
try:
    print("Connexion à la messagerie CY…")
    c = cl.inscrire(url, user, pwd)
    if c.pop("verification", False):
        print(f"Code envoyé à {c['email']} (valable 15 min).")
        c.update(cl.verify(url, c["email"], input("Code reçu : ").strip(), c["prenom"], c["nom"], c["proof"]))
except (cl.Erreur, messagerie.Erreur) as e:
    sys.exit(f"Erreur : {e}")
cl.save_compte({k: c[k] for k in ("email", "prenom", "nom", "id", "token") if k in c} | {"verified": bool(c.get("verified"))})
print(f"Connecté au classement : {c['prenom']} {c['nom']} ({c['email']}). Tes temps partent dans la minute.")
