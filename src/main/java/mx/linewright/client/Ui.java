package mx.linewright.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import mx.linewright.Linewright;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;

import java.util.List;

/** Piezas de dibujo: letra, cuadros redondeados, marco de regla, iconos y lineas rectas. */
final class Ui {
    private Ui() {}
    static final ResourceLocation ICONS = rl("textures/gui/iconos.png"), COMPASS = rl("textures/gui/compas.png");
    /** Lugar de cada icono en iconos.png (8 por renglon). */
    static final int SEARCH = 0, CLOCK = 1, GAUGE = 2, SAVE = 3, SHARE = 4, TRASH = 5, LOAD = 6, PLUS = 7, SHEET = 8, BOLT = 9, PENCIL = 10, CENTER = 11,
            EXPAND = 12, COMPACT = 13, TOOLS = 14, MOUNTAIN = 15, SPARE = 16, CHECK = 17, CLOSE = 18, BOOK = 19, RESET = 20, MINUS = 21, HAND = 22, LIST = 23, COPY = 24, PASTE = 25, CHEST = 26, PLAN = 27, GHOST = 28, SPACE = 29, TEAM = 30, TREE = 31;

    static ResourceLocation rl(String p) { return ResourceLocation.fromNamespaceAndPath(Linewright.MODID, p); }

    // ---------- letra ----------
    private static final float[] SIZES = {0.6f, 0.7f, 0.8f, 0.9f, 1, 1.15f, 1.3f, 1.5f, 1.7f, 2, 2.3f, 2.6f, 3, 3.5f, 4, 5, 6};
    private static final Font[] FONTS = new Font[SIZES.length];
    private static float current = 1;
    /** La letra dibujada al tamano real en pixeles, para que se vea nitida con cualquier zoom. */
    static Font font(float scale) {
        current = scale;
        return pick(scale);
    }
    private static Font pick(float scale) {
        int k = 0;
        for (int i = 1; i < SIZES.length; i++) if (Math.abs(SIZES[i] - scale) < Math.abs(SIZES[k] - scale)) k = i;
        if (FONTS[k] == null) {
            ResourceLocation id = rl("ui" + k);
            FONTS[k] = new Flat(x -> Minecraft.getInstance().font.getFontSet(id));
        }
        return FONTS[k];
    }
    /** Letra sin sombra: sobre papel claro, la sombra de los cuadros de texto se ve como letra doble. */
    private static final class Flat extends Font {
        Flat(java.util.function.Function<ResourceLocation, net.minecraft.client.gui.font.FontSet> sets) { super(sets, false); }
        @Override public int drawInBatch(String t, float x, float y, int c, boolean shadow, Matrix4f m, net.minecraft.client.renderer.MultiBufferSource b, DisplayMode d, int back, int light, boolean bidi) {
            return super.drawInBatch(t, x, y, c, false, m, b, d, back, light, bidi);
        }
        @Override public int drawInBatch(net.minecraft.util.FormattedCharSequence t, float x, float y, int c, boolean shadow, Matrix4f m, net.minecraft.client.renderer.MultiBufferSource b, DisplayMode d, int back, int light) {
            return super.drawInBatch(t, x, y, c, false, m, b, d, back, light);
        }
    }
    /** Encogimiento propio de la pantalla grande cuando la interfaz del juego esta muy ampliada. */
    static float shrink = 1;
    static float gui() { return (float) Minecraft.getInstance().getWindow().getGuiScale() * shrink; }

