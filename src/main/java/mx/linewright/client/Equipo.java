package mx.linewright.client;

import mx.linewright.Obras;
import mx.linewright.PlanData;
import mx.linewright.PlanSpec;
import mx.linewright.Traza;
import mx.linewright.net.ObraPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/** Construir entre varios: cada capa se reparte en pedazos seguidos entre los que estan conectados, y todos ven como va cada quien. */
final class Equipo extends Cajon {
    private static List<Obras.Obra> all = List.of();
    private static UUID mine;
    private static final UUID NADA = new UUID(0, 0);

    // ---------- lo que se sabe ----------

    static Obras.Obra mine() { for (Obras.Obra b : all) if (b.id().equals(mine)) return b; return null; }
    static void forget() { all = List.of(); mine = null; told = null; }
    static void answer(ObraPayload.Lista p) {
        all = p.all();
        UUID me = Minecraft.getInstance().player.getUUID();
        Obras.Obra b = all.stream().filter(x -> x.has(me)).findFirst().orElse(null);
        mine = b == null ? null : b.id();
        if (b != null) Fantasma.adopt(b.spec(), b.at(), Direction.from2DDataValue(b.look()));
    }
    static boolean supported() { var c = Minecraft.getInstance().getConnection(); return c != null && c.hasChannel(ObraPayload.TYPE); }
    private static void ask(int what, UUID id, Obras.Obra b) { if (supported()) PacketDistributor.sendToServer(new ObraPayload(what, id, Optional.ofNullable(b))); }
    static void join(String id) { try { ask(ObraPayload.JOIN, UUID.fromString(id), null); } catch (IllegalArgumentException e) { /* no era una */ } }
    /** Comparte la que se puso con el servidor. */
    static void share() {
        PlanSpec s = Fantasma.plan();
        GlobalPos at = Fantasma.where();
        if (s != null && at != null) ask(ObraPayload.SHARE, NADA, new Obras.Obra(NADA, s, at, Fantasma.look().get2DDataValue(), List.of()));
    }
    /** Quito o cambio su fabrica fantasma: ya no anda en la de todos. */
    static void left() { if (mine != null) { mine = null; ask(ObraPayload.LEAVE, NADA, null); } }
    /** Si hay con quien compartirla. */
    static boolean company() { var c = Minecraft.getInstance().getConnection(); return supported() && c.getOnlinePlayers().size() > 1; }

    /** Los que andan en ella y estan conectados. */
    private static List<Obras.Socio> online(Obras.Obra b) {
        var c = Minecraft.getInstance().getConnection();
        return b == null || c == null ? List.of() : b.crew().stream().filter(s -> c.getPlayerInfo(s.id()) != null).toList();
    }

    // ---------- el reparto ----------

