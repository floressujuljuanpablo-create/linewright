package mx.linewright.client;

import mx.linewright.*;
import mx.linewright.net.LecturaPayload;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/** Cajon "leer una fabrica": las fabricas marcadas, que hace cada una, y un boton para abrirla como plano. */
final class Leer extends Cajon {
    private record Vista(List<LecturaPayload.Grupo> groups, Lectura.Plano plan) {}
    private static final Map<BlockPos, Vista> SEEN = new HashMap<>();
    private long asked, opened = Util.getMillis();

    Leer(PlannerScreen p) { super(p); SEEN.clear(); }

    static boolean supported() { var c = Minecraft.getInstance().getConnection(); return c != null && c.hasChannel(LecturaPayload.TYPE); }
    static void answer(LecturaPayload.Respuesta r) {
        Vista old = SEEN.get(r.at());
        if (old != null && old.groups.equals(r.groups())) return;       // no se vuelve a calcular si no cambio nada
        SEEN.put(r.at(), new Vista(r.groups(), Lectura.plan(r.groups(), PlannerScreen::compute)));
    }

    @Override boolean alive() { return !p.factories().isEmpty(); }
    @Override int icon() { return Ui.GHOST; }
    @Override Component title() { return t("leer"); }
    @Override Component sub() { return t("leer_sub"); }
    @Override Component note() { return t("leer_nota"); }

    @Override float body(GuiGraphics g, float y, float pt) {
        long now = Util.getMillis();
        if (now - asked > LecturaPayload.EVERY * 50) { asked = now; PacketDistributor.sendToServer(new LecturaPayload()); }
        int i = 0;
        for (GlobalPos q : p.factories()) y = one(g, ++i, q, y, now) + 6;
        return y;
    }
    /** Cuanto aguanta su motor, y el boton para ampliarlo. */
    private float force(GuiGraphics g, GlobalPos q, float y) {
        var k = q.dimension() == Minecraft.getInstance().level.dimension() ? Fabricas.FORCE.get(q.pos()) : null;
        if (k == null || k.capacity() <= 0 || Motor.first() == null) return y;
        y = text(g, t("motor_tiene", n(k.stress()), n(k.capacity()), k.rpm()), y, k.stress() > k.capacity() ? Theme.WARN : Theme.TEXT) + 2;
        boolean o = zone(x + 8, y, w - 18, 19, () -> p.grow(k));
        Ui.box(g, x + 8, y, w - 18, 19, 1, 1, o ? Theme.COPPER : Theme.EDGE, o ? Theme.PICKED : Theme.FIELD);
        Ui.icon(g, Ui.BOLT, x + 13, y + 4.5f, 10, Theme.ACCENT);
        Ui.fit(g, f, s("motor_ampliar"), x + 27, y + 6, w - 44, Theme.TEXT);
        if (o) p.tip = List.of(t("motor_ampliar_ayuda"));
        return y + 24;
    }
    private float one(GuiGraphics g, int i, GlobalPos q, float y, long now) {
        Vista v = q.dimension() == Minecraft.getInstance().level.dimension() ? SEEN.get(q.pos()) : null;
        PlanSpec s = v == null ? null : v.plan.spec();
        Ui.box(g, x + 8, y, w - 18, 26, 1, 1, Theme.EDGE, Theme.FIELD);
        int from = x + 14;
        if (s != null) { if (seen(y, 26)) g.renderItem(PlanData.stackOf(s.target()), x + 13, Math.round(y) + 5); from = x + 34; }
        int room = x + w - 14 - from;
        Ui.fit(g, f, s == null ? s("leer_fabrica", i) : PlanData.stackOf(s.target()).getHoverName().getString(), from, y + 5, room, Theme.TEXT);
        String at = q.pos().toShortString();
        Ui.fit(g, f, s == null ? at : s("en_min", s.qty(), s.minutes()) + "  ·  " + at, from, y + 15, room, Theme.MUTED);
        y += 30;
        y = force(g, q, y);
        if (v == null) return text(g, t(now - opened < 3000 ? "leer_espera" : "leer_lejos"), y, Theme.MUTED);
        if (s == null) return q.dimension() == Minecraft.getInstance().level.dimension() && Fabricas.FORCE.containsKey(q.pos()) ? y : text(g, t("leer_nada"), y, Theme.WARN);
        y = text(g, t("leer_maquinas", v.plan.all(), s.rpm()), y, Theme.TEXT) + 1;
        if (!v.plan.idle().isEmpty()) {
            var l = Component.empty();
            v.plan.idle().forEach((k, n) -> l.append(l.getSiblings().isEmpty() ? "" : ", ").append(n + " × ").append(PlanData.stackOf(net.minecraft.resources.ResourceLocation.parse(k)).getHoverName()));
            y = text(g, t("leer_faltan", l), y, Theme.WARN) + 1;
        }
        y += 2;
        boolean o = zone(x + 8, y, w - 18, 19, () -> p.take(s));
        Ui.box(g, x + 8, y, w - 18, 19, 1, 1, o ? Theme.COPPER : Theme.EDGE, o ? Theme.PICKED : Theme.FIELD);
        Ui.icon(g, Ui.PLAN, x + 13, y + 4.5f, 10, Theme.ACCENT);
        Ui.fit(g, f, s("leer_abrir"), x + 27, y + 6, w - 44, Theme.TEXT);
        return y + 21;
    }
}
