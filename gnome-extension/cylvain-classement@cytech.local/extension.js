// CYlvain — widget « Classement » de la barre du haut.
// Toutes les 10 min : ma place dans le classement Cydera de la semaine, celui au-dessus et celui en dessous,
// et qui est en train de bosser (temps du jour qui a augmenté depuis le relevé précédent).
// Lit seulement l'identifiant public du compte CYlvain (jamais le jeton) ; GET /top est public.
import Clutter from 'gi://Clutter';
import St from 'gi://St';
import GLib from 'gi://GLib';
import Gio from 'gi://Gio';
import {Extension} from 'resource:///org/gnome/shell/extensions/extension.js';
import * as Main from 'resource:///org/gnome/shell/ui/main.js';
import * as PanelMenu from 'resource:///org/gnome/shell/ui/panelMenu.js';
import * as PopupMenu from 'resource:///org/gnome/shell/ui/popupMenu.js';

import {voisins, bossent, fmtH, rangTxt, historique} from './logic.js';
import {compte, top, newSession, readJson, writeJson} from './api.js';

const REFRESH_S = 10 * 60;
const CACHE = `${GLib.get_home_dir()}/.cache/chrono-cydera/classement-widget.json`;
const LAUNCHER = `${GLib.get_home_dir()}/Code/chrono-cydera/chrono-cydera`;

export default class CylvainClassement extends Extension {
    enable() {
        this._session = newSession();
        this._cancel = new Gio.Cancellable();
        this._button = new PanelMenu.Button(0.5, 'Classement CYlvain');
        const box = new St.BoxLayout({style_class: 'cyc-panel', y_align: Clutter.ActorAlign.CENTER});
        box.add_child(new St.Icon({icon_name: 'starred-symbolic', style_class: 'system-status-icon cyc-star'}));
        this._label = new St.Label({text: '…', y_align: Clutter.ActorAlign.CENTER, style_class: 'cyc-label'});
        this._dot = new St.Label({text: ' ●', y_align: Clutter.ActorAlign.CENTER, style_class: 'cyc-dot', visible: false});
        box.add_child(this._label);
        box.add_child(this._dot);
        this._button.add_child(box);

        const m = this._button.menu;
        this._title = new PopupMenu.PopupMenuItem('Classement de la semaine', {reactive: false, style_class: 'cyc-title'});
        m.addMenuItem(this._title);
        this._rows = new PopupMenu.PopupMenuSection();
        m.addMenuItem(this._rows);
        m.addMenuItem(new PopupMenu.PopupSeparatorMenuItem());
        this._now = new PopupMenu.PopupMenuItem('', {reactive: false, style_class: 'cyc-now'});
        this._now.label.clutter_text.line_wrap = true;
        m.addMenuItem(this._now);
        m.addMenuItem(new PopupMenu.PopupSeparatorMenuItem());
        this._stamp = new PopupMenu.PopupMenuItem('', {reactive: false, style_class: 'cyc-stamp'});
        m.addMenuItem(this._stamp);
        m.addAction('Actualiser', () => this._refresh());
        m.addAction('Ouvrir CYlvain', () => {
            try { Gio.Subprocess.new([LAUNCHER, '--normal'], Gio.SubprocessFlags.NONE); } catch (e) { logError(e, 'cylvain-classement'); }
        });

        Main.panel.addToStatusArea(this.uuid, this._button);
        this._refresh();
        this._timer = GLib.timeout_add_seconds(GLib.PRIORITY_DEFAULT, REFRESH_S, () => { this._refresh(); return GLib.SOURCE_CONTINUE; });
    }

    disable() {
        if (this._timer) GLib.source_remove(this._timer);
        this._timer = null;
        this._cancel?.cancel();
        this._cancel = null;
        this._session?.abort();
        this._session = null;
        this._button?.destroy();
        this._button = null;
    }

