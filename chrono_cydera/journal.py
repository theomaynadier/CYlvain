"""Onglet Journal : toutes les sessions, de la plus récente à la plus ancienne, groupées par jour."""
from __future__ import annotations

from collections import OrderedDict
from datetime import date, timedelta

import gi

gi.require_version("Gtk", "4.0")
gi.require_version("Adw", "1")
from gi.repository import Adw, Gtk  # noqa: E402

from .engine import fmt_short  # noqa: E402

DAYS = ["lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche"]
MONTHS = ["janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août",
          "septembre", "octobre", "novembre", "décembre"]
KINDS = {"work": ("Chrono", "alarm-symbolic"),
         "manual": ("Ajout manuel", "list-add-symbolic"),
         "adjust": ("Retrait", "list-remove-symbolic")}
PAGE_DAYS = 30


def day_title(d: date) -> str:
    today = date.today()
    base = f"{DAYS[d.weekday()]} {d.day} {MONTHS[d.month - 1]} {d.year}"
    if d == today:
        return "Aujourd'hui — " + base
    if d == today - timedelta(days=1):
        return "Hier — " + base
    return base[0].upper() + base[1:]


class JournalView(Gtk.Box):
    def __init__(self, store, on_change=None, toast=None):
        super().__init__(orientation=Gtk.Orientation.VERTICAL)
        self.store = store
        self.on_change = on_change or (lambda: None)
        self.toast = toast or (lambda t: None)
        self.hidden = False
        self.shown_days = PAGE_DAYS

        bar = Gtk.Box(spacing=12, margin_top=12, margin_bottom=6, margin_start=18, margin_end=18)
        self.sem_model = Gtk.StringList()
        self.sem_drop = Gtk.DropDown(model=self.sem_model)
        self.sem_drop.connect("notify::selected", lambda *_: self._reset_and_render())
        self.kind_drop = Gtk.DropDown.new_from_strings(["Tout", "Chrono", "Ajouts manuels", "Retraits"])
        self.kind_drop.connect("notify::selected", lambda *_: self._reset_and_render())
        self.search = Gtk.SearchEntry(placeholder_text="Filtrer par matière…", hexpand=True)
        self.search.connect("search-changed", lambda *_: self._reset_and_render())
        self.count_lbl = Gtk.Label(css_classes=["dim-label"])
        for w in (self.sem_drop, self.kind_drop, self.search, self.count_lbl):
            bar.append(w)
        self.append(Adw.Clamp(maximum_size=900, child=bar))

        self.stack = Gtk.Stack()
        scroll = Gtk.ScrolledWindow(vexpand=True, hscrollbar_policy=Gtk.PolicyType.NEVER)
        self.content = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=18,
                               margin_top=6, margin_bottom=24, margin_start=18, margin_end=18)
        scroll.set_child(Adw.Clamp(maximum_size=900, child=self.content))
        self.stack.add_named(scroll, "list")
        self.stack.add_named(Adw.StatusPage(icon_name="view-conceal-symbolic",
                                            title="Journal masqué", description="Espace pour afficher"), "hidden")
        self.stack.add_named(Adw.StatusPage(icon_name="edit-find-symbolic", title="Aucune session"), "empty")
        self.append(self.stack)
        self._sem_ids: list[str | None] = []
        self.sessions = []

    # ---------- API ----------
    def refresh(self):
        self.sessions = self.store.load_all()
        sems = self.store.semesters()
        ids = [None] + [s["id"] for s in sems]
        if ids != self._sem_ids:
            cur = self._sem_ids[self.sem_drop.get_selected()] if self._sem_ids else None
            self._sem_ids = ids
            self.sem_model.splice(0, self.sem_model.get_n_items(),
                                  ["Tous les semestres"] + [s.get("label", s["id"]) for s in sems])
            self.sem_drop.set_selected(ids.index(cur) if cur in ids else 0)
        self.render()

    def set_hidden(self, hidden: bool):
        self.hidden = hidden
        self.render()

    # ---------- rendu ----------
    def _reset_and_render(self):
        self.shown_days = PAGE_DAYS
        self.render()

    def _filtered(self):
        sem = self._sem_ids[self.sem_drop.get_selected()] if self._sem_ids else None
        kind = [None, "work", "manual", "adjust"][self.kind_drop.get_selected()]
        q = self.search.get_text().strip().lower()
        for s in self.sessions:
            if sem and s.semester != sem:
                continue
            if kind and s.kind != kind:
                continue
            if q and q not in s.subject.lower() and q not in s.category.lower():
                continue
            yield s

    def render(self):
        child = self.content.get_first_child()
        while child:
            nxt = child.get_next_sibling()
            self.content.remove(child)
            child = nxt
        if self.hidden:
            self.count_lbl.set_text("")
            self.stack.set_visible_child_name("hidden")
            return

        by_day: OrderedDict[date, list] = OrderedDict()
        n = 0
        for s in sorted(self._filtered(), key=lambda s: s.start, reverse=True):
            by_day.setdefault(s.day, []).append(s)
            n += 1
        self._n, self._ndays = n, len(by_day)
        self.count_lbl.set_text(f"{n} sessions · {len(by_day)} jours")
        if not by_day:
            self.stack.set_visible_child_name("empty")
            return
        self.stack.set_visible_child_name("list")

        for i, (d, items) in enumerate(by_day.items()):
            if i >= self.shown_days:
                more = Gtk.Button(label=f"Afficher {PAGE_DAYS} jours de plus", halign=Gtk.Align.CENTER,
                                  css_classes=["pill"])
                more.connect("clicked", self._more)
                self.content.append(more)
                break
            total = sum(s.duration for s in items)
            grp = Adw.PreferencesGroup(title=day_title(d),
                                       description=f"{fmt_short(total)} · {len(items)} sessions")
            for s in items:
                grp.add(self._row(s))
            self.content.append(grp)

    def _row(self, s) -> Adw.ActionRow:
        label, icon = KINDS.get(s.kind, (s.kind, "alarm-symbolic"))
        if s.kind == "adjust":
            when = s.start.strftime("%H:%M")
        else:
            when = f"{s.start:%H:%M} → {s.end:%H:%M}"
        sub = f"{when} · {s.category} · {label}"
        if s.note == "recovered":
            sub += " (récupérée après crash)"
        if s.device and not s.device.startswith(("pc-", "legacy")):
            sub += f" · {s.device}"
        row = Adw.ActionRow(title=f"{s.subject} · {s.part}", subtitle=sub)
        row.add_prefix(Gtk.Image(icon_name=icon))
        sign = "−" if s.duration < 0 else ("+" if s.kind == "manual" else "")
        dur = Gtk.Label(label=f"{sign}{fmt_short(abs(s.duration)) if abs(s.duration) >= 60 else f'{abs(s.duration)} s'}",
                        css_classes=["numeric", "heading"])
        if s.duration < 0:
            dur.add_css_class("error")
        elif s.kind == "manual":
            dur.add_css_class("success")
        row.add_suffix(dur)
        trash = Gtk.Button(icon_name="user-trash-symbolic", valign=Gtk.Align.CENTER,
                           css_classes=["flat", "circular"], tooltip_text="Supprimer cette session")
        trash.connect("clicked", self._delete, s, row)
        row.add_suffix(trash)
        return row

    def _delete(self, _b, s, row):
        self.store.delete(s)
        self.sessions = [x for x in self.sessions if x.id != s.id]
        row.set_visible(False)            # pas de re-rendu : la liste ne saute pas
        self._n -= 1
        self.count_lbl.set_text(f"{self._n} sessions · {self._ndays} jours")
        self.on_change()
        t = Adw.Toast(title=f"Session supprimée : {s.subject} {s.part}", button_label="Annuler",
                      timeout=6)
        t.connect("button-clicked", lambda *_: self._undo(s))
        self.toast(t)

    def _undo(self, s):
        self.store.restore(s)
        self.on_change()
        self.refresh()

    def _more(self, *_):
        self.shown_days += PAGE_DAYS
        self.render()
