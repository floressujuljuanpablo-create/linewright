package mx.linewright.net;

import mx.linewright.LaminaBlockEntity;
import mx.linewright.Linewright;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Cliente -> servidor: cambia tamano/zoom del plano colgado o palomea un proceso (toggle = indice, -1 = ninguno). */
public record UpdateWallPayload(BlockPos pos, int width, int height, int zoom, boolean expanded, int toggle) implements CustomPacketPayload {
    public static final Type<UpdateWallPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Linewright.MODID, "update_wall"));
    public static final StreamCodec<RegistryFriendlyByteBuf, UpdateWallPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, UpdateWallPayload::pos, ByteBufCodecs.VAR_INT, UpdateWallPayload::width,
            ByteBufCodecs.VAR_INT, UpdateWallPayload::height, ByteBufCodecs.VAR_INT, UpdateWallPayload::zoom,
            ByteBufCodecs.BOOL, UpdateWallPayload::expanded,
            ByteBufCodecs.VAR_INT, UpdateWallPayload::toggle, UpdateWallPayload::new);

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public static void handle(UpdateWallPayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            var player = ctx.player();
            if (player.isSpectator() || player.distanceToSqr(p.pos().getCenter()) > 100 || !player.level().isLoaded(p.pos()) || !player.level().mayInteract(player, p.pos())) return;
            if (player.level().getBlockEntity(p.pos()) instanceof LaminaBlockEntity be) be.apply(p.width(), p.height(), p.zoom(), p.expanded(), p.toggle());
        });
    }
}
