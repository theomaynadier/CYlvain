"""Preuve d'accès à la boîte CY, comme Cydera (`cydera-core/src/sso.rs` + `mail.rs::identite`).

Le serveur de classement de Cydera n'envoie pas de mail : il reconnaît le titulaire d'une adresse par
l'empreinte de l'identifiant interne de son compte Zimbra, lisible seulement une fois connecté à la
messagerie. On passe donc la chaîne SSO (mail.etu.cyu.fr → IdP Shibboleth → CAS) avec l'identifiant ENT,
puis `GetInfoRequest`. Le mot de passe sert à cette seule connexion : il n'est ni gardé ni journalisé.
"""
from __future__ import annotations

import hashlib
import http.cookiejar
import json
import urllib.parse
import urllib.request
from html.parser import HTMLParser

MAIL_HOST = "mail.etu.cyu.fr"
UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"


class Erreur(Exception):
    pass


class _Forms(HTMLParser):
    """Formulaires d'une page : action, méthode, champs envoyés, présence d'un mot de passe."""

    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.forms: list[dict] = []
        self._f = None

    def handle_starttag(self, tag, attrs):
        a = {k: (v or "") for k, v in attrs}
        if tag == "form":
            self._f = {"action": a.get("action", ""), "get": a.get("method", "").lower() == "get",
                       "fields": [], "submits": [], "password": False}
            self.forms.append(self._f)
        elif self._f is None:
            return
        elif tag == "input":
            ty = a.get("type", "text").lower()
            if ty == "password":
                self._f["password"] = True
            name = a.get("name")
            if not name:
                return
            if ty == "submit":
                self._f["submits"].append((name, a.get("value", "")))
            elif ty in ("button", "image", "reset") or (ty in ("checkbox", "radio") and "checked" not in a):
                return
            else:
                self._f["fields"].append([name, a.get("value", "")])
        elif tag == "button" and a.get("name") and a.get("type", "submit").lower() == "submit":
            self._f["submits"].append((a["name"], a.get("value", "")))

    def handle_endtag(self, tag):
        if tag == "form":
            self._f = None


def _pick_form(page: str) -> dict | None:
    p = _Forms()
    p.feed(page)
    for f in p.forms:
        # bouton « accepter » du consentement de l'IdP (_eventId_proceed), jamais un « Reject »
        if not any(k == "_eventId_proceed" for k, _ in f["fields"]):
            b = next((s for s in f["submits"] if s[0] == "_eventId_proceed"), None) \
                or next((s for s in f["submits"] if "Reject" not in s[0]), None)
            if b:
                f["fields"].append(list(b))
    return next((f for f in p.forms if f["password"]), None) or next((f for f in p.forms if f["fields"]), None)


def _cookie(jar, name: str) -> str | None:
    return next((c.value for c in jar if c.name == name and c.value), None)


def _login(user: str, password: str):
    jar = http.cookiejar.CookieJar()
    op = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))
    op.addheaders = [("User-Agent", UA)]
    resp = op.open(f"https://{MAIL_HOST}/", timeout=25)
    posted = False
    for _ in range(10):
        if _cookie(jar, "ZM_AUTH_TOKEN"):
            return op, jar
        url, page = resp.geturl(), resp.read().decode("utf-8", "replace")
        form = _pick_form(page)
        if form is None:
            raise Erreur(f"étape de connexion inattendue ({urllib.parse.urlsplit(url).netloc}, pas de formulaire)")
        fields = form["fields"]
        if form["password"]:
            if posted:
                raise Erreur("identifiant ou mot de passe ENT refusé")
            posted = True
            for f in fields:
                if f[0] in ("username", "j_username"):
                    f[1] = user
                elif f[0] in ("password", "j_password"):
                    f[1] = password
        action = urllib.parse.urljoin(url, form["action"]) if form["action"] else url
        data = urllib.parse.urlencode([tuple(f) for f in fields])   # urlencode refuse les listes de listes
        if form["get"]:
            resp = op.open(action + ("&" if "?" in action else "?") + data, timeout=25)
        else:
            resp = op.open(action, data=data.encode(), timeout=25)
    if _cookie(jar, "ZM_AUTH_TOKEN"):
        return op, jar
    raise Erreur("trop d'étapes de connexion")


def _split_nom(full: str) -> tuple[str, str] | None:
    """« Théo MAYNADIER » → (« Théo », « Maynadier ») : les mots en capitales forment le nom."""
    words = full.split()
    upper = [w for w in words if any(c.isalpha() for c in w) and w.upper() == w]
    rest = [w for w in words if w not in upper]
    if upper and rest:
        p, n = " ".join(rest), " ".join(upper)
    elif len(words) >= 2:
        p, n = " ".join(words[:-1]), words[-1]
    else:
        return None
    cap = lambda s: " ".join("-".join(w[:1].upper() + w[1:].lower() for w in m.split("-")) for m in s.split())  # noqa: E731
    return cap(p), cap(n)


def identite(user: str, password: str) -> dict:
    """{id, email, prenom, nom} du titulaire de la boîte."""
    try:
        op, jar = _login(user, password)
        body = {"Header": {"context": {"_jsns": "urn:zimbra", "authToken": _cookie(jar, "ZM_AUTH_TOKEN")}},
                "Body": {"GetInfoRequest": {"_jsns": "urn:zimbraAccount", "sections": "attrs"}}}
        req = urllib.request.Request(f"https://{MAIL_HOST}/service/soap/GetInfoRequest",
                                     data=json.dumps(body).encode(), headers={"Content-Type": "application/json"})
        r = json.loads(op.open(req, timeout=25).read().decode())
    except Erreur:
        raise
    except Exception as e:  # réseau, HTML ou JSON inattendu : message court, jamais le mot de passe
        raise Erreur(f"messagerie injoignable : {type(e).__name__}") from None
    info = r.get("Body", {}).get("GetInfoResponse")
    if not info or not info.get("id"):
        raise Erreur("profil de la messagerie illisible")
    attrs = info.get("attrs", {}).get("_attrs", {})
    g = lambda k: str(attrs.get(k) or "").strip()  # noqa: E731
    names = (g("givenName"), g("sn")) if g("givenName") and g("sn") else _split_nom(g("displayName") or g("cn"))
    prenom, nom = names or ("", "")
    return {"id": info["id"], "email": str(info.get("name", "")).lower(), "prenom": prenom, "nom": nom}


def preuve(zimbra_id: str) -> str:
    """Même empreinte que Cydera : le serveur la reconnaît pour rendre le compte existant."""
    return hashlib.sha256(f"cydera-v1:{zimbra_id}".encode()).hexdigest()
