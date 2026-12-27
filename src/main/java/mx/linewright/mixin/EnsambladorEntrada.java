package mx.linewright.mixin;

import com.simibubi.create.content.kinetics.crafter.ConnectedInputHandler;
import com.simibubi.create.content.kinetics.crafter.MechanicalCrafterBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = MechanicalCrafterBlockEntity.class, remap = false)
public interface EnsambladorEntrada {
    @Accessor("input") ConnectedInputHandler.ConnectedInput linewright$input();
}
