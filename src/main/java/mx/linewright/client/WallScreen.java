package mx.linewright.client;

import mx.linewright.PlanData;
import mx.linewright.LaminaBlockEntity;
import mx.linewright.net.UpdateWallPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/** Ajustes del plano colgado: ancho, alto, zoom, vista y la lista de procesos para marcar los hechos. */
public class WallScreen extends Screen {
    private static final int W = 230, ROW = 20;
    private final BlockPos pos;
    private int scroll, rows;
    private record Zone(float x, float y, float w, float h, Runnable click) {}
    private final List<Zone> zones = new ArrayList<>();

    public WallScreen(BlockPos pos) {
        super(Component.translatable("linewright.gui.colgado"));
        this.pos = pos;
    }
    private LaminaBlockEntity be() {
        var lvl = Minecraft.getInstance().level;
        return lvl != null && lvl.getBlockEntity(pos) instanceof LaminaBlockEntity b ? b : null;
    }
    private void send(int w, int h, int z, boolean open, int toggle) { PacketDistributor.sendToServer(new UpdateWallPayload(pos, w, h, z, open, toggle)); }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        LaminaBlockEntity b = be();
        if (b == null || b.getPlan() == null) { onClose(); return; }
        zones.clear();
        PlanData p = b.getPlan();
        Font f = Ui.font(Ui.gui());
        int bw = b.getWidth(), bh = b.getHeight(), z = b.getZoom();
        boolean open = b.isExpanded();
        rows = Mth.clamp((height - 40 - 142) / ROW, 2, Math.min(9, Math.max(2, p.steps().size())));
        int h = 142 + rows * ROW, x = (width - W) / 2, y = Math.max(12, (height - h) / 2);
        g.fill(0, 0, width, height, 0x60201C16);
        Ui.frame(g, x, y, x + W, y + h, 4);
        Ui.rect(g, x, y, x + W, y + h, Theme.PANEL);
        Ui.rect(g, x, y, x + W, y + 28, Theme.FIELD);
        Ui.corners(g, x - 5, y - 5, x + W + 5, y + h + 5, 10);
        g.renderItem(PlanData.stackOf(p.target()), x + 10, y + 7);
        Ui.fit(g, f, p.title() + "  ×" + p.qty(), x + 32, y + 6, W - 44, Theme.ACCENT);
        Ui.small(g, f, title.getString(), x + 32, y + 17, 0.85f, Theme.MUTED);
        Ui.rect(g, x + 8, y + 28, x + W - 8, y + 28.8f, Theme.RULE);

        stepper(g, f, mx, my, "ancho", String.valueOf(bw), x, y + 34, d -> send(bw + d, bh, z, open, -1));
        stepper(g, f, mx, my, "alto", String.valueOf(bh), x, y + 52, d -> send(bw, bh + d, z, open, -1));
        stepper(g, f, mx, my, "zoom", z + "%", x, y + 70, d -> send(bw, bh, z + d * 25, open, -1));
        Ui.text(g, f, Component.translatable("linewright.gui.vista"), x + 12, y + 92, Theme.TEXT);
        String k = Component.translatable(open ? "linewright.gui.compactar" : "linewright.gui.expandir").getString();
        float w = f.width(k) + 24;
        boolean o = zone(mx, my, x + W - 12 - w, y + 88, w, 16, () -> send(bw, bh, z, !open, -1));
        Ui.box(g, x + W - 12 - w, y + 88, w, 16, 1, 1, o ? Theme.COPPER : Theme.EDGE, Theme.FIELD);
        Ui.icon(g, open ? Ui.COMPACT : Ui.EXPAND, x + W - 7 - w, y + 91, 10, Theme.ACCENT);
        Ui.text(g, f, k, x + W + 6 - w, y + 92, Theme.TEXT);
        Ui.rect(g, x + 8, y + 108, x + W - 8, y + 108.8f, Theme.RULE);

