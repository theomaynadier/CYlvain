# Contexte pour ChatGPT : le projet CYlvain

Tu vas m'aider sur un projet perso. Voici tout ce qui a été fait jusqu'ici, pour que tu aies le contexte complet.
Lis tout avant de répondre. Réponds en français.

## 1. Qui, quoi

Je suis Théo, étudiant à CY Tech. J'ai deux applis de révision :

- **Chrono Semestre** (`~/Code/chrono-semestre`, à moi et à mon pote Lucas) : chrono de révision par matière en
  **Python + GTK4/libadwaita** (Linux/GNOME), avec un widget dans la barre du haut de GNOME (extension JS) et une
  appli Android en Java pur (sans Gradle). Les données sont des fichiers synchronisés entre PC et téléphone par Syncthing.
- **Cydera** (dépôt GitHub `BerretMan/CYdera`, cloné dans `~/Code/cydera`) : l'appli « tout-en-un » CY Tech de mes potes,
  en **Rust + egui** (PC + Android) : emploi du temps Celcat, mails, resto, notes, chrono de révision… et surtout un
  **classement** de temps de révision entre élèves, sur un serveur central.

**But :** garder MON architecture (Chrono Semestre) mais que mes potes me voient dans le classement de leur Cydera,
comme si j'utilisais Cydera. Résultat : une nouvelle appli, **CYlvain**.

## 2. Ce qu'est CYlvain

- Dossier : `~/Code/chrono-cydera` (branche locale `main` → GitHub `theomaynadier/CYlvain`, branche `CYlvain`, voir §8). Copie de Chrono Semestre (historique git gardé).
- Garde : chrono, widget GNOME, onglet Stats, onglet Journal, mode discret (faux terminal piloté au clavier), appli Android.
- Ajoute : un onglet **Classement** qui envoie mes temps au serveur de Cydera et affiche le classement.
- Tout le reste de Cydera (EDT, mails, resto, Moodle, notes, synchro P2P) n'est pas repris.
- Nom affiché « CYlvain », nom technique `chrono-cydera`.

### Cohabitation avec Chrono Semestre (les deux sont installées en même temps, aucun conflit)

| | Chrono Semestre | CYlvain |
|---|---|---|
| Données | `~/ChronoSemestre` | `~/ChronoSemestre/CYlvain` |
| Config | `~/.config/chrono-semestre/` | `~/.config/chrono-cydera/` |
| Instance unique (app id GTK) | `io.github.chronosemestre.ChronoSemestre` | `io.github.chronocydera.ChronoCydera` |
| Widget GNOME (UUID) | `chrono-semestre@cytech.local` | `chrono-cydera@cytech.local` |
| Package Android | `fr.cytech.chronosemestre` | `fr.cytech.chronocydera` |
| Module Python | `chrono_semestre` | `chrono_cydera` |
| Variables d'env | `CHRONO_DATA_DIR`, `CHRONO_APP_ID` | `CHRONO_CYDERA_DATA_DIR`, `CHRONO_CYDERA_APP_ID` |

Au **premier lancement**, si `~/ChronoSemestre/CYlvain` n'existe pas, `store.import_chrono_semestre()` y copie une seule fois
l'historique de `~/ChronoSemestre` (subjects.json, subjects-ops/, sessions/, et la config), sans `state/` (pour ne pas
reprendre un chrono en cours). Copie dans un dossier temporaire puis renommage atomique. Ensuite les deux dossiers vivent séparément.

## 3. Format des données (hérité de Chrono Semestre, à respecter)

