# CYlvain

Nom technique (dossiers, commande, identifiants) : `chrono-cydera`.
Logo : `assets/cylvain-logo.png` (icône installée dans `~/.local/share/icons/hicolor/256x256/apps/io.github.chronocydera.ChronoCydera.png`), version barre du haut : `gnome-extension/chrono-cydera@cytech.local/cylvain-panel.png`.

Copie de **Chrono Semestre** (même architecture, mêmes onglets, même widget) avec en plus un onglet
**Classement** : tes temps sont envoyés au serveur de classement de **Cydera**, donc les autres élèves te voient
dans leur appli Cydera comme n'importe quel utilisateur de Cydera.

## Cohabitation avec Chrono Semestre
Les deux apps peuvent être installées et lancées en même temps : rien n'est partagé.

| | Chrono Semestre | CYlvain |
|---|---|---|
| Données | `~/ChronoSemestre` | `~/ChronoSemestre/CYlvain` |
| Config | `~/.config/chrono-semestre/` | `~/.config/chrono-cydera/` |
| Instance unique (app id) | `io.github.chronosemestre.ChronoSemestre` | `io.github.chronocydera.ChronoCydera` |
| Widget GNOME | `chrono-semestre@cytech.local` | `chrono-cydera@cytech.local` |
| Android | `fr.cytech.chronosemestre` | `fr.cytech.chronocydera` |

Au **premier lancement**, si `~/ChronoSemestre/CYlvain` n'existe pas, l'historique de `~/ChronoSemestre` (matières, sessions,
config) est copié une seule fois. Ensuite, les deux dossiers vivent séparément. Pour refaire l'import, supprime
`~/ChronoSemestre/CYlvain` (avec l'app fermée).

## Classement (onglet Classement)
- Inscription : ton adresse `prenom.nom@etu.cyu.fr`, puis le code reçu par mail (envoyé par le serveur de Cydera).
- Envoi automatique : environ 1 min après chaque changement, et toutes les 15 min (le chrono en cours compte aussi).
- Réglages « Ce que voient les autres » : mêmes options que dans Cydera, et tout ce qui est désactivé n'est jamais envoyé.
- Le serveur garde une seule version de tes jours par compte : n'utilise pas en même temps le vrai Cydera avec la
  même adresse, sinon les deux apps s'écrasent l'une l'autre.
- Serveur : celui de Cydera par défaut. Pour en changer, ajoute `"classement": {"url": "…"}` dans `~/.config/chrono-cydera/config.json`.
- `"classement": {"depuis": "AAAA-MM-JJ"}` dans la config : rien n'est envoyé avant ce jour (le serveur efface ce qu'il avait d'avant), les données locales ne bougent pas. Modifier avec l'app fermée, sinon elle réécrit sa config.

## Lancer
- Menu des applications : **CYlvain** (clic droit : *Mode discret*, *Start / pause*)
- Terminal : `chrono-cydera [--stealth | --normal | --toggle | --hide | --quit]`
  (une seule instance tourne, les commandes lui sont envoyées)
- Raccourcis globaux GNOME (Paramètres > Clavier > Raccourcis personnalisés) :
  - Super+Alt+Entrée : start/pause
  - Super+Alt+T : mode discret
  - Super+Alt+H : tout cacher (le chrono continue)

## Modes
- **Normal** : matières du semestre à gauche (clic sur CM/TD/Annale = start, re-clic = pause), gros chrono à droite, onglet **Stats**.
- **Discret** (F12) : fausse fenêtre de terminal avec les menus et les touches de l'ancien script.
  - Entrée : start/pause
  - Espace : afficher/cacher les temps
  - Échap : retour CM/TD/Annale
  - Suppr : retour aux catégories
  - `$` : enlever des minutes
  - `+` : ajouter du travail non traqué (mode normal : aussi hier ou avant-hier)
  - `²` : quitter
- Fermer la fenêtre pendant un chrono : il continue en arrière-plan (`--normal`/`--stealth` pour la ramener).

## Widget barre du haut (extension GNOME)
`gnome-extension/chrono-cydera@cytech.local`, lié dans `~/.local/share/gnome-shell/extensions/`.
Il faut se déconnecter puis se reconnecter une fois pour qu'il apparaisse (Wayland).
- Barre : icône ▶/⏸ et matière en cours. Le temps est optionnel, et tout peut être masqué pour rester discret.
- Clic : gros bouton play/pause en haut, puis la matière, le temps du jour et le total du jour, puis le changement de matière par catégorie, l'ouverture de l'app et le mode discret.
- Clic molette sur l'icône : start/pause direct.
- Commande associée : `chrono-cydera --select <matière> <CM|TD|Annale> [--start]`

## Données : `~/ChronoSemestre/CYlvain` (sous-dossier du partage Syncthing de Chrono Semestre, que Chrono Semestre ignore)
- `subjects.json` : semestres > catégories > matières, modifiable via le menu ☰ puis *Recharger* (Ctrl+R)
- `sessions/<appareil>.csv` : chaque appareil n'écrit que son fichier, et l'app fusionne tous les fichiers
- `sessions/legacy-pc.csv` : copie importée de l'ancien CSV (`tools/import_legacy.py`, ré-exécutable)
- `state/<appareil>.json` : chrono en cours, avec checkpoint toutes les 10 s pour reprendre après un crash. Servira aux widgets.

## Suite prévue
- APK Android (Kotlin) qui lit et écrit le même format dans le dossier Syncthing du téléphone, avec un widget d'écran d'accueil
- Widget dans la barre GNOME (extension) qui lit `state/*.json`