    static void text(GuiGraphics g, Font f, String t, float x, float y, int c) { g.drawString(f, t, x, y, c, false); }
    static void text(GuiGraphics g, Font f, Component t, float x, float y, int c) { text(g, f, t.getString(), x, y, c); }
    static void center(GuiGraphics g, Font f, String t, float x, float y, int c) { text(g, f, t, x - f.width(t) / 2f, y, c); }
    static String cut(Font f, String t, int max) { return f.width(t) <= max ? t : f.plainSubstrByWidth(t, Math.max(0, max - f.width("…"))) + "…"; }
    /** Achica el texto hasta 70% para que quepa; si ni asi, lo corta. */
    static void fit(GuiGraphics g, Font f, String t, float x, float y, int max, int c) {
        float s = Mth.clamp(max / (float) Math.max(1, f.width(t)), 0.7f, 1f);
        small(g, f, cut(f, t, (int) (max / s)), x, y + (1 - s) * 4, s, c);
    }
    static void small(GuiGraphics g, Font f, String t, float x, float y, float s, int c) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(s, s, 1);
        text(g, s > 0.98f ? f : pick(current * s), t, 0, 0, c);
        g.pose().popPose();
    }
    static float paragraph(GuiGraphics g, Font f, Component t, float x, float y, int max, int c) {
        for (var l : f.split(t, max)) { g.drawString(f, l, x, y, c, false); y += 10; }
        return y;
    }
    static void item(GuiGraphics g, ItemStack s, float x, float y, float size) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(size / 16f, size / 16f, 1);
        g.renderItem(s, 0, 0);
        g.pose().popPose();
    }

    // ---------- figuras ----------
    // Los cuadros se juntan y salen todos en un envio: las letras, los objetos y g.fill ya los sueltan solos y en orden. Antes de un icono, de un recorte o de lo que dibuje otro mod hay que soltarlos con g.flush().
    private static void v(VertexConsumer vc, Matrix4f m, float x, float y, int c) { vc.addVertex(m, x, y, 0).setColor(c); }
    private static void band(VertexConsumer vc, Matrix4f m, float x0, float y0, float x1, float y1, int a, int b) {
        v(vc, m, x0, y0, a); v(vc, m, x0, y1, b); v(vc, m, x1, y1, b); v(vc, m, x1, y0, a);
    }
    static void rect(GuiGraphics g, float x0, float y0, float x1, float y1, int c) { grad(g, x0, y0, x1, y1, c, c); }
    static void grad(GuiGraphics g, float x0, float y0, float x1, float y1, int top, int bottom) {
        band(g.bufferSource().getBuffer(RenderType.gui()), g.pose().last().pose(), x0, y0, x1, y1, top, bottom);
    }
    static void round(GuiGraphics g, float x, float y, float w, float h, float r, int c) { round(g, x, y, w, h, r, c, c); }
    /** Cuadro con esquinas redondas, relleno de arriba (top) hacia abajo (bottom). */
    static void round(GuiGraphics g, float x, float y, float w, float h, float r, int top, int bottom) {
        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        Matrix4f m = g.pose().last().pose();
        r = Math.min(r, Math.min(w, h) / 2);
        int n = 6;
        for (int i = 0; i < n; i++) {
            float a = r * i / n, b = r * (i + 1) / n, mid = r - (a + b) / 2, in = r - (float) Math.sqrt(r * r - mid * mid);
            int ca = mix(top, bottom, a / h), cb = mix(top, bottom, b / h), da = mix(top, bottom, 1 - b / h), db = mix(top, bottom, 1 - a / h);
            band(vc, m, x + in, y + a, x + w - in, y + b, ca, cb);
            band(vc, m, x + in, y + h - b, x + w - in, y + h - a, da, db);
        }
        band(vc, m, x, y + r, x + w, y + h - r, mix(top, bottom, r / h), mix(top, bottom, 1 - r / h));
    }
    static int mix(int a, int b, float t) { return a == b ? a : FastColor.ARGB32.lerp(Mth.clamp(t, 0, 1), a, b); }
    static void box(GuiGraphics g, float x, float y, float w, float h, float r, float line, int edge, int fill) {
        round(g, x, y, w, h, r, edge);
        round(g, x + line, y + line, w - 2 * line, h - 2 * line, Math.max(0, r - line), fill);
    }
    static void disc(GuiGraphics g, float x, float y, float r, int c) { round(g, x - r, y - r, 2 * r, 2 * r, r, c); }

    /** Linea en escuadra de (x0, y0) a (x1, y1) que da la vuelta en xm. */
    static void elbow(GuiGraphics g, float x0, float y0, float x1, float y1, float xm, float wide, int c) {
        float r = wide / 2;
        if (Math.abs(y1 - y0) < 0.5f) { rect(g, x0, y0 - r, x1, y0 + r, c); return; }
        rect(g, x0, y0 - r, xm - r, y0 + r, c);
        rect(g, xm - r, Math.min(y0, y1) - r, xm + r, Math.max(y0, y1) + r, c);
        rect(g, xm + r, y1 - r, x1, y1 + r, c);
    }
    static float length(float x0, float y0, float x1, float y1) { return Math.abs(x1 - x0) + Math.abs(y1 - y0); }
    /** Rayita que avanza por la linea: marca hacia donde va el material. */
    static void dash(GuiGraphics g, float x0, float y0, float x1, float y1, float xm, float at, float r, int c) {
        float a = xm - x0, b = Math.abs(y1 - y0), s = Math.signum(y1 - y0), l = r * 2.2f;
        if (at < a) rect(g, x0 + at - l, y0 - r, x0 + at + l, y0 + r, c);
        else if (at < a + b) rect(g, xm - r, y0 + s * (at - a) - l, xm + r, y0 + s * (at - a) + l, c);
        else rect(g, xm + at - a - b - l, y1 - r, xm + at - a - b + l, y1 + r, c);
    }
    /** Punta de flecha que entra al cuadro. */
    static void arrow(GuiGraphics g, float x, float y, int c) {
        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        Matrix4f m = g.pose().last().pose();
        v(vc, m, x - 5, y - 3, c); v(vc, m, x - 5, y + 3, c); v(vc, m, x, y + 0.01f, c); v(vc, m, x, y - 0.01f, c);
    }

    // ---------- imagenes ----------
    static void icon(GuiGraphics g, int i, float x, float y, float size, int c) {
        sheet(g, ICONS, x, y, size, (i % 8) * 64, (i / 8) * 64, 64, 512, 256, c);
    }
    static void compass(GuiGraphics g, float cx, float cy, float size, float deg) {
        g.pose().pushPose();
        g.pose().translate(cx, cy, 0);
        g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(deg));
        sheet(g, COMPASS, -size / 2, 0, size, 0, 0, 128, 128, 128, 0xFFFFFFFF);
        g.pose().popPose();
    }
    private static void sheet(GuiGraphics g, ResourceLocation tex, float x, float y, float size, int u, int v, int cell, int tw, int th, int c) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(size / cell, size / cell, 1);
        g.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.setColor((c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f, (c & 255) / 255f, (c >>> 24) / 255f);
        g.blit(tex, 0, 0, cell, cell, u, v, cell, cell, tw, th);
        g.setColor(1, 1, 1, 1);
        g.pose().popPose();
    }

    // ---------- marco ----------
    /** Hoja con borde de grafito; si el borde es ancho, arriba lleva las rayitas de una regla. */
    static void frame(GuiGraphics g, float x0, float y0, float x1, float y1, float t) {
        rect(g, x0 - t + 2, y0 - t + 3, x1 + t + 3, y1 + t + 3, 0x44000000);
        rect(g, x0 - t - 1, y0 - t - 1, x1 + t + 1, y1 + t + 1, Theme.GRAPHITE);
        rect(g, x0 - t, y0 - t, x1 + t, y1 + t, Theme.FIELD);
        rect(g, x0 - 1, y0 - 1, x1 + 1, y1 + 1, Theme.EDGE);
        if (t < 5) return;
        int i = 0;
        for (float x = x0; x <= x1; x += 6, i++) rect(g, x, y0 - t, x + 0.7f, y0 - t + (i % 10 == 0 ? t - 1 : i % 5 == 0 ? t * 0.6f : t * 0.35f), i % 10 == 0 ? Theme.COPPER : Theme.NODE_EDGE);
    }
    /** Escuadras de cobre en las cuatro esquinas. */
    static void corners(GuiGraphics g, float x0, float y0, float x1, float y1, float s) {
        float w = 2;
        for (int i = 0; i < 4; i++) {
            boolean r = i % 2 == 1, b = i > 1;
            float x = r ? x1 : x0, y = b ? y1 : y0;
            rect(g, r ? x - s : x, b ? y - w : y, r ? x : x + s, b ? y : y + w, Theme.COPPER);
            rect(g, r ? x - w : x, b ? y - s : y, r ? x : x + w, b ? y : y + s, Theme.COPPER);
        }
    }
    /** Papel milimetrico: lineas finas y una mas marcada cada cinco. */
    static void grid(GuiGraphics g, float x0, float y0, float x1, float y1, float step, float ox, float oy) {
        grad(g, x0, y0, x1, y1, Theme.PAPER, Theme.PAPER_LOW);
        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        Matrix4f m = g.pose().last().pose();
        for (int axis = 0; axis < 2; axis++) {
            float o = axis == 0 ? ox : oy, lo = axis == 0 ? x0 : y0, hi = axis == 0 ? x1 : y1;
            int k = (int) Math.floor(-o / step);
            for (float p = lo + Mth.positiveModulo(o, step); p < hi; p += step) {
                k = Math.round((p - lo - o) / step);
                int c = Math.floorMod(k, 5) == 0 ? 0x38B9825A : 0x18B9825A;
                if (axis == 0) band(vc, m, p, y0, p + 0.7f, y1, c, c); else band(vc, m, x0, p, x1, p + 0.7f, c, c);
            }
        }
    }
    /** Cuadro de ayuda junto al raton, dentro de una pantalla de sw x sh. */
    static void tip(GuiGraphics g, List<Component> lines, int max, int mx, int my, int sw, int sh) {
        Font f = font(gui());
        List<net.minecraft.util.FormattedCharSequence> l = lines.stream().flatMap(c -> f.split(c, max).stream()).toList();
        float w = l.stream().mapToInt(f::width).max().orElse(0) + 14, h = l.size() * 10 + 9;
        float x = mx + 10 + w > sw - 4 ? Math.max(4, mx - w - 8) : mx + 10, y = Mth.clamp(my - 8, 4, Math.max(4, sh - h - 4));
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        round(g, x + 1, y + 2, w, h, 1, 0x55000000);
        box(g, x, y, w, h, 1, 1, Theme.GRAPHITE, 0xFFFDFBF5);
        rect(g, x + 1, y + 1, x + 3, y + h - 1, Theme.COPPER);
        for (int i = 0; i < l.size(); i++) g.drawString(f, l.get(i), x + 7, y + 5 + i * 10, Theme.TEXT, false);
        g.pose().popPose();
    }
}
