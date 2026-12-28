package mx.linewright.mixin;

import com.simibubi.create.content.kinetics.steamEngine.PoweredShaftBlock;
import com.simibubi.create.content.kinetics.steamEngine.SteamEngineBlock;
import com.simibubi.create.content.kinetics.steamEngine.SteamEngineBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Un motor de vapor solo toma su eje si el eje ya estaba al ponerlo, o si lo pone un jugador. Un esquema pone los bloques en el orden que le toca:
 * con el motor primero, los dos quedaban sin unirse y nunca giraban.
 */
@Mixin(value = SteamEngineBlockEntity.class, remap = false)
abstract class VaporMixin {
    @Inject(method = "tick", at = @At("HEAD"))
    private void linewright$join(CallbackInfo r) {
        SteamEngineBlockEntity me = (SteamEngineBlockEntity) (Object) this;
        Level l = me.getLevel();
        if (l == null || l.isClientSide || l.getGameTime() % 20 != 0 || !(me.getBlockState().getBlock() instanceof SteamEngineBlock)) return;
        BlockPos p = SteamEngineBlock.getShaftPos(me.getBlockState(), me.getBlockPos());
        if (!l.isLoaded(p)) return;
        BlockState s = l.getBlockState(p);
        if (com.simibubi.create.AllBlocks.SHAFT.has(s) && SteamEngineBlock.isShaftValid(me.getBlockState(), s)) l.setBlock(p, PoweredShaftBlock.getEquivalent(s), 3);
    }
}
