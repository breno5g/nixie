// What the top bar shows, worked out from the items alone (no Shell), so it can be tested with plain gjs.

/** The three ways the top bar can show live items, as stored in the `mode` setting. */
export const MODES = ['each', 'newest', 'count'];

/** "04:51", or "1:02:03" past an hour, like Android's Chronometer. Never negative: an ended countdown waits at 00:00. */
export function clock(ms) {
    const s = Math.max(0, Math.floor(ms / 1000));
    const two = n => String(n).padStart(2, '0');
    const [h, m, sec] = [Math.floor(s / 3600), Math.floor(s / 60) % 60, s % 60];
    return h ? `${h}:${two(m)}:${two(sec)}` : `${two(m)}:${two(sec)}`;
}

export function timerText({base, down}, now) {
    return clock(down ? base - now : now - base);
}

/** The progress as a whole percentage, or null when there's no measurable progress. */
export function percent(progress) {
    if (!progress || progress.indeterminate)
        return null;
    return Math.round(100 * progress.value / progress.max);
}

/** One short value for the bar: the timer, else the phone's short text, else the progress, else the title. */
export function barValue(item, now) {
    if (item.chrono)
        return timerText(item.chrono, now);
    if (item.short)
        return item.short;
    const pct = percent(item.progress);
    if (pct !== null)
        return `${pct}%`;
    return item.title || item.app;
}

/** Which items get their own place in the bar in this mode, and how many are left for "+N". */
export function inBar(items, mode) {
    const room = {each: 3, newest: 1, count: 0}[mode] ?? 3;
    const shown = items.slice(0, room);
    return {shown, more: mode === 'count' ? 0 : items.length - shown.length};
}

/** Whether any item has a timer, so the bar needs a tick every second. */
export function ticks(items) {
    return items.some(item => item.chrono);
}

/** The text a screen reader says for an item. */
export function spoken(item, now) {
    return [item.app, item.title, item.text, item.chrono ? timerText(item.chrono, now) : '']
        .filter(Boolean).join(', ');
}

/** A value drawn as dots: its number and unit ("350 m" → {number: '350', unit: 'm'}), or null for words. */
export function numberParts(value) {
    const match = /^([\d:.,%-]+)(?: ([a-zA-Z]+))?$/.exec(value ?? '');
    return match ? {number: match[1], unit: match[2] ?? ''} : null;
}

/** The big value on a card: the timer, else a numeric short text, else the progress; null leaves the line out. */
export function cardValue(item, now) {
    if (item.chrono)
        return timerText(item.chrono, now);
    if (numberParts(item.short))
        return item.short;
    const pct = percent(item.progress);
    return pct === null ? null : `${pct}%`;
}
