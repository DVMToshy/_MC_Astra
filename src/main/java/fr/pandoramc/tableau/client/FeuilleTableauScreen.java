package fr.pandoramc.tableau.client;

import org.lwjgl.glfw.GLFW;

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
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Feuille punaisée sur un tableau, ouverte pour la lire (feuille écrite / dessinée, document imprimé, papier).
 * Échap ferme. Petit bouton discret « Arracher » dans le coin : il devient une toute petite barre où un trait
 * va et vient ; Espace ou clic quand il est dans la zone claire = la feuille est décrochée et récupérée.
 */
public class FeuilleTableauScreen extends Screen {
    private static final int BTN_W = 46, BTN_H = 12, QTE_W = 64, QTE_H = 4, MARGIN = 8;

    private final BlockPos pos;
    private final int index;
    private final float sheetX, sheetY;
    private final Screen inner;

    private boolean qte;
    private float cursor, speed = 1.1F, zone, zoneW = 0.18F;
    private int dir = 1;
    private long lastTick;
    private String message = "";
    private int messageColor = 0x99E0A050;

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
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Le fond (flou) est fait par l'écran de la feuille.
    }

    /** Petit bouton discret dans le coin en bas à droite ; le QTE se met à sa place. */
    private int btnX() {
        return width - BTN_W - MARGIN;
    }

    private int btnY() {
        return height - BTN_H - MARGIN;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        inner.render(g, mouseX, mouseY, partialTick);
        tickQte();
        int bx = btnX(), by = btnY();
        if (!qte) {
            boolean over = mouseX >= bx && mouseX < bx + BTN_W && mouseY >= by && mouseY < by + BTN_H;
            g.fill(bx, by, bx + BTN_W, by + BTN_H, over ? 0x99402820 : 0x55202020);
            Component label = Ui.modern("Arracher");
            g.drawString(font, label, bx + (BTN_W - font.width(label)) / 2, by + (BTN_H - 8) / 2, over ? 0xFFE8D8C8 : 0x99B0B0B0, false);
        } else {
            // Petite barre à la place du bouton : un trait qui va et vient, une zone un peu plus claire.
            int qx = bx + BTN_W - QTE_W, qy = by + (BTN_H - QTE_H) / 2;
            g.fill(qx, qy, qx + QTE_W, qy + QTE_H, 0x66202020);
            int zx = qx + (int) ((zone - zoneW / 2) * QTE_W), zw = Math.max(2, (int) (zoneW * QTE_W));
            g.fill(zx, qy, zx + zw, qy + QTE_H, 0x9970A060);
            int cx = qx + (int) (cursor * QTE_W);
            g.fill(cx, qy - 2, cx + 1, qy + QTE_H + 2, 0xDDF2EBDA);
        }
        if (!message.isEmpty()) {
            Component m = Ui.modern(message);
            g.drawString(font, m, bx + BTN_W - font.width(m), by - 11, messageColor, false);
        }
    }

    private void startQte() {
        qte = true;
        cursor = 0;
        dir = 1;
        zone = 0.25F + (float) Math.random() * 0.5F;
        lastTick = System.currentTimeMillis();
        message = "";
    }

    /** Le curseur fait des allers-retours sur la barre. */
    private void tickQte() {
        if (!qte) return;
        long now = System.currentTimeMillis();
        float dt = Math.min(0.1F, (now - lastTick) / 1000F);
        lastTick = now;
        cursor += dir * speed * dt;
        if (cursor >= 1) { cursor = 1; dir = -1; }
        if (cursor <= 0) { cursor = 0; dir = 1; }
    }

    private void pressQte() {
        if (Math.abs(cursor - zone) <= zoneW / 2) {
            PacketDistributor.sendToServer(new Tableaux.Arracher(pos, index, sheetX, sheetY));
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 0.5F, 1F));
            onClose();
            return;
        }
        // Raté : la feuille tient bien, on recommence un peu plus vite (sans dépasser une vitesse raisonnable).
        speed = Mth.clamp(speed + 0.15F, 1.1F, 1.8F);
        zone = 0.2F + (float) Math.random() * 0.6F;
        message = "Raté";
        messageColor = 0x99E0A050;
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.WOOD_HIT, 1.4F, 0.5F));
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (qte) {
            if (button == 0) pressQte();
            return true;
        }
        int bx = btnX(), by = btnY();
        if (button == 0 && mx >= bx && mx < bx + BTN_W && my >= by && my < by + BTN_H) {
            startQte();
            return true;
        }
        return inner.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        return inner.mouseScrolled(mx, my, sx, sy);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (qte && key == GLFW.GLFW_KEY_SPACE) {
            pressQte();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public void removed() {
        inner.removed();
        super.removed();
    }
}
