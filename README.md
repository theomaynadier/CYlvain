# Chrono Semestre

Tracker de temps de travail par matière, en app GNOME native (GTK4 + libadwaita, Python système).
Successeur de `~/Documents/chrono_semestres.py` et du site Flask `app_semestres.py`. Les anciens fichiers restent intacts.

## Lancer
- Menu des applications : **Chrono Semestre** (clic droit : *Mode discret*, *Start / pause*)
- Terminal : `chrono-semestre [--stealth | --normal | --toggle | --hide | --quit]`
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
`gnome-extension/chrono-semestre@cytech.local`, lié dans `~/.local/share/gnome-shell/extensions/`.
Il faut se déconnecter puis se reconnecter une fois pour qu'il apparaisse (Wayland).
- Barre : icône ▶/⏸ et matière en cours. Le temps est optionnel, et tout peut être masqué pour rester discret.
- Clic : gros bouton play/pause en haut, puis la matière, le temps du jour et le total du jour, puis le changement de matière par catégorie, l'ouverture de l'app et le mode discret.
- Clic molette sur l'icône : start/pause direct.
- Commande associée : `chrono-semestre --select <matière> <CM|TD|Annale> [--start]`

## Données : `~/ChronoSemestre` (dossier à partager avec Syncthing)
- `subjects.json` : semestres > catégories > matières, modifiable via le menu ☰ puis *Recharger* (Ctrl+R)
- `sessions/<appareil>.csv` : chaque appareil n'écrit que son fichier, et l'app fusionne tous les fichiers
- `sessions/legacy-pc.csv` : copie importée de l'ancien CSV (`tools/import_legacy.py`, ré-exécutable)
- `state/<appareil>.json` : chrono en cours, avec checkpoint toutes les 10 s pour reprendre après un crash. Servira aux widgets.

## Suite prévue
- APK Android (Kotlin) qui lit et écrit le même format dans le dossier Syncthing du téléphone, avec un widget d'écran d'accueil
- Widget dans la barre GNOME (extension) qui lit `state/*.json`
