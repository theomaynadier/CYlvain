// CYlvain — widget « Classement » de la barre du haut (à gauche, juste après le widget Claude).
// Ma place dans le classement Cydera, mes voisins, et qui est en train de bosser (temps du jour en hausse
// depuis un relevé précédent). Ce qui s'affiche se règle dans « Réglages… » (prefs.js, reglages.js).
// Lit seulement l'identifiant public du compte CYlvain (jamais le jeton) ; GET /top et /u/<id> sont publics.
import Clutter from 'gi://Clutter';
import St from 'gi://St';
import GLib from 'gi://GLib';
import Gio from 'gi://Gio';
import {Extension} from 'resource:///org/gnome/shell/extensions/extension.js';
import * as Main from 'resource:///org/gnome/shell/ui/main.js';
import * as PanelMenu from 'resource:///org/gnome/shell/ui/panelMenu.js';
import * as PopupMenu from 'resource:///org/gnome/shell/ui/popupMenu.js';

import {voisins, fenetre, bossent, fmtH, rangTxt, historique, stats, evolution, matierePrincipale} from './logic.js';
import {compte, top, profil, newSession, readJson, writeJson} from './api.js';
import * as Reglages from './reglages.js';

const CACHE = `${GLib.get_home_dir()}/.cache/chrono-cydera/classement-widget.json`;
const LAUNCHER = `${GLib.get_home_dir()}/Code/chrono-cydera/chrono-cydera`;
const CLAUDE = 'claude-usage@cytech.local';
const NOM_PERIODE = {day: 'du jour', week: 'de la semaine', month: 'du mois', semester: 'du semestre'};

export default class CylvainClassement extends Extension {
    enable() {
        this._session = newSession();
        this._cancel = new Gio.Cancellable();
        this._r = Reglages.lire();
        this._button = new PanelMenu.Button(0.5, 'Classement CYlvain');
        const box = new St.BoxLayout({style_class: 'cyc-panel', y_align: Clutter.ActorAlign.CENTER});
        box.add_child(new St.Icon({icon_name: 'starred-symbolic', style_class: 'system-status-icon cyc-star'}));
        this._label = new St.Label({text: '…', y_align: Clutter.ActorAlign.CENTER, style_class: 'cyc-label'});
        this._dot = new St.Label({text: ' ●', y_align: Clutter.ActorAlign.CENTER, style_class: 'cyc-dot', visible: false});
        box.add_child(this._label);
        box.add_child(this._dot);
        this._button.add_child(box);

        const m = this._button.menu;
        this._content = new PopupMenu.PopupMenuSection();
        m.addMenuItem(this._content);
        m.addMenuItem(new PopupMenu.PopupSeparatorMenuItem());
        this._stamp = new PopupMenu.PopupMenuItem('', {reactive: false, style_class: 'cyc-stamp'});
        m.addMenuItem(this._stamp);
        m.addAction('Actualiser', () => this._refresh());
        m.addAction('Réglages…', () => this.openPreferences());
        m.addAction('Ouvrir CYlvain', () => {
            try { Gio.Subprocess.new([LAUNCHER, '--normal'], Gio.SubprocessFlags.NONE); } catch (e) { logError(e, 'cylvain-classement'); }
        });

        // À gauche, juste après le widget Claude ; recalé une fois toutes les extensions chargées.
        Main.panel.addToStatusArea(this.uuid, this._button, 2, 'left');
        this._place = GLib.idle_add(GLib.PRIORITY_LOW, () => { this._place = null; this._placer(); return GLib.SOURCE_REMOVE; });

        // Réglages modifiés (fenêtre de réglages ou à la main) : appliqués tout de suite.
        this._monitor = Gio.File.new_for_path(Reglages.FICHIER).monitor_file(Gio.FileMonitorFlags.NONE, null);
        this._monitor.connect('changed', (_m, _f, _o, ev) => {
            if (ev !== Gio.FileMonitorEvent.CHANGES_DONE_HINT && ev !== Gio.FileMonitorEvent.CREATED) return;
            this._r = Reglages.lire();
            this._planifier();
            this._refresh();
        });
        this._planifier();
        this._refresh();
    }