    async _refresh() {
        const {url, id} = compte();
        if (!id) {
            this._label.text = '—';
            this._dot.visible = false;
            this._rows.removeAll();
            this._title.label.text = 'Pas connecté au classement';
            this._now.label.text = 'Connecte-toi dans l\'onglet Classement de CYlvain.';
            return;
        }
        let week, day;
        try {
            [week, day] = await Promise.all([top(this._session, url, 'week', this._cancel), top(this._session, url, 'day', this._cancel)]);
        } catch (e) {
            if (!this._button) return;          // désactivé pendant la requête
            this._stamp.label.text = `Hors ligne : ${e.message}`;
            return;
        }
        if (!this._button) return;

        // qui bosse : temps du jour comparé au plus ancien relevé des 45 dernières minutes (gardé sur disque).
        // CYlvain envoie toutes les 15 min et Cydera toutes les 10 min : comparer à 10 min d'écart en raterait.
        const cur = Object.fromEntries((day.entries ?? []).map(e => [e.id, e.secs]));
        const nowS = GLib.get_real_time() / 1e6;
        const {ref, hist} = historique(readJson(CACHE)?.hist, day.from, nowS, cur);
        writeJson(CACHE, {hist});
        const prevOk = ref !== null;
        const working = bossent(ref, cur);

        const entries = week.entries ?? [];
        const v = voisins(entries, id);
        this._label.text = v.rank ? rangTxt(v.rank) : '—';
        this._dot.visible = working.size > 0;
        this._title.label.text = `Classement de la semaine · ${entries.length} élève${entries.length > 1 ? 's' : ''}`;

        this._rows.removeAll();
        const row = (e, rank, mine) => {
            const it = new PopupMenu.PopupBaseMenuItem({reactive: false, style_class: mine ? 'cyc-row cyc-me' : 'cyc-row'});
            const b = new St.BoxLayout({x_expand: true});
            b.add_child(new St.Label({text: `${rank}.`, style_class: 'cyc-rank'}));
            b.add_child(new St.Label({text: mine ? `${e.name} (toi)` : e.name, x_expand: true, style_class: 'cyc-name'}));
            if (working.has(e.id))
                b.add_child(new St.Label({text: '● bosse', style_class: 'cyc-working'}));
            b.add_child(new St.Label({text: fmtH(e.secs), style_class: 'cyc-time'}));
            it.add_child(b);
            this._rows.addMenuItem(it);
        };
        if (v.rank) {
            if (v.above) row(v.above, v.rank - 1, false);
            row(v.mine, v.rank, true);
            if (v.below) row(v.below, v.rank + 1, false);
            const gaps = [];
            if (v.above) gaps.push(`↑ ${fmtH(v.above.secs - v.mine.secs)} pour passer ${v.above.name}`);
            if (v.below) gaps.push(`↓ ${fmtH(v.mine.secs - v.below.secs)} d'avance sur ${v.below.name}`);
            if (!v.above) gaps.push('✦ Tu guides la galaxie cette semaine');
            const g = new PopupMenu.PopupMenuItem(gaps.join('\n'), {reactive: false, style_class: 'cyc-gap'});
            this._rows.addMenuItem(g);
        } else {
            if (v.above) row(v.above, entries.length, false);
            this._rows.addMenuItem(new PopupMenu.PopupMenuItem('Pas encore classé cette semaine : lance le chrono !', {reactive: false}));
        }

        const names = entries.concat(day.entries ?? []).filter((e, i, a) => working.has(e.id) && a.findIndex(x => x.id === e.id) === i)
            .map(e => e.id === id ? 'toi' : e.name);
        this._now.label.text = !prevOk && working.size === 0
            ? 'Qui bosse en ce moment : visible au prochain relevé (10 min).'
            : names.length ? `En train de bosser : ${names.join(', ')}` : 'Personne ne bosse en ce moment.';
        this._stamp.label.text = `Mis à jour à ${GLib.DateTime.new_now_local().format('%H:%M')} · toutes les 10 min`;
    }
}
