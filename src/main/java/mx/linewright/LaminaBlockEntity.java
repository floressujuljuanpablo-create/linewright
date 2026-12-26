package mx.linewright;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public class LaminaBlockEntity extends BlockEntity {
    private PlanData plan;
    private int width = 3, height = 2, zoom = 100;
    private boolean expanded;

    public LaminaBlockEntity(BlockPos pos, BlockState state) { super(Linewright.LAMINA_PARED_BE.get(), pos, state); }

    public PlanData getPlan() { return plan; }
    public int getWidth() { return width; }
    public int getHeight() { return height; }
    public int getZoom() { return zoom; }
    public boolean isExpanded() { return expanded; }
    public void setPlan(PlanData p) { plan = p; sync(); }
    public void clearPlan() { plan = null; }

    public void apply(int w, int h, int z, boolean open, int toggle) {
        expanded = open;
        width = Math.max(1, Math.min(8, w));
        height = Math.max(1, Math.min(8, h));
        zoom = Math.max(50, Math.min(400, z));
        if (plan != null && toggle >= 0) plan = plan.toggled(toggle);
        sync();
    }

    private void sync() {
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider reg) {
        super.saveAdditional(tag, reg);
        if (plan != null) PlanData.CODEC.encodeStart(NbtOps.INSTANCE, plan).result().ifPresent(t -> tag.put("plan", t));
        tag.putInt("w", width); tag.putInt("h", height); tag.putInt("zoom", zoom); tag.putBoolean("open", expanded);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider reg) {
        super.loadAdditional(tag, reg);
        plan = tag.contains("plan") ? PlanData.CODEC.parse(NbtOps.INSTANCE, tag.get("plan")).result().orElse(null) : null;
        if (tag.contains("w")) width = tag.getInt("w");
        if (tag.contains("h")) height = tag.getInt("h");
        expanded = tag.getBoolean("open");
        if (tag.contains("zoom")) zoom = tag.getInt("zoom");
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider reg) { return saveWithoutMetadata(reg); }
    @Override public Packet<ClientGamePacketListener> getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
}
