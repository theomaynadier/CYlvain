<p align="center">
  <img src="assets/cylvain-256.png" width="180" alt="Logo CYlvain">
</p>

<h1 align="center">CYlvain</h1>

<p align="center"><i>Bro veut bosser, pas freeze son pc h24.</i> ✦</p>

**CYlvain** est un chrono de révision par matière, léger, pour GNOME (Python + GTK4/libadwaita), avec un widget
dans la barre du haut et une appli Android (avec son propre onglet Classement). Il envoie tes heures dans le **classement de Cydera** : les autres élèves
te voient dans leur appli Cydera comme n'importe quel utilisateur de Cydera, sans que tu aies à garder Cydera ouvert.

C'est une copie de **Chrono Semestre** (même architecture, mêmes onglets, même widget) avec en plus l'onglet
Classement et une direction artistique « Christ cosmique » : nuit, or et ivoire, titres en Garamond.

Nom technique (dossiers, commande, identifiants) : `chrono-cydera`.

## Captures

### Chrono
Les matières du semestre à gauche (un clic sur CM / TD / Annale lance le chrono, un second clic le met en pause), le
gros chrono à droite, avec les totaux de la matière, de la catégorie et du jour. Le grand logo peut être caché
(menu ☰ → « Afficher le grand logo »).

![Onglet Chrono](docs/screenshots/chrono.png)

### Stats
Total, moyenne par jour actif, série en cours, meilleur jour ; heures par jour, profil horaire, calendrier ; par
jour, semaine, mois, semestre ou depuis toujours.

![Onglet Stats](docs/screenshots/stats.png)

### Journal
Toutes les sessions jour par jour (chrono, ajouts manuels, retraits), avec filtre par matière et suppression
annulable.

![Onglet Journal](docs/screenshots/journal.png)

### Classement
Le classement Cydera par jour, semaine, mois ou semestre, et les réglages « Ce que voient les autres ».
*(Capture faite sur un serveur de test avec de faux élèves.)*

![Onglet Classement](docs/screenshots/classement.png)

### Mode discret
Une fausse fenêtre de terminal, pilotée au clavier (F12 pour basculer). Quand un chrono tourne, elle n'affiche
qu'un « ▸ ».

![Mode discret](docs/screenshots/discret.png)

## Comment ça marche

```
 PC (GNOME)                              Téléphone (Android)
┌────────────────────────┐               ┌────────────────────────┐
│ CYlvain (GTK)          │   Syncthing   │ CYlvain (APK)          │
│ + widget barre du haut │ ◀───────────▶ │                        │
└───────────┬────────────┘               └────────────────────────┘
            │   agrégats par jour (HTTPS)
            ▼
┌──────────────────────────────┐       ┌───────────────────────┐
│ serveur de classement Cydera │ ◀───▶ │ Cydera chez tes potes │
└──────────────────────────────┘       └───────────────────────┘
```

Syncthing synchronise le dossier `~/ChronoSemestre/CYlvain/` ; seul le PC parle au serveur (il envoie aussi le temps fait sur le téléphone).

### 1. Le chrono et les données
- Chaque appareil écrit **seulement ses propres fichiers** (`sessions/<appareil>.csv`, `state/<appareil>.json`,
  `subjects-ops/<appareil>.jsonl`) : Syncthing ne peut jamais créer de conflit, et l'appli fusionne les fichiers de
  tous les appareils.
