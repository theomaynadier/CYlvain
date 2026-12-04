// Lecture du classement Cydera (GET /top, public) et du compte CYlvain. Soup 3 + GLib seulement.
import GLib from 'gi://GLib';
import Soup from 'gi://Soup?version=3.0';

const HOME = GLib.get_home_dir();
const APP_CFG = `${HOME}/.config/chrono-cydera/config.json`;
const COMPTE = `${HOME}/.config/chrono-cydera/classement-compte.json`;
export const DEFAULT_URL = 'https://cydera-classement.cydera-classement.workers.dev';

export function readJson(path) {
    try {
        const [ok, bytes] = GLib.file_get_contents(path);
        return ok ? JSON.parse(new TextDecoder().decode(bytes)) : null;
    } catch (e) {
        return null;
    }
}

export function writeJson(path, obj) {
    try {
        GLib.mkdir_with_parents(GLib.path_get_dirname(path), 0o700);
        GLib.file_set_contents(path, JSON.stringify(obj));
    } catch (e) { /* cache seulement */ }
}

/** URL du serveur (config de CYlvain) et identifiant public du compte (jamais le jeton). */
export function compte() {
    const cfg = readJson(APP_CFG) ?? {};
    const url = (cfg.classement?.url || DEFAULT_URL).trim().replace(/\/+$/, '');
    const id = readJson(COMPTE)?.id ?? null;
    return {url, id};
}

function today() {
    return GLib.DateTime.new_now_local().format('%Y-%m-%d');
}

/** GET /top?period=…&date=aujourd'hui → {entries: [{id, name, verified, secs}], from, to}. */
export function top(session, url, period, cancellable = null) {
    if (!url.startsWith('https://') && !url.startsWith('http://localhost') && !url.startsWith('http://127.0.0.1'))
        return Promise.reject(new Error('le serveur du classement doit être en https'));
    const msg = Soup.Message.new('GET', `${url}/top?period=${period}&date=${today()}`);
    return new Promise((resolve, reject) => {
        session.send_and_read_async(msg, GLib.PRIORITY_DEFAULT, cancellable, (s, res) => {
            try {
                const bytes = s.send_and_read_finish(res);
                const text = new TextDecoder().decode(bytes.get_data());
                if (msg.get_status() >= 400)
                    throw new Error(JSON.parse(text)?.error ?? `erreur ${msg.get_status()}`);
                resolve(JSON.parse(text));
            } catch (e) {
                reject(e);
            }
        });
    });
}

export function newSession() {
    return new Soup.Session({timeout: 15, user_agent: 'chrono-cydera'});
}

/** GET /u/<id> : profil public (jours, matières et série selon ce que l'élève rend public). */
export function profil(session, url, id, cancellable = null) {
    if (!/^[0-9a-f]{16}$/.test(id ?? ''))
        return Promise.reject(new Error('identifiant de compte invalide'));
    const msg = Soup.Message.new('GET', `${url}/u/${id}`);
    return new Promise((resolve, reject) => {
        session.send_and_read_async(msg, GLib.PRIORITY_DEFAULT, cancellable, (s, res) => {
            try {
                const text = new TextDecoder().decode(s.send_and_read_finish(res).get_data());
                if (msg.get_status() >= 400)
                    throw new Error(`erreur ${msg.get_status()}`);
                resolve(JSON.parse(text));
            } catch (e) {
                reject(e);
            }
        });
    });
}
