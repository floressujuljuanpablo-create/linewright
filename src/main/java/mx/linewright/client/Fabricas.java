package mx.linewright.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import mx.linewright.*;
import mx.linewright.net.AvisoPayload;
import mx.linewright.net.FabricaPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** El cuadro de la esquina y las fabricas marcadas, vistas con el portaplanos en la mano: contornos de color en cada maquina y un cuadro que dice cual frena. */
final class Fabricas {
    private Fabricas() {}
    private record Vista(FabricaPayload p, long at, Component plan) {}
    private static final Map<BlockPos, Vista> ALL = new HashMap<>();
    private static final int[] COLORS = {0xFF4FB878, 0xFFE0B341, 0xFFE0503C};
    private static final int SLOW = 0xFFF08A4B;

    /** Cuanto da y cuanto usa el motor de cada fabrica marcada. */
    static final Map<BlockPos, mx.linewright.net.FuerzaPayload> FORCE = new HashMap<>();
    static void force(mx.linewright.net.FuerzaPayload p) { FORCE.put(p.at(), p); }

    static void forget() { FORCE.clear(); ALL.clear(); PLANS.clear(); }
    static void answer(FabricaPayload p) { ALL.put(p.at(), new Vista(p, Util.getMillis(), compare(p.slow()))); }

