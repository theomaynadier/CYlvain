"""Stockage des données de CYlvain.

Dossier de données (dans le partage Syncthing de Chrono Semestre) : ~/ChronoSemestre/CYlvain
  subjects.json            arborescence semestres > catégories > matières (+ parties CM/TD/Annale)
  sessions/<appareil>.csv  une ligne par micro-session ; chaque appareil n'écrit QUE son fichier
                           -> aucune collision de synchro, l'app fusionne tous les fichiers
  state/<appareil>.json    session en cours (checkpoint toutes les 10 s, sert à la reprise
                           après crash et aux widgets)

Config locale (non synchronisée) : ~/.config/chrono-cydera/config.json
"""
from __future__ import annotations

import copy
import csv
import json
import os
import socket
import uuid
from dataclasses import dataclass
from datetime import date, datetime, timezone
from pathlib import Path

# Sous-dossier du partage Syncthing de Chrono Semestre (déjà en place) : Chrono Semestre ne lit que ses propres
# sessions/, state/, subjects-ops/ et subjects.json, il ignore donc ce dossier.
DATA_DIR = Path(os.environ.get("CHRONO_CYDERA_DATA_DIR", Path.home() / "ChronoSemestre" / "CYlvain"))
CONFIG_DIR = Path.home() / ".config" / "chrono-cydera"
# Chrono Semestre (app sœur, installée à côté) : lu une seule fois, jamais écrit.
OLD_DATA_DIR = Path.home() / "ChronoSemestre"
OLD_CONFIG_DIR = Path.home() / ".config" / "chrono-semestre"


def import_chrono_semestre() -> bool:
    """Premier lancement : copie l'historique de Chrono Semestre (matières, ops, sessions, config).
    Ne fait rien si ~/ChronoSemestre/CYlvain existe déjà ou si un dossier de test est imposé. state/ n'est pas
    copié : un chrono en cours dans Chrono Semestre ne doit pas reprendre ici."""
    import shutil
    if "CHRONO_CYDERA_DATA_DIR" in os.environ or DATA_DIR.exists() or not OLD_DATA_DIR.is_dir():
        return False
    tmp = DATA_DIR.with_name(DATA_DIR.name + ".import.tmp")
    shutil.rmtree(tmp, ignore_errors=True)
    tmp.mkdir(parents=True)
    if (OLD_DATA_DIR / "subjects.json").is_file():
        shutil.copy2(OLD_DATA_DIR / "subjects.json", tmp / "subjects.json")
    for sub, pat in (("subjects-ops", "*.jsonl"), ("sessions", "*.csv")):
        (tmp / sub).mkdir()
        for p in (OLD_DATA_DIR / sub).glob(pat):
            if not Store._ignored(p):
                shutil.copy2(p, tmp / sub / p.name)
    os.replace(tmp, DATA_DIR)          # tout ou rien : un import coupé est refait au lancement suivant
    for name in ("config.json", "widget.json"):
        src, dst = OLD_CONFIG_DIR / name, CONFIG_DIR / name
        if src.is_file() and not dst.exists():
            CONFIG_DIR.mkdir(parents=True, exist_ok=True)
            shutil.copy2(src, dst)
    return True

HEADER = ["id", "start_iso", "end_iso", "duration_sec", "semester", "top_category",
          "subject", "part", "kind", "note", "device"]

DEFAULT_SUBJECTS = {
    "parts": ["CM", "TD", "Annale"],
    "semesters": [
        {"id": "S1", "label": "S1", "categories": [
            {"name": "Info", "subjects": ["ProgC", "Python", "Archi", "BDD", "Unix", "Algo"]},
            {"name": "Math", "subjects": ["Proba", "Math", "DataExplo", "OptiLin"]},
            {"name": "Autres", "subjects": ["Com", "Ethique", "Anglais", "Gestion"]},
        ]},
        {"id": "S2", "label": "S2", "categories": [
            {"name": "Info", "subjects": ["SE", "AOO", "Prolog", "Java", "ArchiReseaux", "DevWeb"]},
            {"name": "Math", "subjects": ["ThéorieLang", "DataMining", "Algo avancé"]},
            {"name": "Autres", "subjects": ["GestionS2", "AnglaisS2", "EthiqueS2"]},
        ]},
    ],
}


@dataclass
class Session:
    id: str
    start: datetime
    end: datetime
    duration: int          # secondes, négatif pour kind == "adjust"
    semester: str
    category: str
    subject: str
    part: str
    kind: str              # "work" | "adjust"
    note: str
    device: str

    @property
    def day(self) -> date:
        return self.start.date()


