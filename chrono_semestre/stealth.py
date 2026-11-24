"""Mode discret : une fenêtre qui ressemble à un terminal, avec les mêmes menus
et les mêmes touches que l'ancien chrono_semestres.py."""
from __future__ import annotations

import getpass
import socket

import gi

gi.require_version("Gtk", "4.0")
from gi.repository import Gdk, GLib, Gtk  # noqa: E402

from .engine import Tracker, fmt  # noqa: E402

TERM_CSS = b"""
window.fake-term, window.fake-term > * { background: #1e1e1e; }
window.fake-term headerbar { background: #2d2d2d; color: #ffffff; box-shadow: none; min-height: 34px; }
window.fake-term headerbar label { font-weight: bold; font-size: 10.5pt; }
label.term { font-family: "Ubuntu Sans Mono", "Ubuntu Mono", monospace; font-size: 13pt;
             color: #ffffff; padding: 2px 6px; }
"""

HELP = """=== Aide ===

Menus :
  - Chiffres : choisir une option
  - 0 / Échap : retour / quitter
  - ² : quitter proprement
  - Espace : cacher / afficher les temps
  - F12 : basculer vers l'interface normale

Dans le chrono :
  - Entrée : start / pause (chaque pause = 1 ligne enregistrée)
  - Espace : affiche / cache temps
  - Échap : retour sous-menu CM/TD/Annale
  - Suppr : retour catégories
  - $ : enlever X minutes (ligne 'adjust')
  - + : ajouter X minutes de travail non traqué
  - ² : sauvegarde + quit

Entrée pour revenir"""


def line_with_time(label: str, sec: int | None, col: int = 28) -> str:
    if sec is None:
        return label
    if len(label) >= col:
        return f"{label} {fmt(sec)}"
    return f"{label} {'.' * (col - len(label))} {fmt(sec)}"


