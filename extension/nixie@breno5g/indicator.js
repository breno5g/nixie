import Atk from 'gi://Atk';
import Clutter from 'gi://Clutter';
import Gio from 'gi://Gio';
import GLib from 'gi://GLib';
import GObject from 'gi://GObject';
import Pango from 'gi://Pango';
import St from 'gi://St';
import * as Main from 'resource:///org/gnome/shell/ui/main.js';
import * as PanelMenu from 'resource:///org/gnome/shell/ui/panelMenu.js';
import {DotBar, Dots} from './dots.js';
import {barValue, cardValue, inBar, numberParts, percent, spoken, ticks} from './format.js';

const VERTICAL = Clutter.Orientation.VERTICAL;
const FALLBACK_ICON = 'phone-symbolic';
const PNG = [0x89, 0x50, 0x4e, 0x47];

/** Decoded images (app icons and glyphs), by the base64 the phone sent; a broken one is null. */
const images = new Map();
function imageFor(base64) {
    if (!base64)
        return null;
    if (!images.has(base64)) {
        let gicon = null;
        try {
            const bytes = GLib.base64_decode(base64);
            if (PNG.every((b, i) => bytes[i] === b))
                gicon = Gio.BytesIcon.new(new GLib.Bytes(bytes));
        } catch {
            // Not base64 after all: the fallback icon it is.
        }
        images.set(base64, gicon);
    }
    return images.get(base64);
}

/** In the menu: the app's icon in colour, or the symbolic phone icon a bit smaller, so it doesn't outweigh colour icons. */
function appIcon(item, size, styleClass = '') {
    const gicon = imageFor(item.icon);
    return gicon
        ? new St.Icon({gicon, icon_size: size, style_class: styleClass})
        : new St.Icon({icon_name: FALLBACK_ICON, icon_size: Math.round(size * 0.75), style_class: styleClass});
}

/**
 * In the top bar, as the preferences say: "simple", the notification's small icon in the bar's own text colour, like
 * every other icon there (the phone sends it as a white mask; the effect tints it with whatever colour the bar gives its
 * text: light or dark style, hover, open menu); "original", the app's own icon in colour. Else the phone icon.
 */
function barIcon(item, style) {
    if (style === 'original')
        return appIcon(item, 16, 'nixie-segment-icon');
    const gicon = imageFor(item.glyph);
    const icon = new St.Icon({style_class: 'nixie-segment-icon', icon_size: 16, ...gicon ? {gicon} : {icon_name: FALLBACK_ICON}});
    if (gicon) {
        const tint = new Clutter.ColorizeEffect();
        icon.add_effect_with_name('nixie-tint', tint);
        icon.connect('style-changed', () => (tint.tint = icon.get_theme_node().get_foreground_color()));
    }
    return icon;
}

function label(text, styleClass, {lines = 1} = {}) {
    const l = new St.Label({text, style_class: styleClass, y_align: Clutter.ActorAlign.CENTER});
    l.clutter_text.ellipsize = Pango.EllipsizeMode.END;
    // Wrapped and ellipsized, Pango ends the text with "…" at the height the theme allows (max-height in CSS).
    if (lines > 1) {
        l.clutter_text.line_wrap = true;
        l.clutter_text.line_wrap_mode = Pango.WrapMode.WORD_CHAR;
    }
    return l;
}

/** A value that is a number shows as dots (and its unit as text); anything else as text. Both kept, one shown. */
class Value {
    constructor(size, styleClass) {
        this.actor = new St.BoxLayout({style_class: `nixie-value ${styleClass}`, y_align: Clutter.ActorAlign.CENTER});
        this._dots = new Dots(size, styleClass);
        this._unit = label('', 'nixie-unit');
        this._text = label('', 'nixie-text-value');
        for (const child of [this._dots, this._unit, this._text])
            this.actor.add_child(child);
    }

