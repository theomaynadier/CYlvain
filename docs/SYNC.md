# Synchro PC ⇄ téléphone

Transport : **Syncthing** (PC) / **Syncthing-Fork** (Android) sur le dossier `ChronoSemestre` (déjà partagé), sous-dossier `CYlvain/`
(PC : `~/ChronoSemestre/CYlvain`, téléphone : `/storage/emulated/0/ChronoSemestre/CYlvain`). Aucun serveur.

## Règle d'or : un fichier = un seul écrivain
Chaque appareil n'écrit **que** les fichiers suffixés par son nom d'appareil (`device`).
Syncthing ne peut donc jamais produire de conflit. Noms : PC = hostname (existant),
téléphone = `phone-<8 premiers caractères de ANDROID_ID>`.

| Fichier | Écrivain | Contenu |
|---|---|---|
| `sessions/<device>.csv` | ce device | sessions, append-only (en-tête `HEADER` de store.py) |
| `state/<device>.json` | ce device | chrono en cours |
| `subjects.json` | **lecture seule** après création (base) | arbre initial |
| `subjects-ops/<device>.jsonl` | ce device | modifications de l'arbre des matières |
| `*.sync-conflict-*`, `*.tmp`, `.stfolder`, `.stversions` | — | ignorés par les lecteurs |

## Lecture robuste
- CSV : ignorer toute ligne mal formée (nombre de colonnes ≠ en-tête, date illisible) — un fichier
  peut arriver tronqué pendant un transfert. Dédupliquer par `id`.
- `kind` : `work` | `adjust` | `delete` | `restore` (suppression/restauration : ligne avec le même `id`,
  ce qui reste append-only ; comportement existant de `Store._mark`, à conserver tel quel).
- Écritures : append direct pour le CSV (+ flush/fsync), écriture atomique tmp+rename pour les JSON.

## Matières sans conflit (`subjects-ops/<device>.jsonl`)
Une ligne JSON par opération : `{"ts": "<ISO UTC>", "device": "...", "op": ..., ...}`
- `{"op":"add_subject","semester":"S2","category":"Info","subject":"X"}`
- `{"op":"remove_subject","semester":"S2","subject":"X"}`
- `{"op":"add_category","semester":"S2","category":"Y"}`
- `{"op":"add_semester","semester":"S3","label":"S3"}`
- `{"op":"set_parts","parts":["CM","TD","Annale"]}`

Arbre effectif = `subjects.json` + toutes les ops de tous les devices triées par `(ts, device)`,
appliquées de façon idempotente (ajouter un existant / retirer un absent = no-op).
Ce calcul est déterministe : tous les appareils voient le même arbre.

## Chrono en cours (`state/<device>.json`)
`{"running": true, "start_iso": "...", "semester": ..., "subject": ..., "part": ..., "checkpoint_iso": "..."}`
(format actuel de `Tracker.publish_state`). Chaque appareil lit les `state/*.json` des **autres** :
si l'un est `running` et que `checkpoint_iso` date de moins de 2 min, afficher
« Chrono en cours sur <device> » pour éviter de compter deux fois. Le temps n'est jamais
« transféré » : chaque appareil n'enregistre que son propre temps.

## Heures
Même format exact que `Store.append` côté Python (heure locale). Les lecteurs acceptent
avec ou sans offset et avec ou sans fraction de seconde.
