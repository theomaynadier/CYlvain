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

/** Les `n` élèves au-dessus et en dessous de `me`, avec leur rang : [{e, rank, mine}]. Vide si absent. */
export function fenetre(entries, me, n) {
    const i = entries.findIndex(e => e.id === me);
    if (i < 0)
        return [];
    const out = [];
    for (let k = Math.max(0, i - n); k <= Math.min(entries.length - 1, i + n); k++)
        out.push({e: entries[k], rank: k + 1, mine: k === i});
    return out;
}

/** Nombre d'élèves, moyenne et meilleur temps du classement. */
export function stats(entries) {
    const n = entries.length;
    const total = entries.reduce((a, e) => a + e.secs, 0);
    return {n, moyenne: n ? total / n : 0, max: n ? entries[0].secs : 0};
}

/** « ↑ 2 places », « ↓ 1 place », « = » (null si pas de comparaison possible). */
export function evolution(avant, apres) {
    if (!avant || !apres)
        return null;
    const d = avant - apres;
    if (d === 0)
        return '= même place';
    return `${d > 0 ? '↑' : '↓'} ${Math.abs(d)} place${Math.abs(d) > 1 ? 's' : ''}`;
}

/** Matière où l'élève a passé le plus de temps sur les jours donnés ([{day, subjects}]), entre deux dates incluses. */
export function matierePrincipale(subjectsDays, from, to) {
    const t = {};
    for (const d of subjectsDays ?? [])
        if (d.day >= from && d.day <= to)
            for (const [s, v] of Object.entries(d.subjects ?? {}))
                t[s] = (t[s] ?? 0) + v;
    const best = Object.entries(t).sort((a, b) => b[1] - a[1])[0];
    return best ? {matiere: best[0], secs: best[1]} : null;
}
