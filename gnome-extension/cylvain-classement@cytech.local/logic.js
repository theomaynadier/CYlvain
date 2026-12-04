// Logique pure du widget de classement (aucun import GNOME Shell : testable avec gjs).

/** Place de `me` dans le classement trié et ses voisins directs. rank = 0 si absent. */
export function voisins(entries, me) {
    const i = entries.findIndex(e => e.id === me);
    if (i < 0)
        return {rank: 0, total: entries.length, above: entries[entries.length - 1] ?? null, mine: null, below: null};
    return {rank: i + 1, total: entries.length, above: entries[i - 1] ?? null, mine: entries[i], below: entries[i + 1] ?? null};
}

/**
 * Qui travaille en ce moment : ceux dont le temps du jour a augmenté depuis le relevé précédent
 * (le serveur ne donne que des totaux ; Cydera et CYlvain envoient le chrono en cours toutes les 10-15 min).
 * prev et cur : {id: secondes du jour}.
 */
export function bossent(prev, cur) {
    const out = new Set();
    if (!prev)
        return out;
    for (const [id, s] of Object.entries(cur))
        if (s > (prev[id] ?? 0))
            out.add(id);
    return out;
}

/** « 1h18 », « 45 min ». */
export function fmtH(sec) {
    sec = Math.max(0, Math.floor(sec));
    const h = Math.floor(sec / 3600), m = Math.floor(sec % 3600 / 60);
    return h > 0 ? `${h}h${String(m).padStart(2, '0')}` : `${m} min`;
}

/** 1 → « 1er », 3 → « 3e ». */
export function rangTxt(n) {
    return n === 1 ? '1er' : `${n}e`;
}

/**
 * Relevés du temps du jour : ajoute `cur` (sauf si le dernier a moins de 5 min), garde ceux du même jour
 * de moins de 45 min. ref = le plus ancien relevé d'au moins 5 min (null si aucun).
 */
export function historique(hist, date, nowS, cur) {
    const keep = (hist ?? []).filter(h => h.date === date && nowS - h.ts <= 45 * 60 && nowS >= h.ts);
    const ref = keep.find(h => nowS - h.ts >= 5 * 60)?.day ?? null;
    const last = keep[keep.length - 1];
    if (!last || nowS - last.ts >= 5 * 60)
        keep.push({ts: nowS, date, day: cur});
    return {ref, hist: keep};
}
