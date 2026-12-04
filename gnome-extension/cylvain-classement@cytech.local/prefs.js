// Fenêtre de réglages du widget Classement : ce qui s'affiche dans la barre et dans le menu.
// Chaque changement est écrit tout de suite dans reglages.js → FICHIER ; le widget le relit aussitôt.
import Adw from 'gi://Adw';
import Gtk from 'gi://Gtk';
import {ExtensionPreferences} from 'resource:///org/gnome/Shell/Extensions/js/extensions/prefs.js';

import * as Reglages from './reglages.js';

export default class CylvainClassementPrefs extends ExtensionPreferences {
    fillPreferencesWindow(window) {
        const r = Reglages.lire();
        const save = () => Reglages.ecrire(r);
        window.set_default_size(560, 760);

        const page = new Adw.PreferencesPage({title: 'Classement', icon_name: 'starred-symbolic'});
        window.add(page);

        const sw = (group, key, title, subtitle = '') => {
            const row = new Adw.SwitchRow({title, subtitle, active: !!r[key]});
            row.connect('notify::active', () => { r[key] = row.active; save(); });
            group.add(row);
        };
        const combo = (group, title, subtitle, labels, index, onPick) => {
            const row = new Adw.ComboRow({title, subtitle, model: Gtk.StringList.new(labels), selected: Math.max(0, index)});
            row.connect('notify::selected', () => { onPick(row.selected); save(); });
            group.add(row);
        };

        const g1 = new Adw.PreferencesGroup({title: 'Classement', description: 'Ce que le widget suit.'});
        page.add(g1);
        combo(g1, 'Période', 'Classement du jour, de la semaine, du mois ou du semestre',
            Reglages.PERIODES.map(p => p[1]), Reglages.PERIODES.findIndex(p => p[0] === r.periode), i => { r.periode = Reglages.PERIODES[i][0]; });
        const spin = new Adw.SpinRow({title: 'Voisins affichés', subtitle: 'Combien au-dessus et en dessous de toi',
            adjustment: new Gtk.Adjustment({lower: 1, upper: 3, step_increment: 1, value: r.voisins})});
        spin.connect('notify::value', () => { r.voisins = spin.value; save(); });
        g1.add(spin);
        combo(g1, 'Actualisation', 'Toutes les…', Reglages.FREQUENCES.map(m => `${m} min`),
            Reglages.FREQUENCES.indexOf(r.frequence), i => { r.frequence = Reglages.FREQUENCES[i]; });

        const g2 = new Adw.PreferencesGroup({title: 'Dans la barre', description: 'À côté de l\'étoile et de ta place.'});
        page.add(g2);
        sw(g2, 'barre_temps', 'Mon temps', '« 2e · 3h16 »');
        sw(g2, 'barre_ecart', 'Écart avec celui au-dessus', '« 2e ↑4h08 »');
        sw(g2, 'barre_point', 'Point doré quand quelqu\'un bosse');

        const g3 = new Adw.PreferencesGroup({title: 'Dans le menu', description: 'Ce qui s\'affiche au clic.'});
        page.add(g3);
        sw(g3, 'menu_ecarts', 'Écarts', 'Temps pour passer devant, avance sur celui derrière');
        sw(g3, 'menu_bosse', 'Qui bosse en ce moment', 'Temps du jour en hausse depuis un relevé précédent');
        sw(g3, 'menu_podium', 'Podium', 'Les 3 premiers');
        sw(g3, 'menu_evolution', 'Évolution de ma place', 'Places gagnées ou perdues depuis le relevé précédent');
        sw(g3, 'menu_jour', 'Mon temps aujourd\'hui', 'Et ma place dans le classement du jour');
        sw(g3, 'menu_stats', 'Stats du classement', 'Nombre d\'élèves, moyenne, temps du 1er');
        sw(g3, 'menu_profil', 'Ma série et ma matière principale',
            'Seulement si elles sont publiques dans « Ce que voient les autres » de CYlvain');
    }
}
