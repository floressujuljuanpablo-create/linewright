package mx.linewright.net;

import mx.linewright.Linewright;
import mx.linewright.Vigia;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Cliente -> servidor: que hace cada maquina de las fabricas marcadas, para convertirlas en un plano. */
public record LecturaPayload() implements CustomPacketPayload {
    public static final int EVERY = 20;
    public static final Type<LecturaPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Linewright.MODID, "lectura"));
    public static final StreamCodec<RegistryFriendlyByteBuf, LecturaPayload> STREAM_CODEC = StreamCodec.unit(new LecturaPayload());
    private static final Map<ServerPlayer, Integer> LAST = new WeakHashMap<>();
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    /** Maquinas iguales que hacen lo mismo. stage = el proceso, si es un ventilador; outs vacio = todavia no se les ha visto trabajar. */
    public record Grupo(String block, String stage, int count, int rpm, List<String> outs, List<String> ins) {
        static final StreamCodec<RegistryFriendlyByteBuf, List<String>> KEYS = ByteBufCodecs.stringUtf8(200).apply(ByteBufCodecs.list(Vigia.MAX_KINDS)).cast();
        static final StreamCodec<RegistryFriendlyByteBuf, Grupo> CODEC = StreamCodec.composite(ByteBufCodecs.stringUtf8(200), Grupo::block, ByteBufCodecs.stringUtf8(200), Grupo::stage,
                ByteBufCodecs.VAR_INT, Grupo::count, ByteBufCodecs.VAR_INT, Grupo::rpm, KEYS, Grupo::outs, KEYS, Grupo::ins, Grupo::new);
    }
    public record Respuesta(BlockPos at, List<Grupo> groups) implements CustomPacketPayload {
        public static final Type<Respuesta> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Linewright.MODID, "lectura_r"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Respuesta> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Respuesta::at, Grupo.CODEC.apply(ByteBufCodecs.list(Vigia.MAX_MACHINES + 4)), Respuesta::groups, Respuesta::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
        public static void handle(Respuesta p, IPayloadContext ctx) { ctx.enqueueWork(() -> mx.linewright.client.ClientHooks.read(p)); }
    }

    public static void handle(LecturaPayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer player = (ServerPlayer) ctx.player();
            Integer last = LAST.get(player);
            if (last != null && player.tickCount >= last && player.tickCount - last < EVERY / 2) return;
            LAST.put(player, player.tickCount);
            for (Respuesta r : Vigia.read(player)) PacketDistributor.sendToPlayer(player, r);
        });
    }
}
