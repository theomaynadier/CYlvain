// Réglages du widget Classement, partagés par extension.js et prefs.js (GLib seulement).
// Fichier : ~/.config/chrono-cydera/classement-widget.json (lisible et modifiable à la main).
import GLib from 'gi://GLib';

export const FICHIER = `${GLib.get_home_dir()}/.config/chrono-cydera/classement-widget.json`;

export const PERIODES = [['day', 'Jour'], ['week', 'Semaine'], ['month', 'Mois'], ['semester', 'Semestre']];
export const FREQUENCES = [5, 10, 15, 30];

export const DEFAUTS = {
    periode: 'week',
    voisins: 1,              // combien au-dessus et en dessous (1 à 3)
    frequence: 10,           // minutes entre deux relevés
    barre_temps: false,      // « 2e · 3h16 »
    barre_ecart: false,      // « 2e ↑4h08 »
    barre_point: true,       // point doré quand quelqu'un bosse
    menu_ecarts: true,       // temps pour passer devant / avance
    menu_bosse: true,        // qui bosse en ce moment
    menu_podium: false,      // les 3 premiers
    menu_jour: false,        // mon temps aujourd'hui et ma place du jour
    menu_evolution: true,    // places gagnées / perdues depuis le relevé précédent
    menu_stats: false,       // nombre d'élèves, moyenne, temps du 1er
    menu_profil: false,      // ma série et ma matière principale (si publiques)
};

export function lire() {
    try {
        const [ok, bytes] = GLib.file_get_contents(FICHIER);
        if (ok)
            return Object.assign({}, DEFAUTS, JSON.parse(new TextDecoder().decode(bytes)));
    } catch (e) { /* fichier absent ou illisible : défauts */ }
    return Object.assign({}, DEFAUTS);
}

export function ecrire(r) {
    GLib.mkdir_with_parents(GLib.path_get_dirname(FICHIER), 0o700);
    GLib.file_set_contents(FICHIER, JSON.stringify(r, null, 2));
}
