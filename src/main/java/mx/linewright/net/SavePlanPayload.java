package mx.linewright.net;

import mx.linewright.PlanData;
import mx.linewright.Linewright;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Cliente -> servidor: guarda el plano calculado en el objeto de la mano. */
public record SavePlanPayload(boolean offhand, PlanData plan) implements CustomPacketPayload {
    public static final Type<SavePlanPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Linewright.MODID, "save_plan"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SavePlanPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, SavePlanPayload::offhand, PlanData.STREAM_CODEC, SavePlanPayload::plan, SavePlanPayload::new);

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public static void handle(SavePlanPayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ItemStack stack = ctx.player().getItemInHand(p.offhand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
            if (!stack.is(Linewright.LAMINA.get())) return;
            if (!BuiltInRegistries.ITEM.containsKey(p.plan().target())) return;
            stack.set(Linewright.PLAN.get(), p.plan().sanitized());
        });
    }
}