        int ly = y + 112;
        Ui.text(g, f, Component.translatable("linewright.gui.procesos"), x + 12, ly + 1, Theme.ACCENT);
        String prog = p.doneCount() + "/" + p.steps().size();
        Ui.icon(g, Ui.CHECK, x + W - 26 - f.width(prog), ly, 10, Theme.OK);
        Ui.text(g, f, prog, x + W - 12 - f.width(prog), ly + 1, Theme.OK);
        scroll = Mth.clamp(scroll, 0, Math.max(0, p.steps().size() - rows));
        for (int r = 0; r < Math.min(rows, p.steps().size() - scroll); r++) {
            int i = r + scroll, ry = ly + 13 + r * ROW;
            PlanData.Step s = p.steps().get(i);
            boolean over = zone(mx, my, x + 8, ry, W - 16, ROW - 2, () -> send(bw, bh, z, open, i));
            Ui.box(g, x + 8, ry, W - 16, ROW - 2, 1, 1, over ? Theme.COPPER : s.done() ? Theme.NODE_EDGE_BASE : Theme.EDGE, s.done() ? Theme.NODE_BASE : Theme.FIELD);
            ItemStack st = PlanData.stackOf(s.item());
            g.renderItem(st, x + 11, ry + 1);
            g.renderItem(PlanData.stackOf(s.machine()), x + W - 56, ry + 1);
            Ui.fit(g, f, st.getHoverName().getString() + "  ×" + s.count(), x + 31, ry + 5, W - 92, s.done() ? Theme.OK : Theme.TEXT);
            // Interruptor
            Ui.round(g, x + W - 34, ry + 4, 20, 10, 5, s.done() ? 0xFF3FA36C : 0xFFA59C89);
            Ui.disc(g, x + W - (s.done() ? 19 : 29), ry + 9, 3.8f, 0xFFFFFFFF);
        }
        if (p.steps().size() > rows) {
            float all = rows * ROW, th = all * rows / p.steps().size();
            Ui.round(g, x + W - 5, ly + 13 + (all - th) * scroll / (p.steps().size() - rows), 2, th, 1, Theme.COPPER);
        }
        Ui.fit(g, f, Component.translatable("linewright.gui.romper").getString(), x + 12, y + h - 14, W - 24, Theme.MUTED);
    }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float pt) {}

    private interface Step { void apply(int d); }
    private void stepper(GuiGraphics g, Font f, int mx, int my, String key, String value, int x, int y, Step s) {
        Ui.text(g, f, Component.translatable("linewright.gui." + key), x + 12, y + 4, Theme.TEXT);
        for (int d = -1; d <= 1; d += 2) {
            int bx = x + W - (d < 0 ? 78 : 28), dd = d;
            boolean o = zone(mx, my, bx, y, 16, 16, () -> s.apply(dd));
            Ui.box(g, bx, y, 16, 16, 1, 1, o ? Theme.COPPER : Theme.EDGE, Theme.FIELD);
            Ui.icon(g, d < 0 ? Ui.MINUS : Ui.PLUS, bx + 3, y + 3, 10, o ? Theme.ACCENT : Theme.GRAPHITE);
        }
        Ui.center(g, f, value, x + W - 45, y + 4, Theme.ACCENT);
    }
    private boolean zone(int mx, int my, float x, float y, float w, float h, Runnable r) {
        zones.add(new Zone(x, y, w, h, r));
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        for (Zone z : zones) if (x >= z.x && x < z.x + z.w && y >= z.y && y < z.y + z.h) {
            z.click.run();
            minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 1f, 0.2f));
            return true;
        }
        return false;
    }
    @Override public boolean mouseScrolled(double x, double y, double sx, double sy) { scroll -= (int) Math.signum(sy); return true; }
    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (super.keyPressed(key, scan, mods)) return true;
        if (!minecraft.options.keyInventory.matches(key, scan)) return false;
        onClose();
        return true;
    }
    @Override public boolean isPauseScreen() { return false; }
}
