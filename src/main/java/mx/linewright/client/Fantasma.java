package mx.linewright.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import mx.linewright.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.model.data.ModelData;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** La fabrica fantasma: el plano dibujado en el mundo, transparente, en donde va cada maquina. Vive solo en el juego de quien la puso. */
final class Fantasma {
    private Fantasma() {}
    private static final double FAR = 64;
    private static PlanSpec spec;
    private static GlobalPos at;
    private static Direction look = Direction.SOUTH;
    /** true mientras sigue a la mirada, antes de fijarla. */
    private static boolean placing;
    private static Traza.Dibujo base, shown;
    private static boolean loaded;
    /** La que ya estaba puesta, por si se cancela la nueva. */
    private static Runnable back;
    /** El boton que termino de colocar: mientras siga apretado no hace nada mas. */
    private static net.minecraft.client.KeyMapping held;
    static boolean held() { return held != null; }

    static boolean active(PlanSpec p) { load(); return spec != null && at != null && spec.equals(p); }
    static boolean placing() { return placing; }
    /** El plano de la que esta puesta, tal como quedo acomodada; null si no hay. */
    static PlanSpec plan() { load(); return at == null ? null : spec; }
    static GlobalPos where() { return at; }
    static Direction look() { return look; }
    /** Como va la que esta puesta; null si no hay o es de otra dimension. */
    static Guia.Estado state() { Traza.Dibujo d = placing ? null : current(); return d == null ? null : Guia.look(d); }
    /** La fabrica de todos pasa a ser la que se ve aqui. */
    static void adopt(PlanSpec s, GlobalPos g, Direction k) {
        load();
        if (!placing && s.equals(spec) && g.equals(at) && k == look) return;
        spec = s; at = g; look = k; base = shown = null; placing = false; back = null;
        save();
    }

    /** Empieza a colocar el plano; devuelve false si no tiene ninguna maquina que poner. */
    static boolean start(PlanSpec p) {
        load();
        Traza.Dibujo d = Traza.draw(PlannerScreen.nodes(p), p);
        if (d.parts().isEmpty()) return false;
        if (at != null) { PlanSpec s = spec; GlobalPos g = at; Direction k = look; back = () -> { spec = s; at = g; look = k; base = shown = null; placing = false; }; }
        spec = p;
        base = d;
        at = null;
        shown = null;
        placing = true;
        return true;
    }
    static void stop() { if (at != null || back != null) Equipo.left(); back = null; spec = null; at = null; base = shown = null; placing = false; save(); }
    /** Hay una puesta de ese mismo producto, pero con otro acomodo. */
    static boolean other(PlanSpec p) { return spec != null && spec.target().equals(p.target()) && !active(p); }
    /** Al salir del mundo: se olvida de la pantalla, pero queda guardada. */
    static void leave() { back = null; held = null; spec = null; at = null; base = shown = null; placing = false; loaded = false; }
    /** Cambiaron las recetas: se vuelve a trazar. */
    static void redraw() { base = shown = null; }

