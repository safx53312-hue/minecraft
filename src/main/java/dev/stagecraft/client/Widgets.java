package dev.stagecraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import java.util.Locale;

/** The flat dark controls used by every Stagecraft screen. */
final class Widgets {
    private Widgets() {}
    static final int TEXT = 0xFFE6E9EF, DIM = 0xFF8A93A3, ACCENT = 0xFF4F8FD0;

    static String pretty(String v) {
        if (v == null || v.isEmpty()) return "-";
        String s = v.replace('_', ' ').toLowerCase(Locale.ROOT);
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** A plain button. */
    static class Flat extends Button {
        static final int NORMAL = 0, PRIMARY = 1, DANGER = 2, TAB = 3, TAB_ON = 4;
        final int kind;

        Flat(int x, int y, int w, int h, String label, int kind, Runnable run) {
            super(x, y, w, h, Component.literal(label), b -> run.run(), DEFAULT_NARRATION);
            this.kind = kind;
        }

        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
            boolean hover = active && isHoveredOrFocused();
            int bg = switch (kind) {
                case PRIMARY -> hover ? 0xFF4F8FD0 : 0xFF35608C;
                case DANGER -> hover ? 0xFF8F3B3B : 0xFF6B2F2F;
                case TAB -> hover ? 0xFF2A3242 : 0xFF1E2430;
                case TAB_ON -> 0xFF2A3A52;
                default -> hover ? 0xFF343D4F : 0xFF272E3B;
            };
            g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), bg);
            if (kind == TAB_ON) g.fill(getX(), getY() + getHeight() - 2, getX() + getWidth(), getY() + getHeight(), ACCENT);
            var font = Minecraft.getInstance().font;
            String text = font.plainSubstrByWidth(getMessage().getString(), getWidth() - 4);
            int color = !active ? 0xFF5A6272 : kind == TAB && !hover ? DIM : TEXT;
            g.drawString(font, text, getX() + (getWidth() - font.width(text)) / 2, getY() + (getHeight() - 8) / 2, color, false);
        }
    }

    /** "< Label  Value >": click the left end for the previous value, anywhere else for the next. */
    static class Cycle extends Button {
        private final String label, value;
        private final Runnable previous;

        Cycle(int x, int y, int w, int h, String label, String value, Runnable previous, Runnable next) {
            super(x, y, w, h, Component.literal(label + ": " + pretty(value)), b -> next.run(), DEFAULT_NARRATION);
            this.label = label; this.value = pretty(value); this.previous = previous;
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            if (mouseX < getX() + 14) previous.run(); else onPress();
        }

        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
            boolean hover = isHoveredOrFocused();
            g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), hover ? 0xFF343D4F : 0xFF272E3B);
            var font = Minecraft.getInstance().font;
            int y = getY() + (getHeight() - 8) / 2;
            g.drawString(font, "<", getX() + 4, y, hover ? TEXT : DIM, false);
            g.drawString(font, ">", getX() + getWidth() - 9, y, hover ? TEXT : DIM, false);
            String v = font.plainSubstrByWidth(value, getWidth() - 40);
            g.drawString(font, v, getX() + getWidth() - 14 - font.width(v), y, 0xFF8CC4FF, false);
            g.drawString(font, font.plainSubstrByWidth(label, getWidth() - 34 - font.width(v)), getX() + 14, y, TEXT, false);
        }
    }

    /** A labelled on/off switch. */
    static class Toggle extends Button {
        private final String label;
        private final boolean on;

        Toggle(int x, int y, int w, int h, String label, boolean on, Runnable flip) {
            super(x, y, w, h, Component.literal(label + ": " + (on ? "on" : "off")), b -> flip.run(), DEFAULT_NARRATION);
            this.label = label; this.on = on;
        }

        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
            boolean hover = isHoveredOrFocused();
            g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), hover ? 0xFF343D4F : 0xFF272E3B);
            var font = Minecraft.getInstance().font;
            g.drawString(font, font.plainSubstrByWidth(label, getWidth() - 40), getX() + 6, getY() + (getHeight() - 8) / 2, TEXT, false);
            int sx = getX() + getWidth() - 26, sy = getY() + (getHeight() - 8) / 2;
            g.fill(sx, sy, sx + 20, sy + 8, on ? 0xFF3F8F54 : 0xFF4A5160);
            int knob = on ? sx + 12 : sx;
            g.fill(knob, sy - 1, knob + 8, sy + 9, 0xFFF2F4F8);
        }
    }
}
