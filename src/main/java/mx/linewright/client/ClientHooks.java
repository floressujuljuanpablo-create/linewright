package mx.linewright.client;

import mx.linewright.Linewright;
import mx.linewright.PlanData;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** Puntos de entrada del lado cliente (solo se llaman cuando level.isClientSide). */
public final class ClientHooks {
    private ClientHooks() {}
    public static void openPlanner(InteractionHand hand, PlanData existing) { Minecraft.getInstance().setScreen(new PlannerScreen(hand, existing)); }
    public static void openLog(InteractionHand hand) { Minecraft.getInstance().setScreen(new PlannerScreen(hand, null)); }
    public static void stock(mx.linewright.net.ExistenciasPayload.Respuesta p) { Existencias.answer(p); }
    public static void factory(mx.linewright.net.FabricaPayload p) { Fabricas.answer(p); }
    public static void force(mx.linewright.net.FuerzaPayload p) { Fabricas.force(p); }
    public static void read(mx.linewright.net.LecturaPayload.Respuesta p) { Leer.answer(p); }
    public static void alert(mx.linewright.net.AvisoPayload p) { Fabricas.alert(p); }
    /** Abre el plano de un objeto desde JEI o desde un inventario. Si hay un portaplanos en la barra, lo toma para poder guardar. */
    public static void openItem(Item item) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || item == Items.AIR) return;
        InteractionHand hand = null;
        if (mc.player.getMainHandItem().is(Linewright.ESTUCHE.get())) hand = InteractionHand.MAIN_HAND;
        else if (mc.player.getOffhandItem().is(Linewright.ESTUCHE.get())) hand = InteractionHand.OFF_HAND;
        else for (int i = 0; i < 9 && hand == null; i++) if (mc.player.getInventory().getItem(i).is(Linewright.ESTUCHE.get())) { mc.player.getInventory().selected = i; hand = InteractionHand.MAIN_HAND; }
        mc.setScreen(new PlannerScreen(hand, item, mc.screen));
    }
    public static void openWall(BlockPos pos) { Minecraft.getInstance().setScreen(new WallScreen(pos)); }
}
