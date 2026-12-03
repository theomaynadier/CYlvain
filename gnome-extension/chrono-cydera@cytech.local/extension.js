// CYlvain — widget de la barre du haut.
// Lit ~/ChronoSemestre/CYlvain/state/<appareil>.json (écrit par l'app) et pilote l'app
// avec `chrono-cydera --toggle / --select / --normal / --stealth`.
import Clutter from 'gi://Clutter';
import St from 'gi://St';
import GLib from 'gi://GLib';
import Gio from 'gi://Gio';
import {Extension} from 'resource:///org/gnome/shell/extensions/extension.js';
import * as Main from 'resource:///org/gnome/shell/ui/main.js';
import * as PanelMenu from 'resource:///org/gnome/shell/ui/panelMenu.js';
import * as PopupMenu from 'resource:///org/gnome/shell/ui/popupMenu.js';

const HOME = GLib.get_home_dir();
const DATA_DIR = `${HOME}/ChronoSemestre/CYlvain`;
const APP_CFG = `${HOME}/.config/chrono-cydera/config.json`;
const WIDGET_CFG = `${HOME}/.config/chrono-cydera/widget.json`;
const LAUNCHER = `${HOME}/Code/chrono-cydera/chrono-cydera`;
const STALE_S = 30;   // au-delà, l'app ne tourne plus (crash / fermée de force)

function readJson(path) {
    try {
        const [ok, bytes] = GLib.file_get_contents(path);
        return ok ? JSON.parse(new TextDecoder().decode(bytes)) : null;
    } catch (e) {
        return null;
    }
}

