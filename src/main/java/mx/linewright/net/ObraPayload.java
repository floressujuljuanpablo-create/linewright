package mx.linewright.net;

import mx.linewright.Linewright;
import mx.linewright.Obras;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Cliente -> servidor: compartir la fabrica fantasma, unirse a la de alguien, salirse, quitarla o avisar que ya quedo. */
public record ObraPayload(int what, UUID id, Optional<Obras.Obra> obra) implements CustomPacketPayload {
    public static final int SHARE = 0, JOIN = 1, LEAVE = 2, DELETE = 3, DONE = 4;
    public static final Type<ObraPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Linewright.MODID, "obra"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ObraPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ObraPayload::what, UUIDUtil.STREAM_CODEC, ObraPayload::id, ByteBufCodecs.optional(Obras.Obra.STREAM_CODEC), ObraPayload::obra, ObraPayload::new);
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    public static void handle(ObraPayload p, IPayloadContext ctx) { ctx.enqueueWork(() -> { if (ctx.player() instanceof ServerPlayer s) Obras.ask(s, p); }); }

    /** Servidor -> cliente: todas las que hay, cada vez que cambia algo. */
    public record Lista(List<Obras.Obra> all) implements CustomPacketPayload {
        public static final Type<Lista> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Linewright.MODID, "obras"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Lista> STREAM_CODEC = StreamCodec.composite(Obras.Obra.STREAM_CODEC.apply(ByteBufCodecs.list()), Lista::all, Lista::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
        public static void handle(Lista p, IPayloadContext ctx) { ctx.enqueueWork(() -> mx.linewright.client.ClientHooks.works(p)); }
    }
}
