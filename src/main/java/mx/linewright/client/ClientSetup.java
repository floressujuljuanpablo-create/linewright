package mx.linewright.client;

import com.mojang.blaze3d.platform.InputConstants;
import mx.linewright.Cofres;
import mx.linewright.EstucheData;
import mx.linewright.Linewright;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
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
    /** Boton de configuracion en la lista de mods. */
    public static void config(net.neoforged.fml.ModContainer mod) {
        mod.registerExtensionPoint(net.neoforged.neoforge.client.gui.IConfigScreenFactory.class, net.neoforged.neoforge.client.gui.ConfigurationScreen::new);
    }
    @SubscribeEvent
    public static void renderers(EntityRenderersEvent.RegisterRenderers e) {
        e.registerBlockEntityRenderer(Linewright.LAMINA_PARED_BE.get(), WallRenderer::new);
        e.registerBlockEntityRenderer(Linewright.TABLERO_BE.get(), TableroRenderer::new);
    }

    /** Con el raton sobre un objeto de JEI o de un inventario, abre su plano. */
    public static final KeyMapping PLAN = new KeyMapping("key.linewright.plan", KeyConflictContext.GUI, InputConstants.Type.KEYSYM, InputConstants.KEY_L, "key.categories.linewright");
    @SubscribeEvent public static void keys(RegisterKeyMappingsEvent e) { e.register(PLAN); }

    @EventBusSubscriber(modid = Linewright.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
    public static final class Game {
        private Game() {}
        @SubscribeEvent public static void frame(RenderFrameEvent.Pre e) { WallPicture.renderAll(); }
        @SubscribeEvent public static void recipes(RecipesUpdatedEvent e) { PlannerScreen.forget(); Fabricas.forget(); Fantasma.redraw(); }
        /** Antes que lo demas de la pantalla, para no tapar la barra ni los cuadros. */
        @SubscribeEvent public static void labels(net.neoforged.neoforge.client.event.RenderGuiEvent.Pre e) { Fantasma.labels(e.getGuiGraphics()); }
        @SubscribeEvent public static void hud(net.neoforged.neoforge.client.event.RenderGuiEvent.Post e) { Fabricas.hud(e.getGuiGraphics()); }
        /** Ordenes que solo ve el juego de quien las usa; las llaman los mensajes del chat. */
        @SubscribeEvent public static void commands(net.neoforged.neoforge.client.event.RegisterClientCommandsEvent e) {
            e.getDispatcher().register(net.minecraft.commands.Commands.literal("linewright").then(net.minecraft.commands.Commands.literal("plano").executes(c -> {
                // El chat se cierra despues de correr la orden
                Minecraft.getInstance().tell(ClientHooks::openGhost);
                return 1;
            })).then(net.minecraft.commands.Commands.literal("obra").executes(c -> { Equipo.share(); return 1; })
                    .then(net.minecraft.commands.Commands.argument("cual", com.mojang.brigadier.arguments.StringArgumentType.greedyString()).executes(c -> { Equipo.join(com.mojang.brigadier.arguments.StringArgumentType.getString(c, "cual")); return 1; }))));
        }
        @SubscribeEvent public static void out(ClientPlayerNetworkEvent.LoggingOut e) { PlannerScreen.forget(); WallPicture.clear(); Existencias.forget(); Fabricas.forget(); Fantasma.leave(); Equipo.forget(); Tablero.forget(); }
        @SubscribeEvent public static void key(ScreenEvent.KeyPressed.Pre e) {
            Screen s = e.getScreen();
            if (s instanceof PlannerScreen || !PLAN.isActiveAndMatches(InputConstants.getKey(e.getKeyCode(), e.getScanCode())) || writing(s)) return;
            boolean jei = ModList.get().isLoaded("jei");
            if (jei && JeiVista.writing()) return;
            ItemStack st = jei ? JeiVista.hovered() : ItemStack.EMPTY;
            if (st.isEmpty() && s instanceof AbstractContainerScreen<?> c && c.getSlotUnderMouse() != null) st = c.getSlotUnderMouse().getItem();
            if (st.isEmpty()) return;
            e.setCanceled(true);
            ClientHooks.openItem(st.getItem());
        }
        private static boolean writing(ContainerEventHandler c) {
            for (GuiEventListener g : c.children()) if (g instanceof EditBox b && b.canConsumeInput() || g instanceof ContainerEventHandler h && writing(h)) return true;
            return false;
        }
        /** Con el portaplanos en la mano se ven los cofres y las fabricas marcadas. */
        @SubscribeEvent public static void marks(RenderLevelStageEvent e) {
            if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.level == null) return;
            Fantasma.render(e.getPoseStack(), e.getCamera().getPosition(), new org.joml.Matrix4f(e.getProjectionMatrix()).mul(e.getModelViewMatrix()), e.getFrustum());
            if (mc.options.hideGui) return;
            ItemStack st = mc.player.getMainHandItem().is(Linewright.ESTUCHE.get()) ? mc.player.getMainHandItem() : mc.player.getOffhandItem();
            EstucheData d = st.is(Linewright.ESTUCHE.get()) ? st.get(Linewright.ESTUCHE_DATA.get()) : null;
            if (d == null || d.links().isEmpty() && d.factories().isEmpty()) return;
            Vec3 c = e.getCamera().getPosition();
            var buf = mc.renderBuffers().bufferSource();
            var vc = buf.getBuffer(RenderType.lines());
            for (GlobalPos p : d.links()) {
                if (p.dimension() != mc.level.dimension() || p.pos().distToCenterSqr(c) > 48 * 48) continue;
                AABB box = new AABB(p.pos()).minmax(new AABB(Cofres.pair(mc.level, p.pos()))).inflate(0.01).move(-c.x, -c.y, -c.z);
                LevelRenderer.renderLineBox(e.getPoseStack(), vc, box, 0.85f, 0.42f, 0.2f, 1);
            }
            Fabricas.outlines(e.getPoseStack(), vc, c);
            buf.endBatch(RenderType.lines());
        }
        /** Clic derecho en cualquier parte del plano colgado, no solo en el bloque de la esquina. */
        @SubscribeEvent public static void use(InputEvent.InteractionKeyMappingTriggered e) {
            if (Fantasma.placing() && (e.isUseItem() || e.isAttack())) {
                e.setCanceled(true);
                e.setSwingHand(false);
                if (e.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND) Fantasma.click(e.isUseItem());
                return;
            }
            if (Fantasma.held() && (e.isUseItem() || e.isAttack())) { e.setCanceled(true); e.setSwingHand(false); return; }
            if (!e.isUseItem()) return;
            BlockPos p = WallPicture.lookedAt();
            if (p == null) return;
            e.setCanceled(true);
            e.setSwingHand(false);
            Minecraft mc = Minecraft.getInstance();
            if (mc.level.getBlockState(p).is(Linewright.TABLERO.get())) {
                if (e.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND) mc.gameMode.useItemOn(mc.player, e.getHand(), new net.minecraft.world.phys.BlockHitResult(p.getCenter(), mc.level.getBlockState(p).getValue(mx.linewright.TableroBlock.FACING), p, false));
                return;
            }
            ClientHooks.openWall(p);
        }
    }
}
