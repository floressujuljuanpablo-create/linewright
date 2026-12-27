package mx.linewright;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** El tablero de control: una pantalla en la pared con lo que hace cada fabrica que se le apunto con el portaplanos. */
public class TableroBlock extends BaseEntityBlock {
    public static final MapCodec<TableroBlock> CODEC = simpleCodec(TableroBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    private static final VoxelShape NORTH = Block.box(0, 0, 14, 16, 16, 16), SOUTH = Block.box(0, 0, 0, 16, 16, 2), WEST = Block.box(14, 0, 0, 16, 16, 16), EAST = Block.box(0, 0, 0, 2, 16, 16);

    public TableroBlock(Properties p) { super(p); registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH)); }
    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(FACING); }
    @Override protected RenderShape getRenderShape(BlockState s) { return RenderShape.ENTITYBLOCK_ANIMATED; }
    @Override protected VoxelShape getShape(BlockState s, BlockGetter g, BlockPos p, CollisionContext c) {
        return switch (s.getValue(FACING)) { case SOUTH -> SOUTH; case WEST -> WEST; case EAST -> EAST; default -> NORTH; };
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext c) {
        Direction d = c.getClickedFace().getAxis().isHorizontal() ? c.getClickedFace() : c.getHorizontalDirection().getOpposite();
        BlockState s = defaultBlockState().setValue(FACING, d);
        return s.canSurvive(c.getLevel(), c.getClickedPos()) ? s : null;
    }
    @Override protected boolean canSurvive(BlockState s, LevelReader l, BlockPos p) { return l.getBlockState(p.relative(s.getValue(FACING).getOpposite())).isSolid(); }
    @Override protected BlockState updateShape(BlockState s, Direction d, BlockState n, net.minecraft.world.level.LevelAccessor l, BlockPos p, BlockPos np) {
        return d == s.getValue(FACING).getOpposite() && !s.canSurvive(l, p) ? Blocks.AIR.defaultBlockState() : s;
    }

    /** Con el portaplanos: el tablero se queda con las fabricas que trae marcadas. */
    @Override protected ItemInteractionResult useItemOn(ItemStack st, BlockState s, Level l, BlockPos p, Player pl, InteractionHand h, BlockHitResult hit) {
        if (!st.is(Linewright.ESTUCHE.get())) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!l.isClientSide && l.mayInteract(pl, p) && l.getBlockEntity(p) instanceof TableroBlockEntity be) {
            var d = st.getOrDefault(Linewright.ESTUCHE_DATA.get(), EstucheData.EMPTY);
            if (d.factories().isEmpty()) pl.displayClientMessage(Component.translatable("linewright.tablero.sin_marcas"), true);
            else {
                be.watch(d.factories());
                pl.displayClientMessage(Component.translatable("linewright.tablero.listo", d.factories().size()), true);
                l.playSound(null, p, SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, SoundSource.PLAYERS, 0.6f, 1.3f);
            }
        }
        return ItemInteractionResult.sidedSuccess(l.isClientSide);
    }
    /** Sin nada en la mano cambia de tamano. */
    @Override protected InteractionResult useWithoutItem(BlockState s, Level l, BlockPos p, Player pl, BlockHitResult hit) {
        if (!l.isClientSide && l.mayInteract(pl, p) && l.getBlockEntity(p) instanceof TableroBlockEntity be) {
            be.resize();
            pl.displayClientMessage(Component.translatable(be.factories().isEmpty() ? "linewright.tablero.vacio" : "linewright.tablero.mide", be.width(), be.height()), true);
        }
        return InteractionResult.sidedSuccess(l.isClientSide);
    }
    @Override public BlockEntity newBlockEntity(BlockPos p, BlockState s) { return new TableroBlockEntity(p, s); }
}
