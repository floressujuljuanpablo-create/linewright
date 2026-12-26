package mx.linewright.net;

import mx.linewright.Linewright;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Servidor -> cliente: una maquina de una fabrica marcada se paro. Cada jugador decide en su configuracion si lo ve. */
public record AvisoPayload(Component text, BlockPos pos) implements CustomPacketPayload {
    public static final Type<AvisoPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Linewright.MODID, "aviso"));
    public static final StreamCodec<RegistryFriendlyByteBuf, AvisoPayload> STREAM_CODEC = StreamCodec.composite(
            ComponentSerialization.TRUSTED_STREAM_CODEC, AvisoPayload::text, BlockPos.STREAM_CODEC, AvisoPayload::pos, AvisoPayload::new);
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    public static void handle(AvisoPayload p, IPayloadContext ctx) { ctx.enqueueWork(() -> mx.linewright.client.ClientHooks.alert(p)); }
}
