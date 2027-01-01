package mx.linewright.mixin;

import com.simibubi.create.AllItems;
import com.simibubi.create.api.schematic.requirement.SpecialBlockEntityItemRequirement;
import com.simibubi.create.content.kinetics.crafter.MechanicalCrafterBlockEntity;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Los ensambladores unidos recuerdan su inventario comun desde la primera vez que alguien lo pide. El canon de esquemas los pone de uno en uno,
 * asi que lo recordaban sin los que faltaban y esas casillas ya nunca recibian nada. Aqui solo se recuerda cuando ya estan todos.
 * Tampoco les ponia su tapa, y sin ella un ensamblador vacio detiene a los demas: ahora la pone, y la cobra.
 */
@Mixin(value = MechanicalCrafterBlockEntity.class, remap = false)
abstract class EnsambladorMixin implements SpecialBlockEntityItemRequirement {
    @Shadow protected boolean covered;
    @Shadow protected IItemHandler invCap;
    @Unique private boolean linewright$whole;

    @Inject(method = "writeSafe", at = @At("TAIL"))
    private void linewright$cover(CompoundTag t, HolderLookup.Provider p, CallbackInfo i) { if (covered) t.putBoolean("Cover", true); }
    @Override public ItemRequirement getRequiredItems(BlockState s) {
        return covered ? new ItemRequirement(ItemRequirement.ItemUseType.CONSUME, new ItemStack(AllItems.CRAFTER_SLOT_COVER.get())) : ItemRequirement.NONE;
    }

    @Inject(method = "getInvCapability", at = @At("HEAD"))
    private void linewright$fresh(CallbackInfoReturnable<IItemHandler> r) { if (invCap == null) linewright$whole = false; }

    @Inject(method = "getInvCapability", at = @At("RETURN"))
    private void linewright$keep(CallbackInfoReturnable<IItemHandler> r) {
        if (linewright$whole || invCap == null) return;
        if (linewright$complete()) linewright$whole = true; else invCap = null;
    }

    @Unique private boolean linewright$complete() {
        MechanicalCrafterBlockEntity me = (MechanicalCrafterBlockEntity) (Object) this;
        if (me.getLevel() == null) return false;
        CompoundTag c = linewright$input(me);
        BlockPos at = me.getBlockPos();
        if (!c.getBoolean("Controller")) {
            ListTag l = c.getList("Data", Tag.TAG_COMPOUND);
            if (l.isEmpty()) return true;
            at = linewright$at(at, l.getCompound(0));
            if (!(me.getLevel().getBlockEntity(at) instanceof MechanicalCrafterBlockEntity head)) return false;
            c = linewright$input(head);
        }
        for (Tag t : c.getList("Data", Tag.TAG_COMPOUND))
            if (!(me.getLevel().getBlockEntity(linewright$at(at, (CompoundTag) t)) instanceof MechanicalCrafterBlockEntity)) return false;
        return true;
    }
    @Unique private static CompoundTag linewright$input(MechanicalCrafterBlockEntity b) {
        CompoundTag t = new CompoundTag();
        ((EnsambladorEntrada) b).linewright$input().write(t);
        return t;
    }
    @Unique private static BlockPos linewright$at(BlockPos p, CompoundTag c) { return p.offset(c.getInt("X"), c.getInt("Y"), c.getInt("Z")); }
}
