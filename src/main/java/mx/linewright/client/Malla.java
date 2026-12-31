package mx.linewright.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import mx.linewright.Traza;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** Los vertices de cada pieza de la fabrica fantasma, ya calculados: sacarlos del modelo en cada cuadro costaba la mitad de los FPS. */
final class Malla {
    /** x, y, z desde la esquina del bloque; color como vidrio; u, v; normal; color de origen, por si la pieza le toca a otro. */
    private static final int SIZE = 10;
    private static final int[] NADA = {};
    /** all = lo que siempre se ve; flat = las caras de arriba y de abajo que tapa otro bloque: solo se ven al construir por capas. */
    private record Parte(int[] all, int[] flat) {}

    private final Traza.Dibujo base;
    private final Direction look;
    private final Object models;
    private final Parte[] parts;
    /** Por pieza, las caras que tapa el bloque de junto: en un edificio son casi todas. */
    private final byte[] hidden;

    private static Malla last;
    /** La de este dibujo mirando hacia alla. Al mover la fabrica no cambia; al girarla o al cambiar de texturas, si. */
    static Malla of(Traza.Dibujo base, Direction look, Traza.Dibujo shown) {
        Object models = Minecraft.getInstance().getBlockRenderer().getBlockModel(Blocks.STONE.defaultBlockState());
        if (last == null || last.base != base || last.look != look || last.models != models) last = new Malla(base, look, models, shown);
        return last;
    }
    static void forget() { last = null; }

    private Malla(Traza.Dibujo base, Direction look, Object models, Traza.Dibujo shown) {
        this.base = base; this.look = look; this.models = models;
        parts = new Parte[shown.parts().size()];
        hidden = new byte[parts.length];
        Map<BlockPos, BlockState> all = new HashMap<>();
        for (Traza.Pieza p : shown.parts()) if (wall(p)) all.put(p.pos(), p.state());
        for (int i = 0; i < hidden.length && !all.isEmpty(); i++) {
            Traza.Pieza p = shown.parts().get(i);
            if (wall(p)) for (Direction k : Direction.values()) {
                BlockState o = all.get(p.pos().relative(k));
                if (o != null && (o.canOcclude() || o.is(p.state().getBlock()))) hidden[i] |= (byte) (1 << k.ordinal());
            }
        }
    }
    private static boolean wall(Traza.Pieza p) { return p.step() < 0 && !(p.state().getBlock() instanceof DoorBlock); }

    /** Pone la pieza i con su esquina en x, y, z. tint = color de quien la construye, o 0; flat = por capas. */
    void draw(int i, Traza.Pieza p, VertexConsumer to, Matrix4f pose, float x, float y, float z, int tint, boolean flat) {
        Parte m = parts[i];
        if (m == null) m = parts[i] = make(p, hidden[i]);
        copy(m.all, to, pose, x, y, z, tint);
        if (flat) copy(m.flat, to, pose, x, y, z, tint);
    }
    private static final Vector3f AT = new Vector3f();
    private static void copy(int[] v, VertexConsumer to, Matrix4f pose, float x, float y, float z, int tint) {
        boolean same = (pose.properties() & Matrix4f.PROPERTY_IDENTITY) != 0;
        for (int k = 0; k < v.length; k += SIZE) {
            float a = x + Float.intBitsToFloat(v[k]), b = y + Float.intBitsToFloat(v[k + 1]), c = z + Float.intBitsToFloat(v[k + 2]);
            if (!same) { pose.transformPosition(a, b, c, AT); a = AT.x; b = AT.y; c = AT.z; }
            to.addVertex(a, b, c, tint == 0 ? v[k + 3] : glass(v[k + 9], tint), Float.intBitsToFloat(v[k + 4]), Float.intBitsToFloat(v[k + 5]), OverlayTexture.NO_OVERLAY, LightTexture.FULL_BRIGHT,
                    Float.intBitsToFloat(v[k + 6]), Float.intBitsToFloat(v[k + 7]), Float.intBitsToFloat(v[k + 8]));
        }
    }
    /** Transparente y un poco azul; o del color de quien la construye. */
    static int glass(int c, int tint) {
        int a = c >>> 24, r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        if (tint != 0) return a * 3 / 10 << 24 | (r + (tint >> 16 & 255) * 2) / 3 << 16 | (g + (tint >> 8 & 255) * 2) / 3 << 8 | (b + (tint & 255) * 2) / 3;
        return a * 7 / 10 << 24 | r * 9 / 10 << 16 | g << 8 | Math.min(255, b + 20);
    }

