"""CYlvain — application GNOME (GTK4 + libadwaita).

Commandes (aussi utilisables depuis des raccourcis clavier GNOME, l'instance en
cours reçoit l'ordre) :
  chrono-cydera            ouvre / ramène la dernière fenêtre
  chrono-cydera --toggle   start / pause
  chrono-cydera --stealth  mode discret (faux terminal)
  chrono-cydera --normal   interface normale
  chrono-cydera --hide     cache tout, le chrono continue
  chrono-cydera --quit     sauvegarde et quitte
"""
from __future__ import annotations

import os
import sys
from pathlib import Path

import gi

gi.require_version("Gtk", "4.0")
gi.require_version("Adw", "1")
from gi.repository import Adw, Gdk, Gio, GLib, Gtk  # noqa: E402

from .engine import Tracker, fmt, fmt_short  # noqa: E402
from .stealth import StealthWindow  # noqa: E402
from .store import Store  # noqa: E402

APP_ID = os.environ.get("CHRONO_CYDERA_APP_ID", "io.github.chronocydera.ChronoCydera")

CSS = """
/* D.A. « Christ cosmique » : nuit profonde, or et ivoire du logo, halo doré, titres en Garamond.
   (Chrono Semestre est orange sur gris : impossible de confondre les deux apps.) */
@define-color accent_bg_color #d9a93b;
@define-color accent_fg_color #1a1305;
@define-color accent_color #f0cd6e;
@define-color window_bg_color #0b0a12;
@define-color window_fg_color #f3ead6;
@define-color view_bg_color #0e0d17;
@define-color view_fg_color #f3ead6;
@define-color headerbar_bg_color #0e0d17;
@define-color headerbar_fg_color #f3ead6;
@define-color headerbar_border_color #2a2416;
@define-color card_bg_color #17151f;
@define-color card_fg_color #f3ead6;
@define-color popover_bg_color #17151f;
@define-color dialog_bg_color #17151f;
@define-color success_color #f0cd6e;
window.background {
  background-image: radial-gradient(circle at 78% -8%, alpha(#f0cd6e, 0.13), transparent 42%),
                    radial-gradient(circle at 8% 108%, alpha(#7f6bd6, 0.10), transparent 40%);
}
.boxed-list, .card { border: 1px solid alpha(#f0cd6e, 0.10); }
.big-time { font-family: "EB Garamond", serif; font-size: 72pt; font-weight: 400;
            font-feature-settings: "lnum", "tnum"; color: #f3ead6; }
.big-time.running { color: @accent_color; text-shadow: 0 0 18px alpha(#f0cd6e, 0.45); }
.big-time.onze { text-shadow: 0 0 28px alpha(#ffffff, 0.9); }
.time-chip { font-feature-settings: "tnum"; min-width: 96px; }
.subject-title { font-family: "EB Garamond", serif; font-size: 26pt; font-weight: 600; letter-spacing: 1px; }
preferencesgroup > box > box > label.title,
.heading { letter-spacing: 0.5px; }
.summary-time { font-feature-settings: "tnum"; }
.status-dot { font-size: 14pt; }
.status-dot.running { color: @accent_color; }
.cosmos { font-family: "EB Garamond", serif; font-style: italic; font-size: 10pt; color: alpha(#f3ead6, 0.28); }
""".encode()

HIDDEN = "••:••:••"

# Murmures du cosmos : une phrase par jour de la semaine, presque invisible sous le chrono.
MURMURES = ["Chaque minute est une étoile.", "La lumière récompense la constance.",
            "Le cosmos voit tes révisions.", "Même les galaxies ont commencé par un TD.",
            "Un chapitre après l'autre, comme les planètes.", "Que la paix soit sur tes partiels.",
            "Le Grand Monarque révise aussi le dimanche."]


