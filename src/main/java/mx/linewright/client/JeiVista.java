package mx.linewright.client;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.gui.buttons.IButtonState;
import mezz.jei.api.gui.buttons.IIconButtonController;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.inputs.IJeiUserInput;
import mezz.jei.api.neoforge.NeoForgeTypes;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.IFocusFactory;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.advanced.IRecipeButtonControllerFactory;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.registration.IAdvancedRegistration;
import mezz.jei.api.runtime.IJeiRuntime;
import mx.linewright.Linewright;
import mx.linewright.Solver;
import mx.linewright.Thing;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.*;

/** La misma imagen de receta que ensena JEI, con las maquinas de Create animadas. Solo se carga si JEI esta instalado. */
final class JeiVista implements Vista {
    private record Cand(IRecipeCategory<?> cat, Object recipe) {}
    private static IJeiRuntime runtime;
    private static Map<String, List<Cand>> index;

    @JeiPlugin
    public static final class Plugin implements IModPlugin {
        @Override public ResourceLocation getPluginUid() { return ResourceLocation.fromNamespaceAndPath(Linewright.MODID, "vistas"); }
        @Override public void registerAdvanced(IAdvancedRegistration r) {
            // Los JEI viejos no tienen botones propios en las recetas: ahi queda la tecla
            try { r.addRecipeButtonFactory(new Botones()); } catch (LinkageError ignored) {}
        }
        @Override public void onRuntimeAvailable(IJeiRuntime r) { runtime = r; index = null; CACHE.clear(); VERSION[0]++; }
        @Override public void onRuntimeUnavailable() { runtime = null; index = null; CACHE.clear(); VERSION[0]++; }
    }

    /** Boton junto a cada receta: abre la linea de produccion de lo que sale. */
    private static final class Botones implements IRecipeButtonControllerFactory {
        @Override public <T> IIconButtonController createButtonController(IRecipeLayoutDrawable<T> layout) {
            return new IIconButtonController() {
                private ItemStack out() {
                    for (var s : layout.getRecipeSlotsView().getSlotViews(RecipeIngredientRole.OUTPUT)) { ItemStack i = s.getDisplayedItemStack().orElse(ItemStack.EMPTY); if (!i.isEmpty()) return i; }
                    return ItemStack.EMPTY;
                }
                @Override public void initState(IButtonState s) { s.setIcon(ICONO); s.setVisible(!out().isEmpty()); }
                @Override public void getTooltips(ITooltipBuilder t) { t.add(Component.translatable("linewright.jei.plano", out().getHoverName())); }
                @Override public boolean onPress(IJeiUserInput in) {
                    ItemStack i = out();
                    if (i.isEmpty()) return false;
                    if (!in.isSimulate()) ClientHooks.openItem(i.getItem());
                    return true;
                }
            };
        }
    }
    private static final IDrawable ICONO = new IDrawable() {
        @Override public int getWidth() { return 9; }
        @Override public int getHeight() { return 9; }
        @Override public void draw(GuiGraphics g, int x, int y) { Ui.icon(g, Ui.PLAN, x, y, 9, 0xFFFFFFFF); }
    };

    static boolean writing() { return runtime != null && runtime.getIngredientListOverlay().hasKeyboardFocus(); }
    /** El objeto de JEI que esta bajo el raton: en su lista, en los marcadores o dentro de una receta. */
    static ItemStack hovered() {
        if (runtime == null) return ItemStack.EMPTY;
        ItemStack s = runtime.getIngredientListOverlay().getIngredientUnderMouse(VanillaTypes.ITEM_STACK);
        if (s == null) s = runtime.getBookmarkOverlay().getIngredientUnderMouse(VanillaTypes.ITEM_STACK);
        if (s == null) s = runtime.getRecipesGui().getIngredientUnderMouse(VanillaTypes.ITEM_STACK).orElse(ItemStack.EMPTY);
        return s;
    }

    private final IRecipeLayoutDrawable<?> d;
    private final Rect2i r;

    private JeiVista(IRecipeLayoutDrawable<?> d) {
        this.d = d;
        d.setPosition(0, 0);
        Rect2i b = d.getRectWithBorder();
        r = new Rect2i(b.getX(), b.getY(), b.getWidth(), b.getHeight());
    }