    static void alert(AvisoPayload a) {
        Minecraft mc = Minecraft.getInstance();
        if (!Ajustes.AVISOS.get() || mc.player == null) return;
        mc.gui.getChat().addMessage(Component.literal("[Linewright] ").withColor(Theme.COPPER_LIGHT).append(a.text().copy().withStyle(ChatFormatting.WHITE))
                .append(Component.literal(" (" + a.pos().toShortString() + ")").withStyle(ChatFormatting.GRAY)));
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BELL.value(), 0.8f));
    }

    private static final Map<PlanSpec, List<Solver.Node>> PLANS = new HashMap<>();
    /** Si un plano guardado pide mas maquinas de esas para ese paso, lo dice. */
    private static Component compare(FabricaPayload.Lenta s) {
        EstucheData d = tube();
        if (d == null || s.out().isEmpty()) return null;
        PLANS.keySet().retainAll(new HashSet<>(d.plans()));
        for (PlanSpec p : d.plans()) {
            for (Solver.Node n : PLANS.computeIfAbsent(p, PlannerScreen::nodes)) {
                if (n.isBase() || !Solver.key(n.thing).equals(s.out())) continue;
                for (var e : n.need.entrySet()) if (e.getKey().toString().equals(s.block()) && e.getValue() > s.count())
                    return Component.translatable("linewright.fabrica.plano", p.name().isBlank() ? PlanData.stackOf(p.target()).getHoverName() : p.name(), e.getValue(), s.count());
            }
        }
        return null;
    }
    private static EstucheData tube() {
        var pl = Minecraft.getInstance().player;
        if (pl == null) return null;
        var st = pl.getMainHandItem().is(Linewright.ESTUCHE.get()) ? pl.getMainHandItem() : pl.getOffhandItem();
        return st.is(Linewright.ESTUCHE.get()) ? st.getOrDefault(Linewright.ESTUCHE_DATA.get(), EstucheData.EMPTY) : null;
    }
    private static List<Vista> now() {
        EstucheData d = tube();
        long t = Util.getMillis();
        if (d == null) return List.of();
        return ALL.values().stream().filter(v -> t - v.at < 3000 && d.factories().stream().anyMatch(g -> g.pos().equals(v.p.at()))).toList();
    }

    static void outlines(PoseStack ps, VertexConsumer vc, Vec3 c) {
        for (Vista v : now()) for (FabricaPayload.M m : v.p.machines()) {
            if (m.pos().distToCenterSqr(c) > 48 * 48) continue;
            int k = m.slow() ? SLOW : COLORS[Math.min(2, m.state())];
            float r = (k >> 16 & 255) / 255f, g = (k >> 8 & 255) / 255f, b = (k & 255) / 255f;
            for (int i = 0; i < (m.slow() ? 4 : 1); i++) LevelRenderer.renderLineBox(ps, vc, new AABB(m.pos()).inflate(0.01 + i * 0.025).move(-c.x, -c.y, -c.z), r, g, b, 1);
        }
    }

    static void hud(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || mc.options.hideGui) return;
        Vista best = null;
        double near = 48 * 48;
        FabricaPayload.M look = null;
        BlockPos hit = mc.hitResult instanceof BlockHitResult h ? h.getBlockPos() : null;
        for (Vista v : now()) if (v.p.machines().isEmpty()) {
            double q = v.p.at().distToCenterSqr(mc.player.position());
            if (q < near) { near = q; best = v; }
        }
        for (Vista v : now()) for (FabricaPayload.M m : v.p.machines()) {
            double q = m.pos().distToCenterSqr(mc.player.position());
            if (m.pos().equals(hit)) { look = m; best = v; near = -1; }
            else if (q < near) { near = q; best = v; }
        }
        List<Map.Entry<Component, Integer>> ghost = Fantasma.lines(tube() != null);
        if (best == null && ghost.isEmpty()) return;
        // Al tamano real en pixeles: con la interfaz ampliada, la letra de tamano 1 se ve cuadriculada
        var f = Ui.font((float) mc.getWindow().getGuiScale());
        int max = Math.min(230, mc.getWindow().getGuiScaledWidth() / 2);
        List<Map.Entry<FormattedCharSequence, Integer>> l = new ArrayList<>();
        for (var e : ghost) add(l, f, e.getKey(), max, e.getValue());
        int split = best == null ? 0 : l.size();
        if (best != null) {
        long busy = best.p.machines().stream().filter(m -> m.state() == 0).count();
        if (!best.p.machines().isEmpty()) add(l, f, Component.translatable("linewright.fabrica.titulo", best.p.machines().size(), busy), max, Theme.ACCENT);
        for (Component c : best.p.lines()) add(l, f, c, max, Theme.TEXT);
        var force = FORCE.get(best.p.at());
        if (force != null && force.capacity() > 0) add(l, f, Component.translatable("linewright.fabrica.fuerza", Cajon.n(force.stress()), Cajon.n(force.capacity()), force.rpm()), max, force.stress() > force.capacity() ? Theme.WARN : Theme.MUTED);
        if (best.plan != null) add(l, f, best.plan, max, Theme.INFO);
        if (look != null) {
            Component w = look.why().getString().isEmpty() ? Component.translatable("linewright.fabrica.estado" + look.state()) : look.why();
            add(l, f, Component.translatable("linewright.fabrica.mira", look.name(), look.load(), w), max, look.state() == 2 ? Theme.WARN : Theme.OK);
        }
        }
        int w = l.stream().mapToInt(e -> f.width(e.getKey())).max().orElse(0) + 16, y = 8;
        Ui.frame(g, 8, y, 8 + w, y + l.size() * 11 + 9, 2);
        Ui.rect(g, 8, y, 8 + w, y + l.size() * 11 + 9, Theme.PAPER);
        Ui.rect(g, 8, y, 10, y + l.size() * 11 + 9, Theme.COPPER);
        if (split > 0) Ui.rect(g, 14, y + 3.5f + split * 11, 4 + w, y + 4 + split * 11, Theme.EDGE);
        for (int i = 0; i < l.size(); i++) g.drawString(f, l.get(i).getKey(), 16, y + 5 + i * 11, l.get(i).getValue(), false);
    }
    private static void add(List<Map.Entry<FormattedCharSequence, Integer>> l, net.minecraft.client.gui.Font f, Component t, int max, int color) {
        for (FormattedCharSequence s : f.split(t, max)) l.add(Map.entry(s, color));
    }
}
