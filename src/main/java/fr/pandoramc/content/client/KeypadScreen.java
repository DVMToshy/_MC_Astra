package fr.pandoramc.content.client;

import org.lwjgl.glfw.GLFW;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.DigicodeBlockEntity;
import fr.pandoramc.content.Keypad;
import fr.pandoramc.content.SafeAdmin;
import fr.pandoramc.mob.Mobs;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Pavé numérique du coffre-fort (maquette validée par Ethan) : 4 chiffres à taper, 3 voyants
 * (jaune = en attente, rouge = mauvais code, vert = ouvert). Le propriétaire choisit le code une seule fois,
 * au premier clic ; ensuite seul le staff peut le changer (menu F6 › Coffres-forts, même écran).
 * Le code est vérifié par le serveur.
 */
public class KeypadScreen extends Screen {
    private static final ResourceLocation ICON_SAFE = icon("safe");
    private static final ResourceLocation ICON_CHECK = icon("check");
    private static final ResourceLocation ICON_ERASE = icon("erase");

    private static final int W = 140;
    private static final int H = 196;
    private static final int PAD = 10;
    private static final int INNER = W - 2 * PAD;
    private static final int GAP = 4;
    private static final int SLOTS_Y = 36;
    private static final int SLOT_H = 22;
    private static final int STATUS_Y = 63;
    private static final int KEYS_Y = 76;
    private static final int KEY_W = 37;
    private static final int KEY_H = 22;
    private static final int LINK_Y = 182;

    private static final int GREEN = 0xFF34C759;
    private static final int RED = 0xFFFF6B6B;
    private static final int SOFT = 0xFFA0A4AB;

    private final BlockPos pos;
    private final String name;
    /** Menu staff : l'écran d'où l'on vient et le coffre (dans n'importe quelle dimension). Sinon null. */
    private final Screen parent;
    private final GlobalPos adminPos;

    private boolean setting;
    private String first = "";
    private String typed = "";
    /** null : rien ; TRUE : bon code ; FALSE : mauvais code. */
    private Boolean result;
    private String status = "";
    private boolean pending;
    private long openedAt;
    private long resultAt;
    private long sentAt;
    private final float[] hover = new float[12];
    private final long[] pressedAt = new long[12];
    private int left;
    private int top;

    private KeypadScreen(BlockPos pos, boolean set, Screen parent, GlobalPos adminPos) {
        super(Component.literal("Pavé numérique"));
        this.pos = pos;
        this.parent = parent;
        this.adminPos = adminPos;
        this.setting = set;
        var level = Minecraft.getInstance().level;
        this.name = level == null ? "Coffre-fort"
                : fr.pandoramc.content.Enigmes.est(level.getBlockState(pos).getBlock()) ? "Coffre énigme"   // le nom complet dépasse
                : level.getBlockState(pos).getBlock().asItem().getDefaultInstance().getHoverName().getString();
    }