    /** A quien le toca cada pieza (lugar en crew) y como va cada uno en la capa de ahora. me = -1 si se construye solo. */
    record Reparto(List<Obras.Socio> crew, int[] who, int me, int[] done, int[] all) {
        static final Reparto SOLO = new Reparto(List.of(), new int[0], -1, new int[0], new int[0]);
        boolean on() { return me >= 0 && crew.size() > 1; }
        /** Le toca a otro, y yo todavia tengo que hacer. */
        boolean other(int i) { return on() && done[me] < all[me] && who[i] != me; }
        boolean free() { return on() && done[me] >= all[me]; }
    }
    private static Traza.Dibujo of;
    private static List<Obras.Socio> by = List.of();
    private static int[] who = {};
    static Reparto split(Traza.Dibujo d, int[] stage, boolean[] miss, int now) {
        List<Obras.Socio> crew = online(mine());
        UUID id = Minecraft.getInstance().player.getUUID();
        int me = -1;
        for (int i = 0; i < crew.size(); i++) if (crew.get(i).id().equals(id)) me = i;
        if (me < 0) return Reparto.SOLO;
        if (d != of || !crew.equals(by)) { of = d; by = crew; who = share(d, stage, crew.size()); }
        int[] done = new int[crew.size()], all = new int[crew.size()];
        for (int i = 0; i < who.length; i++) if (stage[i] == now) { all[who[i]]++; if (!miss[i]) done[who[i]]++; }
        return new Reparto(crew, who, me, done, all);
    }
    /** Cada capa en pedazos seguidos a lo largo, del mismo tamano; una banda no se parte entre dos. */
    private static int[] share(Traza.Dibujo d, int[] stage, int n) {
        int[] r = new int[d.parts().size()];
        if (n < 2) return r;
        Map<BlockPos, BlockState> belts = new HashMap<>();
        int x0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z0 = x0, z1 = x1;
        for (Traza.Pieza p : d.parts()) {
            if (BuiltInRegistries.BLOCK.getKey(p.state().getBlock()).getPath().equals("belt")) belts.put(p.pos(), p.state());
            x0 = Math.min(x0, p.pos().getX()); x1 = Math.max(x1, p.pos().getX()); z0 = Math.min(z0, p.pos().getZ()); z1 = Math.max(z1, p.pos().getZ());
        }
        boolean wide = x1 - x0 >= z1 - z0;
        Map<Integer, List<Integer>> layers = new TreeMap<>();
        for (int i = 0; i < r.length; i++) layers.computeIfAbsent(stage[i], k -> new ArrayList<>()).add(i);
        BlockPos[] at = new BlockPos[r.length];
        for (int i = 0; i < r.length; i++) at[i] = first(belts, d.parts().get(i).pos());
        for (List<Integer> l : layers.values()) {
            l.sort(Comparator.comparingInt((Integer i) -> wide ? at[i].getX() : at[i].getZ()).thenComparingInt(i -> wide ? at[i].getZ() : at[i].getX()).thenComparingInt(i -> at[i].getY()).thenComparingInt(i -> i));
            for (int k = 0; k < l.size(); k++) {
                int i = l.get(k);
                r[i] = k > 0 && at[i].equals(at[l.get(k - 1)]) ? r[l.get(k - 1)] : (int) ((long) k * n / l.size());
            }
        }
        return r;
    }
    private static BlockPos first(Map<BlockPos, BlockState> belts, BlockPos p) {
        BlockState s = belts.get(p);
        if (s == null) return p;
        Direction back = s.getValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING).getOpposite();
        for (int i = 0; i < 32; i++) {
            BlockPos q = belts.containsKey(p.relative(back)) ? p.relative(back) : belts.containsKey(p.relative(back).above()) ? p.relative(back).above() : belts.containsKey(p.relative(back).below()) ? p.relative(back).below() : null;
            if (q == null || belts.get(q).getValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING) != back.getOpposite()) break;
            p = q;
        }
        return p;
    }
    static int color(int i) { return Theme.LINKS[i % Theme.LINKS.length]; }

    /** Renglones de la esquina: lo mio y lo de los demas. */
    static void lines(Guia.Estado g, List<Map.Entry<Component, Integer>> l) {
        Obras.Obra b = mine();
        if (b == null) return;
        Reparto r = g.team();
        if (!r.on()) { l.add(Map.entry(Component.translatable("linewright.equipo.solo"), Theme.MUTED)); return; }
        if (g.now() >= g.stages()) return;
        l.add(Map.entry(r.free() ? Component.translatable("linewright.equipo.ayuda") : Component.translatable("linewright.equipo.mio", r.done[r.me], r.all[r.me]), r.free() ? Theme.OK : Theme.TEXT));
        for (int i = 0; i < r.crew.size(); i++) if (i != r.me) l.add(Map.entry(Component.literal(r.crew.get(i).name() + "  " + r.done[i] + "/" + r.all[i]), color(i)));
    }
    private static UUID told;
    /** Ya no falta nada: se avisa una vez y la obra se cierra para todos. */
    static void ready() { if (mine != null && !mine.equals(told)) { told = mine; ask(ObraPayload.DONE, mine, null); } }

    // ---------- el cajon ----------

    Equipo(PlannerScreen p) { super(p); }
    @Override int icon() { return Ui.TEAM; }
    @Override Component title() { return Component.translatable("linewright.equipo.titulo"); }
    @Override Component sub() { return Component.translatable("linewright.equipo.van", all.size()); }
    @Override Component note() { return Component.translatable("linewright.equipo.nota"); }

    @Override float body(GuiGraphics g, float y, float pt) {
        if (!supported()) return text(g, Component.translatable("linewright.equipo.sin"), y, Theme.WARN);
        Obras.Obra b = mine();
        if (b == null) {
            if (Fantasma.plan() == null) y = text(g, Component.translatable("linewright.equipo.pon"), y, Theme.TEXT) + 3;
            else y = button(g, x + 8, y, w - 18, Ui.SHARE, "linewright.equipo.compartir", Equipo::share) + 3;
        } else y = card(g, b, y, true);
        for (Obras.Obra o : all) if (o != b) y = card(g, o, y, false);
        return y;
    }
    private float card(GuiGraphics g, Obras.Obra b, float y, boolean in) {
        Guia.Estado s = in ? Fantasma.state() : null;
        int rows = s != null && s.team().crew().size() > 0 ? s.team().crew().size() : 0;
        float h = 44 + rows * 13 + 21;
        if (!seen(y, h)) return y + h + 5;
        Ui.box(g, x + 8, y, w - 18, h, 1, 1, in ? Theme.COPPER : Theme.EDGE, in ? Theme.PICKED : Theme.FIELD);
        g.renderItem(PlanData.stackOf(b.spec().target()), x + 13, Math.round(y) + 5);
        Ui.fit(g, f, b.name().getString(), x + 34, y + 5, w - 50, Theme.TEXT);
        var pl = Minecraft.getInstance().player;
        boolean here = b.at().dimension() == pl.level().dimension();
        Ui.fit(g, f, b.at().pos().toShortString() + (here ? "  ·  " + Math.round(Math.sqrt(b.at().pos().distToCenterSqr(pl.position()))) + " m" : ""), x + 34, y + 15, w - 50, Theme.MUTED);
        float yy = y + 28;
        if (rows == 0) Ui.fit(g, f, String.join(", ", b.crew().stream().map(Obras.Socio::name).toList()), x + 13, yy, w - 28, Theme.TEXT);
        else {
            Ui.fit(g, f, s.now() < s.stages() ? Component.translatable("linewright.equipo.capa", s.now() + 1, s.stages()).getString() : Component.translatable("linewright.fantasma.lista").getString(), x + 13, yy, w - 28, Theme.TEXT);
            for (int i = 0; i < rows; i++) {
                yy += 13;
                int d = s.team().done()[i], a = s.team().all()[i];
                float bw = w - 128;
                Ui.fit(g, f, s.team().crew().get(i).name(), x + 13, yy, 66, i == s.team().me() ? Theme.ACCENT : Theme.TEXT);
                Ui.round(g, x + 82, yy + 1, bw, 6, 1, Theme.EDGE);
                if (d > 0) Ui.round(g, x + 82, yy + 1, bw * d / Math.max(1, a), 6, 1, color(i));
                Ui.fit(g, f, d + "/" + a, x + 86 + bw, yy, 34, Theme.MUTED);
            }
        }
        yy = y + h - 22;
        boolean own = b.crew().get(0).id().equals(pl.getUUID()) || pl.hasPermissions(2);
        float half = (w - 30) / 2f;
        if (in) button(g, x + 13, yy, own ? half - 2 : w - 28, Ui.CLOSE, "linewright.equipo.salir", () -> ask(ObraPayload.LEAVE, NADA, null));
        else button(g, x + 13, yy, own ? half - 2 : w - 28, Ui.TEAM, "linewright.equipo.unirse", () -> ask(ObraPayload.JOIN, b.id(), null));
        if (own) button(g, x + 15 + half, yy, half - 2, Ui.TRASH, "linewright.equipo.quitar", () -> ask(ObraPayload.DELETE, b.id(), null));
        return y + h + 5;
    }
    private float button(GuiGraphics g, float bx, float y, float bw, int icon, String key, Runnable r) {
        boolean o = zone(bx, y, bw, 18, r);
        Ui.box(g, bx, y, bw, 18, 1, 1, o ? Theme.COPPER : Theme.EDGE, o ? Theme.HOVER : Theme.PAPER);
        Ui.icon(g, icon, bx + 5, y + 4, 10, Theme.ACCENT);
        Ui.fit(g, f, Component.translatable(key).getString(), bx + 19, y + 5, (int) bw - 22, Theme.TEXT);
        return y + 20;
    }
}
