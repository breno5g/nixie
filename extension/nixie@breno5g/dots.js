// The family's dot-matrix numerals (design-system/dots.js), drawn with Cairo: an extension can't ship a font.
import Clutter from 'gi://Clutter';
import GObject from 'gi://GObject';
import St from 'gi://St';
import {GLYPHS, columns} from './glyphs.js';

/**
 * Numbers as square dots, `size` logical px tall. Dots sit on whole device pixels so they stay sharp:
 * at 1x the bar's 14 px becomes a 2 px grid of touching squares, at 2x real dots with a gap.
 * Colours come from the stylesheet: `color` for lit dots, `-nixie-unlit-color` for the rest.
 */
export const Dots = GObject.registerClass(
class Dots extends St.DrawingArea {
    _init(size, styleClass) {
        super._init({style_class: `nixie-dots ${styleClass}`, y_align: Clutter.ActorAlign.CENTER});
        this._size = size;
        this._text = '';
    }

    get text() {
        return this._text;
    }

    set text(text) {
        if (text === this._text)
            return;
        const resize = columns(text) !== columns(this._text);
        this._text = text;
        this.accessible_name = text;
        if (resize)
            this.queue_relayout();
        this.queue_repaint();
    }

    vfunc_get_preferred_height(_forWidth) {
        return [this._size, this._size];
    }

    /** Exactly the drawn grid: whole device pixels per dot column, at the screen's scale. */
    _pitch() {
        const scale = this.get_resource_scale();
        return [Math.max(1, Math.floor(this._size * scale / 7)), scale];
    }

    vfunc_get_preferred_width(_forHeight) {
        const [pitch, scale] = this._pitch();
        const width = columns(this._text) * pitch / scale;
        return [width, width];
    }

    vfunc_repaint() {
        const cr = this.get_context();
        const [, height] = this.get_surface_size();
        const node = this.get_theme_node();
        const lit = node.get_foreground_color();
        const unlit = node.get_color('-nixie-unlit-color');
        const pitch = Math.max(1, Math.floor(height / 7));
        const square = pitch <= 2 ? pitch : Math.max(1, Math.round(pitch * 0.82));
        const inset = Math.floor((pitch - square) / 2);
        const top = Math.floor((height - pitch * 7) / 2);
        let col = 0;
        for (const ch of this._text) {
            const glyph = GLYPHS[ch];
            if (!glyph)
                continue;
            glyph.forEach((row, y) => [...row].forEach((bit, x) => {
                if (bit !== '1' && unlit.alpha === 0)
                    return;
                cr.setSourceColor(bit === '1' ? lit : unlit);
                cr.rectangle((col + x) * pitch + inset, top + y * pitch + inset, square, square);
                cr.fill();
            }));
            col += glyph[0].length + 1;
        }
        cr.$dispose();
    }
});

/** Progress as a row of square dots, the lit share in the accent. */
export const DotBar = GObject.registerClass(
class DotBar extends St.DrawingArea {
    _init(count) {
        super._init({style_class: 'nixie-dotbar', x_align: Clutter.ActorAlign.START});
        this._count = count;
        this._value = 0;
    }

    set value(value) {
        if (value === this._value)
            return;
        this._value = value;
        this.queue_repaint();
    }

    vfunc_get_preferred_height(_forWidth) {
        const size = this.get_theme_node().get_length('-nixie-dot-size');
        return [size, size];
    }

    vfunc_get_preferred_width(_forHeight) {
        const node = this.get_theme_node();
        const width = this._count * node.get_length('-nixie-dot-size') + (this._count - 1) * node.get_length('-nixie-dot-gap');
        return [width, width];
    }

    vfunc_repaint() {
        const cr = this.get_context();
        const [width, height] = this.get_surface_size();
        const node = this.get_theme_node();
        const lit = node.get_foreground_color();
        const unlit = node.get_color('-nixie-unlit-color');
        const step = width / this._count;
        const square = Math.max(1, Math.round(height));
        const on = Math.round(this._value * this._count);
        for (let i = 0; i < this._count; i++) {
            cr.setSourceColor(i < on ? lit : unlit);
            cr.rectangle(Math.round(i * step), 0, square, square);
            cr.fill();
        }
        cr.$dispose();
    }
});
