package mx.linewright.net;

import mx.linewright.EstucheData;
import mx.linewright.PlanData;
import mx.linewright.Linewright;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Optional;

/** Cliente -> servidor: guardar, borrar, meter papel o compartir una linea del portaplanos que se tiene en la mano. */
public record EstuchePayload(boolean offhand, int action, int index, Optional<PlanData> plan) implements CustomPacketPayload {
    public static final int SAVE = 0, DELETE = 1, PAPER = 2, SHARE = 3, FORGET = 4;
    public static final Type<EstuchePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Linewright.MODID, "estuche"));
    public static final StreamCodec<RegistryFriendlyByteBuf, EstuchePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, EstuchePayload::offhand, ByteBufCodecs.VAR_INT, EstuchePayload::action, ByteBufCodecs.VAR_INT, EstuchePayload::index,
            ByteBufCodecs.optional(PlanData.STREAM_CODEC).cast(), EstuchePayload::plan, EstuchePayload::new);

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public static void handle(EstuchePayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            Player player = ctx.player();
            ItemStack book = player.getItemInHand(p.offhand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
            if (!book.is(Linewright.ESTUCHE.get())) return;
            EstucheData d = book.getOrDefault(Linewright.ESTUCHE_DATA.get(), EstucheData.EMPTY);
            PlanData plan = p.plan().map(PlanData::sanitized).filter(x -> BuiltInRegistries.ITEM.containsKey(x.target())).orElse(null);
            switch (p.action()) {
                case SAVE -> { if (plan != null && plan.spec().isPresent()) {
                    EstucheData n = d.with(p.index(), plan.spec().get());
                    if (n == d) { player.displayClientMessage(Component.translatable("linewright.msg.no_cabe"), false); return; }
                    d = n;
                } }
                case DELETE -> d = d.without(p.index());
                case PAPER -> d = d.withPaper(d.paper() + takePaper(player, EstucheData.MAX_PAPER - d.paper()));
                case SHARE -> {
                    if (plan == null) return;
                    boolean free = player.getAbilities().instabuild;
                    if (!free && d.paper() < 1) { player.displayClientMessage(Component.translatable("linewright.msg.sin_papel"), true); return; }
                    if (!free) d = d.withPaper(d.paper() - 1);
                    ItemStack sheet = new ItemStack(Linewright.LAMINA.get());
                    sheet.set(Linewright.PLAN.get(), plan);
                    if (!player.getInventory().add(sheet)) player.drop(sheet, false);
                }
                case FORGET -> d = d.withLinks(java.util.List.of());
                default -> { return; }
            }
            book.set(Linewright.ESTUCHE_DATA.get(), d);
        });
    }

    private static int takePaper(Player player, int max) {
        int got = 0;
        for (ItemStack s : player.getInventory().items) {
            if (got >= max) break;
            if (!s.is(Items.PAPER)) continue;
            int n = Math.min(max - got, s.getCount());
            s.shrink(n);
            got += n;
        }
        return got;
    }
}