class MainWindow(Adw.ApplicationWindow):
    def __init__(self, app: "ChronoApp"):
        super().__init__(application=app, title="CYlvain")
        self.app = app
        self.t: Tracker = app.tracker
        self.hidden = False
        self.set_default_size(1100, 720)
        self.connect("close-request", self._on_close)

        # ---------- en-tête ----------
        self.stack = Adw.ViewStack()
        header = Adw.HeaderBar()
        header.set_title_widget(Adw.ViewSwitcher(stack=self.stack, policy=Adw.ViewSwitcherPolicy.WIDE))

        self.sem_model = Gtk.StringList()
        self.sem_drop = Gtk.DropDown(model=self.sem_model, tooltip_text="Semestre")
        self.sem_drop.connect("notify::selected", self._on_sem_changed)
        logo = Path(__file__).resolve().parent.parent / "assets" / "cylvain-header.png"
        if logo.exists():
            header.pack_start(Gtk.Image(file=str(logo), pixel_size=28, tooltip_text="CYlvain ✦", margin_end=4))
        header.pack_start(self.sem_drop)

        stealth_btn = Gtk.Button(icon_name="utilities-terminal-symbolic",
                                 tooltip_text="Mode discret (F12)", action_name="app.stealth")
        menu = Gio.Menu()
        menu.append("Masquer / afficher les temps (Espace)", "win.hide-times")
        menu.append("Afficher le grand logo", "win.show-emblem")
        menu.append("Modifier les matières…", "app.edit-subjects")
        menu.append("Recharger les données", "app.reload")
        menu.append("Ouvrir le dossier des données", "app.open-data")
        menu.append("Raccourcis et aide", "app.help")
        menu.append("Quitter (Ctrl+Q)", "app.quit")
        header.pack_end(Gtk.MenuButton(icon_name="open-menu-symbolic", menu_model=menu))
        header.pack_end(stealth_btn)

        # Grand logo au-dessus du chrono : case à cocher du menu, retenue dans config.json
        show = app.store.config.get("show_emblem", True)
        emb = Gio.SimpleAction.new_stateful("show-emblem", None, GLib.Variant.new_boolean(show))
        emb.connect("change-state", self._on_emblem)
        self.add_action(emb)
        act = Gio.SimpleAction.new("hide-times", None)
        act.connect("activate", lambda *_: self.toggle_hidden())
        self.add_action(act)

        # ---------- page Chrono ----------
        chrono_page = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL)
        left = Gtk.ScrolledWindow(hscrollbar_policy=Gtk.PolicyType.NEVER, width_request=420)
        self.list_box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=18,
                                margin_top=18, margin_bottom=18, margin_start=18, margin_end=18)
        left.set_child(self.list_box)
        chrono_page.append(left)
        chrono_page.append(Gtk.Separator(orientation=Gtk.Orientation.VERTICAL))
        chrono_page.append(self._build_timer_panel())

        self.stack.add_titled_with_icon(chrono_page, "chrono", "Chrono", "alarm-symbolic")
        self.stats = None
        try:
            from .stats import StatsView
            self.stats = StatsView(app.store)
            self.stack.add_titled_with_icon(self.stats, "stats", "Stats", "view-reveal-symbolic")
        except Exception as e:  # l'app reste utilisable même si les stats plantent
            print("Stats indisponibles :", e, file=sys.stderr)
        from .journal import JournalView
        self.journal = JournalView(app.store, on_change=self._after_delete,
                                   toast=lambda t: self.toasts.add_toast(t))
        self.stack.add_titled_with_icon(self.journal, "journal", "Journal", "view-list-symbolic")
        self.classement = app.classement
        self.classement.toast = lambda t: self.toasts.add_toast(t)
        self.stack.add_titled_with_icon(self.classement, "classement", "Classement", "starred-symbolic")
        self.stack.connect("notify::visible-child-name", self._on_page)

        self.toasts = Adw.ToastOverlay(child=self.stack)
        tv = Adw.ToolbarView(content=self.toasts)
        tv.add_top_bar(header)
        self.set_content(tv)

        key = Gtk.EventControllerKey()
        key.set_propagation_phase(Gtk.PropagationPhase.CAPTURE)
        key.connect("key-pressed", self._on_key)
        self.add_controller(key)

        self.t.connect(self._on_tracker)
        self.rebuild()

    # ---------- panneau chrono ----------
    def _build_timer_panel(self) -> Gtk.Widget:
        box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=12, hexpand=True,
                      valign=Gtk.Align.CENTER, halign=Gtk.Align.CENTER, margin_start=24, margin_end=24)
        emblem = Path(__file__).resolve().parent.parent / "assets" / "cylvain-emblem.png"
        if emblem.exists():
            self.emblem = Gtk.Picture(file=Gio.File.new_for_path(str(emblem)), can_shrink=True,
                                      content_fit=Gtk.ContentFit.CONTAIN, height_request=120, margin_bottom=6,
                                      visible=self.app.store.config.get("show_emblem", True))
            box.append(self.emblem)
        self.cat_lbl = Gtk.Label(css_classes=["dim-label", "caption-heading"])
        self.subj_lbl = Gtk.Label(css_classes=["subject-title"])
        self.time_lbl = Gtk.Label(label="00:00:00", css_classes=["big-time"])
        self.state_lbl = Gtk.Label(css_classes=["status-dot"])
        self.other_lbl = Gtk.Label(css_classes=["dim-label", "caption"], visible=False)
        for w in (self.cat_lbl, self.subj_lbl, self.time_lbl, self.state_lbl, self.other_lbl):
            box.append(w)

        btns = Gtk.Box(spacing=12, halign=Gtk.Align.CENTER, margin_top=6)
        self.play_btn = Gtk.Button(css_classes=["circular", "suggested-action"],
                                   width_request=72, height_request=72, tooltip_text="Start / pause (Entrée)")
        self.play_btn.connect("clicked", lambda *_: self.t.toggle())
        sub_btn = Gtk.Button(icon_name="list-remove-symbolic", css_classes=["circular"],
                             valign=Gtk.Align.CENTER, width_request=48, height_request=48,
                             tooltip_text="Enlever des minutes ($)")
        sub_btn.connect("clicked", lambda *_: self.ask_subtract())
        add_btn = Gtk.Button(icon_name="list-add-symbolic", css_classes=["circular"],
                             valign=Gtk.Align.CENTER, width_request=48, height_request=48,
                             tooltip_text="Ajouter du travail non traqué (+)")
        add_btn.connect("clicked", lambda *_: self.ask_add())
        btns.append(sub_btn)
        btns.append(self.play_btn)
        btns.append(add_btn)
        box.append(btns)

        summary = Gtk.ListBox(css_classes=["boxed-list"], selection_mode=Gtk.SelectionMode.NONE,
                              margin_top=24, width_request=380)
        self.sum_rows = {}
        for key, title in (("subj", "Total matière"), ("cat", "Total catégorie"), ("all", "Total du jour")):
            row = Adw.ActionRow(title=title)
            lbl = Gtk.Label(css_classes=["summary-time", "heading"])
            row.add_suffix(lbl)
            summary.append(row)
            self.sum_rows[key] = (row, lbl)
        box.append(summary)
        self.recovered_lbl = Gtk.Label(css_classes=["dim-label", "caption"], wrap=True)
        box.append(self.recovered_lbl)
        if self.t.recovered_sec:
            self.recovered_lbl.set_text(
                f"{fmt_short(self.t.recovered_sec)} récupérées d'une session interrompue. "
                "Rien ne se perd dans le cosmos.")
        from datetime import date
        box.append(Gtk.Label(label=f"✦ {MURMURES[date.today().weekday()]}", css_classes=["cosmos"], margin_top=18))
        return box

    # ---------- liste des matières ----------
    def rebuild(self):
        sems = self.app.store.semesters()
        self._building = True
        self.sem_model.splice(0, self.sem_model.get_n_items(), [s.get("label", s["id"]) for s in sems])
        ids = [s["id"] for s in sems]
        if self.t.semester in ids:
            self.sem_drop.set_selected(ids.index(self.t.semester))
        self._building = False

        child = self.list_box.get_first_child()
        while child:
            nxt = child.get_next_sibling()
            self.list_box.remove(child)
            child = nxt
        self.chips: dict[tuple[str, str], Gtk.Button] = {}
        self.cat_groups: dict[str, Adw.PreferencesGroup] = {}
        for cat in self.t.categories():
            grp = Adw.PreferencesGroup(title=cat["name"])
            self.cat_groups[cat["name"]] = grp
            for subj in cat["subjects"]:
                row = Adw.ActionRow(title=subj)
                for part in self.app.store.parts():
                    b = Gtk.Button(css_classes=["time-chip", "flat"], valign=Gtk.Align.CENTER)
                    b.connect("clicked", self._on_chip, subj, part)
                    row.add_suffix(b)
                    self.chips[(subj, part)] = b
                grp.add(row)
            self.list_box.append(grp)
        self.update()

    def _on_chip(self, _b, subj, part):
        if (subj, part) == (self.t.subject, self.t.part):
            self.t.toggle()
        else:
            self.t.select(subj, part, autostart=True)

    # ---------- mise à jour ----------
    def _time(self, sec: int) -> str:
        return HIDDEN if self.hidden else fmt(sec)

    def update(self):
        t = self.t
        others = self.app.other_running
        self.other_lbl.set_visible(bool(others))
        if others:
            self.other_lbl.set_text("Chrono en cours sur " + ", ".join(o["device"] for o in others))
        for (subj, part), b in self.chips.items():
            sec = t.today(subj, part)
            b.set_label(f"{part}  {HIDDEN[:5] if self.hidden else fmt(sec)[:5]}")
            active = (subj, part) == (t.subject, t.part)
            for cls, on in (("suggested-action", active and t.running), ("accent", active and not t.running),
                            ("flat", not active)):
                (b.add_css_class if on else b.remove_css_class)(cls)
        for name, grp in self.cat_groups.items():
            grp.set_description(None if self.hidden else f"Aujourd'hui : {fmt_short(t.today_category(name))}")

        if t.subject and t.part:
            cat = self.app.store.category_of(t.semester, t.subject)
            self.cat_lbl.set_text(cat.upper())
            self.subj_lbl.set_text(f"{t.subject} · {t.part}")
            self.sum_rows["subj"][1].set_text(self._time(t.today(t.subject)))
            self.sum_rows["cat"][0].set_title(f"Total {cat}")
            self.sum_rows["cat"][1].set_text(self._time(t.today_category(cat)))
        else:
            self.cat_lbl.set_text("")
            self.subj_lbl.set_text("Choisis une matière")
            self.sum_rows["subj"][1].set_text("—")
            self.sum_rows["cat"][1].set_text("—")
        self.sum_rows["all"][1].set_text(self._time(t.today_total()))
        self.sum_rows["all"][0].set_title("Total du jour ✦" if t.today_total() >= 7 * 3600 else "Total du jour")
        cur = t.current()
        onze = t.running and not self.hidden and cur % 3600 // 60 == 11 and cur % 60 == 11   # xx:11:11
        (self.time_lbl.add_css_class if onze else self.time_lbl.remove_css_class)("onze")
        self.time_lbl.set_text(self._time(t.current()))
        (self.time_lbl.add_css_class if t.running else self.time_lbl.remove_css_class)("running")
        (self.state_lbl.add_css_class if t.running else self.state_lbl.remove_css_class)("running")
        self.state_lbl.set_text("● En cours" if t.running else "○ En pause")
        self.play_btn.set_icon_name("media-playback-pause-symbolic" if t.running
                                    else "media-playback-start-symbolic")
        self.play_btn.set_sensitive(bool(t.subject and t.part))

    def _on_tracker(self, what):
        if what in ("semester", "day"):
            self.rebuild()
        else:
            self.update()
        if what in ("pause", "subtract", "day"):
            self._on_page()

    def _on_sem_changed(self, *_):
        if getattr(self, "_building", False):
            return
        i = self.sem_drop.get_selected()
        sems = self.app.store.semesters()
        if 0 <= i < len(sems):
            self.t.set_semester(sems[i]["id"])

    def _on_page(self, *_):
        page = self.stack.get_visible_child_name()
        if self.stats and page == "stats":
            self.stats.refresh()
        elif page == "journal":
            self.journal.refresh()
        elif page == "classement":
            self.classement.refresh()

    def _after_delete(self):
        self.t.reload()          # recalcule les totaux du jour sans la session supprimée
        self.t.publish_state()
        self.update()

    def _on_emblem(self, action, value):
        action.set_state(value)
        self.app.store.config["show_emblem"] = value.get_boolean()
        self.app.store.save_config()
        if getattr(self, "emblem", None):
            self.emblem.set_visible(value.get_boolean())

    def toggle_hidden(self):
        self.hidden = not self.hidden
        if self.stats:
            self.stats.set_hidden(self.hidden)
        self.journal.set_hidden(self.hidden)
        self.classement.set_hidden(self.hidden)
        self.update()

    # ---------- dialogues ----------
    def ask_subtract(self):
        if not (self.t.subject and self.t.part):
            return
        dlg = Adw.AlertDialog(heading="Enlever des minutes",
                              body=f"Retirer du temps à {self.t.subject} {self.t.part} (aujourd'hui).")
        spin = Gtk.SpinButton.new_with_range(1, 600, 1)
        spin.set_value(5)
        spin.set_activates_default(True)
        dlg.set_extra_child(spin)
        dlg.add_response("cancel", "Annuler")
        dlg.add_response("ok", "Enlever")
        dlg.set_response_appearance("ok", Adw.ResponseAppearance.DESTRUCTIVE)
        dlg.set_default_response("ok")

        def done(d, res):
            if d.choose_finish(res) == "ok":
                n = self.t.subtract(int(spin.get_value()))
                self.toasts.add_toast(Adw.Toast(title=f"{n // 60} min retirées"))
        dlg.choose(self, None, done)

    def ask_add(self):
        if not (self.t.subject and self.t.part):
            self.toasts.add_toast(Adw.Toast(title="Choisis d'abord une matière"))
            return
        dlg = Adw.AlertDialog(heading="Ajouter du travail non traqué",
                              body=f"Temps fait sans chrono pour {self.t.subject} {self.t.part}.")
        box = Gtk.Box(spacing=12, halign=Gtk.Align.CENTER)
        hours = Gtk.SpinButton.new_with_range(0, 12, 1)
        mins = Gtk.SpinButton.new_with_range(0, 59, 5)
        mins.set_value(30)
        day = Gtk.DropDown.new_from_strings(["Aujourd'hui", "Hier", "Avant-hier"])
        for w in (hours, Gtk.Label(label="h"), mins, Gtk.Label(label="min"), day):
            box.append(w)
        mins.set_activates_default(True)
        dlg.set_extra_child(box)
        dlg.add_response("cancel", "Annuler")
        dlg.add_response("ok", "Ajouter")
        dlg.set_response_appearance("ok", Adw.ResponseAppearance.SUGGESTED)
        dlg.set_default_response("ok")

        def done(d, res):
            if d.choose_finish(res) == "ok":
                n = self.t.add(int(hours.get_value()) * 60 + int(mins.get_value()), day.get_selected())
                if n:
                    self.toasts.add_toast(Adw.Toast(title=f"{fmt_short(n)} ajoutées"))
        dlg.choose(self, None, done)

    # ---------- clavier / fermeture ----------
    def _on_key(self, _c, keyval, _code, state):
        if self.get_visible_dialog() if hasattr(self, "get_visible_dialog") else False:
            return False
        name = Gdk.keyval_name(keyval) or ""
        if state & (Gdk.ModifierType.CONTROL_MASK | Gdk.ModifierType.ALT_MASK):
            return False
        if name in ("Return", "KP_Enter"):
            self.t.toggle()
        elif name == "space":
            self.toggle_hidden()
        elif name in ("dollar", "minus", "KP_Subtract"):
            self.ask_subtract()
        elif name in ("plus", "KP_Add"):
            self.ask_add()
        elif name == "F12":
            self.app.show_stealth()
        elif name == "twosuperior":
            self.app.quit_clean()
        else:
            return False
        return True

    def _on_close(self, *_):
        if self.t.running:          # le chrono continue, la fenêtre se cache
            self.set_visible(False)
            return True
        self.app.quit_clean()
        return True