Règle d'or : **un fichier = un seul appareil qui écrit dedans** (donc jamais de conflit Syncthing).
- `subjects.json` : arbre semestre > catégorie > matière, parties CM / TD / Annale. Écrit une fois, puis lu seulement.
- `subjects-ops/<appareil>.jsonl` : modifications de l'arbre, appliquées triées par (ts, appareil), de façon idempotente.
- `sessions/<appareil>.csv` : en-tête `id,start_iso,end_iso,duration_sec,semester,top_category,subject,part,kind,note,device`,
  ajout en fin seulement. `kind` = `work` (chrono), `manual` (ajout à la main), `adjust` (retrait, durée négative),
  `delete` / `restore` (la note contient l'id visé). Dates en heure locale sans fuseau.
- `state/<appareil>.json` : chrono en cours (checkpoint toutes les 10 s, reprise après crash, lu par le widget).
- Nom d'appareil : PC = `pc-<hostname>`, téléphone = `phone-<8 car. d'ANDROID_ID>`.

## 4. Le classement Cydera (le cœur du travail)

### Le serveur
Cloudflare Worker + base D1 (code dans `~/Code/cydera/server/src/index.ts`), URL :
`https://cydera-classement.cydera-classement.workers.dev`. API :
- `POST /auth/start` `{email, prenom, nom, proof}` : crée ou reprend un compte. Le serveur déployé **n'envoie pas de
  mail** : il rend directement `{token, id}`. Une adresse déjà inscrite n'est rendue que si on fournit la bonne
  **preuve** (sinon erreur « adresse déjà utilisée »).
- `POST /auth/verify` : variante avec code mail (pour un serveur qui envoie des mails, pas le cas en prod).
- `PUT /me` (Bearer token) : réglages + jours. **Remplace tous les jours du compte** par ceux envoyés (un jour absent est effacé).
- `GET /top?period=day|week|month|semester&date=AAAA-MM-JJ` : classement (100 max).
- `GET /u/<id>` : profil public (jours, matières, heures, série selon ce qui est public).
- `DELETE /me` : supprime tout (jamais utilisé par CYlvain).

### La preuve d'accès à la boîte mail (comme Cydera)
`proof = sha256("cydera-v1:" + id_interne_Zimbra)`. L'id Zimbra ne se lit qu'une fois connecté à la messagerie CY.
J'ai porté en Python la connexion de Cydera (`chrono_cydera/messagerie.py`, stdlib seule) :
`https://mail.etu.cyu.fr/` → IdP Shibboleth → CAS `authentification.cyu.fr` (un parseur de formulaires HTML suit chaque
étape, remplit identifiant / mot de passe ENT, valide l'écran de consentement de l'IdP via `_eventId_proceed`) jusqu'au
cookie `ZM_AUTH_TOKEN`, puis SOAP JSON `GetInfoRequest` → id, adresse, prénom, nom.
Le mot de passe ENT ne sert qu'à cette connexion : il n'est ni stocké ni journalisé. Seul le jeton du compte est gardé
dans `~/.config/chrono-cydera/classement-compte.json` (chmod 600).

Inscription possible de 3 façons :
- onglet Classement (champs « Identifiant ENT » + « Mot de passe ENT ») ;
- `python3 tools/classement_login.py [identifiant]` (mot de passe demandé sans écho) ;
- `python3 tools/classement_login.py --env` (lit `CYU_USER` / `CYU_PASS` dans `~/.cours_cyu.env`, déjà utilisé par mon script Moodle).
L'appli en cours détecte le fichier du compte toute seule. Mon compte existant a été repris (pas de doublon), j'apparais « Theo M. ».

### Ce qui est envoyé (`chrono_cydera/classement.py`, portage de `leaderboard.rs` / `classement.rs`)
- Agrégats par jour sur 190 jours max : secondes, et en option secondes par matière, par heure (24 cases), série de jours.
- Confidentialité appliquée **à la source** (un aspect masqué n'est jamais calculé ni envoyé). Défauts identiques à
  Cydera : nom « Prénom + initiale » et total visibles, matières/horaires/série masqués, ajouts manuels comptés.
- Plafond 16 h/jour. Le chrono en cours compte aussi (session virtuelle jusqu'à maintenant).
- Option `"classement": {"depuis": "2026-12-02"}` dans `config.json` : rien n'est envoyé avant cette date (le serveur
  efface donc ce qu'il avait d'avant, la série aussi est bornée). Les données locales ne bougent pas. Modifier la config
  appli fermée (sinon l'appli réécrit sa config en mémoire).
- Optionnel `"classement": {"url": "..."}` pour changer de serveur (http seulement sur localhost).

### Rythme
- CYlvain vérifie toutes les ~3 s ; envoie ~1 min après un changement (pause, ajout, retrait, fichier d'un autre
  appareil), sinon toutes les 15 min ; tout de suite à un changement de réglage ou « Envoyer maintenant ».
- Le tableau du classement se recharge après chaque envoi réussi (si l'onglet est affiché), à l'ouverture de l'onglet, au changement de période, ou avec ⟳.
- Le vrai Cydera envoie toutes les 10 min (d'après son code).

### Problème connu : Cydera sur mon téléphone
Mon Cydera Android est connecté au **même compte**. Comme `PUT /me` remplace tout, les deux applis s'écrasent l'une
l'autre. Solution conseillée : « Se déconnecter » du classement dans Cydera (pas « Supprimer » ni « Ne pas participer »,
qui effacent tout côté serveur). Pour récupérer du temps fait dans Cydera : ouvrir Cydera (il envoie), puis lancer vite
`python3 tools/import_cydera.py AAAA-MM-JJ` qui lit `GET /u/<id>` et ajoute les jours en ajouts manuels dans
`~/ChronoSemestre/CYlvain/sessions/cydera.csv` (jamais deux fois le même jour). Le 2/12, j'ai recopié à la main mes vraies
sessions d'Algo depuis des captures de Cydera (44 min CM, 39 min TD, retrait 7 min = 1 h 17, exactement le chiffre de Cydera).

## 5. Direction artistique « Christ cosmique » (clin d'œil à Sylvain Durif)

- Palette du logo : nuit `#0b0a12`, or `#d9a93b` / `#f0cd6e`, ivoire `#f3ead6` ; halo doré en haut à droite et voile
  violet en bas à gauche (dégradés radiaux CSS) ; chrono et matière en **EB Garamond**.
- Graphiques : CM or, TD bleu céleste `#7fb2e5`, Annale violet `#a58be0`.
- Même palette dans le widget GNOME (`stylesheet.css`) et l'Android (`Adw.java`, APK pas encore reconstruit).
- Logo : `assets/cylvain-logo.png` (portrait cosmique + horloge + mot « CYlvain »). Utilisé en icône d'app
  (`~/.local/share/icons/hicolor/256x256/apps/io.github.chronocydera.ChronoCydera.png`), dans la barre de titre (28 px),
  en grand au-dessus du chrono (`assets/cylvain-emblem.png`, détouré ; case « Afficher le grand logo » dans le menu ☰,
  retenue dans `config.json` sous `show_emblem`), sur l'écran de connexion du classement, et détouré dans le widget de
  la barre du haut (`cylvain-panel.png`, devant l'icône ▶/⏸).
- Micro easter eggs : une phrase « murmure du cosmos » par jour de la semaine, presque invisible sous le chrono (celle
  du dimanche parle du Grand Monarque) ; le chrono s'illumine une seconde à xx:11:11 ; « Total du jour ✦ » à partir de
  7 h ; « toi ✦ » si je suis 1er du classement ; classement vide = « Le cosmos est encore silencieux… » ; reprise après
  crash = « Rien ne se perd dans le cosmos » ; l'aide finit par « ✦ La lumière veille sur tes révisions ».
- Le mode discret n'a volontairement aucun clin d'œil (il doit ressembler à un vrai terminal).

## 6. Carte du code de CYlvain

| Fichier | Rôle |
|---|---|
| `chrono_cydera/store.py` | Données, lecture robuste, ops de matières, config, import unique de Chrono Semestre |
| `chrono_cydera/engine.py` | Moteur du chrono (start/pause, checkpoint, minuit, −/+) |
| `chrono_cydera/app.py` | Fenêtre GTK4/libadwaita, CSS du thème, easter eggs, CLI, instance unique, envoi auto |
| `chrono_cydera/stats.py`, `journal.py`, `stealth.py` | Onglets Stats, Journal, mode discret |
| `chrono_cydera/classement.py` | Charge utile, confidentialité, client HTTP du serveur, inscription |
| `chrono_cydera/classement_view.py` | Onglet Classement (connexion, tableau, réglages, envoi en fil séparé) |
| `chrono_cydera/messagerie.py` | Connexion SSO à la messagerie CY et preuve Zimbra |
| `tools/classement_login.py` | Inscription en ligne de commande (`--env` possible) |
| `tools/import_cydera.py` | Recopie des jours envoyés par le vrai Cydera |
| `gnome-extension/chrono-cydera@cytech.local/` | Widget de la barre du haut |
| `android/` | Appli Android (Java pur ; `android/build.sh`, tests `android/test/run.sh`) |
| `assets/` | Logos |

## 7. Lancer, tester

- PC : `./chrono-cydera` (ou `--toggle`, `--stealth`, `--normal`, `--hide`, `--quit`, `--select <matière> <partie> [--start]`).
  Il faut le Python système (`/usr/bin/python3`, avec `python3-gi`, GTK4, libadwaita).
- Tester sans toucher aux vraies données : `HOME=<faux dossier>` ou `CHRONO_CYDERA_DATA_DIR=...`, et
  `CHRONO_CYDERA_APP_ID=...` pour ne pas réveiller l'instance déjà lancée.
- Tester le classement sans le vrai serveur : `node --experimental-strip-types test/dev-server.ts 8799` dans
  `~/Code/cydera/server` (`GET /__last_code` donne le code), et `"classement": {"url": "http://127.0.0.1:8799"}`.
- Tests Android/Python : `bash android/test/run.sh` (passent).
- Le widget GNOME ne se recharge qu'après une déconnexion / reconnexion (Wayland).

## 8. État actuel (3 décembre 2026, ~3 h du matin)

### Données et synchro PC ⇄ téléphone
- Les données de CYlvain sont dans **`~/ChronoSemestre/CYlvain/`** (téléphone : `/storage/emulated/0/ChronoSemestre/CYlvain`) :
  un sous-dossier du partage Syncthing de Chrono Semestre, déjà en place entre mon PC et mon téléphone, donc rien à
  configurer. Chrono Semestre ne lit que ses propres `sessions/`, `state/`, `subjects-ops/` et `subjects.json` : il
  ignore ce sous-dossier (vérifié : il trouve toujours ses 1 584 sessions ; CYlvain en trouve 1 593 avec l'import Cydera).
- APK reconstruit (`android/build/chrono-cydera.apk`, package `fr.cytech.chronocydera`, nom « CYlvain », icône = logo
  sur fond nuit, palette or/nuit). Signé avec une **nouvelle clé** dans `android/signing/` (ignorée par git, à
  sauvegarder : sans elle, pas de mise à jour sans désinstaller). Pas encore installé sur le téléphone.

### GitHub
- Je n'ai qu'un accès en lecture à `BerretMan/CYdera` (dépôt public de mes potes). J'ai donc **forké** le dépôt sur
  mon compte et renommé le fork **`theomaynadier/CYlvain`** : https://github.com/theomaynadier/CYlvain
  - Description : « Bro veut bosser, pas freeze son pc h24 ».
  - Branche **`CYlvain`** (branche par défaut) = tout mon projet. Ma branche locale `main` suit `origin/CYlvain`.
  - Les branches de Cydera (`main`, etc.) restent dans le fork, inchangées.
  - La branche n'a aucun historique commun avec Cydera (c'est l'historique de Chrono Semestre) : une pull request est
    impossible, elle ne fusionnera jamais dans leur `main`.
- Pour être sûr que mes potes le voient, j'ai publié une **issue troll** sur leur dépôt :
  [BerretMan/CYdera#13](https://github.com/BerretMan/CYdera/issues/13), titre « ✦ JE VOUS ANNONCE CYLVAIN ».
  Écrite dans le style prophétique de Sylvain Durif (le « Christ cosmique », « Grand Monarque », apparu au pic de
  Bugarach en 2012, l'histoire du vaisseau doré de 300 m, la « hallucination collective ») : une vision au pied du
  Bugarach m'annonce que Cydera fait geler mon PC, alors je crée CYlvain qui compte mes heures, les envoie dans LEUR
  classement et ne freeze jamais ; « si vous voyez Theo M. monter, ce n'est pas une hallucination collective, c'est
  le réveil des consciences », signé « Le Grand Monarque du chrono ». C'est de l'imitation de style, pas de vraies
  citations. Le propriétaire et les abonnés du dépôt ont été notifiés.

### Classement
- Connecté au compte qui existait déjà pour mon adresse (repris grâce à la preuve Zimbra), affiché « Theo M. ».
- Envoi seulement à partir du 2 décembre 2026 (option `depuis`). Sur le serveur : 2/12 = 4 643 s, 3/12 = 63 s.
- Classement de la semaine au dernier contrôle : Virgile C. 4 h 28, Lucas S. 2 h 38, Theo M. 1 h 18.

### Reste à faire
- Sur le téléphone : installer l'APK, autoriser « Accès à tous les fichiers », vérifier que `CYlvain/` arrive par Syncthing.
- Régler le conflit avec Cydera sur mon téléphone (« Se déconnecter » du classement là-bas, surtout pas « Supprimer »).
- Le widget GNOME n'a pas encore été vu dans la vraie barre (il faut se déconnecter / reconnecter).
- Voir comment mes potes réagissent à l'issue #13.

## 9. Règles de travail à respecter

- Ne jamais réutiliser un identifiant de Chrono Semestre (tableau du §2).
- Garder le format de fichiers compatible (Python, Android et une future version Rust lisent le même dossier).
- Code, commentaires et textes de l'appli en français.
- Plus petit changement qui résout le problème ; ne jamais affaiblir la confidentialité (ce qui est masqué n'est jamais envoyé).
- Ne jamais mettre de mot de passe ou de jeton dans le code, les logs ou un commit.
