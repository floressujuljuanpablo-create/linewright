package mx.linewright.client;

import com.mojang.blaze3d.vertex.PoseStack;
import mx.linewright.TableroBlock;
import mx.linewright.TableroBlockEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.phys.AABB;

/** La pantalla del tablero: brilla sola, asi que se lee de noche. */
public class TableroRenderer implements BlockEntityRenderer<TableroBlockEntity> {
    public TableroRenderer(BlockEntityRendererProvider.Context ctx) {}
    @Override public void render(TableroBlockEntity be, float pt, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        WallRenderer.panel(ps, buf, WallPicture.want(be), be.getBlockState().getValue(TableroBlock.FACING), be.width(), be.height(), 0.125f, light, LightTexture.FULL_BRIGHT);
    }
    @Override public boolean shouldRenderOffScreen(TableroBlockEntity be) { return true; }
    @Override public int getViewDistance() { return 64; }
    @Override public AABB getRenderBoundingBox(TableroBlockEntity be) { return new AABB(be.getBlockPos()).inflate(6.5); }
}