    disable() {
        if (this._timer) GLib.source_remove(this._timer);
        if (this._place) GLib.source_remove(this._place);
        this._timer = this._place = null;
        this._monitor?.cancel();
        this._monitor = null;
        this._cancel?.cancel();
        this._cancel = null;
        this._session?.abort();
        this._session = null;
        this._button?.destroy();
        this._button = null;
    }

    _placer() {
        const claude = Main.panel.statusArea[CLAUDE];
        const left = Main.panel._leftBox;
        if (!this._button || !claude || claude.container.get_parent() !== left) return;
        const i = left.get_children().indexOf(claude.container);
        left.set_child_at_index(this._button.container, i + 1);
    }

    _planifier() {
        if (this._timer) GLib.source_remove(this._timer);
        const min = Reglages.FREQUENCES.includes(this._r.frequence) ? this._r.frequence : 10;
        this._timer = GLib.timeout_add_seconds(GLib.PRIORITY_DEFAULT, min * 60, () => { this._refresh(); return GLib.SOURCE_CONTINUE; });
    }

    _ligne(text, style) {
        const it = new PopupMenu.PopupMenuItem(text, {reactive: false, style_class: style});
        it.label.clutter_text.line_wrap = true;
        this._content.addMenuItem(it);
    }

    _rang(e, rank, mine, working) {
        const it = new PopupMenu.PopupBaseMenuItem({reactive: false, style_class: mine ? 'cyc-row cyc-me' : 'cyc-row'});
        const b = new St.BoxLayout({x_expand: true});
        b.add_child(new St.Label({text: `${rank}.`, style_class: 'cyc-rank'}));
        b.add_child(new St.Label({text: mine ? `${e.name} (toi)` : e.name, x_expand: true, style_class: 'cyc-name'}));
        if (working.has(e.id))
            b.add_child(new St.Label({text: '● bosse', style_class: 'cyc-working'}));
        b.add_child(new St.Label({text: fmtH(e.secs), style_class: 'cyc-time'}));
        it.add_child(b);
        this._content.addMenuItem(it);
    }

