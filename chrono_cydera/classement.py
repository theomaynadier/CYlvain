"""Classement Cydera : envoie les agrégats de révision au serveur de Cydera, pour que les autres
élèves les voient dans leur appli Cydera, et lit le classement.

Portage de `cydera-core/src/leaderboard.rs` (charge utile) et `classement.rs` (client HTTP).
La confidentialité est appliquée à la source : un aspect masqué n'est jamais calculé ni envoyé.
Le jeton du compte reste dans ~/.config/chrono-cydera/classement-compte.json (0600), jamais affiché.
"""
from __future__ import annotations

import json
import os
import urllib.error
import urllib.request
from datetime import date, datetime, timedelta

from .store import CONFIG_DIR, _atomic_write

DEFAULT_URL = "https://cydera-classement.cydera-classement.workers.dev"
MAX_DAY_SECS = 16 * 3600        # plafond par jour, identique au serveur
KEEP_DAYS = 190                 # historique envoyé : un semestre et sa marge
COMPTE_FILE = CONFIG_DIR / "classement-compte.json"

# Mêmes défauts que Cydera : nom abrégé et total visibles, le reste masqué.
DEFAULT_PRIVACY = {"participe": True, "nom": "initiale", "pseudo": "", "profil_public": True,
                   "total": True, "matieres": False, "horaires": False, "serie": False,
                   "compter_manuel": True}
NOMS = [("complet", "Prénom Nom"), ("initiale", "Prénom + initiale"), ("pseudo", "Pseudo")]
PERIODES = [("day", "Jour"), ("week", "Semaine"), ("month", "Mois"), ("semester", "Semestre")]


# ---------- réglages et compte ----------
def privacy(store) -> dict:
    p = dict(DEFAULT_PRIVACY)
    p.update(store.config.get("classement", {}).get("privacy", {}))
    return p


def set_privacy(store, p: dict) -> None:
    store.config.setdefault("classement", {})["privacy"] = p
    store.save_config()


def depuis(store) -> date | None:
    """Premier jour envoyé au serveur (`classement.depuis` de config.json, AAAA-MM-JJ). Les jours d'avant
    restent dans l'app, mais ne sont plus envoyés : le serveur les efface au prochain envoi."""
    try:
        return date.fromisoformat(store.config.get("classement", {}).get("depuis", ""))
    except (TypeError, ValueError):
        return None


def server_url(store) -> str:
    return (store.config.get("classement", {}).get("url") or DEFAULT_URL).strip().rstrip("/")


def load_compte() -> dict | None:
    try:
        c = json.loads(COMPTE_FILE.read_text(encoding="utf-8"))
        return c if c.get("token") and c.get("id") else None
    except Exception:
        return None


def save_compte(c: dict) -> None:
    _atomic_write(COMPTE_FILE, json.dumps(c, ensure_ascii=False))
    os.chmod(COMPTE_FILE, 0o600)


def forget_compte() -> None:
    COMPTE_FILE.unlink(missing_ok=True)


def nom_depuis_adresse(addr: str) -> tuple[str, str] | None:
    """« jean-luc.dupont@etu.cyu.fr » → (« Jean-Luc », « Dupont »)."""
    local = addr.split("@")[0].strip()
    if "." not in local:
        return None
    p, n = local.split(".", 1)
    cap = lambda s: "-".join(w[:1].upper() + w[1:].lower() for w in s.split("-"))  # noqa: E731
    p, n = cap(p), cap(n.replace(".", " "))
    return (p, n) if p and n else None


def nom_affiche(prenom: str, nom: str, p: dict) -> str:
    initiale = f"{prenom} {nom[:1].upper()}."
    if p["nom"] == "complet":
        return f"{prenom} {nom}"
    if p["nom"] == "pseudo" and p["pseudo"].strip():
        return p["pseudo"].strip()
    return initiale


# ---------- charge utile ----------
def _split_days(a: datetime, b: datetime):
    while a.date() < b.date():
        mid = datetime.combine(a.date() + timedelta(days=1), datetime.min.time())
        yield a, mid
        a = mid
    if b > a:
        yield a, b


