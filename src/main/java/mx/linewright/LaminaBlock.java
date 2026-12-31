package mx.linewright;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public class LaminaBlock extends BaseEntityBlock {
    public static final MapCodec<LaminaBlock> CODEC = simpleCodec(LaminaBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    // FACING = hacia donde mira el plano (lejos de la pared)
    private static final VoxelShape NORTH = Block.box(0, 0, 15, 16, 16, 16);
    private static final VoxelShape SOUTH = Block.box(0, 0, 0, 16, 16, 1);
    private static final VoxelShape WEST = Block.box(15, 0, 0, 16, 16, 16);
    private static final VoxelShape EAST = Block.box(0, 0, 0, 1, 16, 16);

    public LaminaBlock(Properties p) {
        super(p);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(FACING); }
    @Override protected RenderShape getRenderShape(BlockState s) { return RenderShape.ENTITYBLOCK_ANIMATED; }

    @Override
    protected VoxelShape getShape(BlockState s, BlockGetter g, BlockPos p, CollisionContext c) {
        return switch (s.getValue(FACING)) { case SOUTH -> SOUTH; case WEST -> WEST; case EAST -> EAST; default -> NORTH; };
    }

    @Override
    protected boolean canSurvive(BlockState s, LevelReader level, BlockPos pos) {
        BlockPos wall = pos.relative(s.getValue(FACING).getOpposite());
        return level.getBlockState(wall).isSolid();
    }

    @Override
    protected BlockState updateShape(BlockState s, Direction dir, BlockState n, net.minecraft.world.level.LevelAccessor level, BlockPos pos, BlockPos np) {
        if (dir == s.getValue(FACING).getOpposite() && !s.canSurvive(level, pos)) {
            if (level instanceof Level l && !l.isClientSide) dropPlan(l, pos);
            return net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        }
        return s;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState s, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) mx.linewright.client.ClientHooks.openWall(pos);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide) {
            if (!player.getAbilities().instabuild) dropPlan(level, pos);
            else if (level.getBlockEntity(pos) instanceof LaminaBlockEntity be) be.clearPlan();     // en creativo no suelta nada
        }
        return super.playerWillDestroy(level, pos, state, player);
    }
    /** El agua, una explosion o un piston tambien la quitan: el plano cae igual, no se pierde. */
    @Override
    protected void onRemove(BlockState s, Level level, BlockPos pos, BlockState now, boolean moved) {
        if (!level.isClientSide && !s.is(now.getBlock())) dropPlan(level, pos);
        super.onRemove(s, level, pos, now, moved);
    }

    private static void dropPlan(Level level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof LaminaBlockEntity be && be.getPlan() != null) {
            ItemStack stack = new ItemStack(Linewright.LAMINA.get());
            stack.set(Linewright.PLAN.get(), be.getPlan());
            level.addFreshEntity(new ItemEntity(level, pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5, stack));
            be.clearPlan();
        }
    }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState s) { return new LaminaBlockEntity(pos, s); }
}