class StealthWindow(Gtk.ApplicationWindow):
    def __init__(self, app, tracker: Tracker, on_switch, on_quit):
        super().__init__(application=app)
        self.t = tracker
        self.on_switch = on_switch
        self.on_quit = on_quit
        self.add_css_class("fake-term")
        self.set_default_size(720, 420)
        title = f"{getpass.getuser()}@{socket.gethostname().split('.')[0]}: ~/Documents"
        self.set_title(title)
        hb = Gtk.HeaderBar()
        hb.set_title_widget(Gtk.Label(label=title))
        self.set_titlebar(hb)

        prov = Gtk.CssProvider()
        prov.load_from_data(TERM_CSS)
        Gtk.StyleContext.add_provider_for_display(Gdk.Display.get_default(), prov,
                                                  Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION)
        self.label = Gtk.Label(xalign=0, yalign=0, hexpand=True, vexpand=True, wrap=False)
        self.label.add_css_class("term")
        self.label.set_selectable(False)
        self.set_child(self.label)

        key = Gtk.EventControllerKey()
        key.set_propagation_phase(Gtk.PropagationPhase.CAPTURE)
        key.connect("key-pressed", self._on_key)
        self.add_controller(key)
        self.connect("close-request", self._on_close)

        self.show_times = False
        self.screen = "sem"
        self.cat = None        # index de catégorie
        self.prompt_buf = ""
        self.prompt_kind = "sub"
        self.cursor_on = True
        self.reset_screen()
        GLib.timeout_add(250, self._tick)
        GLib.timeout_add(530, self._blink)

    # ---------- navigation ----------
    def reset_screen(self):
        """À l'ouverture : si un chrono tourne, on retombe directement dessus."""
        if self.t.running and self.t.subject:
            for i, c in enumerate(self.t.categories()):
                if self.t.subject in c["subjects"]:
                    self.cat = i
            self.screen = "chrono"
        elif self.screen != "chrono":
            self.screen = "sem"
        self.render()

    def _go(self, screen):
        self.screen = screen
        self.show_times = False
        self.render()

    def _on_close(self, *_):
        self.set_visible(False)
        return True

    # ---------- rendu ----------
    def _cursor(self):
        return "█" if self.cursor_on else " "

    def render(self):
        t = self.t
        cats = t.categories()
        L: list[str] = []
        show = self.show_times
        if self.screen == "sem":
            L.append("=== Choix Semestre ===")
            for i, s in enumerate(t.store.semesters(), 1):
                L.append(f"{i}. {s.get('label', s['id'])}")
            L += ["0. Quitter", f"Choix : {self._cursor()}"]
        elif self.screen == "cats":
            L.append("=== Catégories ===")
            for i, c in enumerate(cats, 1):
                lab = f"{i}. {c['name']}"
                L.append(line_with_time(lab, t.today_category(c["name"])) if show else lab)
            n = len(cats)
            L.append(f"{n + 1}. Aide")
            L.append(line_with_time(f"{n + 2}. Total général", t.today_total()) if show
                     else f"{n + 2}. Total général")
            L += ["9. Changer semestre", "0. Quitter", f"Choix : {self._cursor()}"]
        elif self.screen == "subj":
            c = cats[self.cat]
            L.append(f"=== {c['name']} ===")
            for i, s in enumerate(c["subjects"], 1):
                L.append(line_with_time(f"{i}. {s}", t.today(s)) if show else f"{i}. {s}")
            if show:
                L.append(line_with_time(f"*. Total {c['name']}", t.today_category(c["name"])))
                L.append(line_with_time("*. Total général", t.today_total()))
            L += ["0. Retour", f"Choix : {self._cursor()}"]
        elif self.screen == "part":
            c = cats[self.cat]
            subj = self.subj
            L.append(f"=== {subj}/{c['name']} ===")
            parts = t.store.parts()
            for i, p in enumerate(parts, 1):
                L.append(line_with_time(f"{i}. {p}", t.today(subj, p)) if show else f"{i}. {p}")
            n = len(parts)
            extra = [("Total matière", t.today(subj)), ("Total catégorie", t.today_category(c["name"])),
                     ("Total général", t.today_total())]
            for j, (lab, v) in enumerate(extra, n + 1):
                L.append(line_with_time(f"{j}. {lab}", v) if show else f"{j}. {lab}")
            L += ["0. Retour", f"Choix : {self._cursor()}"]
        elif self.screen == "chrono":
            L.append("")
            L.append("▸" if t.running else "▪")
            L.append(f"{t.subject} {t.part} {fmt(t.current())}" if show else "")
        elif self.screen == "prompt":
            q = "Ajouter" if self.prompt_kind == "add" else "Enlever"
            L += ["", "▸" if t.running else "▪", "",
                  f"{q} combien de minutes ? {self.prompt_buf}{self._cursor()}"]
        elif self.screen == "help":
            L.append(HELP)
        self.label.set_text("\n".join(L))

    def _tick(self):
        if self.get_visible() and self.screen in ("chrono", "cats", "subj", "part") and \
                (self.show_times or self.screen == "chrono"):
            self.render()
        return True

    def _blink(self):
        self.cursor_on = not self.cursor_on
        if self.get_visible() and self.screen != "chrono":
            self.render()
        return True

    # ---------- clavier ----------
    def _on_key(self, _ctrl, keyval, _code, state):
        name = Gdk.keyval_name(keyval) or ""
        ch = chr(Gdk.keyval_to_unicode(keyval) or 0)
        if name == "F12":
            self.on_switch()
            return True
        if name == "twosuperior" or (state & Gdk.ModifierType.CONTROL_MASK and name.lower() == "q"):
            self.on_quit()
            return True
        handler = getattr(self, f"_key_{self.screen}")
        handler(name, ch)
        self.cursor_on = True
        self.render()
        return True

    def _toggle_show(self):
        self.show_times = not self.show_times

    def _key_sem(self, name, ch):
        sems = self.t.store.semesters()
        if ch == "0" or name == "Escape":
            self.on_quit()
        elif ch.isdigit() and 1 <= int(ch) <= len(sems):
            self.t.set_semester(sems[int(ch) - 1]["id"])
            self._go("cats")

    def _key_cats(self, name, ch):
        cats = self.t.categories()
        n = len(cats)
        if ch == " ":
            self._toggle_show()
        elif ch == "9":
            self._go("sem")
        elif ch == "0" or name == "Escape":
            self.on_quit()
        elif ch.isdigit() and 1 <= int(ch) <= n:
            self.cat = int(ch) - 1
            self._go("subj")
        elif ch == str(n + 1):
            self._go("help")
        elif ch == str(n + 2):
            self.show_times = True

    def _key_subj(self, name, ch):
        subs = self.t.categories()[self.cat]["subjects"]
        if ch == " ":
            self._toggle_show()
        elif ch == "9":
            self._go("sem")
        elif ch == "0" or name == "Escape":
            self._go("cats")
        elif ch.isdigit() and 1 <= int(ch) <= len(subs):
            self.subj = subs[int(ch) - 1]
            self._go("part")

    def _key_part(self, name, ch):
        parts = self.t.store.parts()
        if ch == " " or (ch.isdigit() and len(parts) < int(ch) <= len(parts) + 3):
            self._toggle_show()
        elif ch == "9":
            self._go("sem")
        elif ch == "0" or name == "Escape":
            self._go("subj")
        elif ch.isdigit() and 1 <= int(ch) <= len(parts):
            self.t.select(self.subj, parts[int(ch) - 1])
            self._go("chrono")

    def _key_chrono(self, name, ch):
        if name in ("Return", "KP_Enter"):
            self.t.toggle()
        elif ch == " ":
            self._toggle_show()
        elif name in ("BackSpace", "Delete"):
            self.t.pause()
            self._go("cats")
        elif name == "Escape":
            self.t.pause()
            self.subj = self.t.subject
            self._go("part")
        elif ch in ("$", "+"):
            self.prompt_buf = ""
            self.prompt_kind = "add" if ch == "+" else "sub"
            self.screen = "prompt"

    def _key_prompt(self, name, ch):
        if name in ("Return", "KP_Enter"):
            try:
                n = int(self.prompt_buf or 0)
                self.t.add(n) if self.prompt_kind == "add" else self.t.subtract(n)
            except ValueError:
                pass
            self.screen = "chrono"
        elif name == "Escape":
            self.screen = "chrono"
        elif name == "BackSpace":
            self.prompt_buf = self.prompt_buf[:-1]
        elif ch.isdigit():
            self.prompt_buf += ch

    def _key_help(self, name, ch):
        if name in ("Return", "KP_Enter", "Escape"):
            self.screen = "cats"