    set(value) {
        const parts = numberParts(value);
        this._dots.visible = Boolean(parts);
        this._unit.visible = Boolean(parts?.unit);
        this._text.visible = !parts && Boolean(value);
        if (parts) {
            this._dots.text = parts.number;
            this._unit.text = parts.unit;
        } else {
            this._text.text = value ?? '';
        }
        this.text = value ?? '';
    }
}

/** One activity in the top-bar strip: app icon and its value. */
class Segment {
    constructor(item, iconStyle) {
        this._iconStyle = iconStyle;
        this.actor = new St.BoxLayout({style_class: 'nixie-segment'});
        this._value = new Value(14, 'nixie-bar-value');
        this.actor.add_child(this._value.actor);
        this.update(item);
    }

    /** A new icon only when the app's icon changed: a fresh St.Icon is blank until it loads, which reads as a blink. */
    update(item) {
        const image = it => (this._iconStyle === 'original' ? it?.icon : it?.glyph);
        if (image(this.item) !== image(item) || !this._icon) {
            this._icon?.destroy();
            this._icon = barIcon(item, this._iconStyle);
            this.actor.insert_child_at_index(this._icon, 0);
        }
        this.item = item;
    }

    get valueText() {
        return this._value.text;
    }

    tick(now) {
        this._value.set(barValue(this.item, now));
    }
}

/** One activity in the menu: icon, label (app · phone), the value in big dots, title, text, dot progress. */
class Card {
    constructor() {
        this.actor = new St.BoxLayout({style_class: 'nixie-card', accessible_role: Atk.Role.LIST_ITEM});
        this._iconBin = new St.Bin({style_class: 'nixie-card-icon', y_align: Clutter.ActorAlign.START});
        this.actor.add_child(this._iconBin);

        const body = new St.BoxLayout({orientation: VERTICAL, x_expand: true, style_class: 'nixie-card-body'});
        this._label = label('', 'nixie-card-label');
        this._value = new Value(26, 'nixie-card-value');
        this._title = label('', 'nixie-card-title');
        this._text = label('', 'nixie-card-text', {lines: 2});
        this._progress = new DotBar(40);
        for (const child of [this._label, this._value.actor, this._title, this._text, this._progress])
            body.add_child(child);
        this.actor.add_child(body);
    }

    update(item, showDevice) {
        if (this.item?.icon !== item.icon || !this._iconBin.child) {
            this._iconBin.child?.destroy();
            this._iconBin.child = appIcon(item, 32);
        }
        this.item = item;
        // St has no text-transform: uppercase here, in the locale's rules.
        this._label.text = (showDevice ? `${item.app} · ${item.device}` : item.app).toLocaleUpperCase();
        this._title.text = item.title || item.app;
        this._text.text = item.text;
        this._text.visible = Boolean(item.text);
        const pct = percent(item.progress);
        this._progress.visible = pct !== null;
        if (pct !== null)
            this._progress.value = pct / 100;
    }

    get title() {
        return this._title.text;
    }

    get valueText() {
        return this._value.text;
    }

    tick(now) {
        const value = cardValue(this.item, now);
        this._value.set(value);
        this._value.actor.visible = value !== null;
        this.actor.accessible_name = spoken(this.item, now);
    }
}

/**
 * The top-bar button: one strip for everything live (the family's live capsule), hidden while nothing is live.
 * It never opens or blinks by itself; an update only changes values in place, and timers tick once a second.
 */
