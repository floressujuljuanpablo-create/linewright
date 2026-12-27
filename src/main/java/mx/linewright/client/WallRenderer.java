package mx.linewright.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import mx.linewright.LaminaBlock;
import mx.linewright.LaminaBlockEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;

/** Pega en la pared la imagen del plano, de 1x1 a 8x8 bloques, hacia la derecha y hacia arriba del bloque. */
public class WallRenderer implements BlockEntityRenderer<LaminaBlockEntity> {
    private static final ResourceLocation WHITE = Ui.rl("textures/block/blanco.png");
    public WallRenderer(BlockEntityRendererProvider.Context ctx) {}

    @Override
    public void render(LaminaBlockEntity be, float pt, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        // Se lee aunque este oscuro: al menos la luz de una antorcha cercana
        panel(ps, buf, WallPicture.want(be), be.getBlockState().getValue(LaminaBlock.FACING), be.getWidth(), be.getHeight(), 0.06f, light, LightTexture.pack(Math.max(11, LightTexture.block(light)), LightTexture.sky(light)));
    }
    static void panel(PoseStack ps, MultiBufferSource buf, WallPicture pic, net.minecraft.core.Direction facing, float w, float h, float THICK, int light, int lit) {
        ps.pushPose();
        ps.translate(0.5, 0.5, 0.5);
        ps.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
        ps.translate(-0.5, -0.5, -0.499);                           // esquina de abajo a la izquierda, pegada a la pared
        PoseStack.Pose p = ps.last();
        VertexConsumer side = buf.getBuffer(RenderType.entitySolid(WHITE));
        int c = Theme.GRAPHITE;
        quad(side, p, light, c, 0, 0, 0, 0, 0, THICK, 0, h, THICK, 0, h, 0, -1, 0);
        quad(side, p, light, c, w, 0, THICK, w, 0, 0, w, h, 0, w, h, THICK, 1, 0);
        quad(side, p, light, c, 0, h, THICK, w, h, THICK, w, h, 0, 0, h, 0, 0, 1);
        quad(side, p, light, c, 0, 0, 0, w, 0, 0, w, 0, THICK, 0, 0, THICK, 0, -1);
        if (pic.ready()) {
            VertexConsumer vc = buf.getBuffer(RenderType.entitySolid(pic.id));
            front(vc, p, 0, 0, THICK, 0, 0, lit); front(vc, p, w, 0, THICK, 1, 0, lit); front(vc, p, w, h, THICK, 1, 1, lit); front(vc, p, 0, h, THICK, 0, 1, lit);
        }
        ps.popPose();
    }
    private static void front(VertexConsumer vc, PoseStack.Pose p, float x, float y, float z, float u, float v, int light) {
        vc.addVertex(p, x, y, z).setColor(-1).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, 0, 1, 0);    // como si le diera luz de arriba: sin sombra de costado
    }
    private static void quad(VertexConsumer vc, PoseStack.Pose p, int light, int c, float x0, float y0, float z0, float x1, float y1, float z1, float x2, float y2, float z2, float x3, float y3, float z3, float nx, float ny) {
        float[][] q = {{x0, y0, z0}, {x1, y1, z1}, {x2, y2, z2}, {x3, y3, z3}};
        for (float[] a : q) vc.addVertex(p, a[0], a[1], a[2]).setColor(c).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, nx, ny, 0);
    }

    @Override public boolean shouldRenderOffScreen(LaminaBlockEntity be) { return true; }
    @Override public int getViewDistance() { return 64; }
    @Override public AABB getRenderBoundingBox(LaminaBlockEntity be) { return new AABB(be.getBlockPos()).inflate(8.5); }
}
