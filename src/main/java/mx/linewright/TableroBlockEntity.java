package mx.linewright;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

/** Que fabricas ensena el tablero y de que tamano es la pantalla. */
public class TableroBlockEntity extends BlockEntity {
    /** Los tableros cargados del servidor, para que Vigia mida sus fabricas aunque nadie traiga el portaplanos. */
    static final Set<TableroBlockEntity> LOADED = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final int[][] SIZES = {{1, 1}, {2, 1}, {2, 2}, {3, 2}, {4, 3}, {5, 3}};
    private List<GlobalPos> factories = List.of();
    private int size = 2;

    public TableroBlockEntity(BlockPos p, BlockState s) { super(Linewright.TABLERO_BE.get(), p, s); }

    public List<GlobalPos> factories() { return factories; }
    public int width() { return SIZES[size][0]; }
    public int height() { return SIZES[size][1]; }
    void watch(List<GlobalPos> l) { factories = List.copyOf(l.subList(0, Math.min(l.size(), EstucheData.MAX_FACTORIES))); sync(); }
    void resize() { size = (size + 1) % SIZES.length; sync(); }

    private void sync() { setChanged(); if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3); }
    @Override public void onLoad() { super.onLoad(); if (level != null && !level.isClientSide) LOADED.add(this); }
    @Override public void setRemoved() { super.setRemoved(); LOADED.remove(this); }
    @Override public void onChunkUnloaded() { super.onChunkUnloaded(); LOADED.remove(this); }

    @Override protected void saveAdditional(CompoundTag t, HolderLookup.Provider r) {
        super.saveAdditional(t, r);
        GlobalPos.CODEC.listOf().encodeStart(NbtOps.INSTANCE, factories).result().ifPresent(x -> t.put("factories", x));
        t.putInt("size", size);
    }
    @Override protected void loadAdditional(CompoundTag t, HolderLookup.Provider r) {
        super.loadAdditional(t, r);
        factories = t.contains("factories") ? GlobalPos.CODEC.listOf().parse(NbtOps.INSTANCE, t.get("factories")).result().map(l -> List.copyOf(l.subList(0, Math.min(l.size(), EstucheData.MAX_FACTORIES)))).orElse(List.of()) : List.of();
        size = t.contains("size") ? Math.max(0, Math.min(SIZES.length - 1, t.getInt("size"))) : 2;
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider r) { return saveWithoutMetadata(r); }
    @Override public Packet<ClientGamePacketListener> getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
}
