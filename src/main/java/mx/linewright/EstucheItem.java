package mx.linewright;

import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

/** Libro que guarda hasta 20 planos; con papel adentro se pueden compartir en hojas para colgar. */
public class EstucheItem extends Item {
    public EstucheItem(Properties p) { super(p); }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (level.isClientSide) mx.linewright.client.ClientHooks.openLog(hand);
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tip, TooltipFlag flag) {
        EstucheData d = stack.getOrDefault(Linewright.ESTUCHE_DATA.get(), EstucheData.EMPTY);
        tip.add(Component.translatable("linewright.gui.de_planos", d.plans().size(), EstucheData.MAX_PLANS));
        tip.add(Component.translatable("linewright.tip.estuche"));
    }
}