function fmt(sec) {
    sec = Math.max(0, Math.floor(sec));
    const h = Math.floor(sec / 3600), m = Math.floor(sec % 3600 / 60), s = sec % 60;
    return `${h}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
}

function parseLocal(iso) {
    return iso ? GLib.DateTime.new_from_iso8601(iso, GLib.TimeZone.new_local()) : null;
}

export default class ChronoCyderaWidget extends Extension {
    enable() {
        const appCfg = readJson(APP_CFG) ?? {};
        this._stateFile = `${DATA_DIR}/state/${appCfg.device ?? 'pc'}.json`;
        this._prefs = Object.assign({showSubject: true, showTime: false}, readJson(WIDGET_CFG) ?? {});
        this._state = null;
        this._lastSubjectsKey = '';

        this._button = new PanelMenu.Button(0.5, 'CYlvain');
        const box = new St.BoxLayout({style_class: 'chrono-panel', y_align: Clutter.ActorAlign.CENTER});
        this._icon = new St.Icon({icon_name: 'media-playback-start-symbolic', style_class: 'system-status-icon'});
        this._label = new St.Label({text: '', y_align: Clutter.ActorAlign.CENTER, style_class: 'chrono-label'});
        // Logo CYlvain devant l'icône d'état (distingue ce widget de celui de Chrono Semestre)
        const logo = new St.Icon({
            gicon: Gio.FileIcon.new(this.dir.get_child('cylvain-panel.png')),
            style_class: 'system-status-icon cylvain-logo',
        });
        box.add_child(logo);
        box.add_child(this._icon);
        box.add_child(this._label);
        this._button.add_child(box);
        // Clic milieu = start/pause direct sans ouvrir le menu
        this._button.connect('button-press-event', (_a, ev) => {
            if (ev.get_button() === 2) {
                this._run(['--toggle']);
                return Clutter.EVENT_STOP;
            }
            return Clutter.EVENT_PROPAGATE;
        });

        this._buildMenu();
        Main.panel.addToStatusArea(this.uuid, this._button, 1, 'right');

        this._poll();
        this._timer = GLib.timeout_add_seconds(GLib.PRIORITY_DEFAULT, 1, () => {
            this._poll();
            return GLib.SOURCE_CONTINUE;
        });
    }

    disable() {
        if (this._timer)
            GLib.source_remove(this._timer);
        if (this._soon)
            GLib.source_remove(this._soon);
        this._timer = this._soon = null;
        this._button?.destroy();
        this._button = null;
    }

    // ---------- menu ----------
    _buildMenu() {
        const menu = this._button.menu;

        // Play / pause en haut, gros et centré
        const top = new PopupMenu.PopupBaseMenuItem({reactive: false, can_focus: false});
        const col = new St.BoxLayout({vertical: true, x_expand: true, style_class: 'chrono-card'});
        this._playBtn = new St.Button({
            style_class: 'chrono-play', can_focus: true, x_align: Clutter.ActorAlign.CENTER,
            child: new St.Icon({icon_name: 'media-playback-start-symbolic', icon_size: 28}),
        });
        this._playBtn.connect('clicked', () => this._run(['--toggle']));
        this._subjLbl = new St.Label({style_class: 'chrono-subject', x_align: Clutter.ActorAlign.CENTER});
        this._timeLbl = new St.Label({style_class: 'chrono-time', x_align: Clutter.ActorAlign.CENTER});
        this._infoLbl = new St.Label({style_class: 'chrono-info', x_align: Clutter.ActorAlign.CENTER});
        for (const w of [this._playBtn, this._subjLbl, this._timeLbl, this._infoLbl])
            col.add_child(w);
        top.add_child(col);
        menu.addMenuItem(top);

        menu.addMenuItem(new PopupMenu.PopupSeparatorMenuItem());
        this._subjectsSection = new PopupMenu.PopupMenuSection();
        menu.addMenuItem(this._subjectsSection);
        menu.addMenuItem(new PopupMenu.PopupSeparatorMenuItem());

        menu.addAction('Ouvrir CYlvain', () => this._run(['--normal']));
        menu.addAction('Mode discret (faux terminal)', () => this._run(['--stealth']));

        const swSubj = new PopupMenu.PopupSwitchMenuItem('Matière dans la barre', this._prefs.showSubject);
        swSubj.connect('toggled', (_i, v) => this._setPref('showSubject', v));
        const swTime = new PopupMenu.PopupSwitchMenuItem('Temps dans la barre', this._prefs.showTime);
        swTime.connect('toggled', (_i, v) => this._setPref('showTime', v));
        menu.addMenuItem(swSubj);
        menu.addMenuItem(swTime);

        menu.connect('open-state-changed', (_m, open) => {
            if (open)
                this._rebuildSubjects();
        });
    }

    _rebuildSubjects() {
        const subjects = readJson(`${DATA_DIR}/subjects.json`);
        const semId = this._state?.semester;
        const sem = subjects?.semesters?.find(s => s.id === semId) ?? subjects?.semesters?.at(-1);
        const key = JSON.stringify([sem, this._state?.subject, this._state?.part]);
        if (!sem || key === this._lastSubjectsKey)
            return;
        this._lastSubjectsKey = key;
        this._subjectsSection.removeAll();
        const parts = subjects.parts ?? ['CM', 'TD', 'Annale'];
        for (const cat of sem.categories) {
            const sub = new PopupMenu.PopupSubMenuMenuItem(`${cat.name}`);
            for (const subj of cat.subjects) {
                for (const part of parts) {
                    const cur = subj === this._state?.subject && part === this._state?.part;
                    const item = sub.menu.addAction(`${subj} · ${part}`, () =>
                        this._run(['--select', subj, part, '--start']));
                    if (cur)
                        item.setOrnament(PopupMenu.Ornament.DOT);
                }
            }
            this._subjectsSection.addMenuItem(sub);
        }
    }

    // ---------- état ----------
    _poll() {
        this._state = readJson(this._stateFile);
        this._render();
    }

    _render() {
        const st = this._state;
        const now = GLib.DateTime.new_now_local();
        let running = !!st?.running;
        let stale = false;
        let today = 0, total = 0;
        if (st) {
            const ck = parseLocal(st.checkpoint_iso);
            const sameDay = ck && ck.format('%F') === now.format('%F');
            const since = ck ? now.difference(ck) / 1e6 : 0;
            if (running && since > STALE_S) {
                stale = true;
                running = false;
            }
            if (sameDay || running) {
                today = (st.today_subject ?? 0) + (running ? since : 0);
                total = (st.today_total ?? 0) + (running ? since : 0);
            }
        }
        const subj = st?.subject ? `${st.subject} ${st.part ?? ''}`.trim() : '';

        // barre
        this._icon.icon_name = stale ? 'dialog-warning-symbolic'
            : running ? 'media-playback-start-symbolic' : 'media-playback-pause-symbolic';
        if (running)
            this._icon.add_style_class_name('chrono-running');
        else
            this._icon.remove_style_class_name('chrono-running');
        const bits = [];
        if (this._prefs.showSubject && subj)
            bits.push(subj);
        if (this._prefs.showTime && subj)
            bits.push(fmt(today));
        this._label.text = bits.join('  ');
        this._label.visible = bits.length > 0;

        // menu
        this._playBtn.child.icon_name = running ? 'media-playback-pause-symbolic' : 'media-playback-start-symbolic';
        this._playBtn.reactive = !!subj;
        if (running)
            this._playBtn.add_style_class_name('running');
        else
            this._playBtn.remove_style_class_name('running');
        this._subjLbl.text = subj || 'Aucune matière choisie';
        this._timeLbl.text = fmt(today);
        this._infoLbl.text = stale
            ? 'App fermée pendant un chrono (récupéré au prochain lancement)'
            : `${st?.category ? st.category + ' · ' : ''}Total du jour ${fmt(total)}`;
    }

    _setPref(k, v) {
        this._prefs[k] = v;
        try {
            GLib.file_set_contents(WIDGET_CFG, JSON.stringify(this._prefs));
        } catch (e) {
            logError(e, 'chrono-cydera');
        }
        this._render();
    }

    _run(args) {
        try {
            Gio.Subprocess.new([LAUNCHER, ...args], Gio.SubprocessFlags.NONE);
        } catch (e) {
            Main.notifyError('CYlvain', `Impossible de lancer l'app : ${e.message}`);
            return;
        }
        // relit l'état dès que l'app a répondu
        if (this._soon)
            GLib.source_remove(this._soon);
        this._soon = GLib.timeout_add(GLib.PRIORITY_DEFAULT, 400, () => {
            this._soon = null;
            this._poll();
            this._lastSubjectsKey = '';
            return GLib.SOURCE_REMOVE;
        });
    }
}
