package mx.linewright.client;

import mx.linewright.Linewright;
import net.minecraft.core.BlockPos;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RecipesUpdatedEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

@EventBusSubscriber(modid = Linewright.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientSetup {
    private ClientSetup() {}
    @SubscribeEvent
    public static void renderers(EntityRenderersEvent.RegisterRenderers e) {
        e.registerBlockEntityRenderer(Linewright.LAMINA_PARED_BE.get(), WallRenderer::new);
    }

    @EventBusSubscriber(modid = Linewright.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
    public static final class Game {
        private Game() {}
        @SubscribeEvent public static void frame(RenderFrameEvent.Pre e) { WallPicture.renderAll(); }
        @SubscribeEvent public static void recipes(RecipesUpdatedEvent e) { PlannerScreen.forget(); }
        @SubscribeEvent public static void out(ClientPlayerNetworkEvent.LoggingOut e) { PlannerScreen.forget(); WallPicture.clear(); }
        /** Clic derecho en cualquier parte del plano colgado, no solo en el bloque de la esquina. */
        @SubscribeEvent public static void use(InputEvent.InteractionKeyMappingTriggered e) {
            if (!e.isUseItem()) return;
            BlockPos p = WallPicture.lookedAt();
            if (p == null) return;
            e.setCanceled(true);
            e.setSwingHand(false);
            ClientHooks.openWall(p);
        }
    }
}