- Les sessions ne sont jamais modifiées, seulement ajoutées (une suppression est une ligne `delete` qui annule l'autre).
- L'état est sauvegardé toutes les 10 s : après un crash, le temps est récupéré jusqu'au dernier checkpoint. Une
  session qui passe minuit est coupée en deux.
- Si un chrono tourne sur un autre appareil, l'appli affiche « Chrono en cours sur … » pour éviter de compter deux fois.

### 2. Le classement Cydera
- **Connexion** (onglet Classement) avec ton identifiant ENT, comme dans Cydera. Le serveur de Cydera reconnaît le
  titulaire d'une adresse CY grâce à une **preuve** : l'empreinte de l'identifiant interne de sa boîte mail, lisible
  seulement une fois connecté à la messagerie CY. CYlvain fait la même connexion que Cydera (portail CAS de CY, puis
  lecture du profil de la messagerie). Le mot de passe sert à cette seule connexion : il n'est **ni gardé ni
  journalisé**. Seul le jeton du compte est gardé (`~/.config/chrono-cydera/classement-compte.json`, lisible par toi seul).
  Si tu avais déjà un compte Cydera, il est repris.
- **Envoi** : uniquement des agrégats par jour (secondes, et si tu l'acceptes : secondes par matière, par heure,
  série de jours). Ce que tu masques n'est **jamais calculé ni envoyé**. CYlvain envoie environ 1 min après chaque
  changement, et toutes les 15 min pendant que le chrono tourne.
- Le serveur garde **une seule version** de tes jours par compte : chaque envoi remplace tout. Si le vrai Cydera est connecté au même compte (sur ton téléphone par exemple ; il n'a pas de bouton pour se déconnecter du classement), il écrase tes temps à chacun de ses envois. CYlvain relit donc le serveur toutes les 2 min et **réécrit par-dessus** dès que ce n'est plus ce qu'il a envoyé (rétabli en moins de 2 min, compteur affiché dans l'onglet Classement).

### 3. Le widget de la barre du haut
`gnome-extension/chrono-cydera@cytech.local` lit `state/<appareil>.json` et pilote l'appli : logo, ▶/⏸ et matière en
cours dans la barre ; au clic, gros bouton play/pause, temps du jour, changement de matière, ouverture de l'appli et
mode discret ; clic molette = start/pause direct.

### 4. Le widget « Classement » de la barre du haut
`gnome-extension/cylvain-classement@cytech.local` : une ⭐ suivie de ta place dans le classement Cydera de la semaine
(« 2e »), et un point doré quand quelqu'un bosse. Au clic : celui au-dessus de toi, toi, celui en dessous, le temps
qu'il te manque pour passer devant et ton avance, puis qui est en train de bosser. Actualisé toutes les 10 min (et
« Actualiser » à la main). « Qui bosse » = temps du jour en hausse par rapport au relevé d'il y a 5 à 45 min (le
serveur ne donne que des totaux) : visible à partir du 2e relevé. Il ne lit que l'identifiant public de ton compte,
jamais le jeton.

