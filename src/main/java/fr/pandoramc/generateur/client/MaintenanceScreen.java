package fr.pandoramc.generateur.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import fr.pandoramc.generateur.Carburant;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Maintenance du générateur (avant la panne), trois QTE courts :
 * 1. Vidange : maintenir le clic pour verser l'huile neuve, lâcher quand le niveau est dans la bande verte.
 * 2. Filtre : taper dans l'ordre les 5 lettres des vis du filtre, chacune avant que son anneau se vide.
 * 3. Courroie : un curseur va et vient, cliquer quand il est dans la zone verte (3 fois, la zone rétrécit).
 * 3 erreurs ou 60 s = raté (l'usure monte un peu). Réussi = usure remise à zéro. Échap = abandon.
 */
public class MaintenanceScreen extends Screen {
    private static final int VIDANGE = 0, FILTRE = 1, COURROIE = 2, LIVES = 3;
    private static final float LIMIT = 60f;
    private static final char[] KEYS = {'E', 'R', 'F', 'C', 'V', 'X', 'T', 'G'};

    private final BlockPos pos;
    private final int usureStart;
    private final Random random = new Random();
    private long last = System.nanoTime();
    private float elapsed, phaseTimer = -1f, endTimer = -1f, flash, shake;
    private int flashColor, phase, errors;
    private boolean holding, sent, endOk;
    private String hint = "Maintiens le clic pour verser l'huile, lâche dans la zone verte.";
    private int hintColor = 0xFFE6E8EB;

    // 1. vidange
    private float oil, band = 0.72f, glug;
    // 2. filtre
    private final char[] seq = new char[5];
    private int seqAt;
    private float keyLeft = 1.8f;
    private final boolean[] seqOk = new boolean[5];
    // 3. courroie
    private float cursor, dir = 1, speed = 0.9f, zone = 0.5f;
    private int hits;
    private static final float[] ZONE_W = {0.11f, 0.08f, 0.06f};

    private final List<float[]> sparks = new ArrayList<>();

    public static void open(Carburant.MaintStart start) {
        Minecraft.getInstance().setScreen(new MaintenanceScreen(start.pos(), start.usure()));
    }

    private MaintenanceScreen(BlockPos pos, int usure) {
        super(Component.literal("Maintenance du générateur"));
        this.pos = pos;
        this.usureStart = usure;
        for (int i = 0; i < seq.length; i++) seq[i] = KEYS[random.nextInt(KEYS.length)];
        band = 0.62f + random.nextFloat() * 0.2f;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void say(String text, int color) {
        hint = text;
        hintColor = color;
    }

    private static void sound(SoundEvent e, float pitch, float vol) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(e, pitch, vol));
    }

    private void error(String text) {
        errors++;
        shake = 1f;
        flash = 1f;
        flashColor = 0xFF3A2E;
        sound(SoundEvents.ANVIL_LAND, 1.6f, 0.25f);
        int left = LIVES - errors;
        say(text + " (" + left + " essai" + (left > 1 ? "s" : "") + " restant" + (left > 1 ? "s" : "") + ")", 0xFFFF6B5E);
    }

    private void good(String text) {
        flash = 1f;
        flashColor = 0x7BD389;
        say(text, 0xFF7BD389);
    }

    private void nextPhase() {
        phaseTimer = 0f;
        sound(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.0f, 0.5f);
    }

    private void startPhase() {
        if (phase == FILTRE) {
            keyLeft = 1.8f;
            say("Dévisse le filtre : tape les lettres dans l'ordre, vite !", 0xFFE6E8EB);
        } else if (phase == COURROIE) {
            zone = 0.25f + random.nextFloat() * 0.5f;
            say("Retends la courroie : clique quand le curseur est dans le vert (3 fois).", 0xFFE6E8EB);
        }
    }

    // ---- entrées ----

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (endTimer >= 0 || phaseTimer >= 0) return true;
        if (phase == VIDANGE) holding = true;
        else if (phase == COURROIE) {
            float w = ZONE_W[Math.min(hits, 2)];
            if (Math.abs(cursor - zone) <= w) {
                hits++;
                sound(SoundEvents.CHAIN_PLACE, 0.8f + hits * 0.2f, 0.7f);
                if (hits >= 3) {
                    good("Courroie retendue !");
                    end(true);
                } else {
                    good("Bien ! Encore " + (3 - hits) + ".");
                    zone = 0.2f + random.nextFloat() * 0.6f;
                    speed += 0.25f;
                }
            } else {
                error("Raté : la courroie glisse.");
            }
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (phase != VIDANGE || !holding || endTimer >= 0 || phaseTimer >= 0) {
            holding = false;
            return true;
        }
        holding = false;
        if (Math.abs(oil - band) <= 0.06f) {
            good("Niveau parfait !");
            sound(SoundEvents.BUCKET_FILL, 1.2f, 0.6f);
            nextPhase();
        } else if (oil < band) {
            say("Pas assez : continue à verser.", 0xFFFFC266);
        }
        return true;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (phase != FILTRE || endTimer >= 0 || phaseTimer >= 0 || seqAt >= seq.length) return super.charTyped(c, modifiers);
        if (!Character.isLetter(c)) return true;
        if (Character.toUpperCase(c) == seq[seqAt]) {
            seqOk[seqAt] = true;
            sound(SoundEvents.STONE_BUTTON_CLICK_ON, 1.4f + seqAt * 0.1f, 0.6f);
            advanceKey();
        } else {
            error("Mauvaise lettre !");
            advanceKey();
        }
        return true;
    }

    private void advanceKey() {
        seqAt++;
        keyLeft = Math.max(1.0f, 1.8f - seqAt * 0.15f);
        if (seqAt >= seq.length && errors < LIVES) {
            good("Filtre changé !");
            nextPhase();
        }
    }

    // ---- boucle ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        long now = System.nanoTime();
        float dt = Math.min(0.1f, (now - last) / 1e9f);
        last = now;
        flash = Math.max(0f, flash - dt * 2.5f);
        shake = Math.max(0f, shake - dt * 3f);
        if (endTimer < 0) {
            elapsed += dt;
            if (phaseTimer >= 0) {
                phaseTimer += dt;
                if (phaseTimer > 0.7f) { phaseTimer = -1f; phase++; startPhase(); }
            } else tick(dt);
            if (errors >= LIVES || elapsed >= LIMIT) end(false);
        } else {
            endTimer += dt;
            if (endTimer > 1.3f) finish(endOk);
        }
        for (float[] s : sparks) { s[0] += s[2] * dt; s[1] += s[3] * dt; s[3] += 300 * dt; s[4] += dt; }
        sparks.removeIf(s -> s[4] > s[5]);

        int cx = width / 2 + (int) ((random.nextFloat() - 0.5f) * shake * 6), cy = height / 2 + 10;
        Ui.smoothRound(g, 0, 0, width, height, 0, 0x90000000);
        int pw = Math.min(320, width - 40), ph = 150;
        Ui.smoothRound(g, cx - pw / 2 - 4, cy - ph / 2 - 4, pw + 8, ph + 8, 12, 0xFF8C6810);
        Ui.smoothRound(g, cx - pw / 2, cy - ph / 2, pw, ph, 10, 0xFF1C1E22);
        switch (Math.min(phase, 2)) {
            case VIDANGE -> drawOil(g, cx, cy);
            case FILTRE -> drawFilter(g, cx, cy, pw);
            default -> drawBelt(g, cx, cy, pw);
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, 800);
        for (float[] s : sparks) g.fill((int) s[0] - 1, (int) s[1] - 1, (int) s[0] + 1, (int) s[1] + 1, s[4] < s[5] / 2 ? 0xFFFFFFFF : 0xFFFFC266);
        if (flash > 0) g.fill(0, 0, width, height, Ui.alpha(flashColor, 0.2f * flash));
        g.pose().popPose();
        drawHud(g);
    }

    private void tick(float dt) {
        switch (phase) {
            case VIDANGE -> {
                if (holding) {
                    oil += (0.28f + 0.1f * Mth.sin(elapsed * 9f)) * dt;
                    glug -= dt;
                    if (glug <= 0) { sound(SoundEvents.BUCKET_EMPTY, 1.4f + oil * 0.6f, 0.25f); glug = 0.25f; }
                    if (oil > 1f) {
                        oil = 0.35f;
                        holding = false;
                        error("Trop d'huile : ça déborde !");
                    }
                }
            }
            case FILTRE -> {
                if (seqAt < seq.length) {
                    keyLeft -= dt;
                    if (keyLeft <= 0) {
                        error("Trop lent !");
                        advanceKey();
                    }
                }
            }
            default -> {
                cursor += dir * speed * dt;
                if (cursor > 1) { cursor = 1; dir = -1; }
                if (cursor < 0) { cursor = 0; dir = 1; }
            }
        }
    }

    // ---- dessins ----

    private void drawOil(GuiGraphics g, int cx, int cy) {
        // Bidon d'huile qui se penche + jauge du moteur.
        int bx = cx - 90, by = cy - 30;
        g.pose().pushPose();
        g.pose().translate(bx + 20, by + 30, 0);
        g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(holding ? 35 : 0));
        Ui.smoothRound(g, -18, -26, 36, 52, 6, 0xFF2F6FD0);
        Ui.smoothRound(g, -14, -10, 28, 20, 4, 0xFFE6E2D6);
        g.drawString(font, Ui.modernBold("HUILE"), -font.width(Ui.modernBold("HUILE")) / 2, -4, 0xFF1C1E22, false);
        g.fill(8, -34, 16, -26, 0xFFF2C14B);
        g.pose().popPose();
        if (holding) for (int k = 0; k < 6; k++) g.fill(bx + 52, by - 2 + k * 9, bx + 55, by + 4 + k * 9, 0xFFD9A41E);
        // jauge verticale
        int gx = cx + 30, gy = cy - 50, gh = 100, gw = 34;
        Ui.smoothRound(g, gx - 3, gy - 3, gw + 6, gh + 6, 6, 0xFF4A4D52);
        Ui.smoothRound(g, gx, gy, gw, gh, 4, 0xFF0E0F11);
        int b0 = gy + gh - (int) ((band + 0.06f) * gh), b1 = gy + gh - (int) ((band - 0.06f) * gh);
        g.fill(gx + 1, b0, gx + gw - 1, b1, 0x553FAE4A);
        g.fill(gx - 6, b0, gx, b0 + 1, 0xFF3FAE4A);
        g.fill(gx - 6, b1, gx, b1 + 1, 0xFF3FAE4A);
        int lvl = (int) (Math.min(1f, oil) * (gh - 4));
        g.fillGradient(gx + 2, gy + gh - 2 - lvl, gx + gw - 2, gy + gh - 2, 0xFFE8B23A, 0xFFB57A12);
        g.drawString(font, Ui.modern("MAX"), gx + gw + 6, gy + 2, 0xFFB0B4B9, false);
        g.drawString(font, Ui.modern("MIN"), gx + gw + 6, gy + gh - 10, 0xFFB0B4B9, false);
    }

    private void drawFilter(GuiGraphics g, int cx, int cy, int pw) {
        // Filtre rond au centre, 5 vis = 5 touches.
        Ui.smoothRound(g, cx - 34, cy - 50, 68, 68, 34, 0xFF4A4D52);
        Ui.smoothRound(g, cx - 28, cy - 44, 56, 56, 28, 0xFFC0261C);
        g.drawString(font, Ui.modernBold("FILTRE"), cx - font.width(Ui.modernBold("FILTRE")) / 2, cy - 20, 0xFFFFFFFF, false);
        int gap = 40, x0 = cx - gap * 2;
        for (int i = 0; i < seq.length; i++) {
            int kx = x0 + i * gap, ky = cy + 38;
            boolean current = i == seqAt;
            int base = i < seqAt ? (seqOk[i] ? 0xFF3FAE4A : 0xFFB3261E) : current ? 0xFFECE8DC : 0xFF6F757B;
            if (current) {
                float left = Math.max(0f, keyLeft / Math.max(1.0f, 1.8f - i * 0.15f));
                int n = 24, on = (int) Math.ceil(n * left);
                for (int k = 0; k < n; k++) {
                    double a = -Math.PI / 2 + k * 2 * Math.PI / n;
                    int px = kx + (int) (Math.cos(a) * 19), py = ky + (int) (Math.sin(a) * 19);
                    g.fill(px - 1, py - 1, px + 2, py + 2, k < on ? 0xFFFFC266 : 0x30FFFFFF);
                }
            }
            Ui.smoothRound(g, kx - 12, ky - 12, 24, 25, 5, 0xFF2A2C30);
            Ui.smoothRound(g, kx - 12, ky - 12, 24, 23, 5, base);
            Component k = Ui.modernBold(String.valueOf(seq[i]));
            g.drawString(font, k, kx - font.width(k) / 2, ky - 4, i < seqAt ? 0xFFFFFFFF : 0xFF16181C, false);
        }
    }

    private void drawBelt(GuiGraphics g, int cx, int cy, int pw) {
        // Deux poulies + courroie, puis la barre de tension.
        Ui.smoothRound(g, cx - 80, cy - 56, 40, 40, 20, 0xFF6F757B);
        Ui.smoothRound(g, cx + 40, cy - 50, 30, 30, 15, 0xFF6F757B);
        int sag = (int) (8 * (1 - hits / 3f));
        g.fill(cx - 60, cy - 57, cx + 55, cy - 54 + sag / 2, 0xFF151515);
        g.fill(cx - 60, cy - 18 + sag, cx + 55, cy - 15 + sag, 0xFF151515);
        int bw = pw - 60, bx = cx - bw / 2, by = cy + 20;
        Ui.smoothRound(g, bx - 3, by - 3, bw + 6, 20, 6, 0xFF4A4D52);
        Ui.smoothRound(g, bx, by, bw, 14, 4, 0xFF0E0F11);
        float w = ZONE_W[Math.min(hits, 2)];
        int z0 = bx + (int) ((zone - w) * bw), z1 = bx + (int) ((zone + w) * bw);
        g.fill(Math.max(bx, z0), by + 1, Math.min(bx + bw, z1), by + 13, 0xFF3FAE4A);
        int cxp = bx + (int) (cursor * bw);
        g.fill(cxp - 2, by - 5, cxp + 2, by + 19, 0xFFFFFFFF);
        for (int i = 0; i < 3; i++) {
            Ui.smoothRound(g, cx - 22 + i * 16, by + 26, 12, 12, 6, 0xFF101216);
            Ui.smoothRound(g, cx - 20 + i * 16, by + 28, 8, 8, 4, i < hits ? 0xFF7BD389 : 0xFF2A2C30);
        }
    }

    private void drawHud(GuiGraphics g) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 950);
        int x = width / 2;
        Ui.smoothRound(g, x - 170, 6, 340, 46, 10, 0xB0101216);
        String[] steps = {"1/3  Vidange", "2/3  Filtre", "3/3  Courroie"};
        Component t = Ui.modernBold("Maintenance · " + steps[Math.min(2, phase)]);
        g.drawString(font, t, x - font.width(t) / 2, 12, 0xFFFFFFFF, false);
        Component h = Ui.modern(hint);
        g.drawString(font, h, x - font.width(h) / 2, 25, hintColor, false);
        int bw = 220, bx = x - bw / 2;
        float left = Math.max(0f, 1f - elapsed / LIMIT);
        Ui.smoothRound(g, bx, 40, bw, 5, 2, 0x40FFFFFF);
        if (left > 0f) Ui.smoothRound(g, bx, 40, Math.max(4, (int) (bw * left)), 5, 2, left < 0.25f ? 0xFFFF6B5E : 0xFFE6E8EB);
        int yy = height - 22;
        Ui.smoothRound(g, x - 80, yy - 8, 160, 22, 8, 0xB0101216);
        g.drawString(font, Ui.modern("Usure " + usureStart + " %"), x - 74, yy - 1, 0xFFB0B4B9, false);
        for (int i = 0; i < LIVES; i++) Ui.smoothRound(g, x + 14 + i * 18, yy - 2, 10, 10, 5, i < LIVES - errors ? 0xFFFFC266 : 0x40FFFFFF);
        if (endTimer >= 0) {
            Component e = Ui.modernBig(endOk ? "Maintenance faite !" : "Raté...");
            g.drawString(font, e, x - font.width(e) / 2, height / 2 - 100, endOk ? 0xFF7BD389 : 0xFFFF6B5E, true);
        }
        g.pose().popPose();
    }

    private void end(boolean ok) {
        if (endTimer >= 0) return;
        endTimer = 0f;
        endOk = ok;
        sound(ok ? SoundEvents.PLAYER_LEVELUP : SoundEvents.ANVIL_LAND, ok ? 1.4f : 0.8f, 0.5f);
        if (ok) for (int i = 0; i < 30; i++) {
            float a = random.nextFloat() * Mth.TWO_PI, v = 60 + random.nextFloat() * 120;
            sparks.add(new float[] {width / 2f, height / 2f, Mth.cos(a) * v, Mth.sin(a) * v - 60, 0, 0.6f});
        }
    }

    private void finish(boolean ok) {
        if (sent) return;
        sent = true;
        PacketDistributor.sendToServer(new Carburant.MaintResult(pos, ok));
        onClose();
    }

    @Override
    public void removed() {
        if (!sent) {
            sent = true;
            PacketDistributor.sendToServer(new Carburant.MaintResult(pos, endTimer >= 0 && endOk));
        }
        super.removed();
    }
}