    private static ResourceLocation icon(String name) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/gui/keypad/" + name + ".png");
    }

    /** Appelé quand le serveur demande d'ouvrir le pavé. */
    public static void open(BlockPos pos, boolean set) {
        Minecraft.getInstance().setScreen(new KeypadScreen(pos, set, null, null));
    }

    /** Menu staff : choisir un nouveau code pour ce coffre, puis revenir au menu. */
    public static void openAdmin(Screen parent, GlobalPos at) {
        Minecraft.getInstance().setScreen(new KeypadScreen(at.pos(), true, parent, at));
    }

    /** Réponse du serveur au code envoyé. */
    public static void result(BlockPos pos, boolean ok) {
        if (Minecraft.getInstance().screen instanceof KeypadScreen screen && screen.pos.equals(pos)) screen.onResult(ok);
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        if (openedAt == 0) openedAt = Util.getMillis();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // --- Saisie ---------------------------------------------------------------------

    private void digit(char c) {
        if (pending || Boolean.TRUE.equals(result)) return;
        if (result != null) clearResult();
        if (typed.length() < 4) typed += c;
    }

    private void erase() {
        if (pending || Boolean.TRUE.equals(result)) return;
        if (result != null) clearResult();
        else if (!typed.isEmpty()) typed = typed.substring(0, typed.length() - 1);
    }

    private void clearResult() {
        result = null;
        status = "";
        typed = "";
    }

    private void validate() {
        if (typed.length() != 4 || pending || result != null) return;
        if (setting && first.isEmpty()) {
            // Choix du code, étape 1 : on le retient puis on demande de le confirmer.
            first = typed;
            typed = "";
            return;
        }
        if (setting && !typed.equals(first)) {
            first = "";
            showResult(false, "Les deux codes sont différents");
            return;
        }
        pending = true;
        sentAt = Util.getMillis();
        if (adminPos != null) PacketDistributor.sendToServer(new SafeAdmin.ActionPayload(adminPos, SafeAdmin.SET_CODE, typed));
        else PacketDistributor.sendToServer(new Keypad.CodePayload(pos, setting, typed));
    }

    private void onResult(boolean ok) {
        pending = false;
        if (ok) showResult(true, setting ? "Code enregistré" : "Ouverture…");
        else showResult(false, setting ? "Impossible de changer le code" : "Code incorrect");
    }

    private void showResult(boolean ok, String text) {
        result = ok;
        status = text;
        resultAt = Util.getMillis();
        if (minecraft == null) return;
        if (minecraft.level != null && minecraft.level.getBlockEntity(pos) instanceof DigicodeBlockEntity) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(
                    ok ? Mobs.DIGICODE_REUSSITE.get() : Mobs.DIGICODE_ECHEC.get(), 1F, 0.7F));
        } else {
            minecraft.getSoundManager().play(ok ? SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1.6F)
                    : SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BASS, 0.7F));
        }
    }

    @Override
    public void onClose() {
        if (parent != null && minecraft != null) minecraft.setScreen(parent);
        else super.onClose();
    }

    private void press(int key) {
        pressedAt[key] = Util.getMillis();
        if (minecraft != null) minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.8F));
        if (key < 9) digit((char) ('1' + key));
        else if (key == 9) erase();
        else if (key == 10) digit('0');
        else validate();
    }

    @Override
    public void tick() {
        long now = Util.getMillis();
        if (Boolean.TRUE.equals(result) && now - resultAt > 700) onClose();
        if (pending && now - sentAt > 3000) pending = false;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int key = keyAt(mouseX, mouseY);
            if (key >= 0) {
                press(key);
                return true;
            }
            if (link() != null && overLink(mouseX, mouseY)) {
                if (minecraft != null) minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                onClose();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            press(9);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            press(11);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (c >= '0' && c <= '9') {
            press(c == '0' ? 10 : c - '1');
            return true;
        }
        return super.charTyped(c, modifiers);
    }

    // --- Mise en page ---------------------------------------------------------------

    private int keyX(int key) {
        return left + PAD + (INNER - (3 * KEY_W + 2 * GAP)) / 2 + (key % 3) * (KEY_W + GAP);
    }

    private int keyY(int key) {
        return top + KEYS_Y + (key / 3) * (KEY_H + GAP);
    }

    private int keyAt(double mouseX, double mouseY) {
        for (int key = 0; key < 12; key++) {
            int x = keyX(key);
            int y = keyY(key);
            if (mouseX >= x && mouseX < x + KEY_W && mouseY >= y && mouseY < y + KEY_H) return key;
        }
        return -1;
    }

    /** Lien du bas : « Annuler » pendant le choix du code (le joueur ne peut plus changer un code déjà choisi). */
    private String link() {
        return setting ? "Annuler" : null;
    }

    private boolean overLink(double mouseX, double mouseY) {
        String link = link();
        if (link == null) return false;
        int w = font.width(Ui.modern(link));
        int x = left + (W - w) / 2;
        int y = top + LINK_Y;
        return mouseX >= x - 4 && mouseX < x + w + 4 && mouseY >= y - 3 && mouseY < y + 10;
    }

    // --- Dessin ---------------------------------------------------------------------

    /** Pas de voile ni de flou : on voit le monde derrière, comme la boutique. */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {}

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        long now = Util.getMillis();
        float appear = Math.min(1F, (now - openedAt) / 160F);
        appear = 1F - (1F - appear) * (1F - appear);
        int shift = Math.round((1F - appear) * 6F);
        top = (height - H) / 2 + shift;
        int x0 = left;
        int y0 = top;

        Ui.smoothRound(g, x0 - 1, y0 - 1, W + 2, H + 2, 10, 0x30FFFFFF);
        Ui.smoothRound(g, x0, y0, W, H, 9, 0xB0121418);

        drawHeader(g, x0, y0);
        drawSlots(g, x0, y0, now);
        if (!status.isEmpty()) {
            Component text = Ui.modernBold(status);
            g.drawString(font, text, x0 + (W - font.width(text)) / 2, y0 + STATUS_Y,
                    Boolean.TRUE.equals(result) ? GREEN : RED, false);
        }
        drawKeys(g, mouseX, mouseY, now);

        String link = link();
        if (link != null) {
            Component text = Ui.modern(link);
            g.drawString(font, text, x0 + (W - font.width(text)) / 2, y0 + LINK_Y,
                    overLink(mouseX, mouseY) ? 0xFFFFFFFF : SOFT, false);
        }
    }

    private void drawHeader(GuiGraphics g, int x0, int y0) {
        Ui.smoothRound(g, x0 + PAD, y0 + 9, 18, 18, 5, 0x1CFFFFFF);
        Ui.icon(g, ICON_SAFE, x0 + PAD + 3, y0 + 12, 12);
        int tx = x0 + PAD + 24;
        if (setting) {
            g.drawString(font, Ui.modernTitle("Nouveau code"), tx, y0 + 9, Ui.TEXT, false);
            String step = first.isEmpty() ? "1/2 · Choisis 4 chiffres" : "2/2 · Confirme le code";
            g.drawString(font, Ui.modern(step), tx, y0 + 21, SOFT, false);
        } else {
            g.drawString(font, Ui.modernTitle(name), tx, y0 + 13, Ui.TEXT, false);
        }
        // Voyants comme sur la serrure du coffre : jaune (en attente), rouge (refusé), vert (ouvert).
        int lx = x0 + W - PAD - 18;
        int ly = y0 + 11;
        led(g, lx, ly, 0xF0C93A, result == null);
        led(g, lx + 7, ly, 0xE0463C, Boolean.FALSE.equals(result));
        led(g, lx + 14, ly, 0x46C86E, Boolean.TRUE.equals(result));
    }

    private static void led(GuiGraphics g, int x, int y, int rgb, boolean lit) {
        Ui.smoothRound(g, x, y, 4, 4, 2, Ui.alpha(rgb, lit ? 1F : 0.25F));
    }

    private void drawSlots(GuiGraphics g, int x0, int y0, long now) {
        int sw = (INNER - 3 * GAP) / 4;
        // Petite secousse quand le code est refusé.
        int shake = 0;
        if (Boolean.FALSE.equals(result) && now - resultAt < 350) {
            float t = (now - resultAt) / 350F;
            shake = Math.round((float) Math.sin(t * Math.PI * 6) * 3F * (1F - t));
        }
        for (int i = 0; i < 4; i++) {
            int x = x0 + PAD + i * (sw + GAP) + shake;
            int y = y0 + SLOTS_Y;
            int border = Boolean.TRUE.equals(result) ? GREEN : Boolean.FALSE.equals(result) ? RED
                    : i == typed.length() && !pending ? 0x8CFFFFFF : 0x24FFFFFF;
            Ui.smoothRound(g, x, y, sw, SLOT_H, 6, 0x12FFFFFF);
            g.fill(x + 5, y, x + sw - 5, y + 1, border);
            g.fill(x + 5, y + SLOT_H - 1, x + sw - 5, y + SLOT_H, border);
            g.fill(x, y + 5, x + 1, y + SLOT_H - 5, border);
            g.fill(x + sw - 1, y + 5, x + sw, y + SLOT_H - 5, border);
            if (i < typed.length()) Ui.smoothRound(g, x + sw / 2 - 2, y + SLOT_H / 2 - 2, 5, 5, 2, 0xFFFFFFFF);
        }
    }

    private void drawKeys(GuiGraphics g, int mouseX, int mouseY, long now) {
        int over = keyAt(mouseX, mouseY);
        boolean ready = typed.length() == 4 && result == null && !pending;
        for (int key = 0; key < 12; key++) {
            hover[key] += ((key == over ? 1F : 0F) - hover[key]) * 0.35F;
            float flash = Math.max(0F, 1F - (now - pressedAt[key]) / 140F);
            int x = keyX(key);
            int y = keyY(key);
            int color;
            if (key == 11) {
                color = ready ? (hover[key] > 0.5F ? 0xFF46D36A : GREEN) : 0x5934C759;
            } else {
                color = Ui.alpha(0xFFFFFF, 0.08F + 0.08F * hover[key] + 0.12F * flash);
            }
            Ui.smoothRound(g, x, y, KEY_W, KEY_H, 6, color);
            if (key == 9) {
                Ui.icon(g, ICON_ERASE, x + (KEY_W - 12) / 2, y + (KEY_H - 12) / 2, 12);
            } else if (key == 11) {
                Ui.icon(g, ICON_CHECK, x + (KEY_W - 12) / 2, y + (KEY_H - 12) / 2, 12);
            } else {
                Component label = Ui.modernTitle(String.valueOf(key == 10 ? 0 : key + 1));
                g.drawString(font, label, x + (KEY_W - font.width(label) + 1) / 2, y + 7, 0xFFFFFFFF, false);
            }
        }
    }
}