def _atomic_write(path: Path, text: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_name(path.name + ".tmp")
    tmp.write_text(text, encoding="utf-8")
    os.replace(tmp, path)


class Store:
    def __init__(self, data_dir: Path = DATA_DIR):
        self.data_dir = Path(data_dir)
        if self.data_dir == DATA_DIR:
            import_chrono_semestre()
        self.sessions_dir = self.data_dir / "sessions"
        self.state_dir = self.data_dir / "state"
        for d in (self.sessions_dir, self.state_dir, CONFIG_DIR):
            d.mkdir(parents=True, exist_ok=True)
        self.config = self._load_config()
        self.device = self.config["device"]
        self.subjects = self.load_subjects()

    # ---------- config locale ----------
    def _load_config(self) -> dict:
        p = CONFIG_DIR / "config.json"
        cfg = {}
        if p.exists():
            try:
                cfg = json.loads(p.read_text(encoding="utf-8"))
            except Exception:
                cfg = {}
        if not cfg.get("device"):
            cfg["device"] = "pc-" + socket.gethostname().split(".")[0].lower()
        cfg.setdefault("semester", None)
        cfg.setdefault("last", None)          # [semester, subject, part]
        _atomic_write(p, json.dumps(cfg, indent=2, ensure_ascii=False))
        return cfg

    def save_config(self) -> None:
        _atomic_write(CONFIG_DIR / "config.json", json.dumps(self.config, indent=2, ensure_ascii=False))

    # ---------- matières ----------
    @property
    def subjects_path(self) -> Path:
        return self.data_dir / "subjects.json"

    @property
    def ops_dir(self) -> Path:
        return self.data_dir / "subjects-ops"

    @staticmethod
    def _ignored(path: Path) -> bool:
        n = path.name
        return ".sync-conflict" in n or n.endswith(".tmp") or n.startswith(".")

    def load_subjects(self) -> dict:
        """Arbre effectif = subjects.json (base, écrit une seule fois) + ops de tous les appareils."""
        if not self.subjects_path.exists():
            _atomic_write(self.subjects_path, json.dumps(DEFAULT_SUBJECTS, indent=2, ensure_ascii=False))
        try:
            tree = json.loads(self.subjects_path.read_text(encoding="utf-8"))
            if not isinstance(tree, dict):
                raise ValueError
        except Exception:
            tree = copy.deepcopy(DEFAULT_SUBJECTS)
        # migration en mémoire : les anciens subjects.json n'ont que CM/TD -> « Annale »
        parts = tree.setdefault("parts", list(DEFAULT_SUBJECTS["parts"]))
        if "Annale" not in parts:
            parts.append("Annale")
        tree.setdefault("semesters", [])
        for op in self._read_ops():
            try:
                self._apply_op(tree, op)
            except Exception:
                continue
        self.subjects = tree
        return tree

    @staticmethod
    def _op_key(op: dict):
        ts = str(op.get("ts", ""))
        try:
            d = datetime.fromisoformat(ts.replace("Z", "+00:00"))
            if d.tzinfo is None:
                d = d.replace(tzinfo=timezone.utc)
            k = d.timestamp()
        except Exception:
            k = 0.0
        return (k, str(op.get("device", "")))

    def _read_ops(self) -> list[dict]:
        ops: list[dict] = []
        if self.ops_dir.is_dir():
            for path in sorted(self.ops_dir.glob("*.jsonl")):
                if self._ignored(path):
                    continue
                try:
                    with open(path, encoding="utf-8", errors="replace") as f:
                        for line in f:
                            try:
                                op = json.loads(line)
                            except Exception:
                                continue
                            if isinstance(op, dict) and "op" in op:
                                ops.append(op)
                except OSError:
                    continue
        ops.sort(key=self._op_key)      # tri stable : l'ordre d'un fichier est conservé à égalité
        return ops

    @staticmethod
    def _apply_op(tree: dict, op: dict) -> None:
        """Application idempotente (ajouter un existant / retirer un absent = no-op)."""
        kind = op["op"]
        sems = tree["semesters"]
        sem = next((x for x in sems if x.get("id") == op.get("semester")), None)
        if kind == "add_semester":
            if sem is None and op.get("semester"):
                sems.append({"id": op["semester"], "label": op.get("label") or op["semester"],
                             "categories": []})
        elif kind == "add_category":
            if sem is not None and not any(c["name"] == op["category"] for c in sem["categories"]):
                sem["categories"].append({"name": op["category"], "subjects": []})
        elif kind == "add_subject":
            if sem is None:
                return
            cat = next((c for c in sem["categories"] if c["name"] == op["category"]), None)
            if cat is None:
                cat = {"name": op["category"], "subjects": []}
                sem["categories"].append(cat)
            if not any(op["subject"] in c["subjects"] for c in sem["categories"]):
                cat["subjects"].append(op["subject"])
        elif kind == "remove_subject":
            if sem is not None:
                for c in sem["categories"]:
                    if op["subject"] in c["subjects"]:
                        c["subjects"].remove(op["subject"])
        elif kind == "set_parts":
            if isinstance(op.get("parts"), list):
                tree["parts"] = list(op["parts"])

    def add_op(self, op: str, **fields) -> None:
        """Ajoute une op dans subjects-ops/<device>.jsonl (append + fsync) puis recalcule l'arbre."""
        rec = {"ts": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
               "device": self.device, "op": op, **fields}
        self.ops_dir.mkdir(parents=True, exist_ok=True)
        with open(self.ops_dir / f"{self.device}.jsonl", "a", encoding="utf-8") as f:
            f.write(json.dumps(rec, ensure_ascii=False) + "\n")
            f.flush()
            os.fsync(f.fileno())
        self.load_subjects()

    def add_subject(self, semester: str, category: str, subject: str) -> None:
        self.add_op("add_subject", semester=semester, category=category, subject=subject)

    def remove_subject(self, semester: str, subject: str) -> None:
        self.add_op("remove_subject", semester=semester, subject=subject)

    def add_category(self, semester: str, category: str) -> None:
        self.add_op("add_category", semester=semester, category=category)

    def add_semester(self, semester: str, label: str | None = None) -> None:
        self.add_op("add_semester", semester=semester, label=label or semester)

    def set_parts(self, parts: list[str]) -> None:
        self.add_op("set_parts", parts=list(parts))

    # ---------- synchro : détection de changements, chronos des autres appareils ----------
    def data_signature(self) -> tuple:
        """(chemin, mtime, taille) des fichiers de données ; change quand un appareil écrit."""
        sig = []
        for d, pat in ((self.sessions_dir, "*.csv"), (self.ops_dir, "*.jsonl")):
            try:
                for p in d.glob(pat):
                    if not self._ignored(p):
                        st = p.stat()
                        sig.append((p.name, st.st_mtime_ns, st.st_size))
            except OSError:
                continue
        try:
            st = self.subjects_path.stat()
            sig.append((self.subjects_path.name, st.st_mtime_ns, st.st_size))
        except OSError:
            pass
        return tuple(sorted(sig))

    def other_running_states(self) -> list[dict]:
        """state/*.json d'autres appareils en cours, checkpoint < 2 min. Ajoute la clé « device »."""
        out = []
        now = datetime.now()
        for path in self.state_dir.glob("*.json"):
            if self._ignored(path) or path.stem == self.device:
                continue
            try:
                st = json.loads(path.read_text(encoding="utf-8"))
                if not st.get("running"):
                    continue
                ck = datetime.fromisoformat(st["checkpoint_iso"])
                if ck.tzinfo is not None:
                    ck = ck.astimezone().replace(tzinfo=None)
                if abs((now - ck).total_seconds()) < 120:
                    out.append({**st, "device": path.stem})
            except Exception:
                continue
        return out

    def semesters(self) -> list[dict]:
        return self.subjects.get("semesters", [])

    def parts(self) -> list[str]:
        return self.subjects.get("parts", ["CM", "TD", "Annale"])

    def semester(self, sem_id: str) -> dict | None:
        return next((s for s in self.semesters() if s["id"] == sem_id), None)

    def current_semester_id(self) -> str:
        ids = [s["id"] for s in self.semesters()]
        cur = self.config.get("semester")
        return cur if cur in ids else (ids[-1] if ids else "S1")

    def set_current_semester(self, sem_id: str) -> None:
        self.config["semester"] = sem_id
        self.save_config()

    def category_of(self, sem_id: str, subject: str) -> str:
        sem = self.semester(sem_id) or {}
        for cat in sem.get("categories", []):
            if subject in cat["subjects"]:
                return cat["name"]
        return "Unknown"

    def semester_of_subject(self, subject: str) -> str:
        for sem in self.semesters():
            for cat in sem["categories"]:
                if subject in cat["subjects"]:
                    return sem["id"]
        return ""

    # ---------- sessions ----------
    @property
    def my_sessions_file(self) -> Path:
        return self.sessions_dir / f"{self.device}.csv"

    def append(self, start: datetime, end: datetime, duration: int, semester: str, subject: str,
               part: str, kind: str = "work", note: str = "") -> Session:
        s = Session(uuid.uuid4().hex[:12], start, end, int(duration), semester,
                    self.category_of(semester, subject), subject, part, kind, note, self.device)
        path = self.my_sessions_file
        new = not path.exists()
        with open(path, "a", newline="", encoding="utf-8") as f:
            w = csv.writer(f)
            if new:
                w.writerow(HEADER)
            w.writerow([s.id, s.start.isoformat(timespec="seconds"), s.end.isoformat(timespec="seconds"),
                        s.duration, s.semester, s.category, s.subject, s.part, s.kind, s.note, s.device])
            f.flush()
            os.fsync(f.fileno())
        return s

    @staticmethod
    def _dt(v: str) -> datetime:
        d = datetime.fromisoformat(v.strip())
        return d.astimezone().replace(tzinfo=None) if d.tzinfo else d

    def load_all(self) -> list[Session]:
        """Fusionne les fichiers de tous les appareils (dédoublonné par id), lecture tolérante."""
        seen: set[str] = set()
        out: list[Session] = []
        for path in sorted(self.sessions_dir.glob("*.csv")):
            if self._ignored(path):
                continue
            try:
                with open(path, newline="", encoding="utf-8", errors="replace") as f:
                    rd = csv.reader(f)
                    header = next(rd, None)
                    if not header or "id" not in header:
                        continue
                    n = len(header)
                    while True:
                        try:
                            r = next(rd)
                        except StopIteration:
                            break
                        except csv.Error:
                            continue
                        if len(r) != n:
                            continue
                        try:
                            row = dict(zip(header, r))
                            sid = row["id"]
                            if not sid or sid in seen:
                                continue
                            s = Session(
                                sid, self._dt(row["start_iso"]), self._dt(row["end_iso"]),
                                int(float(row["duration_sec"])),
                                row.get("semester", ""), row.get("top_category", ""),
                                row["subject"], row["part"], row.get("kind", "work"),
                                row.get("note", ""), row.get("device") or path.stem)
                        except Exception:
                            continue
                        seen.add(sid)
                        out.append(s)
            except OSError:
                continue
        # Suppressions : lignes kind="delete"/"restore" dont note = id visé.
        # On n'efface jamais une ligne (sûr pour la synchro), on l'annule.
        balance: dict[str, int] = {}
        for s in out:
            if s.kind in ("delete", "restore"):
                balance[s.note] = balance.get(s.note, 0) + (1 if s.kind == "delete" else -1)
        out = [s for s in out if s.kind not in ("delete", "restore") and balance.get(s.id, 0) <= 0]
        out.sort(key=lambda s: s.start)
        return out

    def delete(self, s: Session) -> None:
        self._mark(s, "delete")

    def restore(self, s: Session) -> None:
        self._mark(s, "restore")

    def _mark(self, s: Session, kind: str) -> None:
        now = datetime.now().replace(microsecond=0)
        path = self.my_sessions_file
        new = not path.exists()
        with open(path, "a", newline="", encoding="utf-8") as f:
            w = csv.writer(f)
            if new:
                w.writerow(HEADER)
            w.writerow([uuid.uuid4().hex[:12], now.isoformat(), now.isoformat(), 0, s.semester,
                        s.category, s.subject, s.part, kind, s.id, self.device])
            f.flush()
            os.fsync(f.fileno())

    @staticmethod
    def totals_for_day(sessions: list[Session], day: date | None = None) -> dict[tuple[str, str], int]:
        day = day or date.today()
        tot: dict[tuple[str, str], int] = {}
        for s in sessions:
            if s.day == day:
                k = (s.subject, s.part)
                tot[k] = tot.get(k, 0) + s.duration
        return tot

    # ---------- état en cours (reprise crash + widgets) ----------
    @property
    def state_file(self) -> Path:
        return self.state_dir / f"{self.device}.json"

    def write_state(self, state: dict) -> None:
        _atomic_write(self.state_file, json.dumps(state, ensure_ascii=False))

    def read_state(self) -> dict | None:
        try:
            return json.loads(self.state_file.read_text(encoding="utf-8"))
        except Exception:
            return None
