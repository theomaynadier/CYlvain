"""Onglet « Stats » : KPI, barres par jour, profil horaire, calendrier, répartitions (Cairo)."""
from __future__ import annotations

import calendar
from collections import defaultdict
from datetime import date, datetime, timedelta

import gi

gi.require_version("Gtk", "4.0")
gi.require_version("Adw", "1")
from gi.repository import Adw, Gtk  # noqa: E402

BLUE = (0xD9 / 255, 0xA9 / 255, 0x3B / 255)    # or (nom gardé : utilisé partout)
ORANGE = (0x7F / 255, 0xB2 / 255, 0xE5 / 255)  # bleu céleste
PURPLE = (0xA5 / 255, 0x8B / 255, 0xE0 / 255)  # violet cosmique
CAT_COLORS = {"Info": BLUE, "Math": (0x7F / 255, 0xB2 / 255, 0xE5 / 255),
              "Autres": (0xA5 / 255, 0x8B / 255, 0xE0 / 255)}
FALLBACK = (0.5, 0.5, 0.55)
MONTHS = ["janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août",
          "septembre", "octobre", "novembre", "décembre"]
DAYS = ["lun", "mar", "mer", "jeu", "ven", "sam", "dim"]
PERIODS = ["Aujourd'hui", "Semaine", "Mois", "Semestre", "Tout"]


def fmt(sec: float, short: bool = False) -> str:
    sign = "-" if sec < 0 else ""
    m = int(round(abs(sec) / 60))
    h, m = divmod(m, 60)
    if short and h == 0:
        return f"{sign}{m}min"
    return f"{sign}{h}h{m:02d}"


def monday(d: date) -> date:
    return d - timedelta(days=d.weekday())


def month_range(d: date) -> tuple[date, date]:
    a = d.replace(day=1)
    return a, a.replace(day=calendar.monthrange(d.year, d.month)[1])


