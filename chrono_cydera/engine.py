"""Moteur du chrono, partagé par le mode normal et le mode discret."""
from __future__ import annotations

import time
from datetime import date, datetime, timedelta

from .store import Store


def fmt(sec: int | float) -> str:
    sec = int(max(0, sec))
    return f"{sec // 3600:02d}:{sec % 3600 // 60:02d}:{sec % 60:02d}"


def fmt_short(sec: int | float) -> str:
    sec = int(max(0, sec))
    h, m = sec // 3600, sec % 3600 // 60
    return f"{h}h{m:02d}" if h else f"{m} min"


class Tracker:
    CHECKPOINT_EVERY = 10  # s

    def __init__(self, store: Store):
        self.store = store
        self.listeners: list = []
        self.semester = store.current_semester_id()
        self.subject: str | None = None
        self.part: str | None = None
        self.running = False
        self._mono0 = 0.0
        self._start_dt: datetime | None = None
        self._last_ckpt = 0.0
        self.sessions = []
        self.totals: dict[tuple[str, str], int] = {}
        self._day = date.today()
        self.recovered_sec = self._recover()
        self.reload()
        last = store.config.get("last")
        if last and last[0] == self.semester:
            self.subject, self.part = last[1], last[2]

    # ---------- événements ----------
    def connect(self, cb) -> None:
        self.listeners.append(cb)

    def _emit(self, what: str) -> None:
        self.publish_state()
        for cb in list(self.listeners):
            cb(what)

    # ---------- données ----------
    def reload(self) -> None:
        self.sessions = self.store.load_all()
        self._day = date.today()
        self.totals = Store.totals_for_day(self.sessions, self._day)

    def _recover(self) -> int:
        """Si l'app a été tuée pendant un chrono, enregistre le temps jusqu'au dernier checkpoint."""
        st = self.store.read_state()
        if not st or not st.get("running"):
            return 0
        try:
            start = datetime.fromisoformat(st["start_iso"])
            sec = int(st.get("elapsed", 0))
            if sec > 0:
                self.store.append(start, start + timedelta(seconds=sec), sec, st["semester"],
                                  st["subject"], st["part"], "work", "recovered")
            self.store.write_state({"running": False})
            return sec
        except Exception:
            return 0

    # ---------- arborescence du semestre courant ----------
    def categories(self) -> list[dict]:
        sem = self.store.semester(self.semester) or {}
        return sem.get("categories", [])

    def set_semester(self, sem_id: str) -> None:
        if sem_id == self.semester:
            return
        self.pause()
        self.semester = sem_id
        self.subject = self.part = None
        self.store.set_current_semester(sem_id)
        self._emit("semester")

    # ---------- temps ----------
    def running_sec(self) -> int:
        return int(time.monotonic() - self._mono0) if self.running else 0

    def today(self, subject: str, part: str | None = None) -> int:
        parts = [part] if part else self.store.parts()
        t = sum(self.totals.get((subject, p), 0) for p in parts)
        if self.running and self.subject == subject and (part is None or part == self.part):
            t += self.running_sec()
        return max(0, t)

    def today_category(self, cat_name: str) -> int:
        cat = next((c for c in self.categories() if c["name"] == cat_name), None)
        return sum(self.today(s) for s in cat["subjects"]) if cat else 0

    def today_total(self) -> int:
        return sum(self.today_category(c["name"]) for c in self.categories())

    def current(self) -> int:
        return self.today(self.subject, self.part) if self.subject and self.part else 0

    # ---------- actions ----------
    def select(self, subject: str, part: str, autostart: bool = False) -> None:
        was_running = self.running
        if (subject, part) != (self.subject, self.part):
            self.pause()
            self.subject, self.part = subject, part
            self.store.config["last"] = [self.semester, subject, part]
            self.store.save_config()
            self._emit("select")
        if autostart or was_running:
            self.start()

    def start(self) -> None:
        if self.running or not (self.subject and self.part):
            return
        self.running = True
        self._mono0 = time.monotonic()
        self._start_dt = datetime.now().replace(microsecond=0)
        self.checkpoint(force=True)
        self._emit("start")

    def pause(self) -> None:
        if not self.running:
            return
        dur = self.running_sec()
        self.running = False
        if dur > 0 and self._start_dt:
            s = self.store.append(self._start_dt, datetime.now().replace(microsecond=0), dur,
                                  self.semester, self.subject, self.part, "work")
            self.sessions.append(s)
            k = (self.subject, self.part)
            self.totals[k] = self.totals.get(k, 0) + dur
        self._start_dt = None
        self._emit("pause")

    def toggle(self) -> None:
        self.pause() if self.running else self.start()

    def subtract(self, minutes: int) -> int:
        """Enlève des minutes au total du jour (ligne 'adjust', comme le `$` de l'ancien script)."""
        if not (self.subject and self.part) or minutes <= 0:
            return 0
        was_running = self.running
        self.pause()                       # enregistre d'abord la portion en cours
        rsec = min(minutes * 60, self.current())
        if rsec > 0:
            now = datetime.now().replace(microsecond=0)
            s = self.store.append(now, now, -rsec, self.semester, self.subject, self.part,
                                  "adjust", "manual_subtract")
            self.sessions.append(s)
            k = (self.subject, self.part)
            self.totals[k] = self.totals.get(k, 0) - rsec
        if was_running:
            self.start()
        self._emit("subtract")
        return rsec

    def add(self, minutes: int, days_ago: int = 0) -> int:
        """Ajoute du travail fait sans chrono (ligne kind='manual').
        Aujourd'hui : la session se termine maintenant. Jour passé : elle se termine à 23:59:59."""
        if not (self.subject and self.part) or minutes <= 0:
            return 0
        day = date.today() - timedelta(days=days_ago)
        midnight = datetime.combine(day, datetime.min.time())
        end = datetime.now().replace(microsecond=0) if days_ago == 0 else midnight + timedelta(hours=23, minutes=59, seconds=59)
        sec = min(minutes * 60, int((end - midnight).total_seconds()))
        start = end - timedelta(seconds=sec)
        s = self.store.append(start, end, sec, self.semester, self.subject, self.part, "manual", "manual_add")
        self.sessions.append(s)
        if days_ago == 0:
            k = (self.subject, self.part)
            self.totals[k] = self.totals.get(k, 0) + sec
        self._emit("subtract")
        return sec

    # ---------- tick (appelé ~4x/s par l'UI) ----------
    def tick(self) -> None:
        if date.today() != self._day:
            if self.running:               # coupe la session à minuit
                self.pause()
                self.reload()
                self.start()
            else:
                self.reload()
            self._emit("day")
        self.checkpoint()

    def checkpoint(self, force: bool = False) -> None:
        if not self.running:
            return
        now = time.monotonic()
        if force or now - self._last_ckpt >= self.CHECKPOINT_EVERY:
            self._last_ckpt = now
            self.publish_state()

    def publish_state(self) -> None:
        """État lu par la reprise après crash et par le widget de la barre GNOME."""
        st = {"running": self.running, "semester": self.semester, "subject": self.subject,
              "part": self.part,
              "category": self.store.category_of(self.semester, self.subject) if self.subject else "",
              "today_subject": self.current(), "today_total": self.today_total(),
              "checkpoint_iso": datetime.now().isoformat(timespec="seconds")}
        if self.running and self._start_dt:
            st.update(start_iso=self._start_dt.isoformat(), elapsed=self.running_sec())
        self.store.write_state(st)

    def shutdown(self) -> None:
        self.pause()