Il se place **à gauche de la barre, juste après le widget Claude**. Menu → **Réglages…** (ou l'appli Extensions) :
période (jour, semaine, mois, semestre), nombre de voisins (1 à 3), fréquence (5, 10, 15 ou 30 min) ; dans la barre :
ton temps, l'écart avec celui au-dessus, le point « quelqu'un bosse » ; dans le menu : écarts, qui bosse, podium,
évolution de ta place, ton temps du jour, stats du classement (élèves, moyenne, 1er), ta série et ta matière
principale (si elles sont publiques). Réglages dans `~/.config/chrono-cydera/classement-widget.json`, appliqués tout de suite.

## Installation

### PC (Ubuntu / GNOME)
Il faut le Python du système avec `python3-gi`, `gir1.2-gtk-4.0` et `gir1.2-adw-1`.

```bash
git clone -b CYlvain https://github.com/theomaynadier/CYlvain.git ~/Code/chrono-cydera
```

```bash
cd ~/Code/chrono-cydera && ./chrono-cydera
```

Lanceur et icône dans le menu des applications :

```bash
cp io.github.chronocydera.ChronoCydera.desktop ~/.local/share/applications/ && install -D assets/cylvain-256.png ~/.local/share/icons/hicolor/256x256/apps/io.github.chronocydera.ChronoCydera.png
```

Widgets de la barre du haut (chrono et classement, visibles après une déconnexion / reconnexion) :

```bash
ln -sfn "$PWD/gnome-extension/chrono-cydera@cytech.local" ~/.local/share/gnome-shell/extensions/ && gnome-extensions enable chrono-cydera@cytech.local
```

```bash
ln -sfn "$PWD/gnome-extension/cylvain-classement@cytech.local" ~/.local/share/gnome-shell/extensions/ && gnome-extensions enable cylvain-classement@cytech.local
```

Le lanceur et le widget supposent que le dépôt est dans `~/Code/chrono-cydera` (sinon, corrige `Exec=` dans le
`.desktop` et `LAUNCHER` dans `extension.js`).

### Android
**[⬇ Télécharger cylvain.apk](https://github.com/theomaynadier/CYlvain/releases/latest/download/cylvain.apk)**
(dernière version, voir les [releases](https://github.com/theomaynadier/CYlvain/releases)).

Sur le téléphone aussi, l'onglet **Classement** se connecte avec l'identifiant ENT et envoie tes temps ; règle « Compter à partir du » comme sur le PC, puisque le PC et le téléphone envoient tous les deux les mêmes données synchronisées.

Pour le reconstruire : `android/build.sh` construit `android/build/chrono-cydera.apk` (Java pur, sans Gradle ; il faut le SDK dans
`~/Android/Sdk`, build-tools 35.0.0, platform android-35). Au premier lancement, autorise « Accès à tous les fichiers ».

### Inscription au classement en ligne de commande
```bash
python3 tools/classement_login.py
```
(identifiant et mot de passe ENT demandés au clavier ; `--env` lit `CYU_USER` / `CYU_PASS` dans `~/.cours_cyu.env`).

## Utilisation

- Menu des applications : **CYlvain** (clic droit : *Mode discret*, *Start / pause*).
- Terminal : `chrono-cydera [--stealth | --normal | --toggle | --hide | --quit]`, et
  `chrono-cydera --select <matière> <CM|TD|Annale> [--start]`. Une seule instance tourne : les commandes lui sont envoyées.
- Raccourcis globaux GNOME conseillés (Paramètres > Clavier > Raccourcis personnalisés) : Super+Alt+Entrée
  (`--toggle`), Super+Alt+T (`--stealth`), Super+Alt+H (`--hide`).
- Dans l'appli : Entrée = start/pause, Espace = masquer les temps, `$` ou − = enlever des minutes, + = ajouter du
  travail non chronométré (aujourd'hui, hier, avant-hier), F12 = mode discret, ² ou Ctrl+Q = quitter, Ctrl+R = recharger.
- Mode discret : Entrée start/pause, Espace afficher les temps, Échap retour CM/TD/Annale, Suppr retour aux
  catégories, `$` enlever, `+` ajouter, `²` quitter.
- Fermer la fenêtre pendant un chrono le laisse tourner en arrière-plan.

## Cohabitation avec Chrono Semestre
Les deux applis peuvent être installées et lancées en même temps.

| | Chrono Semestre | CYlvain |
|---|---|---|
| Données | `~/ChronoSemestre` | `~/ChronoSemestre/CYlvain` |
| Config | `~/.config/chrono-semestre/` | `~/.config/chrono-cydera/` |
| Instance unique (app id) | `io.github.chronosemestre.ChronoSemestre` | `io.github.chronocydera.ChronoCydera` |
| Widget GNOME | `chrono-semestre@cytech.local` | `chrono-cydera@cytech.local` |
| Android | `fr.cytech.chronosemestre` | `fr.cytech.chronocydera` |

Les données de CYlvain sont un **sous-dossier du partage Syncthing de Chrono Semestre** : rien à configurer, et
Chrono Semestre l'ignore (il ne lit que ses propres `sessions/`, `state/`, `subjects-ops/` et `subjects.json`).
Au premier lancement, si `~/ChronoSemestre/CYlvain` n'existe pas, l'historique de Chrono Semestre y est copié une
seule fois ; ensuite les deux vivent séparément.

## Réglages (`~/.config/chrono-cydera/config.json`)
À modifier appli fermée (sinon elle réécrit sa config).
- `"classement": {"depuis": "AAAA-MM-JJ"}` : rien n'est envoyé avant ce jour (le serveur efface ce qu'il avait d'avant ;
  les données locales ne bougent pas).
- `"classement": {"url": "…"}` : autre serveur de classement (https, ou http sur localhost pour les tests).
- `"show_emblem": false` : cache le grand logo (aussi dans le menu ☰).

Pour recopier dans CYlvain un jour fait sur le vrai Cydera (ouvre Cydera pour qu'il l'envoie, puis vite) :
`python3 tools/import_cydera.py AAAA-MM-JJ`.

## Pour les curieux
- Le fonctionnement interne détaillé est dans [CLAUDE.md](CLAUDE.md) et [docs/SYNC.md](docs/SYNC.md).
- Quelques micro easter eggs se cachent dans l'interface. ✦
