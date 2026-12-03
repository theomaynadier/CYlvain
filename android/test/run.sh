#!/usr/bin/env bash
# Test JVM pur de la couche données ; relit aussi avec le Python les fichiers écrits par Java.
set -euo pipefail
cd "$(dirname "$0")"
out=$(mktemp -d)
javac -encoding UTF-8 -d "$out" ../src/fr/cytech/chronocydera/data/*.java DataTest.java
log=$(java -cp "$out" DataTest data); echo "$log"
dir=$(echo "$log" | sed -n 's/^DIR //p')
HOME=$(mktemp -d) CHRONO_CYDERA_DATA_DIR="$dir" PYTHONPATH=../.. python3 - "$dir" <<'PY'
import sys
from chrono_cydera.store import Store
from pathlib import Path
s = Store(Path(sys.argv[1]))
rows = s.load_all()
print("python relit", len(rows), "session(s) :", [(r.subject, r.part, r.duration, r.note) for r in rows])
assert len(rows) == 1 and rows[0].note == "recovered"
print("ok  compat Python")
PY
rm -rf "$out"
