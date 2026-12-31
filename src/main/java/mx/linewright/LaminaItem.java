package mx.linewright;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

public class LaminaItem extends Item {
    public LaminaItem(Properties p) { super(p); }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) mx.linewright.client.ClientHooks.openPlanner(hand, stack.get(Linewright.PLAN.get()));
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Direction face = ctx.getClickedFace();
        Player player = ctx.getPlayer();
        ItemStack stack = ctx.getItemInHand();
        PlanData plan = stack.get(Linewright.PLAN.get());
        if (face.getAxis().isVertical()) {
            if (player != null && ctx.getLevel().isClientSide) mx.linewright.client.ClientHooks.openPlanner(ctx.getHand(), plan);
            return InteractionResult.sidedSuccess(ctx.getLevel().isClientSide);
        }
        if (plan == null) {
            if (player != null && !ctx.getLevel().isClientSide)
                player.displayClientMessage(Component.translatable("linewright.msg.vacio"), true);
            return InteractionResult.sidedSuccess(ctx.getLevel().isClientSide);
        }
        Level level = ctx.getLevel();
        BlockPos pos = ctx.getClickedPos().relative(face);
        if (!level.getBlockState(pos).canBeReplaced(new BlockPlaceContext(ctx))) return InteractionResult.FAIL;
        BlockState state = Linewright.LAMINA_PARED.get().defaultBlockState().setValue(LaminaBlock.FACING, face);
        // En una antorcha o una flor no se sostiene: se caeria al primer cambio de junto
        if (!state.canSurvive(level, pos)) return InteractionResult.FAIL;
        if (!level.isClientSide) {
            level.setBlock(pos, state, 3);
            if (level.getBlockEntity(pos) instanceof LaminaBlockEntity be) be.setPlan(plan);
            level.playSound(null, pos, SoundEvents.PAINTING_PLACE, SoundSource.BLOCKS, 1f, 1f);
            if (player == null || !player.getAbilities().instabuild) stack.shrink(1);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public Component getName(ItemStack stack) {
        PlanData plan = stack.get(Linewright.PLAN.get());
        if (plan == null) return super.getName(stack);
        return Component.translatable("linewright.item.con_plan", plan.title(), plan.qty());
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tip, TooltipFlag flag) {
        PlanData plan = stack.get(Linewright.PLAN.get());
        if (plan == null) { tip.add(Component.translatable("linewright.tip.vacio")); return; }
        tip.add(Component.translatable("linewright.tip.procesos", plan.doneCount(), plan.steps().size()));
        tip.add(Component.translatable("linewright.tip.colgar"));
    }
}
