"""Onglet Classement : inscription (code reçu sur la boîte CY), classement Cydera, réglages de
confidentialité, et envoi automatique des agrégats au serveur.

Les appels réseau tournent dans un fil à part ; le résultat revient au fil GTK par GLib.idle_add.
"""
from __future__ import annotations

import threading
import time
from datetime import date, datetime

import gi

gi.require_version("Gtk", "4.0")
gi.require_version("Adw", "1")
from gi.repository import Adw, GLib, Gtk  # noqa: E402

from . import classement as cl  # noqa: E402
from .engine import fmt_short  # noqa: E402
from .store import Session  # noqa: E402

PUSH_EVERY = 15 * 60        # envoi de fond, même sans changement (temps du chrono en cours)
PUSH_MIN_GAP = 60           # écart minimal entre deux envois après un changement


def _bg(work, done):
    """Lance work() dans un fil ; done(résultat, erreur) est appelé dans le fil GTK."""
    def run():
        try:
            r, e = work(), None
        except Exception as ex:  # Erreur réseau ou bug : affiché, jamais fatal
            r, e = None, str(ex)
        GLib.idle_add(lambda: (done(r, e), False)[1])
    threading.Thread(target=run, daemon=True).start()


class ClassementView(Gtk.Box):
    def __init__(self, store, tracker, toast=None):
        super().__init__(orientation=Gtk.Orientation.VERTICAL)
        self.store = store
        self.t = tracker
        self.toast = toast or (lambda t: None)
        self.compte = cl.load_compte()
        self.period = "week"
        self.anchor = date.today()
        self.hidden = False
        self.email = ""
        self._last_push = 0.0
        self._pushed_sig = None
        self._pushing = False
        self._loading = False

        self.stack = Gtk.Stack(vexpand=True)
        self.append(self.stack)
        self.stack.add_named(Adw.StatusPage(title="Classement masqué — Espace pour afficher",
                                            icon_name="view-conceal-symbolic"), "hidden")
        self.stack.add_named(self._build_login(), "login")
        self.stack.add_named(self._build_board(), "board")
        self._show()

    # ---------- inscription ----------
    def _build_login(self) -> Gtk.Widget:
        page = Adw.StatusPage(title="Classement Cydera", icon_name="starred-symbolic",
                              description="Tes amis sur Cydera verront ton temps de révision. "
                                          "Entre ton adresse CY : un code de vérification y sera envoyé.")
        box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=12, halign=Gtk.Align.CENTER,
                      width_request=360)
        grp = Adw.PreferencesGroup()
        self.email_row = Adw.EntryRow(title="Adresse (prenom.nom@etu.cyu.fr)")
        self.email_row.connect("entry-activated", lambda *_: self._ask_code())
        self.code_row = Adw.EntryRow(title="Code reçu par mail", visible=False)
        self.code_row.connect("entry-activated", lambda *_: self._verify())
        grp.add(self.email_row)
        grp.add(self.code_row)
        box.append(grp)
        self.login_btn = Gtk.Button(label="Recevoir le code", css_classes=["suggested-action", "pill"],
                                    halign=Gtk.Align.CENTER)
        self.login_btn.connect("clicked", lambda *_: self._verify() if self.code_row.get_visible()
                               else self._ask_code())
        box.append(self.login_btn)
        self.login_err = Gtk.Label(css_classes=["error", "caption"], wrap=True, visible=False)
        box.append(self.login_err)
        page.set_child(box)
        return page

    def _login_error(self, msg: str | None):
        self.login_err.set_visible(bool(msg))
        self.login_err.set_text(msg or "")
        self.login_btn.set_sensitive(True)

    def _ask_code(self):
        self.email = self.email_row.get_text().strip().lower()
        if not self.email:
            return
        self.login_btn.set_sensitive(False)
        url = cl.server_url(self.store)
        _bg(lambda: cl.start(url, self.email), self._after_start)

    def _after_start(self, r, err):
        if err:
            return self._login_error(err)
        self._login_error(None)
        if r.get("token"):                  # serveur sans envoi de mail : compte direct
            return self._logged_in(r)
        self.code_row.set_visible(True)
        self.code_row.grab_focus()
        self.login_btn.set_label("Valider le code")

    def _verify(self):
        code = self.code_row.get_text().strip()
        if not code:
            return
        self.login_btn.set_sensitive(False)
        url, email = cl.server_url(self.store), self.email
        _bg(lambda: cl.verify(url, email, code), lambda r, e: self._login_error(e) if e else self._logged_in(r))

    def _logged_in(self, r):
        self.compte = {"email": self.email, "id": r["id"], "token": r["token"], "verified": bool(r.get("verified"))}
        cl.save_compte(self.compte)
        self.code_row.set_text("")
        self.code_row.set_visible(False)
        self.login_btn.set_label("Recevoir le code")
        self._fill_settings()
        self._show()
        self.push(force=True)

    def _logout(self):
        cl.forget_compte()
        self.compte = None
        self._show()

    # ---------- classement ----------
    def _build_board(self) -> Gtk.Widget:
        sw = Gtk.ScrolledWindow(hscrollbar_policy=Gtk.PolicyType.NEVER)
        clamp = Adw.Clamp(maximum_size=720, margin_top=12, margin_bottom=18, margin_start=12, margin_end=12)
        sw.set_child(clamp)
        col = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=14)
        clamp.set_child(col)

        row = Gtk.Box(spacing=8)
        col.append(row)
        seg = Gtk.Box(css_classes=["linked"], hexpand=True, halign=Gtk.Align.CENTER)
        first = None
        for key, label in cl.PERIODES:
            b = Gtk.ToggleButton(label=label, active=key == self.period)
            if first:
                b.set_group(first)
            first = first or b
            b.connect("toggled", self._on_period, key)
            seg.append(b)
        row.append(seg)
        nav = Gtk.Box(css_classes=["linked"])
        for icon, sens in (("go-previous-symbolic", -1), ("go-next-symbolic", 1)):
            b = Gtk.Button(icon_name=icon)
            b.connect("clicked", lambda _b, s=sens: self._nav(s))
            nav.append(b)
        row.append(nav)
        refresh = Gtk.Button(icon_name="view-refresh-symbolic", tooltip_text="Actualiser")
        refresh.connect("clicked", lambda *_: self.refresh())
        row.append(refresh)
        self.range_lbl = Gtk.Label(css_classes=["dim-label"], xalign=0)
        col.append(self.range_lbl)

        self.board = Gtk.ListBox(css_classes=["boxed-list"], selection_mode=Gtk.SelectionMode.NONE)
        col.append(self.board)

        # réglages : ce que voient les autres
        self.settings = Adw.PreferencesGroup(title="Ce que voient les autres",
                                             description="Tout ce qui est désactivé n'est jamais envoyé.")
        col.append(self.settings)
        self.switches = {}
        for key, title, sub in (
                ("participe", "Participer au classement", "Désactivé : le serveur efface tes données"),
                ("profil_public", "Profil visible", None),
                ("total", "Temps total", None),
                ("matieres", "Temps par matière", None),
                ("horaires", "Heures de travail", "Répartition sur la journée"),
                ("serie", "Série de jours", None),
                ("compter_manuel", "Compter les ajouts manuels", "Minutes ajoutées ou retirées à la main")):
            r = Adw.SwitchRow(title=title, subtitle=sub or "")
            r.connect("notify::active", self._on_setting)
            self.settings.add(r)
            self.switches[key] = r
        self.nom_row = Adw.ComboRow(title="Nom affiché", model=Gtk.StringList.new([n[1] for n in cl.NOMS]))
        self.nom_row.connect("notify::selected", self._on_setting)
        self.settings.add(self.nom_row)
        self.pseudo_row = Adw.EntryRow(title="Pseudo", show_apply_button=True)
        self.pseudo_row.connect("apply", self._on_setting)
        self.settings.add(self.pseudo_row)

        acc = Adw.PreferencesGroup(title="Compte")
        col.append(acc)
        self.acc_row = Adw.ActionRow()
        send = Gtk.Button(label="Envoyer maintenant", valign=Gtk.Align.CENTER)
        send.connect("clicked", lambda *_: self.push(force=True))
        out = Gtk.Button(label="Se déconnecter", valign=Gtk.Align.CENTER, css_classes=["destructive-action"])
        out.connect("clicked", lambda *_: self._logout())
        self.acc_row.add_suffix(send)
        self.acc_row.add_suffix(out)
        acc.add(self.acc_row)
        self._fill_settings()
        return sw

    def _fill_settings(self):
        self._filling = True
        p = cl.privacy(self.store)
        for k, r in self.switches.items():
            r.set_active(bool(p[k]))
        self.nom_row.set_selected([n[0] for n in cl.NOMS].index(p["nom"]) if p["nom"] in dict(cl.NOMS) else 1)
        self.pseudo_row.set_text(p["pseudo"])
        self.pseudo_row.set_visible(p["nom"] == "pseudo")
        self._filling = False
        self._account_line()

    def _account_line(self):
        if not self.compte:
            return
        self.acc_row.set_title(self.compte.get("email", ""))
        last = datetime.fromtimestamp(self._last_push).strftime("%H:%M") if self._last_push else "jamais"
        self.acc_row.set_subtitle(f"Dernier envoi : {last}")

    def _on_setting(self, *_):
        if getattr(self, "_filling", False):
            return
        p = {k: r.get_active() for k, r in self.switches.items()}
        p["nom"] = cl.NOMS[self.nom_row.get_selected()][0]
        p["pseudo"] = self.pseudo_row.get_text().strip()[:40]
        self.pseudo_row.set_visible(p["nom"] == "pseudo")
        cl.set_privacy(self.store, p)
        self.push(force=True)

    def _on_period(self, b, key):
        if b.get_active():
            self.period = key
            self.anchor = date.today()
            self.refresh()

    def _nav(self, sens):
        self.anchor = cl.periode_decale(self.period, self.anchor, sens)
        self.refresh()

    def refresh(self):
        if not self.compte or self._loading:
            return
        self._loading = True
        url, period, anchor = cl.server_url(self.store), self.period, self.anchor
        _bg(lambda: cl.top(url, period, anchor), self._after_top)

    def _after_top(self, r, err):
        self._loading = False
        while (c := self.board.get_first_child()):
            self.board.remove(c)
        if err:
            self.range_lbl.set_text(err)
            return
        self.range_lbl.set_text(f"Du {r.get('from', '')} au {r.get('to', '')}")
        entries = r.get("entries", [])
        if not entries:
            self.board.append(Adw.ActionRow(title="Personne n'a encore de temps sur cette période"))
        me = self.compte.get("id") if self.compte else None
        for i, e in enumerate(entries, 1):
            name = e.get("name", "?") + ("  ✓" if e.get("verified") else "")
            row = Adw.ActionRow(title=f"{i}.  {name}")
            if e.get("id") == me:
                row.add_css_class("accent")
                row.set_subtitle("toi")
            row.add_suffix(Gtk.Label(label=fmt_short(int(e.get("secs", 0))), css_classes=["heading"]))
            self.board.append(row)

    # ---------- envoi ----------
    def _sessions(self):
        """Sessions enregistrées + le chrono en cours (pour que le temps compte avant la pause)."""
        out = list(self.t.sessions)
        if self.t.running and self.t._start_dt:
            now = datetime.now().replace(microsecond=0)
            out.append(Session("live", self.t._start_dt, now, int((now - self.t._start_dt).total_seconds()),
                               self.t.semester, "", self.t.subject or "", self.t.part or "", "work", "", ""))
        return out

    def maybe_push(self):
        """Appelé régulièrement par l'app : envoie si les données ont changé, ou toutes les 15 min."""
        if not self.compte and (c := cl.load_compte()):     # inscrit par tools/classement_login.py
            self.email, self.compte = c.get("email", ""), c
            self._fill_settings()
            self._show()
        if not self.compte or self._pushing:
            return
        sig = self.store.data_signature()
        gap = time.time() - self._last_push
        if (sig != self._pushed_sig and gap > PUSH_MIN_GAP) or gap > PUSH_EVERY:
            self.push()

    def push(self, force=False):
        if not self.compte or (self._pushing and not force):
            return
        self._pushing = True
        p = cl.privacy(self.store)
        prenom, nom = cl.nom_depuis_adresse(self.compte.get("email", "")) or ("", "")
        body = cl.push_body(cl.nom_affiche(prenom, nom, p), p, cl.build(self._sessions(), date.today(), p))
        url, token, sig = cl.server_url(self.store), self.compte["token"], self.store.data_signature()

        def done(_r, err):
            self._pushing = False
            self._last_push = time.time()      # même en cas d'échec : pas de rafale de requêtes
            if err:
                if "non connecté" in err:      # jeton refusé : il faut se réinscrire
                    self._logout()
                if force:
                    self.toast(Adw.Toast(title=f"Classement : {err}"))
                return
            self._pushed_sig = sig
            self._account_line()
            if self.stack.get_visible_child_name() == "board":
                self.refresh()
        _bg(lambda: cl.push(url, token, body), done)

    # ---------- affichage ----------
    def _show(self):
        name = "hidden" if self.hidden else ("board" if self.compte else "login")
        self.stack.set_visible_child_name(name)
        if name == "board":
            self.refresh()

    def set_hidden(self, hidden: bool):
        self.hidden = hidden
        self._show()