export const LiveIndicator = GObject.registerClass(
class LiveIndicator extends PanelMenu.Button {
    _init(settings) {
        super._init(0.5, 'Nixie');
        this._settings = settings;
        this._items = [];
        this._segments = [];
        this._cards = new Map();
        this._tickId = 0;

        this._box = new St.BoxLayout({style_class: 'nixie-strip', y_align: Clutter.ActorAlign.CENTER});
        this.add_child(this._box);

        this._list = new St.BoxLayout({orientation: VERTICAL, style_class: 'nixie-list'});
        this._scroll = new St.ScrollView({
            child: this._list,
            style_class: 'nixie-scroll',
            hscrollbar_policy: St.PolicyType.NEVER,
            vscrollbar_policy: St.PolicyType.AUTOMATIC,
        });
        this.menu.box.add_child(this._scroll);

        // The top bar and the menu both follow the Shell's light or dark style.
        St.Settings.get().connectObject('notify::color-scheme', () => this._followScheme(), this);
        this._followScheme();

        this.visible = false;
        settings.connectObject('changed::mode', () => this._renderBar(), 'changed::bar-icons', () => this._renderBar(), this);
    }

    _followScheme() {
        for (const actor of [this, this.menu.box]) {
            if (Main.getStyleVariant() === 'light')
                actor.add_style_class_name('nixie-light');
            else
                actor.remove_style_class_name('nixie-light');
        }
    }

    setItems(items) {
        this._items = items;
        this.visible = items.length > 0;
        if (!this.visible)
            this.menu.close();
        this._renderBar();
        this._renderCards();
        this._tick();
    }

    /** Rebuilt only when the mode, the icon style or the activities with a segment change; phones re-send every second. */
    _renderBar() {
        const mode = this._settings.get_string('mode');
        const iconStyle = this._settings.get_string('bar-icons');
        const {shown, more} = inBar(this._items, mode);
        const layout = [mode, iconStyle, ...shown.map(item => item.key)].join('\n');
        if (layout !== this._layout) {
            this._layout = layout;
            this._box.destroy_all_children();
            this._segments = shown.map(item => new Segment(item, iconStyle));
            this._segments.forEach((segment, i) => {
                if (i > 0)
                    this._box.add_child(new St.Widget({style_class: 'nixie-divider', y_align: Clutter.ActorAlign.CENTER}));
                this._box.add_child(segment.actor);
            });
            if (mode === 'count') {
                this._box.add_child(new St.Icon({icon_name: FALLBACK_ICON, icon_size: 16, style_class: 'nixie-segment-icon'}));
                this._count = new Dots(14, 'nixie-bar-value nixie-count');
                this._box.add_child(this._count);
                this._tail = null;
            } else {
                this._tailDivider = new St.Widget({style_class: 'nixie-divider', y_align: Clutter.ActorAlign.CENTER});
                this._tail = label('', 'nixie-more');
                this._box.add_child(this._tailDivider);
                this._box.add_child(this._tail);
                this._count = null;
            }
        }
        shown.forEach((item, i) => this._segments[i].update(item));
        if (this._count)
            this._count.text = String(this._items.length);
        if (this._tail) {
            this._tail.text = `+${more}`;
            this._tail.visible = this._tailDivider.visible = more > 0;
        }
        this._tick();
    }

    /** Cards are kept by key and updated in place, so an open menu doesn't jump or lose its scroll. */
    _renderCards() {
        const showDevice = new Set(this._items.map(item => item.device)).size > 1;
        const keys = new Set(this._items.map(item => item.key));
        for (const [key, card] of this._cards) {
            if (!keys.has(key)) {
                card.actor.destroy();
                this._cards.delete(key);
            }
        }
        this._items.forEach((item, index) => {
            let card = this._cards.get(item.key);
            if (!card) {
                card = new Card();
                this._cards.set(item.key, card);
                this._list.insert_child_at_index(card.actor, index);
            }
            card.update(item, showDevice);
        });
    }

    /** Refreshes every value that depends on the clock, then waits for the next whole second if a timer needs it. */
    _tick() {
        const now = Date.now();
        for (const segment of this._segments)
            segment.tick(now);
        for (const card of this._cards.values())
            card.tick(now);
        this.accessible_name = ['Live activities', ...this._items.map(item => spoken(item, now))].join('; ');

        if (this._tickId)
            GLib.source_remove(this._tickId);
        this._tickId = 0;
        if (ticks(this._items)) {
            this._tickId = GLib.timeout_add(GLib.PRIORITY_DEFAULT, 1000 - now % 1000 + 5, () => {
                this._tickId = 0;
                this._tick();
                return GLib.SOURCE_REMOVE;
            });
        }
    }

    destroy() {
        if (this._tickId)
            GLib.source_remove(this._tickId);
        this._tickId = 0;
        super.destroy();
    }
});
