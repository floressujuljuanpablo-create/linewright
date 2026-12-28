package mx.linewright;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.material.Fluid;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Las maquinas de otros mods de Create que se saben poner en una linea. Todo se busca por nombre: ninguno de esos mods hace falta. */
final class Addon {
    private Addon() {}
    static final String MILL = "createaddition:rolling_mill", SLICER = "sliceanddice:slicer";

    /** Lo que va frente al ventilador: el bloque y, si no es el mismo, el objeto con que se pone. */
    record Medio(ResourceLocation block, ResourceLocation item) {
        Medio(String block, String item) { this(ResourceLocation.parse(block), ResourceLocation.parse(item)); }
    }
    private static final Map<String, Optional<Medio>> FOUND = new ConcurrentHashMap<>();
    /** Las etiquetas cambian con cada servidor. */
    static void forget() { FOUND.clear(); }

    /** null = no se sabe con que se hace ese proceso. */
    static Medio medium(String stage) {
        return switch (stage) {
            case "linewright:ventilador_lava" -> new Medio("minecraft:lava", "minecraft:lava_bucket");
            case "create:splashing" -> new Medio("minecraft:water", "minecraft:water_bucket");
            case "linewright:ventilador_fuego" -> new Medio("minecraft:campfire", "minecraft:campfire");
            case "create:haunting" -> new Medio("minecraft:soul_campfire", "minecraft:soul_campfire");
            default -> FOUND.computeIfAbsent(stage, Addon::search).orElse(null);
        };
    }
    /** Los mods anotan en una etiqueta que bloques o liquidos hacen cada proceso. */
    private static Optional<Medio> search(String stage) {
        ResourceLocation id = ResourceLocation.parse(stage);
        String path = id.getPath(), name = path.endsWith("_dye_blowing") ? "dye/" + path.substring(0, path.length() - 12) : path;
        ResourceLocation tag = ResourceLocation.fromNamespaceAndPath(id.getNamespace(), "fan_processing_catalysts/" + name);
        Medio best = null;
        for (Holder<Block> h : BuiltInRegistries.BLOCK.getTagOrEmpty(TagKey.create(Registries.BLOCK, tag))) {
            Block b = h.value();
            var item = b == Blocks.POWDER_SNOW ? Items.POWDER_SNOW_BUCKET : b.asItem();
            if (item == Items.AIR) continue;
            Medio m = new Medio(BuiltInRegistries.BLOCK.getKey(b), BuiltInRegistries.ITEM.getKey(item));
            if (best == null || m.block.getNamespace().equals("minecraft") && !best.block.getNamespace().equals("minecraft")) best = m;
        }
        if (best == null) for (Holder<Fluid> h : BuiltInRegistries.FLUID.getTagOrEmpty(TagKey.create(Registries.FLUID, tag))) {
            Fluid f = h.value();
            Block b = f.defaultFluidState().createLegacyBlock().getBlock();
            if (!f.defaultFluidState().isSource() || !(b instanceof LiquidBlock) || f.getBucket() == Items.AIR) continue;
            best = new Medio(BuiltInRegistries.BLOCK.getKey(b), BuiltInRegistries.ITEM.getKey(f.getBucket()));
            break;
        }
        if (best == null) best = switch (path) {
            case "freezing" -> new Medio("minecraft:powder_snow", "minecraft:powder_snow_bucket");
            case "ending" -> new Medio("minecraft:dragon_head", "minecraft:dragon_head");
            default -> null;
        };
        return Optional.ofNullable(best);
    }

    /** La rebanadora solo corta girando hacia un lado, y trabaja sobre un deposito como la prensa. */
    static boolean slicer(Bandas.Step s) { return s.machine.equals(SLICER); }
    static boolean mill(Bandas.Step s) { return s.machine.equals(MILL); }
    /** El cuchillo de una rebanadora. */
    static Thing knife(Bandas.Step s) { return s.node.children.stream().filter(c -> c.keep).map(c -> c.thing).findFirst().orElse(null); }
}
