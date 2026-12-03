"""Génère data/ avec le vrai chrono_cydera.store (format Python). Usage : python3 gen_fixtures.py"""
import os, sys, tempfile, shutil, json
from datetime import datetime
home = tempfile.mkdtemp()
os.environ["HOME"] = home
here = os.path.dirname(os.path.abspath(__file__))
out = os.path.join(here, "data")
os.environ["CHRONO_CYDERA_DATA_DIR"] = out
shutil.rmtree(out, ignore_errors=True)
sys.path.insert(0, os.path.join(here, "..", ".."))
from chrono_cydera import store as st
st.DATA_DIR = st.Path(out)
S = st.Store(st.Path(out))
S.device = "pc-test"
D = lambda *a: datetime(*a)
a = S.append(D(2026,11,23,9,0,0), D(2026,11,23,10,0,0), 3600, "S2", "SE", "CM")           # lundi
b = S.append(D(2026,11,24,9,0,0), D(2026,11,24,9,30,0), 1800, "S2", "Java", "TD", note='avec, virgule et "guillemets"\nsur deux lignes')
c = S.append(D(2026,11,24,10,0,0), D(2026,11,24,10,20,0), 1200, "S2", "Java", "TD")
d = S.append(D(2026,11,24,11,0,0), D(2026,11,24,11,10,0), 600, "S2", "SE", "CM")          # sera supprimée
S.append(D(2026,11,24,12,0,0), D(2026,11,24,12,0,0), -300, "S2", "Java", "TD", "adjust", "manual_subtract")
e = S.append(D(2026,11,24,13,0,0), D(2026,11,24,13,15,0), 900, "S2", "SE", "CM", "manual", "manual_add")
f = S.append(D(2026,11,24,14,0,0), D(2026,11,24,14,5,0), 300, "S2", "SE", "TD")           # supprimée puis restaurée
S.append(D(2026,11,16,9,0,0), D(2026,11,16,10,0,0), 3600, "S2", "SE", "CM")              # semaine précédente
S.delete(d); S.delete(f); S.restore(f)
# fichier téléphone écrit à la main (autre appareil)
sess = os.path.join(out, "sessions")
rows = open(os.path.join(sess, "pc-test.csv"), newline="", encoding="utf-8").read().splitlines(keepends=True)
open(os.path.join(sess, "phone-abcd1234.csv"), "w", newline="", encoding="utf-8").write(
    rows[0] + "dup000000001,2026-11-24T16:00:00,2026-11-24T16:30:00,1800,S2,Info,AOO,CM,work,,phone-abcd1234\r\n"
    + "this,is,garbage\r\n"
    + "bad0000000001,pasunedate,2026-11-24T16:30:00,10,S2,Info,AOO,CM,work,,phone-abcd1234\r\n"
    + "dup000000001,2026-11-24T16:00:00,2026-11-24T16:30:00,1800,S2,Info,AOO,CM,work,,phone-abcd1234\r\n"
    + 'trunc0000001,2026-11-24T17:00:00,2026-11-24T17:10:00,600,S2,Info,AOO,CM,work,"note non refer')
shutil.copy(os.path.join(sess, "phone-abcd1234.csv"), os.path.join(sess, "phone-abcd1234.sync-conflict-20261124-1.csv"))
open(os.path.join(sess, "pc-test.csv.tmp"), "w").write("garbage")
os.makedirs(os.path.join(out, "subjects-ops"), exist_ok=True)
ops = os.path.join(out, "subjects-ops")
open(os.path.join(ops, "phone-abcd1234.jsonl"), "w").write(
    '{"ts":"2026-11-24T10:00:00+00:00","device":"phone-abcd1234","op":"add_subject","semester":"S2","category":"Info","subject":"Rust"}\n'
    '{"ts":"2026-11-24T09:00:00+00:00","device":"phone-abcd1234","op":"remove_subject","semester":"S2","subject":"Prolog"}\n'
    'pas du json\n')
open(os.path.join(ops, "pc-test.jsonl"), "w").write(
    '{"ts":"2026-11-24T11:00:00+00:00","device":"pc-test","op":"add_semester","semester":"S3","label":"S3 test"}\n'
    '{"ts":"2026-11-24T11:00:01+00:00","device":"pc-test","op":"add_subject","semester":"S3","category":"Info","subject":"Go"}\n'
    '{"ts":"2026-11-24T11:00:02+00:00","device":"pc-test","op":"add_subject","semester":"S2","category":"Info","subject":"Rust"}\n')
os.makedirs(os.path.join(out, "state"), exist_ok=True)
json.dump({"running": True, "semester": "S2", "subject": "SE", "part": "CM", "start_iso": "2026-11-24T18:00:00",
           "elapsed": 42, "checkpoint_iso": "2026-11-24T18:00:42"}, open(os.path.join(out, "state", "pc-test.json"), "w"))
shutil.rmtree(home)
