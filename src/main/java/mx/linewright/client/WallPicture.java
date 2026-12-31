package mx.linewright.client;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexSorting;
import mx.linewright.PlanData;
import mx.linewright.PlanSpec;
import mx.linewright.LaminaBlock;
import mx.linewright.LaminaBlockEntity;
import mx.linewright.TableroBlockEntity;
import mx.linewright.Solver;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.util.*;

/**
 * El plano colgado se dibuja aparte, con las mismas piezas que la pantalla, en una imagen que luego se pega en la pared.
 * Asi se ve igual con o sin shaders y en el mundo cuesta un solo cuadro.
 */
final class WallPicture extends AbstractTexture {
    /** Unidades de dibujo por bloque. */
    private static final int UNITS = 96;
    private static final Map<BlockPos, WallPicture> ALL = new HashMap<>();
    private static int next;

    final ResourceLocation id = Ui.rl("pared/" + next++);
    private final BlockPos pos;
    private TextureTarget target;
    private PlanData plan;
    private Diagram diagram;
    private int w, h, zoom, version;
    private long seen, drawn;
    private double dist;

    private WallPicture(BlockPos pos) { this.pos = pos; }

    /** Pide la imagen de este plano; se dibuja al empezar el siguiente cuadro. */
    static WallPicture want(LaminaBlockEntity be) {
        WallPicture p = ALL.get(be.getBlockPos());
        if (p == null) {
            ALL.put(be.getBlockPos(), p = new WallPicture(be.getBlockPos()));
            Minecraft.getInstance().getTextureManager().register(p.id, p);
        }
        p.seen = Util.getMillis();
        p.board = null;         // en ese lugar pudo haber un tablero hace un momento
        p.dist = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceTo(be.getBlockPos().getCenter());
        if (p.plan != be.getPlan() || p.diagram == null || p.diagram.expanded != be.isExpanded() || p.version != Vista.VERSION[0]) {
            p.version = Vista.VERSION[0];
            p.plan = be.getPlan();
            p.diagram = p.plan == null ? null : new Diagram(Solver.fromPlan(p.plan), be.isExpanded(), p.plan.spec().map(PlanSpec::rpm).orElse(128));
            if (p.plan != null) {
                Set<ResourceLocation> done = new HashSet<>();
                for (PlanData.Step s : p.plan.steps()) if (s.done()) done.add(s.item());
                p.diagram.done = done;
            }
            p.drawn = 0;
        }
        if (p.w != be.getWidth() || p.h != be.getHeight() || p.zoom != be.getZoom()) { p.w = be.getWidth(); p.h = be.getHeight(); p.zoom = be.getZoom(); p.drawn = 0; }
        return p;
    }
    private TableroBlockEntity board;
    static WallPicture want(TableroBlockEntity be) {
        WallPicture p = ALL.get(be.getBlockPos());
        if (p == null) {
            ALL.put(be.getBlockPos(), p = new WallPicture(be.getBlockPos()));
            Minecraft.getInstance().getTextureManager().register(p.id, p);
        }
        p.seen = Util.getMillis();
        p.dist = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceTo(be.getBlockPos().getCenter());
        if (p.board != be || p.w != be.width() || p.h != be.height()) { p.board = be; p.w = be.width(); p.h = be.height(); p.drawn = 0; }
        return p;
    }
    boolean ready() { return target != null; }

    static void clear() {
        for (WallPicture p : new ArrayList<>(ALL.values())) p.drop();
        ALL.clear();
    }
    private void drop() {
        Minecraft.getInstance().getTextureManager().release(id);
        if (target != null) target.destroyBuffers();
        target = null;
    }

    static void renderAll() {
        if (ALL.isEmpty()) return;
        long now = Util.getMillis();
        boolean any = false;
        for (Iterator<WallPicture> it = ALL.values().iterator(); it.hasNext(); ) {
            WallPicture p = it.next();
            if (now - p.seen > 10_000) { p.drop(); it.remove(); continue; }
            // De cerca se mueve; de lejos casi no se nota y basta con refrescarla de vez en cuando
            long every = p.board != null ? p.dist < 24 ? 250 : 1000 : p.dist < 8 ? 50 : p.dist < 20 ? 200 : 2000;
            if (now - p.seen < 500 && now - p.drawn >= every) { p.drawn = now; p.paint(); any = true; }
        }
        if (any) Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
    }