    async _refresh() {
        const r = this._r;
        const {url, id} = compte();
        if (!id) {
            this._label.text = '—';
            this._dot.visible = false;
            this._content.removeAll();
            this._ligne('Pas connecté au classement', 'cyc-title');
            this._ligne('Connecte-toi dans l\'onglet Classement de CYlvain.', 'cyc-now');
            return;
        }
        const periode = Reglages.PERIODES.some(p => p[0] === r.periode) ? r.periode : 'week';
        let main, day, prof = null;
        try {
            [main, day] = await Promise.all([top(this._session, url, periode, this._cancel),
                periode === 'day' ? null : top(this._session, url, 'day', this._cancel)]);
            day ??= main;
            if (r.menu_profil)
                prof = await profil(this._session, url, id, this._cancel).catch(() => null);
        } catch (e) {
            if (!this._button) return;          // désactivé pendant la requête
            this._stamp.label.text = `Hors ligne : ${e.message}`;
            return;
        }
        if (!this._button) return;

        // Qui bosse : temps du jour comparé au plus ancien relevé des 45 dernières minutes (gardé sur disque).
        const cur = Object.fromEntries((day.entries ?? []).map(e => [e.id, e.secs]));
        const nowS = GLib.get_real_time() / 1e6;
        const cache = readJson(CACHE) ?? {};
        const {ref, hist} = historique(cache.hist, day.from, nowS, cur);
        const working = bossent(ref, cur);

        const entries = main.entries ?? [];
        const v = voisins(entries, id);
        // Évolution de ma place : comparée au rang retenu au relevé précédent (même période, même plage).
        const cle = `${periode}:${main.from}`;
        const avant = cache.rangs?.[cle] ?? null;
        writeJson(CACHE, {hist, rangs: {[cle]: v.rank || null}});

        // ---------- barre ----------
        let txt = v.rank ? rangTxt(v.rank) : '—';
        if (v.rank && r.barre_temps) txt += ` · ${fmtH(v.mine.secs)}`;
        if (v.rank && r.barre_ecart && v.above) txt += ` ↑${fmtH(v.above.secs - v.mine.secs)}`;
        this._label.text = txt;
        this._dot.visible = r.barre_point && working.size > 0;

        // ---------- menu ----------
        this._content.removeAll();
        this._ligne(`Classement ${NOM_PERIODE[periode]} · ${main.from} → ${main.to}`, 'cyc-title');
        if (r.menu_podium && entries.length) {
            this._ligne('Podium', 'cyc-section');
            entries.slice(0, 3).forEach((e, k) => this._rang(e, k + 1, e.id === id, working));
            this._ligne('Autour de toi', 'cyc-section');
        }
        const win = fenetre(entries, id, Math.min(3, Math.max(1, r.voisins | 0)));
        if (win.length) {
            for (const w of win) this._rang(w.e, w.rank, w.mine, working);
        } else {
            if (entries.length) this._rang(entries[entries.length - 1], entries.length, false, working);
            this._ligne('Pas encore classé sur cette période : lance le chrono !', 'cyc-gap');
        }
        if (v.rank && r.menu_ecarts) {
            const gaps = [];
            if (v.above) gaps.push(`↑ ${fmtH(v.above.secs - v.mine.secs)} pour passer ${v.above.name}`);
            else gaps.push('✦ Tu guides la galaxie');
            if (v.below) gaps.push(`↓ ${fmtH(v.mine.secs - v.below.secs)} d'avance sur ${v.below.name}`);
            this._ligne(gaps.join('\n'), 'cyc-gap');
        }
        if (r.menu_evolution) {
            const ev = evolution(avant, v.rank || null);
            if (ev) this._ligne(`Depuis le relevé précédent : ${ev}`, 'cyc-gap');
        }
        if (r.menu_jour && periode !== 'day') {
            const vd = voisins(day.entries ?? [], id);
            this._ligne(vd.rank ? `Aujourd'hui : ${fmtH(vd.mine.secs)} · ${rangTxt(vd.rank)} sur ${vd.total}` : 'Aujourd\'hui : pas encore de temps', 'cyc-now');
        }
        if (r.menu_stats && entries.length) {
            const s = stats(entries);
            this._ligne(`${s.n} élève${s.n > 1 ? 's' : ''} · moyenne ${fmtH(s.moyenne)} · 1er ${fmtH(s.max)}`, 'cyc-now');
        }
        if (r.menu_profil) {
            const parts = [];
            if (prof?.streak != null) parts.push(`série de ${prof.streak} jour${prof.streak > 1 ? 's' : ''}`);
            const mp = matierePrincipale(prof?.subjects, main.from, main.to);
            if (mp) parts.push(`surtout ${mp.matiere} (${fmtH(mp.secs)})`);
            this._ligne(parts.length ? `Toi : ${parts.join(' · ')}`
                : 'Série et matières : active-les dans « Ce que voient les autres » de CYlvain', 'cyc-now');
        }
        if (r.menu_bosse) {
            const names = entries.concat(day.entries ?? []).filter((e, i, a) => working.has(e.id) && a.findIndex(x => x.id === e.id) === i)
                .map(e => e.id === id ? 'toi' : e.name);
            this._ligne(ref === null && working.size === 0
                ? 'Qui bosse en ce moment : visible au prochain relevé.'
                : names.length ? `En train de bosser : ${names.join(', ')}` : 'Personne ne bosse en ce moment.', 'cyc-now');
        }
        const min = Reglages.FREQUENCES.includes(r.frequence) ? r.frequence : 10;
        this._stamp.label.text = `Mis à jour à ${GLib.DateTime.new_now_local().format('%H:%M')} · toutes les ${min} min`;
    }
}
