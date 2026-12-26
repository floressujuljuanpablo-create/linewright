package mx.linewright.client;

import mx.linewright.PlanData;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;

/** Puntos de entrada del lado cliente (solo se llaman cuando level.isClientSide). */
public final class ClientHooks {
    private ClientHooks() {}
    public static void openPlanner(InteractionHand hand, PlanData existing) { Minecraft.getInstance().setScreen(new PlannerScreen(hand, existing)); }
    public static void openLog(InteractionHand hand) { Minecraft.getInstance().setScreen(new PlannerScreen(hand, null)); }
    public static void openWall(BlockPos pos) { Minecraft.getInstance().setScreen(new WallScreen(pos)); }
}
