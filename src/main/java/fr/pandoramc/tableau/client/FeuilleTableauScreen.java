package fr.pandoramc.tableau.client;

import fr.pandoramc.document.Documents;
import fr.pandoramc.document.client.DocumentScreen;
import fr.pandoramc.ecriture.client.FeuilleScreen;
import fr.pandoramc.station.client.Ui;
import fr.pandoramc.tableau.Tableaux;
import fr.pandoramc.tableau.TableauBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Feuille punaisée sur un tableau, ouverte pour la lire (feuille écrite / dessinée, document imprimé, papier). Échap ferme.
 * Petit bouton « Arracher » discret au-dessus de la feuille : une ligne pointillée apparaît en haut de la feuille,
 * il faut la suivre à la souris (bouton gauche enfoncé) d'un bout à l'autre, à peu près, pour déchirer la feuille
 * et la récupérer. Trop loin de la ligne ou bouton lâché trop tôt = raté, on recommence.
 */
public class FeuilleTableauScreen extends Screen {
    private static final int BTN_W = 46, BTN_H = 12, POINTS = 9;

    private final BlockPos pos;
    private final int index;
    private final float sheetX, sheetY;
    private final Screen inner;

    /** Ligne de déchirure (points à l'écran), affichée après « Arracher ». */
    private float[] lx, ly;
    private boolean tearing, dragging;
    /** Avancement le long de la ligne, de 0 à 1. */
    private float progress;
    private String message = "";

    private FeuilleTableauScreen(BlockPos pos, int index, TableauBlockEntity.Sheet sheet, Screen inner) {
        super(Component.literal("Feuille"));
        this.pos = pos;
        this.index = index;
        this.sheetX = sheet.x();
        this.sheetY = sheet.y();
        this.inner = inner;
    }

