# CYlvain : guide pour Claude

**Copie de Chrono Semestre** (`~/Code/chrono-semestre`, branche `master`) + classement Cydera. Les deux apps sont installées
côte à côte : ne jamais réutiliser un identifiant de Chrono Semestre (dossier de données, config, app id, UUID du widget,
package Android). Voir le tableau du README.
- `chrono_cydera/classement.py` : portage Python de `cydera-core/src/leaderboard.rs` (charge utile) et `classement.rs`
  (client HTTP, API du Worker `~/Code/cydera/server`). `classement_view.py` : onglet, inscription par code, envoi auto.
- Test sans le vrai serveur : `node --experimental-strip-types test/dev-server.ts 8799` dans `~/Code/cydera/server`
  (`GET /__last_code` donne le code), et `"classement": {"url": "http://127.0.0.1:8799"}` dans la config.
- `store.import_chrono_semestre()` : copie unique de `~/ChronoSemestre` au premier lancement.
- Widget « Classement » : `gnome-extension/cylvain-classement@cytech.local` (`logic.js` pur et `api.js` Soup 3 testables avec `gjs -m`,
  `extension.js` le widget). Chargement vérifiable sans écran : `dbus-run-session` + `gnome-shell --headless --wayland --virtual-monitor 1280x800` + `GetExtensionInfo`.
- **D.A. « Christ cosmique »** (remplace l'accent orange du guide d'origine) : nuit `#0b0a12`, or `#d9a93b`/`#f0cd6e`, ivoire `#f3ead6`,
  halo doré, titres et chrono en EB Garamond (CSS dans `app.py`, `Adw.java`, `stylesheet.css` du widget). Graphiques : CM or, TD céleste `#7fb2e5`, Annale violet `#a58be0`.
  Micro easter eggs : murmure du jour sous le chrono (`MURMURES`), lueur à xx:11:11, « ✦ » à 7 h/jour et 1er du classement, fin de l'aide.
  Le mode discret n'a volontairement aucun clin d'œil.

Ce qui suit est le guide d'origine de Chrono Semestre (noms déjà adaptés).


Projet commun entre Théo et Lucas. Ce dépôt est la **référence fonctionnelle** : Lucas va réécrire l'app en **Rust**.
L'objectif de la réécriture est de faire la même chose, en restant **compatible au fichier près** avec les données
existantes : la version Python, l'APK Android et la version Rust doivent pouvoir partager le même dossier synchronisé.

## Ce que fait l'app
Chrono de travail par matière pour un semestre universitaire. Hiérarchie : semestre > catégorie > matière > partie (CM / TD / Annale).
- Start/pause sur une matière+partie, boutons −/+ pour enlever/ajouter des minutes (aussi ajouter du travail non traqué hier/avant-hier).
- Totaux : matière, catégorie, jour, semaine. Possibilité de masquer les temps.
- Onglet **Stats** : barres verticales/horizontales, heatmap, navigation semaine/mois (`chrono_cydera/stats.py`).
- Onglet **Journal** : sessions jour par jour, suppression avec « Annuler » (`journal.py`).
- **Mode discret** : fausse fenêtre de terminal, pilotée au clavier (`stealth.py`). Les touches sont listées dans README.md.
- Reprise après crash : l'état est sauvegardé toutes les 10 s, et le temps est récupéré jusqu'au dernier checkpoint.
- Une session qui passe minuit est coupée à 23:59:59, puis reprend à 00:00:00.
- Une seule instance tourne. Les commandes CLI (`--toggle`, `--stealth`, `--normal`, `--hide`, `--quit`, `--select`) sont envoyées à l'instance déjà lancée.
- Widget pour la barre du haut GNOME : `gnome-extension/` (JS). Il lit `state/*.json`.

## Carte du code
| Chemin | Rôle |
|---|---|
| `chrono_cydera/store.py` | **Données** : format des fichiers, lecture robuste, ops de matières, config. À lire en premier. |
| `chrono_cydera/engine.py` | Moteur du chrono (`Tracker`) : start/pause, checkpoint, recover, rollover de minuit, −/+ minutes |
| `chrono_cydera/app.py` | UI GTK4/libadwaita principale, CLI, instance unique |
| `chrono_cydera/stats.py`, `journal.py`, `stealth.py` | Onglets Stats, Journal, mode discret |
| `tools/import_legacy.py` | Import de l'ancien CSV de Théo (historique, pas nécessaire pour Rust) |
| `docs/SYNC.md` | **Spec de synchro : à respecter impérativement** |
| `android/` | App Android : Java pur, sans Gradle ni AndroidX. `android/build.sh` utilise aapt2, javac, d8 et apksigner. |
| `android/src/.../data/` | Couche données Android, portage 1:1 de `store.py` et `engine.py`. Bon modèle pour Rust. |
| `android/test/` | Tests JVM de la couche données sur des fixtures générées par le vrai `store.py` (`gen_fixtures.py`). `run.sh` les lance. |