def add_month(d: date, n: int) -> date:
    i = d.year * 12 + d.month - 1 + n
    return date(i // 12, i % 12 + 1, 1)


class _Area(Gtk.DrawingArea):
    """Base : couleur de texte du thème, tooltip par zone (self.hits = [(x0,y0,x1,y1,texte)])."""

    def __init__(self, height: int):
        super().__init__()
        self.set_content_height(height)
        self.set_hexpand(True)
        self.hits: list[tuple[float, float, float, float, str]] = []
        self.set_has_tooltip(True)
        self.connect("query-tooltip", self._tip)
        self.set_draw_func(self._draw)

    def fg(self):
        c = self.get_color()
        return c.red, c.green, c.blue

    def _tip(self, _w, x, y, _kb, tip):
        for x0, y0, x1, y1, text in self.hits:
            if x0 <= x <= x1 and y0 <= y <= y1:
                tip.set_text(text)
                return True
        return False

    def text(self, cr, s, x, y, size=10, align="l", alpha=0.7):
        r, g, b = self.fg()
        cr.set_source_rgba(r, g, b, alpha)
        cr.set_font_size(size)
        ext = cr.text_extents(s)
        if align == "c":
            x -= ext.width / 2 + ext.x_bearing
        elif align == "r":
            x -= ext.width + ext.x_bearing
        cr.move_to(x, y)
        cr.show_text(s)

    def _draw(self, _a, cr, w, h):
        self.hits = []
        self.draw(cr, w, h)

    def draw(self, cr, w, h):
        pass


class VBars(_Area):
    """Barres verticales empilées. bars = [(label_court, [(valeur, couleur)], tooltip)]."""

    def __init__(self, height=170):
        super().__init__(height)
        self.bars: list = []
        self.label_every = 1
        self.value_labels = False

    def draw(self, cr, w, h):
        n = len(self.bars)
        if not n:
            return
        left, bottom, top = 34, 18, 14
        ch = h - bottom - top
        pos = [sum(v for v, _ in b[1] if v > 0) for b in self.bars]
        mx = max(max(pos), 60)
        step = next((x for x in (900, 1800, 3600, 7200, 10800, 21600, 43200, 86400) if mx / x <= 4), 86400)
        top_val = (int(mx / step) + 1) * step
        r, g, b = self.fg()
        for i in range(int(top_val / step) + 1):
            v = i * step
            y = top + ch - ch * v / top_val
            cr.set_source_rgba(r, g, b, 0.12)
            cr.set_line_width(1)
            cr.move_to(left, y + .5)
            cr.line_to(w, y + .5)
            cr.stroke()
            self.text(cr, fmt(v, True).replace("h00", "h"), left - 4, y + 3, 9, "r")
        slot = (w - left) / n
        bw = max(2, min(slot * 0.7, 36))
        for i, (label, parts, tip) in enumerate(self.bars):
            x = left + slot * i + (slot - bw) / 2
            y = top + ch
            for v, col in parts:
                if v <= 0:
                    continue
                hh = ch * v / top_val
                cr.set_source_rgb(*col)
                cr.rectangle(x, y - hh, bw, hh)
                cr.fill()
                y -= hh
            if self.value_labels and pos[i] > 0 and bw > 22:
                self.text(cr, fmt(pos[i], True), x + bw / 2, y - 3, 8, "c")
            if i % self.label_every == 0:
                self.text(cr, label, x + bw / 2, h - 5, 9, "c")
            self.hits.append((left + slot * i, 0, left + slot * (i + 1), h, tip))


class HBars(_Area):
    """Barres horizontales empilées. rows = [(label, [(valeur, couleur, nom)], tooltip)]."""

    ROW = 26

    def __init__(self):
        super().__init__(60)
        self.rows: list = []

    def set_rows(self, rows):
        self.rows = rows
        self.set_content_height(max(40, self.ROW * len(rows) + 4))
        self.queue_draw()

    def draw(self, cr, w, h):
        if not self.rows:
            return
        cr.select_font_face("sans")
        cr.set_font_size(11)
        lw = min(150, max(cr.text_extents(r[0]).width for r in self.rows) + 12)
        mx = max(sum(p[0] for p in r[1]) for r in self.rows) or 1
        avail = w - lw - 64
        for i, (label, parts, tip) in enumerate(self.rows):
            y = i * self.ROW + 4
            self.text(cr, label, lw - 8, y + 14, 11, "r", 0.9)
            x = lw
            tot = 0
            for v, col, _n in parts:
                if v <= 0:
                    continue
                bw = avail * v / mx
                cr.set_source_rgb(*col)
                cr.rectangle(x, y + 2, bw, self.ROW - 8)
                cr.fill()
                x += bw
                tot += v
            self.text(cr, fmt(tot, True), x + 6, y + 15, 10)
            self.hits.append((0, y, w, y + self.ROW, tip))


class Heatmap(_Area):
    def __init__(self):
        super().__init__(190)
        self.month = date.today().replace(day=1)
        self.tot: dict[date, int] = {}

    def draw(self, cr, w, h):
        first = self.month
        _, ndays = calendar.monthrange(first.year, first.month)
        rows = (first.weekday() + ndays + 6) // 7
        top = 18
        cw = (w - 4) / 7
        chh = (h - top) / rows
        size = min(cw, chh) - 4
        ox = (w - 7 * cw) / 2
        mx = max([v for d, v in self.tot.items() if d.month == first.month] + [1])
        today = date.today()
        r, g, b = self.fg()
        for i, n in enumerate(DAYS):
            self.text(cr, n, ox + cw * i + cw / 2, 12, 9, "c")
        for k in range(ndays):
            d = first + timedelta(days=k)
            idx = first.weekday() + k
            x = ox + cw * (idx % 7) + (cw - size) / 2
            y = top + chh * (idx // 7) + (chh - size) / 2
            v = self.tot.get(d, 0)
            cr.set_source_rgba(r, g, b, 0.07)
            cr.rectangle(x, y, size, size)
            cr.fill()
            if v > 0:
                cr.set_source_rgba(*BLUE, 0.2 + 0.8 * min(1, v / mx))
                cr.rectangle(x, y, size, size)
                cr.fill()
            if d == today:
                cr.set_source_rgb(*ORANGE)
                cr.set_line_width(2)
                cr.rectangle(x + 1, y + 1, size - 2, size - 2)
                cr.stroke()
            self.text(cr, str(d.day), x + 4, y + 12, 9, "l", 0.85)
            self.hits.append((x, y, x + size, y + size,
                              f"{d.day} {MONTHS[d.month - 1]} : {fmt(v) if v else '0h00'}"))


class StatsView(Gtk.Box):
    def __init__(self, store):
        super().__init__(orientation=Gtk.Orientation.VERTICAL)
        self.store = store
        self.sessions: list = []
        self.period = 1
        self.offset = 0
        self.hidden = False
        self._building = False

        self.stack = Gtk.Stack()
        self.append(self.stack)
        self.stack.set_vexpand(True)
        ph = Adw.StatusPage(title="Stats masquées — Espace pour afficher",
                            icon_name="view-conceal-symbolic")
        self.stack.add_named(ph, "hidden")

        sw = Gtk.ScrolledWindow(hscrollbar_policy=Gtk.PolicyType.NEVER)
        self.stack.add_named(sw, "content")
        clamp = Adw.Clamp(maximum_size=1100, margin_top=12, margin_bottom=18,
                          margin_start=12, margin_end=12)
        sw.set_child(clamp)
        col = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=14)
        clamp.set_child(col)

        # filtres
        row = Gtk.Box(spacing=8)
        col.append(row)
        self.sem_ids: list[str | None] = []
        self.sem_dd = Gtk.DropDown()
        self.sem_dd.connect("notify::selected", self._changed)
        row.append(self.sem_dd)
        self.toggles = []
        seg = Gtk.Box(css_classes=["linked"], hexpand=True, halign=Gtk.Align.CENTER)
        for i, name in enumerate(PERIODS):
            t = Gtk.ToggleButton(label=name)
            if i:
                t.set_group(self.toggles[0])
            t.connect("toggled", self._period, i)
            self.toggles.append(t)
            seg.append(t)
        self.toggles[self.period].set_active(True)
        row.append(seg)
        nav = Gtk.Box(css_classes=["linked"])
        self.prev = Gtk.Button(icon_name="go-previous-symbolic", tooltip_text="Précédent")
        self.next = Gtk.Button(icon_name="go-next-symbolic", tooltip_text="Suivant")
        self.prev.connect("clicked", lambda *_: self._nav(-1))
        self.next.connect("clicked", lambda *_: self._nav(1))
        nav.append(self.prev)
        nav.append(self.next)
        row.append(nav)
        self.range_lbl = Gtk.Label(css_classes=["dim-label"], xalign=0)
        col.append(self.range_lbl)

        # KPI
        self.kpi_box = Gtk.Box(spacing=10, homogeneous=True)
        col.append(self.kpi_box)
        self.kpis = {}
        for key, title in (("total", "Total"), ("avg", "Moyenne / jour actif"),
                           ("streak", "Série en cours"), ("best", "Meilleur jour")):
            card = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=2, css_classes=["card"])
            for m in ("top", "bottom", "start", "end"):
                getattr(card, f"set_margin_{m}")(0)
            inner = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=2,
                            margin_top=10, margin_bottom=10, margin_start=12, margin_end=12)
            card.append(inner)
            v = Gtk.Label(xalign=0, css_classes=["title-2"])
            s = Gtk.Label(label=title, xalign=0, css_classes=["caption", "dim-label"])
            sub = Gtk.Label(xalign=0, css_classes=["caption", "dim-label"])
            for x in (v, s, sub):
                inner.append(x)
            self.kpis[key] = (v, sub)
            self.kpi_box.append(card)

        self.daily_title = Gtk.Label(xalign=0, css_classes=["heading"])
        self.daily = VBars(180)
        self.hours = VBars(150)
        self.heat = Heatmap()
        self.heat_title = Gtk.Label(xalign=0, css_classes=["heading"])
        self.cats = HBars()
        self.subs = HBars()
        legend = Gtk.Label(xalign=0, use_markup=True, css_classes=["caption"],
                           label='<span foreground="#d9a93b">■</span> CM   '
                                 '<span foreground="#7fb2e5">■</span> TD   '
                                 '<span foreground="#a58be0">■</span> Annale')
        col.append(self.daily_title)
        col.append(self._card(self.daily))
        col.append(self._head("Profil horaire (0–23 h)"))
        col.append(self._card(self.hours))
        col.append(self.heat_title)
        col.append(self._card(self.heat))
        col.append(self._head("Par catégorie"))
        col.append(self._card(self.cats))
        sub_head = Gtk.Box(spacing=12)
        sub_head.append(self._head("Par matière"))
        sub_head.append(legend)
        col.append(sub_head)
        col.append(self._card(self.subs))

        self.refresh()

    @staticmethod
    def _head(t):
        return Gtk.Label(label=t, xalign=0, css_classes=["heading"])

    @staticmethod
    def _card(child):
        b = Gtk.Box(css_classes=["card"])
        child.set_margin_top(10)
        child.set_margin_bottom(10)
        child.set_margin_start(12)
        child.set_margin_end(12)
        b.append(child)
        return b

    # ---------- API ----------
    def set_hidden(self, hidden: bool):
        self.hidden = hidden
        self.stack.set_visible_child_name("hidden" if hidden else "content")

    def refresh(self):
        try:
            self.store.load_subjects()
        except Exception:
            pass
        self.sessions = self.store.load_all()
        sems = self.store.semesters()
        cur = self.store.current_semester_id()
        keep = self._sem()
        self._building = True
        self.sem_ids = [None] + [s["id"] for s in sems]
        self.sem_dd.set_model(Gtk.StringList.new(["Tous"] + [s.get("label", s["id"]) for s in sems]))
        want = keep if (keep in self.sem_ids and getattr(self, "_sem_set", False)) else cur
        self.sem_dd.set_selected(self.sem_ids.index(want) if want in self.sem_ids else 0)
        self._building = False
        self.set_hidden(self.hidden)
        self._redraw()

    # ---------- état ----------
    def _sem(self):
        i = self.sem_dd.get_selected()
        return self.sem_ids[i] if 0 <= i < len(self.sem_ids) else None

    def _changed(self, *_):
        if not self._building:
            self._sem_set = True
            self._redraw()

    def _period(self, btn, i):
        if btn.get_active():
            self.period, self.offset = i, 0
            self._redraw()

    def _nav(self, d):
        self.offset = min(0, self.offset + d) if self.offset + d <= 0 else self.offset
        self._redraw()

    # ---------- calcul ----------
    def _period_range(self, sess):
        today = date.today()
        if self.period == 0:
            return today, today
        if self.period == 1:
            a = monday(today) + timedelta(weeks=self.offset)
            return a, a + timedelta(days=6)
        if self.period == 2:
            return month_range(add_month(today, self.offset))
        if sess:
            return min(s.day for s in sess), max(max(s.day for s in sess), today)
        return today, today

    def _redraw(self):
        if not hasattr(self, "daily"):
            return
        today = date.today()
        sem = self._sem()
        sess = [s for s in self.sessions if sem is None or s.semester == sem]
        a, b = self._period_range(sess)
        if self.period == 3:  # semestre = tout le semestre sélectionné
            a, b = (min((s.day for s in sess), default=today), max([today] + [s.day for s in sess])) \
                if sess else (today, today)
        navok = self.period in (1, 2)
        self.prev.set_sensitive(navok)
        self.next.set_sensitive(navok and self.offset < 0)
        if a == b:
            self.range_lbl.set_label(f"{a.day} {MONTHS[a.month - 1]} {a.year}")
        else:
            self.range_lbl.set_label(f"{a.day} {MONTHS[a.month - 1]} → {b.day} {MONTHS[b.month - 1]} {b.year}")
        per = [s for s in sess if a <= s.day <= b]
        daytot: dict[date, int] = defaultdict(int)
        for s in sess:
            daytot[s.day] += s.duration
        pdays = {d: v for d, v in daytot.items() if a <= d <= b}

        # KPI
        total = sum(s.duration for s in per)
        active = [d for d, v in pdays.items() if v > 0]
        avg = total / len(active) if active else 0
        streak, d = 0, today if daytot.get(today, 0) > 0 else today - timedelta(days=1)
        while daytot.get(d, 0) > 0:
            streak += 1
            d -= timedelta(days=1)
        best = max(pdays.items(), key=lambda kv: kv[1], default=None)
        self.kpis["total"][0].set_label(fmt(total))
        self.kpis["total"][1].set_label(f"{len(active)} jour(s) actif(s)")
        self.kpis["avg"][0].set_label(fmt(avg))
        self.kpis["avg"][1].set_label("")
        self.kpis["streak"][0].set_label(f"{streak} j")
        self.kpis["streak"][1].set_label("jours consécutifs")
        if best and best[1] > 0:
            self.kpis["best"][0].set_label(fmt(best[1]))
            self.kpis["best"][1].set_label(f"{best[0].day} {MONTHS[best[0].month - 1]}")
        else:
            self.kpis["best"][0].set_label("—")
            self.kpis["best"][1].set_label("")

        self._daily(a, b, daytot)
        self._hours(per)
        self._heat(daytot, a)
        self._splits(per)

    def _daily(self, a, b, daytot):
        if self.period == 0:
            a = b - timedelta(days=6)
        bars = []
        span = (b - a).days + 1
        if span > 60:
            title = "Heures par semaine"
            w = monday(a)
            while w <= b:
                v = sum(daytot.get(w + timedelta(days=i), 0) for i in range(7))
                bars.append((w.strftime("%d/%m"), [(v, BLUE)],
                             f"Semaine du {w.day} {MONTHS[w.month - 1]} : {fmt(v)}"))
                w += timedelta(days=7)
            self.daily.label_every = max(1, len(bars) // 12)
        else:
            title = "Heures par jour"
            for i in range(span):
                d = a + timedelta(days=i)
                v = daytot.get(d, 0)
                lab = str(d.day) if span > 8 else f"{DAYS[d.weekday()]} {d.day}"
                bars.append((lab, [(v, BLUE)], f"{DAYS[d.weekday()]} {d.day} {MONTHS[d.month - 1]} : {fmt(v)}"))
            self.daily.label_every = 1 if span <= 16 else 2
        self.daily_title.set_label(title)
        self.daily.value_labels = len(bars) <= 16
        self.daily.bars = bars
        self.daily.queue_draw()

    def _hours(self, per):
        bins = [0.0] * 24
        for s in per:
            if s.duration <= 0 or s.end <= s.start:
                continue
            cur = s.start
            while cur < s.end:
                nxt = cur.replace(minute=0, second=0, microsecond=0) + timedelta(hours=1)
                e = min(nxt, s.end)
                bins[cur.hour] += (e - cur).total_seconds()
                cur = e
        self.hours.bars = [(str(h), [(v, BLUE)], f"{h}h–{h + 1}h : {fmt(v)}") for h, v in enumerate(bins)]
        self.hours.label_every = 2
        self.hours.queue_draw()

    def _heat(self, daytot, a):
        today = date.today()
        anchor = a if self.period == 2 else (today if self.period in (0, 1) else today)
        if self.period == 1:
            anchor = a + timedelta(days=3)
        self.heat.month = anchor.replace(day=1)
        self.heat.tot = daytot
        self.heat_title.set_label(f"Calendrier — {MONTHS[anchor.month - 1]} {anchor.year}")
        self.heat.queue_draw()

    def _splits(self, per):
        cat: dict[str, int] = defaultdict(int)
        sub: dict[tuple[str, str], int] = defaultdict(int)
        for s in per:
            cat[s.category or "Autres"] += s.duration
            sub[(s.subject, s.part)] += s.duration
        rows = []
        for name, v in sorted(cat.items(), key=lambda kv: -kv[1]):
            if v > 0:
                rows.append((name, [(v, CAT_COLORS.get(name, FALLBACK), name)], f"{name} : {fmt(v)}"))
        self.cats.set_rows(rows)
        subs: dict[str, dict[str, int]] = defaultdict(dict)
        for (name, part), v in sub.items():
            subs[name][part] = v
        rows = []
        for name, parts in sorted(subs.items(), key=lambda kv: -sum(kv[1].values())):
            tot = sum(parts.values())
            if tot <= 0:
                continue
            segs = [(max(parts.get("CM", 0), 0), BLUE, "CM"), (max(parts.get("TD", 0), 0), ORANGE, "TD"),
                    (max(parts.get("Annale", 0), 0), PURPLE, "Annale")]
            segs += [(max(v, 0), FALLBACK, p) for p, v in parts.items() if p not in ("CM", "TD", "Annale")]
            tip = f"{name} : {fmt(tot)} (" + ", ".join(f"{p} {fmt(v)}" for p, v in parts.items()) + ")"
            rows.append((name, segs, tip))
        self.subs.set_rows(rows)