    static Vista of(Solver.Node n) {
        if (runtime == null) return null;
        IRecipeManager rm = runtime.getRecipeManager();
        if (index == null) index = build(rm);
        List<Cand> l = index.get(n.recipe);
        if (l == null) return null;
        String own = switch (n.stages.isEmpty() ? "" : n.stages.get(0).toString()) {
            case "linewright:sin_forma" -> "create:automatic_shapeless";
            case "linewright:compactar" -> "create:automatic_packing";
            case "linewright:ventilador_lava" -> "create:fan_blasting";
            case "linewright:ventilador_fuego" -> "create:fan_smoking";
            default -> "";
        };
        Set<ResourceLocation> machines = new HashSet<>(n.machines());
        Cand best = null;
        int bestScore = -1;
        for (Cand c : l) {
            // Una receta puede salir en varias pestanas (horno, ventilador...): la de la maquina de este plano
            int s = c.cat.getRecipeType().getUid().equals(n.type) ? 2 : 0;
            if (rm.createRecipeCatalystLookup(c.cat.getRecipeType()).getItemStack().anyMatch(i -> machines.contains(BuiltInRegistries.ITEM.getKey(i.getItem())))) s++;
            if (c.cat.getRecipeType().getUid().toString().equals(own)) s += 5;
            // La cuadricula se entiende mejor que la vista del ensamblador, tambien en planos ya guardados
            if (c.cat.getRecipeType().getUid().toString().equals("minecraft:crafting")) s += 3;
            if (s > bestScore) { best = c; bestScore = s; }
        }
        try {
            return make(rm, best, n);
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> Vista make(IRecipeManager rm, Cand c, Solver.Node n) {
        // Que las casillas con varias opciones muestren justo lo que pide el plano
        List<IFocus<?>> f = new ArrayList<>();
        focus(f, RecipeIngredientRole.OUTPUT, n.thing);
        for (Solver.Node k : n.children) focus(f, RecipeIngredientRole.INPUT, k.thing);
        IFocusFactory ff = runtime.getJeiHelpers().getFocusFactory();
        return rm.createRecipeLayoutDrawable((IRecipeCategory<T>) c.cat, (T) c.recipe, ff.createFocusGroup(f)).map(JeiVista::new).orElse(null);
    }

    private static void focus(List<IFocus<?>> l, RecipeIngredientRole role, Thing t) {
        IFocusFactory ff = runtime.getJeiHelpers().getFocusFactory();
        if (!t.isFluid()) l.add(ff.createFocus(role, VanillaTypes.ITEM_STACK, new ItemStack(t.icon())));
        else l.add(ff.createFocus(role, NeoForgeTypes.FLUID_STACK, new FluidStack(BuiltInRegistries.FLUID.get(t.id()), 1000)));
    }

    private static Map<String, List<Cand>> build(IRecipeManager rm) {
        Map<String, List<Cand>> m = new HashMap<>();
        rm.createRecipeCategoryLookup().get().forEach(c -> add(rm, c, m));
        return m;
    }
    private static <T> void add(IRecipeManager rm, IRecipeCategory<T> cat, Map<String, List<Cand>> m) {
        rm.createRecipeLookup(cat.getRecipeType()).get().forEach(r -> {
            try {
                ResourceLocation id = cat.getRegistryName(r);
                if (id != null) m.computeIfAbsent(id.toString(), k -> new ArrayList<>()).add(new Cand(cat, r));
            } catch (RuntimeException ignored) {
                // Categoria de otro mod que no sabe nombrar esta receta: se usa la imagen sencilla
            }
        });
    }

    @Override public int w() { return r.getWidth(); }
    @Override public int h() { return r.getHeight(); }
    @Override public void draw(GuiGraphics g, int x, int y, int mx, int my) {
        g.flush();
        g.pose().pushPose();
        g.pose().translate(x - r.getX(), y - r.getY(), 0);
        d.drawRecipe(g, mx - x + r.getX(), my - y + r.getY());
        g.pose().popPose();
    }
    @Override public ItemStack under(int rx, int ry) { return d.getItemStackUnderMouse(rx + r.getX(), ry + r.getY()).orElse(ItemStack.EMPTY); }
    @Override public void tick() { d.tick(); }
}
