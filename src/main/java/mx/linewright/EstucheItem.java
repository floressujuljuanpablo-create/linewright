package mx.linewright;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.List;

/** Libro que guarda hasta 20 planos; con papel adentro se pueden compartir en hojas para colgar. */
public class EstucheItem extends Item {
    public EstucheItem(Properties p) { super(p); }

    /** Agachado y con clic derecho en un cofre, boveda o tanque: lo marca para contar lo que tiene. En una pieza que gira, marca toda su fabrica para vigilarla. */
    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Player player = ctx.getPlayer();
        Level level = ctx.getLevel();
        BlockPos pos = ctx.getClickedPos();
        if (player == null || !player.isSecondaryUseActive() || level.getBlockEntity(pos) == null) return InteractionResult.PASS;
        // Un molino marcado como almacen con la 1.1 se desmarca igual que antes; y a quien juega con la 1.1 no se le habla de fabricas
        EstucheData had = ctx.getItemInHand().getOrDefault(Linewright.ESTUCHE_DATA.get(), EstucheData.EMPTY);
        boolean old = player instanceof net.minecraft.server.level.ServerPlayer sp && !sp.connection.hasChannel(mx.linewright.net.FabricaPayload.TYPE);
        if (Vigia.kinetic(level, pos) && !old && !had.links().contains(net.minecraft.core.GlobalPos.of(level.dimension(), pos))) {
            if (level instanceof ServerLevel server) {
                String k = Vigia.toggle(server, player, ctx.getItemInHand(), pos);
                boolean in = k.equals("fabrica_dentro");
                player.displayClientMessage(in && Vigia.size(server, pos) == 0 ? Component.translatable("linewright.msg.motor_dentro") : Component.translatable("linewright.msg." + k, in ? Vigia.size(server, pos) : EstucheData.MAX_FACTORIES), true);
                if (in || k.equals("fabrica_fuera")) level.playSound(null, pos, SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, SoundSource.PLAYERS, 0.6f, in ? 1.3f : 0.8f);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (level instanceof ServerLevel server) {
            String k = Cofres.toggle(server, player, ctx.getItemInHand(), pos);
            if (k != null) {
                int n = ctx.getItemInHand().getOrDefault(Linewright.ESTUCHE_DATA.get(), EstucheData.EMPTY).links().size();
                player.displayClientMessage(Component.translatable("linewright.msg." + k, n, EstucheData.MAX_LINKS), true);
                boolean in = k.equals("cofre_dentro");
                if (in || k.equals("cofre_fuera")) level.playSound(null, pos, SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, SoundSource.PLAYERS, 0.6f, in ? 1.3f : 0.8f);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (level.isClientSide) mx.linewright.client.ClientHooks.openLog(hand);
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tip, TooltipFlag flag) {
        EstucheData d = stack.getOrDefault(Linewright.ESTUCHE_DATA.get(), EstucheData.EMPTY);
        tip.add(Component.translatable("linewright.gui.de_planos", d.plans().size(), EstucheData.MAX_PLANS));
        if (!d.links().isEmpty()) tip.add(Component.translatable("linewright.tip.cofres", d.links().size()));
        if (!d.factories().isEmpty()) tip.add(Component.translatable("linewright.tip.fabricas", d.factories().size()));
        tip.add(Component.translatable("linewright.tip.estuche"));
        tip.add(Component.translatable("linewright.tip.marcar").withStyle(net.minecraft.ChatFormatting.GRAY));
        tip.add(Component.translatable("linewright.tip.vigilar").withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