def _add_hours(hours: list, a: datetime, b: datetime) -> None:
    if not hours:
        hours.extend([0] * 24)
    t = a
    while t < b:
        nxt = min(t.replace(minute=0, second=0, microsecond=0) + timedelta(hours=1), b)
        hours[t.hour] += int((nxt - t).total_seconds())
        t = nxt


def streak(sessions, day: date, since: date | None = None) -> int:
    per_day: dict[date, int] = {}
    for s in sessions:
        if s.kind == "work":
            for a, b in _split_days(s.start, s.end):
                per_day[a.date()] = per_day.get(a.date(), 0) + int((b - a).total_seconds())
        else:
            per_day[s.day] = per_day.get(s.day, 0) + s.duration
    worked = lambda d: per_day.get(d, 0) > 0  # noqa: E731
    d = day if worked(day) else day - timedelta(days=1)
    n = 0
    while worked(d) and (since is None or d >= since):
        n += 1
        d -= timedelta(days=1)
    return n


def build(sessions, today: date, p: dict, since: date | None = None) -> dict:
    """Agrégats des KEEP_DAYS derniers jours (et pas avant `since`), filtrés par `p`. Vide si l'élève ne participe pas."""
    if not p["participe"]:
        return {"days": []}
    lo = today - timedelta(days=KEEP_DAYS)
    if since and since > lo:
        lo = since
        sessions = [s for s in sessions if s.end.date() >= since]   # la série ne remonte pas avant non plus
    days: dict[date, dict] = {}

    def entry(d: date):
        if lo <= d <= today:
            return days.setdefault(d, {"day": d.isoformat(), "secs": 0, "subjects": {}, "hours": []})
        return None

    for s in sessions:
        if s.kind == "work":
            for a, b in _split_days(s.start, s.end):
                secs = int((b - a).total_seconds())
                e = entry(a.date())
                if e is not None:
                    e["secs"] += secs
                    if p["matieres"]:
                        e["subjects"][s.subject] = e["subjects"].get(s.subject, 0) + secs
                    if p["horaires"]:
                        _add_hours(e["hours"], a, b)
        elif s.kind in ("manual", "adjust") and p["compter_manuel"]:
            e = entry(s.day)
            if e is not None:
                e["secs"] += s.duration
                if p["matieres"]:
                    e["subjects"][s.subject] = e["subjects"].get(s.subject, 0) + s.duration
    out = []
    for d in sorted(days):
        e = days[d]
        e["secs"] = max(0, min(MAX_DAY_SECS, e["secs"]))
        e["subjects"] = {k: v for k, v in e["subjects"].items() if v > 0}
        if not p["total"]:
            e["secs"] = 0
        if e["secs"] > 0 or e["subjects"] or any(h > 0 for h in e["hours"]):
            if not e["subjects"]:
                del e["subjects"]
            if not e["hours"]:
                del e["hours"]
            out.append(e)
    payload = {"days": out}
    if p["serie"]:
        payload["streak"] = streak(sessions, today, since)
    return payload


def push_body(display: str, p: dict, payload: dict) -> dict:
    return {"participe": p["participe"], "display": display, "public": p["profil_public"],
            "total": p["total"], "subjects": p["matieres"], "hours": p["horaires"],
            "streak": p["serie"], "payload": payload}


# ---------- HTTP (bloquant : à appeler hors du fil GTK) ----------
class Erreur(Exception):
    pass


def _req(url: str, method: str, path: str, body: dict | None = None, token: str | None = None):
    if not (url.startswith("https://") or url.startswith("http://localhost") or url.startswith("http://127.0.0.1")):
        raise Erreur("le serveur du classement doit être en https")
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url + path, data=data, method=method,
                                 headers={"content-type": "application/json", "user-agent": "chrono-cydera"})
    if token:
        req.add_header("authorization", f"Bearer {token}")
    try:
        with urllib.request.urlopen(req, timeout=15) as r:
            return json.loads(r.read().decode() or "{}")
    except urllib.error.HTTPError as e:
        try:
            msg = json.loads(e.read().decode()).get("error")
        except Exception:
            msg = None
        raise Erreur(msg or f"erreur {e.code}") from None
    except (urllib.error.URLError, OSError) as e:
        raise Erreur(f"serveur injoignable : {getattr(e, 'reason', e)}") from None
    except ValueError:
        raise Erreur("réponse illisible") from None