    public static void open(BlockPos pos, Integer index) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !(mc.level.getBlockEntity(pos) instanceof TableauBlockEntity tableau)) return;
        if (index < 0 || index >= tableau.sheets().size()) return;
        TableauBlockEntity.Sheet sheet = tableau.sheets().get(index);
        ItemStack stack = sheet.stack();
        Screen inner = stack.is(Documents.DOCUMENT.get()) ? DocumentScreen.viewer(stack) : null;
        if (inner == null) inner = FeuilleScreen.viewer(stack);
        mc.setScreen(new FeuilleTableauScreen(pos, index, sheet, inner));
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.2F, 0.6F));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        inner.init(minecraft, width, height);
        if (tearing) makeLine();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Le fond (flou) est fait par l'écran de la feuille.
    }

    /** x, y, largeur, hauteur de la feuille à l'écran. */
    private int[] paper() {
        if (inner instanceof FeuilleScreen f) return f.paperRect();
        if (inner instanceof DocumentScreen d) return d.paperRect();
        return new int[] {width / 2 - 60, height / 2 - 80, 120, 160};
    }

    /** Bouton au-dessus de la feuille, centré ; s'il n'y a pas la place, dans son coin en haut à droite. */
    private int[] button() {
        int[] p = paper();
        if (p[1] >= BTN_H + 4) return new int[] {p[0] + (p[2] - BTN_W) / 2, p[1] - BTN_H - 3};
        return new int[] {p[0] + p[2] - BTN_W - 3, p[1] + 3};
    }

    private float tolerance() {
        return Math.max(4F, paper()[3] * 0.035F);
    }

    /** Ligne un peu tremblée en travers du haut de la feuille, sous la punaise. */
    private void makeLine() {
        int[] p = paper();
        RandomSource r = RandomSource.create(index * 31L + (long) (sheetX * 100) + System.nanoTime() % 1000);
        float y0 = p[1] + p[3] * 0.14F, amp = p[3] * 0.025F;
        lx = new float[POINTS];
        ly = new float[POINTS];
        for (int i = 0; i < POINTS; i++) {
            lx[i] = p[0] + p[2] * (0.05F + 0.9F * i / (POINTS - 1));
            ly[i] = y0 + (i == 0 || i == POINTS - 1 ? 0 : (r.nextFloat() - 0.5F) * 2 * amp);
        }
    }

    /** Point de la ligne le plus proche : { distance, avancement 0..1 }. */
    private float[] nearest(double mx, double my) {
        float best = Float.MAX_VALUE, at = 0;
        for (int i = 0; i < POINTS - 1; i++) {
            float ax = lx[i], ay = ly[i], bx = lx[i + 1], by = ly[i + 1];
            float dx = bx - ax, dy = by - ay, len2 = dx * dx + dy * dy;
            float t = len2 <= 0 ? 0 : Math.max(0, Math.min(1, (float) (((mx - ax) * dx + (my - ay) * dy) / len2)));
            float px = ax + t * dx, py = ay + t * dy;
            float d = (float) Math.hypot(mx - px, my - py);
            if (d < best) {
                best = d;
                at = (i + t) / (POINTS - 1);
            }
        }
        return new float[] {best, at};
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        inner.render(g, mouseX, mouseY, partialTick);
        if (!tearing) {
            int[] b = button();
            boolean over = mouseX >= b[0] && mouseX < b[0] + BTN_W && mouseY >= b[1] && mouseY < b[1] + BTN_H;
            g.fill(b[0], b[1], b[0] + BTN_W, b[1] + BTN_H, over ? 0x99402820 : 0x55202020);
            Component label = Ui.modern("Arracher");
            g.drawString(font, label, b[0] + (BTN_W - font.width(label)) / 2, b[1] + (BTN_H - 8) / 2, over ? 0xFFE8D8C8 : 0x99B0B0B0, false);
            return;
        }
        // Pointillés à suivre, partie déjà déchirée en trait sombre, point de départ marqué.
        int seg = 0;
        for (int i = 0; i < POINTS - 1; i++) {
            float ax = lx[i], ay = ly[i], bx = lx[i + 1], by = ly[i + 1];
            int steps = (int) Math.max(2, Math.hypot(bx - ax, by - ay) / 2);
            for (int s = 0; s < steps; s++) {
                float t = s / (float) steps, along = (i + t) / (POINTS - 1);
                int x = Math.round(ax + (bx - ax) * t), y = Math.round(ay + (by - ay) * t);
                if (along <= progress) {
                    // Déchiré : petit zigzag sombre.
                    int off = (seg % 2 == 0) ? -1 : 1;
                    g.fill(x, y + off, x + 2, y + off + 1, 0xCC3A332A);
                } else if (seg % 3 != 2) {
                    g.fill(x, y, x + 1, y + 1, 0x99706858);
                }
                seg++;
            }
        }
        int sx = Math.round(lx[0]), sy = Math.round(ly[0]);
        if (progress <= 0) g.fill(sx - 2, sy - 2, sx + 2, sy + 2, 0xAA9E4A3C);
        Component hint = Ui.modern(message.isEmpty() ? "Suis la ligne pour déchirer" : message);
        int[] p = paper();
        g.drawString(font, hint, p[0] + (p[2] - font.width(hint)) / 2, Math.max(2, p[1] - 11),
                message.isEmpty() ? 0x88B0B0B0 : 0x99E0A050, false);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) return inner.mouseClicked(mx, my, button);
        if (!tearing) {
            int[] b = button();
            if (mx >= b[0] && mx < b[0] + BTN_W && my >= b[1] && my < b[1] + BTN_H) {
                tearing = true;
                progress = 0;
                message = "";
                makeLine();
                return true;
            }
            return inner.mouseClicked(mx, my, button);
        }
        // On commence à déchirer au début de la ligne (bout gauche).
        float[] n = nearest(mx, my);
        if (n[0] <= tolerance() * 1.5F && n[1] <= 0.12F) {
            dragging = true;
            progress = Math.max(progress, n[1]);
            message = "";
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (!tearing || !dragging || button != 0) return super.mouseDragged(mx, my, button, dx, dy);
        float[] n = nearest(mx, my);
        if (n[0] > tolerance()) {
            fail("Raté, trop loin de la ligne");
            return true;
        }
        // On avance seulement depuis l'endroit déjà déchiré (pas de saut d'un bout à l'autre).
        if (n[1] > progress && n[1] - progress < 0.2F) {
            float before = progress;
            progress = n[1];
            if ((int) (before * 12) != (int) (progress * 12)) {
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.6F + progress * 0.4F, 0.25F));
            }
        }
        if (progress >= 0.97F) success();
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (tearing && dragging && button == 0) {
            dragging = false;
            if (progress < 0.97F) fail("Raté, va jusqu'au bout");
            return true;
        }
        return inner.mouseReleased(mx, my, button);
    }

    private void fail(String why) {
        dragging = false;
        progress = 0;
        message = why;
        makeLine();
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.WOOD_HIT, 1.4F, 0.4F));
    }

    private void success() {
        dragging = false;
        PacketDistributor.sendToServer(new Tableaux.Arracher(pos, index, sheetX, sheetY));
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 0.5F, 1F));
        onClose();
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        return inner.mouseScrolled(mx, my, sx, sy);
    }

    @Override
    public void removed() {
        inner.removed();
        super.removed();
    }
}