class ChronoApp(Adw.Application):
    def __init__(self):
        super().__init__(application_id=APP_ID, flags=Gio.ApplicationFlags.HANDLES_COMMAND_LINE)
        self.store = None
        self.tracker = None
        self.main = None
        self.stealth = None
        self.last = "normal"

    def do_startup(self):
        Adw.Application.do_startup(self)
        Adw.StyleManager.get_default().set_color_scheme(Adw.ColorScheme.PREFER_DARK)
        self.hold()                     # reste vivant même fenêtres cachées
        self.store = Store()
        self.tracker = Tracker(self.store)
        from .classement_view import ClassementView
        self.classement = ClassementView(self.store, self.tracker)
        prov = Gtk.CssProvider()
        prov.load_from_data(CSS)
        Gtk.StyleContext.add_provider_for_display(Gdk.Display.get_default(), prov,
                                                  Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION)
        for name, cb in (("stealth", lambda *_: self.show_stealth()),
                         ("normal", lambda *_: self.show_normal()),
                         ("reload", lambda *_: self.reload()),
                         ("edit-subjects", lambda *_: self._open_file(self.store.subjects_path)),
                         ("open-data", lambda *_: self._open_file(self.store.data_dir)),
                         ("help", lambda *_: self._help()),
                         ("quit", lambda *_: self.quit_clean())):
            a = Gio.SimpleAction.new(name, None)
            a.connect("activate", cb)
            self.add_action(a)
        self.set_accels_for_action("app.quit", ["<Control>q"])
        self.set_accels_for_action("app.reload", ["<Control>r"])
        self.other_running = []
        self._sig = self.store.data_signature()
        self._sync_n = 0
        GLib.timeout_add(250, self._tick)

    def _tick(self):
        self.tracker.tick()
        self._sync_n += 1
        if self._sync_n % 12 == 0:      # ~3 s : fichiers modifiés par un autre appareil ?
            self.other_running = self.store.other_running_states()
            sig = self.store.data_signature()
            if sig != self._sig:
                self._sig = sig
                old = self.store.subjects
                self.store.load_subjects()
                self.tracker.reload()
                if self.main:
                    if self.store.subjects != old:
                        self.main.rebuild()
                    self.main._on_page()
            self.classement.maybe_push()
        if self.main and self.main.get_visible():
            self.main.update()
        return True

    def do_command_line(self, cmdline):
        args = cmdline.get_arguments()[1:]
        if "--toggle" in args:          # n'ouvre aucune fenêtre (raccourci global, widget)
            self.tracker.toggle()
        elif "--select" in args:        # --select <matière> <CM|TD|Annale> [--start]
            i = args.index("--select")
            if len(args) > i + 2:
                subj, part = args[i + 1], args[i + 2]
                sem = self.store.semester_of_subject(subj)
                if sem:
                    self.tracker.set_semester(sem)
                    self.tracker.select(subj, part, autostart="--start" in args)
                    if self.main:
                        self.main.rebuild()
        elif "--stealth" in args:
            self.show_stealth()
        elif "--normal" in args:
            self.show_normal()
        elif "--hide" in args:
            for w in (self.main, self.stealth):
                if w:
                    w.set_visible(False)
        elif "--quit" in args:
            self.quit_clean()
        else:
            self.show_stealth() if self.last == "stealth" else self.show_normal()
        return 0

    def show_normal(self):
        self.last = "normal"
        if not self.main:
            self.main = MainWindow(self)
        if self.stealth:
            self.stealth.set_visible(False)
        self.main.update()
        self.main.present()

    def show_stealth(self):
        self.last = "stealth"
        if not self.stealth:
            self.stealth = StealthWindow(self, self.tracker, self.show_normal, self.quit_clean)
        else:
            self.stealth.reset_screen()
        if self.main:
            self.main.set_visible(False)
        self.stealth.present()

    def reload(self):
        self._sig = self.store.data_signature()
        self.store.load_subjects()
        self.tracker.reload()
        if self.main:
            self.main.rebuild()
            self.main._on_page()

    def _open_file(self, path):
        Gtk.FileLauncher.new(Gio.File.new_for_path(str(path))).launch(self.get_active_window(), None, None)

    def _help(self):
        dlg = Adw.AlertDialog(heading="Raccourcis", body=(
            "Entrée : start / pause\n"
            "Espace : masquer / afficher les temps\n"
            "$ ou − : enlever des minutes\n"
            "+ : ajouter du travail non traqué (aujourd'hui, hier, avant-hier)\n"
            "F12 : mode discret (faux terminal) ⇄ normal\n"
            "² ou Ctrl+Q : sauvegarder et quitter\n"
            "Ctrl+R : recharger les données\n\n"
            "Fermer la fenêtre pendant un chrono le laisse tourner en arrière-plan.\n\n"
            "Commandes (pour les raccourcis globaux GNOME) :\n"
            "chrono-cydera --toggle | --stealth | --normal | --hide | --quit\n\n"
            "✦ La lumière veille sur tes révisions."))
        dlg.add_response("ok", "OK")
        dlg.present(self.get_active_window())

    def quit_clean(self):
        self.tracker.shutdown()
        self.quit()


def main():
    return ChronoApp().run(sys.argv)


if __name__ == "__main__":
    sys.exit(main())