    /** El agua y la lava miran siempre a la camara: esas no se pueden guardar. */
    static boolean turns(Traza.Pieza p) { return !p.icon().isEmpty() && !p.state().getFluidState().isEmpty(); }

    private static Parte make(Traza.Pieza p, byte hidden) {
        Minecraft mc = Minecraft.getInstance();
        Toma to = new Toma(), flat = new Toma();
        PoseStack ps = new PoseStack();
        // Un poco mas chica: no parpadea contra los bloques de al lado
        ps.translate(0.5, 0.5, 0.5);
        ps.scale(0.98f, 0.98f, 0.98f);
        if (!p.icon().isEmpty() || p.state().getRenderShape() == RenderShape.INVISIBLE) {
            if (p.icon().isEmpty()) return new Parte(NADA, NADA);
            var values = p.state().getValues().values();
            if (values.contains(Direction.Axis.X)) ps.mulPose(Axis.YP.rotationDegrees(90));
            if (!values.contains(Direction.Axis.Y)) ps.mulPose(Axis.XP.rotationDegrees(90));
            mc.getItemRenderer().renderStatic(p.icon(), ItemDisplayContext.NONE, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ps, t -> to, mc.level, 0);
            return new Parte(to.done(), NADA);
        }
        ps.translate(-0.5, -0.5, -0.5);
        var model = mc.getBlockRenderer().getBlockModel(p.state());
        if (!wall(p)) {
            mc.getBlockRenderer().getModelRenderer().renderModel(ps.last(), to, p.state(), model, 1, 1, 1, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
            return new Parte(to.done(), NADA);
        }
        var rnd = net.minecraft.util.RandomSource.create();
        for (Direction k : Direction.values()) {
            boolean shut = (hidden >> k.ordinal() & 1) == 1;
            // Por capas, la de arriba y la de abajo no se estan viendo
            if (shut && k.getAxis() != Direction.Axis.Y) continue;
            rnd.setSeed(42);
            for (var q : model.getQuads(p.state(), k, rnd, ModelData.EMPTY, null)) (shut ? flat : to).putBulkData(ps.last(), q, 1, 1, 1, 1, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        }
        return new Parte(to.done(), flat.done());
    }

    /** Apunta los vertices en vez de dibujarlos. */
    private static final class Toma implements VertexConsumer {
        private int[] v = new int[24 * SIZE];
        private int n;
        int[] done() { return n == 0 ? NADA : Arrays.copyOf(v, n); }
        private Toma put(int at, float x) { v[n - SIZE + at] = Float.floatToRawIntBits(x); return this; }
        @Override public VertexConsumer addVertex(float x, float y, float z) {
            if (n + SIZE > v.length) v = Arrays.copyOf(v, v.length * 2);
            n += SIZE;
            return put(0, x).put(1, y).put(2, z);
        }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { int c = a << 24 | r << 16 | g << 8 | b; v[n - SIZE + 9] = c; v[n - SIZE + 3] = glass(c, 0); return this; }
        @Override public VertexConsumer setUv(float x, float y) { return put(4, x).put(5, y); }
        @Override public VertexConsumer setUv1(int x, int y) { return this; }
        @Override public VertexConsumer setUv2(int x, int y) { return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return put(6, x).put(7, y).put(8, z); }
    }
}
