package fr.pandoramc.loot.client;

import java.util.Random;

import com.mojang.math.Axis;

import fr.pandoramc.inventory.Equipment;
import fr.pandoramc.loot.LootMenu;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;

/**
 * Coffre fouillé (maquette « Coffre fouillé ») : les cases sont éparpillées et un peu penchées,
 * à des places différentes à chaque fouille (graine envoyée par le serveur). Toutes sont remplies :
 * du loot, ou de la poussière, chacune cachée sous un voile. Le joueur garde la souris sur une case
 * pour la fouiller : un petit cercle se remplit (et ses bras fouillent en jeu), puis l'item apparaît d'un coup.
 * En dessous, l'inventaire du joueur comme dans le coffre-fort.
 */
public class LootChestScreen extends AbstractContainerScreen<LootMenu> {
    private static final int W = 212;
    private static final int PAD = 8;
    private static final int BOX = 20;
    private static final int PITCH = 22;
    private static final int HEAD = 0;
    private static final int OFF = -10000;

    private final Player player;
    private final float[] tilt;
    private final int areaH;
    private int places = -1;
    private int lineY, bagY, rowsY;
    /** Case voilée signalée au serveur (-1 = aucune) et heure (ms) où la souris s'est posée dessus. */
    private int fouille = -1;
    private long fouilleDepuis = 0;

    public LootChestScreen(LootMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.player = inventory.player;
        this.imageWidth = W;
        this.tilt = new float[menu.size];
        this.areaH = menu.size <= 6 ? 62 : menu.size <= 12 ? 84 : 104;
    }

    @Override
    protected void init() {
        layout();
        super.init();
        topPos = Math.max(2, (height - imageHeight) / 2);
    }

    private void layout() {
        places = Equipment.bagPlaces(player);
        int areaY = PAD + HEAD;
        lineY = areaY + areaH + 8;
        bagY = lineY + 18;
        rowsY = places > 0 ? bagY + BOX + 6 : lineY + 8;
        imageHeight = rowsY + BOX + 4 + BOX + PAD;

        // Cases du coffre : au hasard dans la zone, sans se chevaucher.
        Random random = new Random(menu.seed);
        int ax = PAD + 4, aw = W - 2 * PAD - 8 - BOX, ah = areaH - 8 - BOX;
        int[] xs = new int[menu.size], ys = new int[menu.size];
        for (int i = 0; i < menu.size; i++) {
            int bx = 0, by = 0;
            boolean ok = false;
            for (int tries = 0; tries < 400 && !ok; tries++) {
                bx = ax + random.nextInt(Math.max(1, aw));
                by = areaY + 4 + random.nextInt(Math.max(1, ah));
                ok = true;
                for (int j = 0; j < i; j++) {
                    if (Math.abs(xs[j] - bx) < BOX + 5 && Math.abs(ys[j] - by) < BOX + 5) {
                        ok = false;
                        break;
                    }
                }
            }
            if (!ok) { // trop serré : on se rabat sur une grille
                bx = ax + (i % 8) * (BOX + 4);
                by = areaY + 4 + (i / 8) * (BOX + 4);
            }
            xs[i] = bx;
            ys[i] = by;
            tilt[i] = (random.nextFloat() * 2 - 1) * 10F;
        }

        for (Slot slot : menu.slots) {
            int i = slot.index;
            int bx = OFF, by = OFF;
            if (i < menu.size) {
                bx = xs[i];
                by = ys[i];
            } else {
                int inv = i - menu.size + 9; // même numérotation que l'inventaire : 9-35 puis 0-8
                if (inv <= 17) {
                    bx = PAD + (inv - 9) * PITCH;
                    by = rowsY;
                } else if (inv <= 25) {
                    if (places > 0) {
                        bx = PAD + (inv - 18) * PITCH;
                        by = bagY;
                    }
                } else if (inv >= 36 && inv <= 44) {
                    bx = PAD + (inv - 36) * PITCH;
                    by = rowsY + BOX + 4;
                }
            }
            slot.x = bx == OFF ? OFF : bx + 2;
            slot.y = by == OFF ? OFF : by + 2;
        }
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (Equipment.bagPlaces(player) != places) {
            layout();
            topPos = Math.max(2, (height - imageHeight) / 2);
        }
    }