    /** Clic mientras se coloca. */
    static void click(boolean fix) {
        Minecraft mc = Minecraft.getInstance();
        held = fix ? mc.options.keyUse : mc.options.keyAttack;
        if (fix && shown != null && aim() != null) {
            BlockPos to = aim();
            look = mc.player.getDirection();
            if (mc.player.isShiftKeyDown()) {
                Terreno.Lugar l = Terreno.fit(spec, base, to, look);
                if (l == null) {
                    Terreno.Hueco h = Terreno.biggest;
                    mc.gui.setOverlayMessage(h == null ? Component.translatable("linewright.terreno.nada") : Component.translatable("linewright.terreno.no_cabe", h.wide() + " × " + h.deep() + " × " + h.high()), false);
                    return;
                }
                boolean mini = l.spec().mini() && !spec.mini();
                spec = l.spec(); base = l.base(); to = l.at(); look = l.look();
                BlockPos z = base.size();
                var said = Component.translatable(l.same() ? "linewright.terreno.movida" : mini ? "linewright.terreno.mini" : "linewright.terreno.acomodada", z.getX() + " × " + z.getZ() + " × " + z.getY()).withStyle(net.minecraft.ChatFormatting.GRAY);
                if (!l.same()) said.append(" ").append(Component.translatable("linewright.terreno.ver").withStyle(s -> s.withColor(net.minecraft.ChatFormatting.GOLD).withUnderlined(true).withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND, "/linewright plano"))));
                mc.gui.getChat().addMessage(said);
            }
            at = GlobalPos.of(mc.level.dimension(), to);
            shown = null;
            placing = false;
            back = null;
            save();
            Equipo.left();
            Motor m = Motor.de(spec);
            if (m == null && base.wheels() > 0 && base.engine() != Motor.Tipo.WHEELS) mc.gui.getChat().addMessage(Medidas.engine(base).copy().withStyle(net.minecraft.ChatFormatting.GRAY));
            if (m != null) mc.gui.getChat().addMessage(Component.translatable("linewright.motor.arranca_" + m.type().key()).withStyle(net.minecraft.ChatFormatting.GRAY));
            mc.gui.setOverlayMessage(Component.translatable(m != null ? "linewright.fantasma.fija_motor" : base.wheels() > 0 && base.engine() == Motor.Tipo.WHEELS ? "linewright.fantasma.fija_ruedas" : base.belts() ? "linewright.fantasma.fija_bandas" : "linewright.fantasma.fija"), false);
            if (Equipo.company()) mc.gui.getChat().addMessage(Component.translatable("linewright.equipo.oferta").withStyle(net.minecraft.ChatFormatting.GRAY).append(" ").append(Component.translatable("linewright.equipo.oferta_si").withStyle(s -> s.withColor(net.minecraft.ChatFormatting.GOLD).withUnderlined(true).withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND, "/linewright obra")))));
        } else if (!fix) { if (back == null) stop(); else { back.run(); back = null; } }
    }
    private static BlockPos aim() {
        Minecraft mc = Minecraft.getInstance();
        HitResult h = mc.player.pick(24, 1, false);
        return h instanceof BlockHitResult b && h.getType() == HitResult.Type.BLOCK ? mc.level.getBlockState(b.getBlockPos()).canBeReplaced() ? b.getBlockPos() : b.getBlockPos().relative(b.getDirection()) : null;
    }

    private static BlockPos last;
    private static Direction facing;
    /** Por pieza, las caras que tapa el bloque de junto: en un edificio son casi todas. */
    private static Traza.Dibujo hidOf;
    private static byte[] hid = {};
    private static byte[] hidden(Traza.Dibujo d) {
        if (d == hidOf) return hid;
        Map<BlockPos, BlockState> all = new HashMap<>();
        for (Traza.Pieza p : d.parts()) if (wall(p)) all.put(p.pos(), p.state());
        byte[] h = new byte[d.parts().size()];
        for (int i = 0; i < h.length && !all.isEmpty(); i++) {
            Traza.Pieza p = d.parts().get(i);
            if (wall(p)) for (Direction k : Direction.values()) {
                BlockState o = all.get(p.pos().relative(k));
                if (o != null && (o.canOcclude() || o.is(p.state().getBlock()))) h[i] |= (byte) (1 << k.ordinal());
            }
        }
        hidOf = d;
        return hid = h;
    }
    private static boolean wall(Traza.Pieza p) { return p.step() < 0 && !(p.state().getBlock() instanceof net.minecraft.world.level.block.DoorBlock); }

    private static Traza.Dibujo current() {
        Minecraft mc = Minecraft.getInstance();
        load();
        if (spec == null || mc.level == null) return null;
        if (base == null) base = Traza.draw(PlannerScreen.nodes(spec), spec);
        if (placing) {
            BlockPos p = aim();
            Direction k = mc.player.getDirection();
            // Quieto no se vuelve a girar todo en cada cuadro
            if (shown == null || p == null || !p.equals(last) || k != facing) shown = p == null ? null : Traza.turn(base, p, k);
            last = p; facing = k;
            return shown;
        }
        if (at == null || at.dimension() != mc.level.dimension()) return null;
        if (shown == null) shown = Traza.turn(base, at.pos(), look);
        return shown;
    }

    // ---------- dibujo ----------

    static void render(PoseStack ps, Vec3 c, org.joml.Matrix4f view) {
        LABELS.clear();
        Minecraft mc = Minecraft.getInstance();
        if (held != null && !held.isDown()) held = null;
        Traza.Dibujo d = current();
        if (d == null) return;
        MultiBufferSource.BufferSource buf = mc.renderBuffers().bufferSource();
        RenderType glass = RenderType.entityTranslucentCull(TextureAtlas.LOCATION_BLOCKS);
        Guia.Estado guide = placing ? null : Guia.look(d);
        boolean steps = guide != null && Ajustes.CAPAS.get();
        byte[] hidden = hidden(d);
        Vec3 ahead = new Vec3(mc.gameRenderer.getMainCamera().getLookVector());
        var rnd = net.minecraft.util.RandomSource.create();
        int[] left = new int[d.steps().size()], all = new int[left.length];
        for (int i = 0; i < d.parts().size(); i++) {
            Traza.Pieza p = d.parts().get(i);
            if (p.step() >= 0) all[p.step()]++;
            BlockState now = mc.level.getBlockState(p.pos());
            if (Guia.here(p, now)) continue;
            if (p.step() >= 0) left[p.step()]++;
            if (steps && guide.stage()[i] != guide.now()) continue;
            if (p.pos().distToCenterSqr(c) > FAR * FAR || p.pos().getCenter().subtract(c).dot(ahead) < -1.5) continue;
            tint = guide != null && guide.team().other(i) ? Equipo.color(guide.team().who()[i]) : 0;
            ps.pushPose();
            ps.translate(p.pos().getX() - c.x, p.pos().getY() - c.y, p.pos().getZ() - c.z);
            // Un poco mas chica: no parpadea contra los bloques de al lado
            ps.translate(0.5, 0.5, 0.5);
            ps.scale(0.98f, 0.98f, 0.98f);
            if (!p.icon().isEmpty() || p.state().getRenderShape() == RenderShape.INVISIBLE) {
                if (p.icon().isEmpty()) { ps.popPose(); continue; }
                if (p.state().getValues().values().stream().anyMatch(v -> v == Direction.Axis.X)) ps.mulPose(Axis.YP.rotationDegrees(90));
                if (p.state().getValues().values().stream().noneMatch(v -> v == Direction.Axis.Y) && p.state().getFluidState().isEmpty()) ps.mulPose(Axis.XP.rotationDegrees(90));
                else if (!p.state().getFluidState().isEmpty()) ps.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
                mc.getItemRenderer().renderStatic(p.icon(), ItemDisplayContext.NONE, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ps, t -> new Glass(buf.getBuffer(glass)), mc.level, 0);
            } else {
                ps.translate(-0.5, -0.5, -0.5);
                var model = mc.getBlockRenderer().getBlockModel(p.state());
                if (wall(p)) {
                    var to = new Glass(buf.getBuffer(glass));
                    for (Direction k : Direction.values()) {
                        // Por capas, la de arriba y la de abajo no se estan viendo
                        if ((hidden[i] >> k.ordinal() & 1) == 1 && !(steps && k.getAxis() == Direction.Axis.Y)) continue;
                        rnd.setSeed(42);
                        for (var q : model.getQuads(p.state(), k, rnd, ModelData.EMPTY, null)) to.putBulkData(ps.last(), q, 1, 1, 1, 1, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
                    }
                    ps.popPose();
                    continue;
                }
                mc.getBlockRenderer().getModelRenderer().renderModel(ps.last(), new Glass(buf.getBuffer(glass)), p.state(), model, 1, 1, 1, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
            }
            ps.popPose();
        }
        tint = 0;
        buf.endBatch(glass);
        if (guide != null && guide.ready()) Equipo.ready();
        var lines = buf.getBuffer(RenderType.lines());
        if (guide != null) guide.bad().forEach((p, m) -> {
            if (p.distToCenterSqr(c) > FAR * FAR) return;
            // Rojo lo que hay que quitar o girar; amarillo lo que solo falta ajustar
            boolean soft = m == Guia.Mal.AJUSTE;
            LevelRenderer.renderLineBox(ps, lines, new AABB(p).inflate(0.02).move(-c.x, -c.y, -c.z), 0.88f, soft ? 0.7f : 0.3f, soft ? 0.25f : 0.2f, 1);
        });
        if (placing) for (BlockPos p : Terreno.look(d).block()) {
            if (p.distToCenterSqr(c) <= FAR * FAR) LevelRenderer.renderLineBox(ps, lines, new AABB(p).inflate(0.01).move(-c.x, -c.y, -c.z), 0.88f, 0.3f, 0.2f, 1);
        }
        // Mientras se coloca se ve todo lo que va a ocupar, con lugar para los ejes
        if (placing && aim() != null) LevelRenderer.renderLineBox(ps, lines, box(d.size(), aim(), mc.player.getDirection()).move(-c.x, -c.y, -c.z), 0.94f, 0.54f, 0.3f, 0.8f);
        Traza.Pieza t = target(d);
        if (t != null) LevelRenderer.renderLineBox(ps, lines, new AABB(t.pos()).move(-c.x, -c.y, -c.z), 0.94f, 0.54f, 0.3f, 1);
        buf.endBatch(RenderType.lines());
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < left.length; i++) if (left[i] > 0) order.add(i);
        order.sort(Comparator.comparingDouble(i -> d.steps().get(i).sign().distToCenterSqr(c)));     // de cerca a lejos: el mas cercano se queda en su lugar
        int[] num = numbers(spec, d);
        List<float[]> taken = new ArrayList<>();
        List<Runnable> signs = new ArrayList<>();
        for (int i : order) {
            Traza.Paso s = d.steps().get(i);
            Vec3 p = s.sign().getCenter();
            if (p.distanceToSqr(c) > FAR * FAR) continue;
            Component text = Component.literal(num[i] + ". ").append(s.thing().name()).append("  " + (all[i] - left[i]) + "/" + all[i]);
            float up = room(p.subtract(c), mc.font.width(text), taken);
            if (mc.options.hideGui) { signs.add(0, () -> sign(ps, buf, p, c, text, up)); continue; }
            var q = view.transform(new org.joml.Vector4f(p.subtract(c).toVector3f(), 1));
            if (q.w > 0.1f) LABELS.add(0, new Letrero(text, q.x / q.w, q.y / q.w, size(p.distanceTo(c)) * view.getRow(1, new org.joml.Vector3f()).length() / q.w, up));
        }
        signs.forEach(Runnable::run);
    }
    private static AABB box(BlockPos size, BlockPos at, Direction look) {
        BlockPos a = Traza.spin(new BlockPos(size.getX() / 2 - size.getX() + 1, 0, 0), look).offset(at), b = Traza.spin(new BlockPos(size.getX() / 2, size.getY() - 1, size.getZ() - 1), look).offset(at);
        return AABB.encapsulatingFullBlocks(a, b);
    }
    /** El numero de cada paso, el mismo que trae en la mesa y en el mapa. */
    private static PlanSpec numbered;
    private static final Map<mx.linewright.Thing, Integer> NUMBERS = new HashMap<>();
    static int[] numbers(PlanSpec s, Traza.Dibujo d) {
        if (s != null && s != numbered) {
            NUMBERS.clear();
            numbered = s;
            int k = 0;
            for (Solver.Node n : PlannerScreen.nodes(s).reversed()) if (!n.isBase()) NUMBERS.put(n.thing, ++k);
        }
        int[] r = new int[d.steps().size()];
        for (int i = 0; i < r.length; i++) r[i] = s == null ? i + 1 : NUMBERS.getOrDefault(d.steps().get(i).thing(), i + 1);
        return r;
    }
    private static float size(double far) { return (float) Mth(far / 9, 1, 2.6) * 0.025f; }
    /** Cuanto subir un letrero, en renglones suyos, para que no tape a uno mas cercano. taken = lo que ya ocupan, como se ve en la pantalla. */
    private static float room(Vec3 v, float w, List<float[]> taken) {
        org.joml.Vector3f e = v.toVector3f().rotate(Minecraft.getInstance().getEntityRenderDispatcher().cameraOrientation().conjugate(new org.joml.Quaternionf()));
        if (e.z >= -0.1f) return 0;
        float k = size(v.length()) / -e.z, x = e.x / -e.z, y = e.y / -e.z, half = (w / 2 + 2) * k, tall = 11 * k, at = y;
        for (int turn = 0; turn < 12; turn++) {
            float now = at;
            float[] hit = taken.stream().filter(t -> Math.abs(t[0] - x) < t[2] + half && now < t[1] + t[3] && t[1] < now + tall).findFirst().orElse(null);
            if (hit == null) break;
            at = hit[1] + hit[3];
        }
        taken.add(new float[]{x, at, half, tall});
        return (at - y) / k;
    }
    /** Un letrero ya puesto en la pantalla, de -1 a 1; size = alto de un punto de letra en esa misma medida. */
    private record Letrero(Component text, float x, float y, float size, float up) {}
    private static final List<Letrero> LABELS = new ArrayList<>();
    /** Van sobre la pantalla y no en el mundo: con shaders, lo transparente de la fabrica se dibuja al final y los taparia. */
    static void labels(net.minecraft.client.gui.GuiGraphics g) {
        Font f = Minecraft.getInstance().font;
        for (Letrero l : LABELS) {
            float k = l.size * g.guiHeight() / 2;
            int w = f.width(l.text);
            g.pose().pushPose();
            g.pose().translate((l.x + 1) / 2 * g.guiWidth(), (1 - l.y) / 2 * g.guiHeight(), 0);
            g.pose().scale(k, k, 1);
            g.pose().translate(-w / 2f, -l.up, 0);
            g.fill(-2, -1, w + 1, 9, 0xA0402010);
            g.drawString(f, l.text, 0, 0, 0xFFFFFFFF, false);
            g.pose().popPose();
        }
        LABELS.clear();
    }
    /** Lo mismo pero en el mundo, para cuando la pantalla esta escondida (F1). Letrero que siempre mira a la camara: el objeto que sale de ese renglon y cuantas piezas van puestas. */
    private static void sign(PoseStack ps, MultiBufferSource.BufferSource buf, Vec3 p, Vec3 c, Component text, float up) {
        Minecraft mc = Minecraft.getInstance();
        ps.pushPose();
        ps.translate(p.x - c.x, p.y - c.y, p.z - c.z);
        ps.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
        float k = size(p.distanceTo(c));
        ps.scale(k, -k, k);
        ps.translate(0, -up, 0);
        float w = mc.font.width(text);
        // Primero el fondo y las letras tenues, que se ven detras de las paredes; encima, las letras claras
        mc.font.drawInBatch(text, -w / 2, 0, 0xB0FFFFFF, false, ps.last().pose(), buf, Font.DisplayMode.SEE_THROUGH, 0x90402010, LightTexture.FULL_BRIGHT);
        buf.endBatch();
        mc.font.drawInBatch(text, -w / 2, 0, 0xFFFFFFFF, false, ps.last().pose(), buf, Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
        buf.endBatch();
        ps.popPose();
    }
    private static double Mth(double v, double a, double b) { return Math.max(a, Math.min(b, v)); }

    /** La pieza fantasma que se esta mirando. */
    private static Traza.Pieza target(Traza.Dibujo d) {
        Minecraft mc = Minecraft.getInstance();
        if (placing || mc.player == null) return null;
        Vec3 a = mc.player.getEyePosition(), b = a.add(mc.player.getViewVector(1).scale(8));
        double best = mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.BLOCK ? mc.hitResult.getLocation().distanceToSqr(a) + 0.01 : 64;
        Traza.Pieza r = null;
        Guia.Estado guide = Guia.look(d);
        // Un bloque ya puesto pero mal tambien se puede mirar, para saber que le falta
        if (mc.hitResult instanceof BlockHitResult q && guide.bad().containsKey(q.getBlockPos()))
            for (Traza.Pieza p : d.parts()) if (p.pos().equals(q.getBlockPos())) return p;
        for (int i = 0; i < d.parts().size(); i++) {
            Traza.Pieza p = d.parts().get(i);
            if (p.pos().distToCenterSqr(a) > 81 || Guia.here(p, mc.level.getBlockState(p.pos())) || Ajustes.CAPAS.get() && guide.stage()[i] != guide.now()) continue;
            Vec3 h = new AABB(p.pos()).clip(a, b).orElse(null);
            if (h != null && h.distanceToSqr(a) < best) { best = h.distanceToSqr(a); r = p; }
        }
        return r;
    }

    /** Renglones para el cuadro de la esquina, o vacio si no hay nada que decir. */
    static List<Map.Entry<Component, Integer>> lines(boolean tube) {
        Minecraft mc = Minecraft.getInstance();
        Traza.Dibujo d = placing && shown == null ? base : shown;
        if (spec == null || d == null || mc.level == null || !placing && (at == null || at.dimension() != mc.level.dimension())) return List.of();
        List<Map.Entry<Component, Integer>> l = new ArrayList<>();
        Component name = spec.name().isBlank() ? PlanData.stackOf(spec.target()).getHoverName() : Component.literal(spec.name());
        if (placing) {
            l.add(Map.entry(Component.translatable("linewright.fantasma.titulo", name, d.parts().size()), Theme.ACCENT));
            l.add(Map.entry(Component.translatable("linewright.fantasma.coloca"), Theme.TEXT));
            l.add(Map.entry(Component.translatable("linewright.terreno.ayuda"), Theme.TEXT));
            BlockPos z = d.size();
            l.add(Map.entry(Component.translatable(d.fits() ? "linewright.gui.espacio_ocupa" : "linewright.gui.espacio_no_cabe", z.getX() + " × " + z.getZ() + " × " + z.getY()), d.fits() ? Theme.MUTED : Theme.WARN));
            if (d.cut()) l.add(Map.entry(Component.translatable("linewright.fantasma.corta", Traza.MAX), Theme.WARN));
            if (shown != null) {
                Terreno.Estado e = Terreno.look(shown);
                l.add(Map.entry(e.block().isEmpty() ? Component.translatable("linewright.terreno.libre") : Component.translatable("linewright.terreno.estorban", e.block().size()), e.block().isEmpty() ? Theme.OK : Theme.WARN));
                if (e.air() > 0) l.add(Map.entry(Component.translatable("linewright.terreno.piso", e.air()), Theme.WARN));
            }
            return l;
        }
        Traza.Pieza t = target(d);
        if (!tube && t == null || at == null || at.pos().distToCenterSqr(mc.player.position()) > FAR * FAR) return List.of();
        long done = d.parts().stream().filter(p -> Guia.here(p, mc.level.getBlockState(p.pos()))).count();
        Guia.Estado guide = Guia.look(d);
        l.add(Map.entry(Component.translatable("linewright.fantasma.van", name, done, d.parts().size()), Theme.ACCENT));
        if (t != null) l.add(Map.entry(Component.translatable("linewright.fantasma.aqui", t.icon().isEmpty() ? t.state().getBlock().getName() : t.icon().getHoverName(), t.step() < 0 ? Component.translatable("linewright.gui.edificio") : d.steps().get(t.step()).thing().name()), Theme.TEXT));
        if (t != null) {
            Component fix = guide.bad().containsKey(t.pos()) ? Guia.fix(t, guide.bad().get(t.pos())) : null;
            if (fix != null) l.add(Map.entry(fix, Theme.WARN));
            for (Component b : barrels(d, t.pos())) l.add(Map.entry(b, Theme.MUTED));
            Component filter = filter(d.data().get(t.pos()));
            if (filter != null) l.add(Map.entry(filter, guide.bad().get(t.pos()) == Guia.Mal.AJUSTE ? Theme.WARN : Theme.MUTED));
            return l;
        }
        if (Ajustes.CAPAS.get() && guide.now() < guide.stages()) {
            l.add(Map.entry(guide.fluid() ? Component.translatable("linewright.guia.liquidos", guide.done(), guide.all()) : Component.translatable("linewright.guia.capa", guide.now() + 1, guide.stages(), guide.done(), guide.all()), Theme.TEXT));
            var need = Component.empty();
            for (var e : guide.need().subList(0, Math.min(6, guide.need().size()))) need.append(need.getSiblings().isEmpty() ? "" : ", ").append(e.getValue() + " × ").append(e.getKey());
            if (guide.need().size() > 6) need.append(", …");
            if (!guide.need().isEmpty()) l.add(Map.entry(Component.translatable("linewright.guia.faltan", need), Theme.MUTED));
            Equipo.lines(guide, l);
        }
        long set = guide.bad().values().stream().filter(m -> m == Guia.Mal.AJUSTE).count(), wrong = guide.bad().size() - set;
        if (wrong > 0) l.add(Map.entry(Component.translatable("linewright.guia.mal", wrong), Theme.WARN));
        if (set > 0) l.add(Map.entry(Component.translatable("linewright.guia.ajustar", set), Theme.WARN));
        guide.bad().keySet().stream().min(Comparator.comparingDouble(q -> q.distToCenterSqr(mc.player.position()))).ifPresent(q ->
                d.parts().stream().filter(p -> p.pos().equals(q)).findFirst().ifPresent(p -> l.add(Map.entry(Component.translatable("linewright.guia.cerca", Guia.name(p), q.toShortString()), Theme.MUTED))));
        if (guide.ready()) l.add(Map.entry(Component.translatable("linewright.fantasma.lista"), Theme.OK));
        return l;
    }

    /** Que lleva un barril de la linea con bandas; puede llevar varias cosas. */
    static List<Component> barrels(Traza.Dibujo d, BlockPos at) {
        Map<String, List<Thing>> m = new LinkedHashMap<>();
        for (Traza.Barril b : d.barrels()) if (b.pos().equals(at)) m.computeIfAbsent(b.use(), k -> new ArrayList<>()).add(b.thing());
        List<Component> l = new ArrayList<>();
        m.forEach((k, v) -> l.add(Component.translatable("linewright.barril." + k, names(v))));
        return l;
    }
    static Component names(List<Thing> l) {
        var r = Component.empty();
        for (Thing t : new LinkedHashSet<>(l)) r.append(r.getSiblings().isEmpty() ? "" : ", ").append(t.name());
        return r;
    }
    /** El filtro que hay que ponerle a mano a un embudo, una tolva o una sierra. */
    private static Component filter(CompoundTag t) {
        if (t != null && t.contains("InteractionPoints")) return Component.translatable("linewright.fantasma.brazo");
        if (t != null && t.getBoolean("Cover")) return Component.translatable("linewright.fantasma.tapa");
        if (t != null && t.contains("FrequencyFirst")) return Component.translatable("linewright.fantasma.enlace", item(t.getCompound("FrequencyFirst")), item(t.getCompound("FrequencyLast")));
        if (t != null && t.contains("ConnectedInput")) return Component.translatable("linewright.fantasma.llave");
        if (t == null || !t.contains("Filter")) return null;
        CompoundTag f = t.getCompound("Filter");
        var parts = f.getCompound("components");
        if (!parts.contains("create:filter_items")) {
            Component n = item(f);
            if (t.contains("OnAboveAmount")) return Component.translatable("linewright.fantasma.interruptor", n, t.getInt("OnAboveAmount"), t.getInt("OffBelowAmount"));
            if (t.getBoolean("UpTo")) return Component.translatable("linewright.fantasma.filtro_hasta", n, t.getInt("FilterAmount"));
            return t.contains("FilterAmount") ? Component.translatable("linewright.fantasma.filtro_cuantos", n, t.getInt("FilterAmount")) : Component.translatable("linewright.fantasma.filtro", n);
        }
        var r = Component.empty();
        for (CompoundTag x : mx.linewright.Bandas.inside(parts)) r.append(r.getSiblings().isEmpty() ? "" : ", ").append(item(x));
        return Component.translatable(parts.getBoolean("create:filter_items_blacklist") ? "linewright.fantasma.filtro_menos" : "linewright.fantasma.filtro_solo", r)
                .append(mx.linewright.Bandas.inside(parts).size() > 18 ? Component.literal(". ").append(Component.translatable("linewright.fantasma.filtro_dentro")) : Component.empty());
    }
    private static Component item(CompoundTag t) { return PlanData.stackOf(net.minecraft.resources.ResourceLocation.parse(t.getString("id"))).getHoverName(); }

    /** Color de quien construye esa pieza, cuando le toca a otro; 0 si no. */
    private static int tint;
    /** Vuelve transparente lo que se dibuje. */
    private record Glass(VertexConsumer to) implements VertexConsumer {
        @Override public VertexConsumer addVertex(float x, float y, float z) { to.addVertex(x, y, z); return this; }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) {
            if (tint != 0) { to.setColor((r + (tint >> 16 & 255) * 2) / 3, (g + (tint >> 8 & 255) * 2) / 3, (b + (tint & 255) * 2) / 3, a * 3 / 10); return this; }
            to.setColor(r * 9 / 10, g, Math.min(255, b + 20), a * 7 / 10); return this; }
        @Override public VertexConsumer setUv(float u, float v) { to.setUv(u, v); return this; }
        @Override public VertexConsumer setUv1(int u, int v) { to.setUv1(u, v); return this; }
        @Override public VertexConsumer setUv2(int u, int v) { to.setUv2(u, v); return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { to.setNormal(x, y, z); return this; }
    }

    // ---------- guardado: una por mundo o servidor, en la carpeta del juego ----------

    private static Path file() { return Minecraft.getInstance().gameDirectory.toPath().resolve("linewright").resolve("ghosts.nbt"); }
    private static String world() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getSingleplayerServer() != null) return "w:" + mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName();
        return mc.getCurrentServer() == null ? "" : "s:" + mc.getCurrentServer().ip;
    }
    private static CompoundTag read() {
        try { return Files.exists(file()) ? NbtIo.readCompressed(file(), NbtAccounter.create(4 << 20)) : new CompoundTag(); }
        catch (IOException | RuntimeException e) { return new CompoundTag(); }
    }
    private static void load() {
        if (loaded || Minecraft.getInstance().level == null) return;
        loaded = true;
        CompoundTag t = read().getCompound(world());
        if (t.isEmpty()) return;
        PlanSpec p = PlanSpec.CODEC.parse(NbtOps.INSTANCE, t.get("plan")).result().orElse(null);
        GlobalPos g = GlobalPos.CODEC.parse(NbtOps.INSTANCE, t.get("at")).result().orElse(null);
        if (p == null || g == null) return;
        spec = p.sanitized();
        at = g;
        look = Direction.from2DDataValue(t.getInt("look"));
    }
    private static void save() {
        if (world().isEmpty()) return;
        CompoundTag all = read();
        all.remove(world());
        if (spec != null && at != null) {
            CompoundTag t = new CompoundTag();
            PlanSpec.CODEC.encodeStart(NbtOps.INSTANCE, spec).result().ifPresent(x -> t.put("plan", x));
            GlobalPos.CODEC.encodeStart(NbtOps.INSTANCE, at).result().ifPresent(x -> t.put("at", x));
            t.putInt("look", look.get2DDataValue());
            all.put(world(), t);
        }
        try { Files.createDirectories(file().getParent()); NbtIo.writeCompressed(all, file()); }
        catch (IOException e) { com.mojang.logging.LogUtils.getLogger().warn("Linewright: could not save {}", file(), e); }
    }
}
