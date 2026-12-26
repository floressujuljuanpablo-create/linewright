package mx.linewright.client;

import mx.linewright.PlanData;
import mx.linewright.Solver;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.neoforged.fml.ModList;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Imagen de como se fabrica un paso: la cuadricula o la maquina trabajando. */
interface Vista {
    int w();
    int h();
    /** Dibuja con la esquina en (x, y); mx y my van en las mismas coordenadas. */
    void draw(GuiGraphics g, int x, int y, int mx, int my);
    /** Objeto bajo el raton (coordenadas relativas a la esquina), o vacio. */
    default ItemStack under(int rx, int ry) { return ItemStack.EMPTY; }
    default void tick() {}

    Map<String, Vista> CACHE = new HashMap<>();
    /** Cambia cada vez que JEI termina de cargar: lo que se midio antes ya no vale. */
    int[] VERSION = {0};

    static Vista of(Solver.Node n) {
        StringBuilder key = new StringBuilder(n.recipe).append('>').append(n.thing.id());
        for (Solver.Node c : n.children) key.append(',').append(c.thing.id());
        return CACHE.computeIfAbsent(key.toString(), k -> {
            Vista v = ModList.get().isLoaded("jei") ? JeiVista.of(n) : null;
            return v != null ? v : new Simple(n);
        });
    }

    /** Para lo que JEI no trae (pasos a mano, llenar cubetas): ingredientes, maquina y resultado. */
    final class Simple implements Vista {
        private static final int COLS = 3;
        private final List<ItemStack> in;
        private final ItemStack machine, out;
        private final int rows;
        Simple(Solver.Node n) {
            in = inputs(n);
            machine = n.machines().isEmpty() ? ItemStack.EMPTY : PlanData.stackOf(n.machines().get(0));
            out = new ItemStack(n.thing.icon());
            rows = Math.max(1, (in.size() + COLS - 1) / COLS);
        }
        /** En recetas de mesa con forma, cada cosa en su casilla; en lo demas, una casilla por ingrediente. */
        private static List<ItemStack> inputs(Solver.Node n) {
            var level = net.minecraft.client.Minecraft.getInstance().level;
            ResourceLocation id = ResourceLocation.tryParse(n.recipe);
            if (level != null && id != null && level.getRecipeManager().byKey(id).map(RecipeHolder::value).orElse(null) instanceof ShapedRecipe r && r.getWidth() <= COLS && r.getHeight() <= COLS) {
                List<ItemStack> l = new ArrayList<>();
                for (int i = 0; i < COLS * r.getHeight(); i++) {
                    Ingredient g = i % COLS < r.getWidth() ? r.getIngredients().get(i / COLS * r.getWidth() + i % COLS) : Ingredient.EMPTY;
                    // La opcion que usa este plano, si la casilla acepta varias
                    l.add(n.children.stream().filter(c -> !c.thing.isFluid()).map(c -> new ItemStack(c.thing.icon())).filter(g).findFirst()
                            .orElse(g.isEmpty() || g.getItems().length == 0 ? ItemStack.EMPTY : g.getItems()[0]));
                }
                return l;
            }
            return n.children.stream().limit(9).map(c -> new ItemStack(c.thing.icon())).toList();
        }
        @Override public int w() { return 150; }
        @Override public int h() { return Math.max(50, rows * 18 + 14); }
        @Override public void draw(GuiGraphics g, int x, int y, int mx, int my) {
            g.fill(x, y, x + w(), y + h(), 0xFF373737);
            g.fill(x + 1, y + 1, x + w() - 1, y + h() - 1, 0xFFC6C6C6);
            for (int i = 0; i < in.size(); i++) slot(g, in.get(i), x + slotX(i), y + slotY(i));
            int cy = y + h() / 2;
            g.pose().pushPose();
            g.pose().translate(x + 68, cy - 22, 0);
            g.pose().scale(1.8f, 1.8f, 1.8f);
            g.renderItem(machine, 0, 0);
            g.pose().popPose();
            g.fill(x + 66, cy + 13, x + 98, cy + 15, 0xFFFFFFFF);
            for (int i = 0; i < 4; i++) g.fill(x + 98 + i, cy + 10 + i, x + 99 + i, cy + 18 - i, 0xFFFFFFFF);
            slot(g, out, x + 122, cy - 8);
        }
        private int slotX(int i) { return 8 + (i % COLS) * 18; }
        private int slotY(int i) { return (h() - rows * 18) / 2 + (i / COLS) * 18; }
        private static void slot(GuiGraphics g, ItemStack s, int x, int y) {
            g.fill(x - 1, y - 1, x + 17, y + 17, 0xFF8B8B8B);
            g.renderItem(s, x, y);
        }
        @Override public ItemStack under(int rx, int ry) {
            for (int i = 0; i < in.size(); i++) if (in(rx, ry, slotX(i), slotY(i))) return in.get(i);
            if (in(rx, ry, 122, h() / 2 - 8)) return out;
            return in(rx, ry, 68, h() / 2 - 22) || in(rx, ry, 82, h() / 2 - 10) ? machine : ItemStack.EMPTY;
        }
        private static boolean in(int rx, int ry, int x, int y) { return rx >= x && rx < x + 16 && ry >= y && ry < y + 16; }
    }
}