    /** Dit au serveur quelle case voilée est sous la souris : c'est elle qu'on fouille. */
    private void track() {
        Slot slot = hoveredSlot;
        int target = slot != null && slot.index < menu.size && !menu.isRevealed(slot.index) ? slot.index : -1;
        if (target == fouille) return;
        fouille = target;
        fouilleDepuis = System.currentTimeMillis();
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, target + 1);
    }

    @Override
    public void removed() {
        super.removed();
        fouille = -1;
    }

    @Override
    protected void renderTooltip(GuiGraphics g, int x, int y) {
        if (hoveredSlot != null && hoveredSlot.index < menu.size && !menu.isRevealed(hoveredSlot.index)) return;
        super.renderTooltip(g, x, y);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        track();
        renderTooltip(g, mouseX, mouseY);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBg(g, partialTick, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x0 = leftPos, y0 = topPos;
        Ui.smoothRound(g, x0 - 1, y0 - 1, imageWidth + 2, imageHeight + 2, 10, 0x30FFFFFF);
        Ui.smoothRound(g, x0, y0, imageWidth, imageHeight, 9, 0xB0121418);

        // Zone du fouillis
        int areaY = y0 + PAD + HEAD;
        Ui.smoothRound(g, x0 + PAD, areaY, imageWidth - 2 * PAD, areaH, 7, 0x40000000);

        g.fill(x0 + PAD, y0 + lineY, x0 + imageWidth - PAD, y0 + lineY + 1, 0x1AFFFFFF);
        if (places > 0) g.drawString(font, Ui.modern("Sac"), x0 + PAD, y0 + bagY - 10, Ui.MUTED, false);

        int selected = menu.size + 27 + player.getInventory().selected;
        for (Slot slot : menu.slots) {
            if (slot.x == OFF || !slot.isActive()) continue;
            if (slot.index < menu.size) {
                // Case penchée : seul le fond tourne, l'item reste droit.
                g.pose().pushPose();
                g.pose().translate(x0 + slot.x + 8, y0 + slot.y + 8, 0);
                g.pose().mulPose(Axis.ZP.rotationDegrees(tilt[slot.index]));
                Ui.smoothRound(g, -BOX / 2, -BOX / 2, BOX, BOX, 5, slot.hasItem() ? 0x26FFFFFF : 0x0CFFFFFF);
                if (!slot.hasItem() && menu.isRevealed(slot.index)) {
                    // Case vide : petits points derrière.
                    for (int dy = -6; dy <= 6; dy += 4) {
                        for (int dx = -6; dx <= 6; dx += 4) g.fill(dx, dy, dx + 1, dy + 1, 0x40FFFFFF);
                    }
                }
                g.pose().popPose();
            } else {
                int color = slot.index == selected ? 0x30FFFFFF : 0x12FFFFFF;
                Ui.smoothRound(g, x0 + slot.x - 2, y0 + slot.y - 2, BOX, BOX, 5, color);
            }
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        // Voiles par-dessus les items (les items sont dessinés vers z 150-250).
        for (int i = 0; i < menu.size; i++) {
            if (menu.isRevealed(i)) continue;
            Slot slot = menu.slots.get(i);
            float p = 0F;
            if (i == fouille) p = Math.min(0.98F, (System.currentTimeMillis() - fouilleDepuis) / (menu.reveal * 50F));
            g.pose().pushPose();
            g.pose().translate(slot.x + 8, slot.y + 8, 400);
            g.pose().mulPose(Axis.ZP.rotationDegrees(tilt[i]));
            veil(g, p, i == fouille);
            g.pose().popPose();
        }
    }

    /**
     * Voile qui cache une case : il reste fermé pendant toute la fouille, un petit cercle se remplit
     * ({@code p} de 0 à 1) et l'item n'apparaît qu'une fois la case dévoilée par le serveur.
     */
    private void veil(GuiGraphics g, float p, boolean active) {
        int t = -BOX / 2, e = BOX / 2;
        // Fond gris très foncé opaque (coins arrondis faits à la main) : cache l'item ET son nombre.
        g.fill(t + 2, t, e - 2, e, 0xFF1E2126);
        g.fill(t + 1, t + 1, e - 1, e - 1, 0xFF1E2126);
        g.fill(t, t + 2, e, e - 2, 0xFF1E2126);
        if (!active) {
            Component q = Ui.modernBold("?");
            g.drawString(font, q, -font.width(q) / 2, -5, 0xFFE6E8EB, false);
            return;
        }
        // Cercle de progression : 16 petits points, ceux déjà passés en blanc.
        int n = 16;
        for (int k = 0; k < n; k++) {
            double a = -Math.PI / 2 + k * 2 * Math.PI / n;
            int x = (int) Math.round(Math.cos(a) * 6.0), y = (int) Math.round(Math.sin(a) * 6.0);
            int color = (k + 0.5F) / n <= p ? 0xFFF2F3F5 : 0xFF3A3D42;
            g.fill(x - 1, y - 1, x + 1, y + 1, color);
        }
    }


    @Override
    protected void renderSlotHighlight(GuiGraphics g, Slot slot, int mouseX, int mouseY, float partialTick) {
        if (!slot.isHighlightable()) return;
        if (slot.index < menu.size) {
            g.pose().pushPose();
            g.pose().translate(slot.x + 8, slot.y + 8, 0);
            g.pose().mulPose(Axis.ZP.rotationDegrees(tilt[slot.index]));
            Ui.smoothRound(g, -BOX / 2, -BOX / 2, BOX, BOX, 5, 0x22FFFFFF);
            g.pose().popPose();
        } else {
            Ui.smoothRound(g, slot.x - 2, slot.y - 2, BOX, BOX, 5, 0x1CFFFFFF);
        }
    }
}
