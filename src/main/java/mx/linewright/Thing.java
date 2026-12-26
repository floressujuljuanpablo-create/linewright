package mx.linewright;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

/** Algo que se usa o se produce: un objeto o un liquido (uno de los dos es null). Los liquidos se cuentan en mB. */
public record Thing(Item item, Fluid fluid) {
    public static Thing of(Item i) { return new Thing(i, null); }
    public static Thing of(Fluid f) { return new Thing(null, f instanceof FlowingFluid ff ? ff.getSource() : f); }
    public boolean isFluid() { return fluid != null; }

    public ResourceLocation id() { return isFluid() ? BuiltInRegistries.FLUID.getKey(fluid) : BuiltInRegistries.ITEM.getKey(item); }

    /** Objeto que lo representa: el mismo, o la cubeta del liquido. */
    public Item icon() {
        if (!isFluid()) return item;
        Item b = fluid.getBucket();
        return b == Items.AIR || fluid == Fluids.EMPTY ? Items.BUCKET : b;
    }
    public Component name() { return isFluid() ? fluid.getFluidType().getDescription() : new ItemStack(item).getHoverName(); }
    public String amount(long n) { return isFluid() ? n + " mB" : "×" + n; }
}
