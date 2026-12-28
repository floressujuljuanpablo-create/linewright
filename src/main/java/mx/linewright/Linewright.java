package mx.linewright;

import mx.linewright.net.AvisoPayload;
import mx.linewright.net.EstuchePayload;
import mx.linewright.net.FabricaPayload;
import mx.linewright.net.LecturaPayload;
import mx.linewright.net.ExistenciasPayload;
import mx.linewright.net.SavePlanPayload;
import mx.linewright.net.UpdateWallPayload;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(Linewright.MODID)
public class Linewright {
    public static final String MODID = "linewright";

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MODID);
    public static final DeferredRegister.DataComponents COMPONENTS = DeferredRegister.createDataComponents(MODID);

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<PlanData>> PLAN = COMPONENTS.registerComponentType("plan",
            b -> b.persistent(PlanData.CODEC).networkSynchronized(PlanData.STREAM_CODEC));

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<EstucheData>> ESTUCHE_DATA = COMPONENTS.registerComponentType("estuche",
            b -> b.persistent(EstucheData.CODEC).networkSynchronized(EstucheData.STREAM_CODEC));

    public static final DeferredBlock<LaminaBlock> LAMINA_PARED = BLOCKS.register("lamina_pared",
            () -> new LaminaBlock(BlockBehaviour.Properties.of().noCollission().noOcclusion().strength(0.3f)
                    .sound(SoundType.WOOD).pushReaction(PushReaction.DESTROY)));

    public static final DeferredItem<LaminaItem> LAMINA = ITEMS.register("lamina", () -> new LaminaItem(new Item.Properties().stacksTo(16)));

    public static final DeferredItem<EstucheItem> ESTUCHE = ITEMS.register("estuche", () -> new EstucheItem(new Item.Properties().stacksTo(1)));

    public static final DeferredBlock<TableroBlock> TABLERO = BLOCKS.register("tablero",
            () -> new TableroBlock(BlockBehaviour.Properties.of().noOcclusion().strength(0.8f).sound(SoundType.COPPER).lightLevel(s -> 5).pushReaction(PushReaction.DESTROY)));
    public static final DeferredItem<net.minecraft.world.item.BlockItem> TABLERO_ITEM = ITEMS.registerSimpleBlockItem(TABLERO);
    @SuppressWarnings("DataFlowIssue")
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TableroBlockEntity>> TABLERO_BE = BLOCK_ENTITIES.register("tablero",
            () -> BlockEntityType.Builder.of(TableroBlockEntity::new, TABLERO.get()).build(null));

    @SuppressWarnings("DataFlowIssue")
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LaminaBlockEntity>> LAMINA_PARED_BE = BLOCK_ENTITIES.register("lamina_pared",
            () -> BlockEntityType.Builder.of(LaminaBlockEntity::new, LAMINA_PARED.get()).build(null));

    /** Pestana propia del creativo, con todo lo del mod. */
    public static final DeferredRegister<net.minecraft.world.item.CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MODID);
    static {
        TABS.register("main", () -> net.minecraft.world.item.CreativeModeTab.builder().title(net.minecraft.network.chat.Component.translatable("itemGroup.linewright"))
                .icon(() -> new net.minecraft.world.item.ItemStack(ESTUCHE.get()))
                .displayItems((p, out) -> { out.accept(ESTUCHE.get()); out.accept(LAMINA.get()); out.accept(TABLERO_ITEM.get()); }).build());
    }

    public Linewright(IEventBus bus, net.neoforged.fml.ModContainer mod) {
        mod.registerConfig(net.neoforged.fml.config.ModConfig.Type.CLIENT, Ajustes.SPEC);
        if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) mx.linewright.client.ClientSetup.config(mod);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        BLOCK_ENTITIES.register(bus);
        COMPONENTS.register(bus);
        TABS.register(bus);
        bus.addListener(this::creativeTab);
        bus.addListener(this::payloads);
    }

    private void creativeTab(BuildCreativeModeTabContentsEvent e) {
        if (e.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) { e.accept(ESTUCHE.get()); e.accept(LAMINA.get()); e.accept(TABLERO_ITEM.get()); }
    }

    private void payloads(RegisterPayloadHandlersEvent e) {
        PayloadRegistrar r = e.registrar("2");
        r.playToServer(SavePlanPayload.TYPE, SavePlanPayload.STREAM_CODEC, SavePlanPayload::handle);
        r.playToServer(EstuchePayload.TYPE, EstuchePayload.STREAM_CODEC, EstuchePayload::handle);
        r.playToServer(UpdateWallPayload.TYPE, UpdateWallPayload.STREAM_CODEC, UpdateWallPayload::handle);
        // Opcional: asi un juego con la 1.1 y otro con la 1.0 pueden seguir conectandose
        PayloadRegistrar o = e.registrar("1").optional();
        o.playToServer(ExistenciasPayload.TYPE, ExistenciasPayload.STREAM_CODEC, ExistenciasPayload::handle);
        o.playToClient(ExistenciasPayload.Respuesta.TYPE, ExistenciasPayload.Respuesta.STREAM_CODEC, ExistenciasPayload.Respuesta::handle);
        o.playToServer(LecturaPayload.TYPE, LecturaPayload.STREAM_CODEC, LecturaPayload::handle);
        o.playToClient(LecturaPayload.Respuesta.TYPE, LecturaPayload.Respuesta.STREAM_CODEC, LecturaPayload.Respuesta::handle);
        o.playToClient(FabricaPayload.TYPE, FabricaPayload.STREAM_CODEC, FabricaPayload::handle);
        o.playToClient(mx.linewright.net.FuerzaPayload.TYPE, mx.linewright.net.FuerzaPayload.STREAM_CODEC, mx.linewright.net.FuerzaPayload::handle);
        o.playToServer(mx.linewright.net.ObraPayload.TYPE, mx.linewright.net.ObraPayload.STREAM_CODEC, mx.linewright.net.ObraPayload::handle);
        o.playToClient(mx.linewright.net.ObraPayload.Lista.TYPE, mx.linewright.net.ObraPayload.Lista.STREAM_CODEC, mx.linewright.net.ObraPayload.Lista::handle);
        o.playToClient(mx.linewright.net.TableroPayload.TYPE, mx.linewright.net.TableroPayload.STREAM_CODEC, mx.linewright.net.TableroPayload::handle);
        o.playToClient(AvisoPayload.TYPE, AvisoPayload.STREAM_CODEC, AvisoPayload::handle);
    }
}