def start(url: str, email: str, prenom: str = "", nom: str = "", proof: str = "") -> dict:
    """Réponse {token, id} directe (serveur sans mail : la preuve d'accès à la boîte suffit, et elle rend
    le compte existant) ou {verification: true} (code envoyé par mail, à passer à verify)."""
    if not (prenom and nom):
        prenom, nom = nom_depuis_adresse(email) or ("", "")
    return _req(url, "POST", "/auth/start", {"email": email, "prenom": prenom, "nom": nom, "proof": proof})


def verify(url: str, email: str, code: str, prenom: str = "", nom: str = "", proof: str = "") -> dict:
    if not (prenom and nom):
        prenom, nom = nom_depuis_adresse(email) or ("", "")
    return _req(url, "POST", "/auth/verify", {"email": email, "code": code, "prenom": prenom, "nom": nom, "proof": proof})


def inscrire(url: str, user: str, password: str) -> dict:
    """Comme `inscrire_auto` de Cydera : identité lue dans la messagerie, preuve, compte (nouveau ou repris).
    Renvoie le compte à enregistrer, ou {verification: true, ...} si le serveur exige un code mail."""
    from . import messagerie
    me = messagerie.identite(user, password)
    email = me["email"] or f"{user.split('@')[0]}@etu.cyu.fr"
    proof = messagerie.preuve(me["id"])
    r = start(url, email, me["prenom"], me["nom"], proof)
    base = {"email": email, "prenom": me["prenom"], "nom": me["nom"], "proof": proof}
    if r.get("token"):
        return {**base, "id": r["id"], "token": r["token"], "verified": bool(r.get("verified"))}
    return {**base, "verification": True}


def noms(compte: dict) -> tuple[str, str]:
    """Prénom et nom du compte : ceux de la messagerie, sinon déduits de l'adresse."""
    if compte.get("prenom") and compte.get("nom"):
        return compte["prenom"], compte["nom"]
    return nom_depuis_adresse(compte.get("email", "")) or ("", "")


def attendu(body: dict) -> dict | None:
    """Ce que le profil public doit montrer après cet envoi : {jour: secondes}. None si on ne peut pas le
    vérifier (total, profil ou participation masqués : le serveur ne montre alors pas les jours)."""
    if not (body.get("participe") and body.get("public") and body.get("total")):
        return None
    return {d["day"]: int(d["secs"]) for d in body.get("payload", {}).get("days", [])}


def profil(url: str, id_: str) -> dict:
    return _req(url, "GET", f"/u/{id_}")


def ecrase(expected: dict | None, prof: dict) -> bool:
    """True si le serveur n'a plus ce que CYlvain a envoyé : une autre appli du même compte (Cydera)
    a réécrit par-dessus, puisque chaque envoi remplace tous les jours du compte."""
    if expected is None or prof.get("private") or "days" not in prof:
        return False
    return {d["day"]: int(d["secs"]) for d in prof["days"]} != expected


def push(url: str, token: str, body: dict) -> None:
    _req(url, "PUT", "/me", body, token)


def top(url: str, period: str, d: date) -> dict:
    return _req(url, "GET", f"/top?period={period}&date={d.isoformat()}")


def periode_decale(period: str, d: date, sens: int) -> date:
    """Une période plus tôt / plus tard (renvoie un jour de la nouvelle période)."""
    if period == "day":
        return d + timedelta(days=sens)
    if period == "week":
        return d + timedelta(weeks=sens)
    if period == "month":
        m = d.month - 1 + sens
        return date(d.year + m // 12, m % 12 + 1, 1)
    # semestre : sept→janv / févr→août
    if d.month >= 9:
        lo, nxt = date(d.year, 9, 1), date(d.year + 1, 2, 1)
    elif d.month == 1:
        lo, nxt = date(d.year - 1, 9, 1), date(d.year, 2, 1)
    else:
        lo, nxt = date(d.year, 2, 1), date(d.year, 9, 1)
    return lo - timedelta(days=1) if sens < 0 else nxt