    private void paint() {
        int k = Math.max(w, h) > 6 ? 2 : Math.max(w, h) > 4 ? 3 : 4, pw = w * UNITS * k, ph = h * UNITS * k;
        if (target == null || target.width != pw || target.height != ph) {
            if (target != null) target.destroyBuffers();
            target = new TextureTarget(pw, ph, true, Minecraft.ON_OSX);
        }
        target.setClearColor(0.96f, 0.94f, 0.89f, 1);
        target.clear(Minecraft.ON_OSX);
        target.bindWrite(true);
        RenderSystem.backupProjectionMatrix();
        float far = net.neoforged.neoforge.client.ClientHooks.getGuiFarPlane();
        RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0, w * UNITS, h * UNITS, 0, 1000, far), VertexSorting.ORTHOGRAPHIC_Z);
        Matrix4fStack mv = RenderSystem.getModelViewStack();
        mv.pushMatrix();
        mv.translation(0, 0, 10000 - far);
        RenderSystem.applyModelViewMatrix();
        Lighting.setupFor3DItems();
        var mc = Minecraft.getInstance();
        GuiGraphics g = new GuiGraphics(mc, mc.renderBuffers().bufferSource());
        try { content(g, k, w * UNITS, h * UNITS); g.flush(); }
        finally {
            mv.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.restoreProjectionMatrix();
            RenderSystem.disableScissor();
        }
        target.unbindWrite();
        GlStateManager._bindTexture(target.getColorTextureId());
        GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
    }

    private void content(GuiGraphics g, int k, int W, int H) {
        Font f = Ui.font(k);
        if (board != null) { Tablero.draw(g, k, board, W, H); return; }
        float in = 7, top = in, low = 20;
        Ui.grid(g, 0, 0, W, H, 12, in, top);
        if (diagram != null && diagram.root != null) {
            diagram.tickFor(drawn);
            float aw = W - 2 * in - 8, ah = H - top - in - low - 8, z = Math.min(1.4f, Math.min(aw / diagram.width, ah / diagram.height)) * zoom / 100f;
            // Con mas zoom del que cabe se queda a la vista el objeto final
            float x = diagram.width * z <= aw ? in + 4 + (aw - diagram.width * z) / 2 : in + 4 + aw - diagram.width * z;
            Diagram.Box r = diagram.box(diagram.root);
            float y = diagram.height * z <= ah ? top + 4 + (ah - diagram.height * z) / 2 : top + 4 + Mth.clamp(ah / 2 - (r.y() + r.h() / 2) * z, ah - diagram.height * z, 0);
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            g.pose().scale(z, z, 1);
            diagram.draw(g, z * k, -9999, -9999, -x / z, -y / z, (W - x) / z, (H - y) / z);
            g.pose().popPose();
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, 500);
        // Margen de la hoja: papel, linea de grafito y escuadras de cobre
        for (int i = 0; i < 4; i++) {
            float x0 = i == 1 ? W - 5 : 0, y0 = i == 3 ? H - 5 : 0, x1 = i == 0 ? 5 : W, y1 = i == 2 ? 5 : H;
            Ui.rect(g, x0, y0, x1, y1, Theme.FIELD);
        }
        for (float a = 0; a <= 5; a += 5) {
            Ui.rect(g, a, a, W - a, a + 1, Theme.GRAPHITE); Ui.rect(g, a, H - a - 1, W - a, H - a, Theme.GRAPHITE);
            Ui.rect(g, a, a, a + 1, H - a, Theme.GRAPHITE); Ui.rect(g, W - a - 1, a, W - a, H - a, Theme.GRAPHITE);
        }
        Ui.corners(g, 0, 0, W, H, 12);
        if (plan != null) {
            // Cuadro de datos abajo, como en un dibujo tecnico
            String prog = plan.doneCount() + "/" + plan.steps().size();
            float y = H - 6 - low, right = W - 12 - f.width(prog);
            Ui.rect(g, 6, y, W - 6, H - 6, Theme.FIELD);
            Ui.rect(g, 6, y, W - 6, y + 1, Theme.GRAPHITE);
            Ui.rect(g, right - 18, y, right - 17, H - 6, Theme.GRAPHITE);
            g.renderItem(PlanData.stackOf(plan.target()), 10, (int) y + 3);
            Ui.text(g, f, prog, right, y + 7, plan.doneCount() == plan.steps().size() ? Theme.OK : Theme.TEXT);
            Ui.icon(g, Ui.CHECK, right - 13, y + 5.5f, 10, Theme.OK);
            Ui.fit(g, f, plan.title() + "  ×" + plan.qty(), 30, y + 7, (int) right - 52, Theme.TEXT);
        }
        g.pose().popPose();
    }

    /** Plano colgado que se tiene enfrente (el dibujo sobresale del bloque que lo sostiene), o null. */
    static BlockPos lookedAt() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null) return null;
        Vec3 eye = mc.player.getEyePosition(), dir = mc.player.getViewVector(1);
        double reach = mc.player.blockInteractionRange();
        if (mc.hitResult != null && mc.hitResult.getType() != net.minecraft.world.phys.HitResult.Type.MISS) reach = Math.min(reach, mc.hitResult.getLocation().distanceTo(eye) + 0.12);
        BlockPos best = null;
        for (WallPicture p : ALL.values()) {
            var be = mc.level.getBlockEntity(p.pos);
            if (!(be instanceof LaminaBlockEntity) && !(be instanceof TableroBlockEntity) || Util.getMillis() - p.seen > 500) continue;
            Direction out = be.getBlockState().getValue(LaminaBlock.FACING), right = out.getCounterClockWise();
            Vec3 o = p.pos.getCenter().subtract(Vec3.atLowerCornerOf(out.getNormal()).scale(0.45)), n = Vec3.atLowerCornerOf(out.getNormal());
            double d = dir.dot(n);
            if (d > -1e-3) continue;
            double t = o.subtract(eye).dot(n) / d;
            if (t < 0 || t > reach) continue;
            Vec3 q = eye.add(dir.scale(t)).subtract(o);
            double u = q.dot(Vec3.atLowerCornerOf(right.getNormal())) + 0.5, v = q.y + 0.5;
            if (u < 0 || u > p.w || v < 0 || v > p.h) continue;
            reach = t; best = p.pos;
        }
        return best;
    }

    @Override public void load(ResourceManager m) {}
    @Override public int getId() { return target == null ? -1 : target.getColorTextureId(); }
    @Override public void bind() { RenderSystem.assertOnRenderThreadOrInit(); GlStateManager._bindTexture(getId()); }
    @Override public void setFilter(boolean blur, boolean mip) {
        if (target == null) return;
        bind();
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
    }
    @Override public void releaseId() {}
}