## Format des données (dossier `~/ChronoSemestre/CYlvain`, synchronisé par Syncthing)
Règle d'or : **un fichier = un seul appareil qui écrit dedans**. C'est pour ça que Syncthing ne peut jamais créer de conflit.
- `subjects.json` : arbre de base. Il n'est écrit que s'il n'existe pas encore, puis il est lu seulement.
- `subjects-ops/<device>.jsonl` : modifications de l'arbre (add/remove subject, add category/semester, set_parts).
  L'arbre effectif = base + toutes les ops de tous les appareils, triées par `(ts, device)` et appliquées de façon idempotente.
- `sessions/<device>.csv` : en-tête `id,start_iso,end_iso,duration_sec,semester,top_category,subject,part,kind,note,device`.
  Les lignes sont seulement ajoutées à la fin, jamais modifiées. `kind` vaut `work`, `adjust` (durée négative possible), `delete` ou `restore`.
  Pour `delete`/`restore`, la note contient l'id de la session visée. Les dates sont en heure locale sans offset, par exemple `2026-11-24T18:12:00`. Les id sont des uuid4 en hex.
- `state/<device>.json` : chrono en cours (`running`, `start_iso`, matière, `checkpoint_iso`). Si un autre appareil a `running`
  et un checkpoint de moins de 2 min, l'app affiche « Chrono en cours sur <device> ».
- Les lecteurs doivent ignorer les lignes malformées ou tronquées et les fichiers `*.sync-conflict-*`, `*.tmp` et cachés, et dédupliquer par `id`.
- Nom d'appareil : PC = `pc-<hostname>`, téléphone = `phone-<8 premiers caractères d'ANDROID_ID>`.
- Config locale non synchronisée : `~/.config/chrono-cydera/config.json` (nom d'appareil, semestre courant).
- Variable `CHRONO_CYDERA_DATA_DIR` : change le dossier de données. Utile pour tester sans toucher aux vraies données.

## Lancer, construire et tester
- PC : `./chrono-cydera`, ou `/usr/bin/python3 -m chrono_cydera.app` (il faut `python3-gi`, `gir1.2-gtk-4.0` et `gir1.2-adw-1`).
- Données de test : `CHRONO_CYDERA_DATA_DIR=android/test/data ./chrono-cydera`.
- Android : `android/build.sh` produit `android/build/chrono-cydera.apk`. Il faut le SDK dans `~/Android/Sdk` (build-tools 35.0.0, platform android-35).
  La clé de signature n'est **pas** dans le dépôt : `build.sh` en crée une nouvelle dans `android/signing/` si elle est absente.
  Un APK signé avec une autre clé ne peut pas mettre à jour celui de Théo : il faut désinstaller avant.
- Tests : `bash android/test/run.sh` (Java pur). Il vérifie aussi que le Python relit bien ce que Java écrit.
- Polices Ubuntu Sans (`android/res/raw/*.ttf`, licence Ubuntu Font) : retirées de l'envoi parce que trop lourdes.
  Télécharge-les sur https://github.com/canonical/Ubuntu-Sans-fonts et place-les sous ces noms : `ubuntu_sans.ttf` et `ubuntu_sans_mono.ttf`.

## Pièges connus
- Syncthing : le dossier doit avoir le **même identifiant de dossier** sur tous les appareils. Il faut accepter le partage que propose l'autre appareil, pas créer un nouveau dossier avec le même nom.
- Ne pas lancer le chrono sur deux appareils en même temps : chacun compte son propre temps, donc il serait compté deux fois.
- Les totaux couvrent tous les semestres, comme sur le PC.
- Direction artistique : la référence, c'est l'app PC (sombre façon libadwaita, accent orange, police Ubuntu Sans, textes en français).
  L'app Android la reproduit à l'identique. Garder cette identité dans la version Rust.

## Pistes pour la version Rust
- Commencer par la couche données (équivalent de `store.py` + `engine.py`) et valider sur `android/test/data/` comme fichiers de référence.
  Croiser avec `android/test/run.sh` : ce que Rust écrit doit être relu correctement par le Python et par Java.
- UI : `gtk4-rs` + `libadwaita-rs` collent le plus à l'app actuelle.
