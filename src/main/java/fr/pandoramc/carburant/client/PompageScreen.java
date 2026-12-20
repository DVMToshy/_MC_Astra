package fr.pandoramc.carburant.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.mojang.math.Axis;

import fr.pandoramc.carburant.Pompage;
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
 * Mini-jeu pour remplir un jerrican vide.
 * Pompe à main (draisine) : maintenir le clic et tourner la souris en rond autour de la pompe pour tourner
 * la manivelle (8 tours = 20 L). Trop vite = la pompe se désamorce. De temps en temps le tuyau se plie :
 * taper la lettre affichée avant la fin du compte à rebours.
 * Vanne (cuve du dépôt) : ouvrir le volant (3 tours en rond), puis cliquer pour refermer quand le jerrican
 * est plein (bande verte) ; trop tard = ça déborde.
 * 3 erreurs ou 45 s = raté. Échap = abandon.
 */
public class PompageScreen extends Screen {
    private static final int LIVES = 3;
    private static final float LIMIT = 45f, TURNS_FULL = 8f, TOO_FAST = 2.6f, BAND = 0.9f;
    private static final char[] KEYS = {'E', 'R', 'F', 'C', 'V', 'X', 'T', 'G'};

    private final BlockPos pos;
    private final int mode, liters, max;
    private final Random random = new Random();
    private long last = System.nanoTime();
    private float elapsed, endTimer = -1f, flash, shake;
    private int flashColor, errors;
    private boolean holding, sent, endOk;
    private String hint;
    private int hintColor = 0xFFE6E8EB;

    /** Remplissage du jerrican (0 à 1). */
    private float fill;
    /** Manivelle / volant : angle affiché, angle précédent de la souris, tours faits, vitesse lissée (tours/s). */
    private float crank, lastMouseAngle = Float.NaN, turns, speed, creak;
    /** Pli du tuyau : lettre à taper, temps restant ; prochain pli dans... */
    private char kink;
    private float kinkLeft, nextKink;
    /** Vanne : 0 = ouvrir le volant, 1 = remplir. */
    private int step;
    private float flow, glug;

    private final List<float[]> drops = new ArrayList<>();

    public static void open(Pompage.Start start) {
        Minecraft.getInstance().setScreen(new PompageScreen(start.pos(), start.mode(), start.liters(), start.max()));
    }

    private PompageScreen(BlockPos pos, int mode, int liters, int max) {
        super(Component.literal(mode == Pompage.POMPE ? "Pompe à main" : "Vanne de la cuve"));
        this.pos = pos;
        this.mode = mode;
        this.liters = liters;
        this.max = max;
        this.nextKink = 3.5f + random.nextFloat() * 2f;
        this.hint = mode == Pompage.POMPE
                ? "Maintiens le clic et tourne la souris en rond : la manivelle pompe le gazole."
                : "Maintiens le clic et tourne la souris en rond pour ouvrir la vanne.";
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

    // ---- géométrie : centre de la pompe / du volant ----

    private int wheelX() {
        return width / 2 - 60;
    }

    private int wheelY() {
        return height / 2 + 4;
    }

    // ---- entrées ----

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (endTimer >= 0) return true;
        if (mode == Pompage.VANNE && step == 1) {
            // Refermer la vanne.
            if (fill >= BAND) {
                good("Plein ! Vanne fermée.");
                end(true);
            } else {
                error("Fermée trop tôt : le jerrican n'est pas plein.");
                sound(SoundEvents.IRON_TRAPDOOR_CLOSE, 1.2f, 0.5f);
            }
            return true;
        }
        holding = true;
        lastMouseAngle = Float.NaN;
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        holding = false;
        return true;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (kinkLeft <= 0 || endTimer >= 0) return super.charTyped(c, modifiers);
        if (!Character.isLetter(c)) return true;
        if (Character.toUpperCase(c) == kink) {
            kinkLeft = 0;
            nextKink = 3.5f + random.nextFloat() * 2.5f;
            good("Tuyau redressé !");
            sound(SoundEvents.STONE_BUTTON_CLICK_ON, 1.4f, 0.6f);
        } else {
            kinkLeft = 0;
            nextKink = 3f + random.nextFloat() * 2f;
            error("Mauvaise lettre : le tuyau fuit !");
            fill = Math.max(0, fill - 0.08f);
        }
        return true;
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
            tick(dt, mouseX, mouseY);
            if (errors >= LIVES || elapsed >= LIMIT) end(false);
        } else {
            endTimer += dt;
            if (endTimer > 1.3f) finish(endOk);
        }
        for (float[] d : drops) { d[1] += d[3] * dt; d[3] += 260 * dt; d[4] += dt; }
        drops.removeIf(d -> d[4] > d[5]);

        int cx = width / 2 + (int) ((random.nextFloat() - 0.5f) * shake * 6), cy = height / 2 + 10;
        Ui.smoothRound(g, 0, 0, width, height, 0, 0x90000000);
        int pw = Math.min(340, width - 40), ph = 170;
        Ui.smoothRound(g, cx - pw / 2 - 4, cy - ph / 2 - 4, pw + 8, ph + 8, 12, mode == Pompage.POMPE ? 0xFF7A3A10 : 0xFF8E8B82);
        Ui.smoothRound(g, cx - pw / 2, cy - ph / 2, pw, ph, 10, 0xFF1C1E22);
        if (mode == Pompage.POMPE) drawPump(g); else drawValve(g);
        drawCan(g, width / 2 + 70, height / 2 - 52);
        g.pose().pushPose();
        g.pose().translate(0, 0, 800);
        for (float[] d : drops) g.fill((int) d[0] - 1, (int) d[1] - 2, (int) d[0] + 1, (int) d[1] + 2, 0xFFB57A12);
        if (flash > 0) g.fill(0, 0, width, height, Ui.alpha(flashColor, 0.2f * flash));
        g.pose().popPose();
        drawHud(g);
    }

    private void tick(float dt, int mouseX, int mouseY) {
        // Manivelle / volant : on suit l'angle de la souris autour du centre tant que le clic est maintenu.
        float delta = 0;
        boolean turning = holding && (mode == Pompage.POMPE || step == 0) && kinkLeft <= 0;
        if (turning) {
            float a = (float) Math.atan2(mouseY - wheelY(), mouseX - wheelX());
            float r = Mth.sqrt((mouseX - wheelX()) * (mouseX - wheelX()) + (mouseY - wheelY()) * (mouseY - wheelY()));
            if (!Float.isNaN(lastMouseAngle) && r > 12) {
                delta = Mth.wrapDegrees((float) Math.toDegrees(a - lastMouseAngle)) / 360f;
                delta = Math.abs(delta) > 0.25f ? 0 : delta;   // saut (souris passée au centre)
            }
            lastMouseAngle = r > 12 ? a : Float.NaN;
        }
        float d = Math.abs(delta);
        speed += ((dt > 0 ? d / dt : 0) - speed) * Math.min(1f, dt * 4f);
        crank += delta * 360f;
        turns += d;
        if (d > 0) {
            creak -= d;
            if (creak <= 0) { sound(mode == Pompage.POMPE ? SoundEvents.CHAIN_STEP : SoundEvents.IRON_TRAPDOOR_OPEN, 0.7f + random.nextFloat() * 0.3f, 0.35f); creak = 0.25f; }
        }

        if (mode == Pompage.POMPE) {
            if (speed > TOO_FAST) {
                speed = 0;
                holding = false;
                fill = Math.max(0, fill - 0.12f);
                error("Trop vite : la pompe se désamorce !");
                return;
            }
            fill = Math.min(1f, fill + d / TURNS_FULL);
            if (d > 0 && random.nextFloat() < 0.5f) drops.add(new float[] {width / 2f + 78, height / 2f - 60, 0, 30, 0, 0.35f});
            // Pli du tuyau.
            if (kinkLeft > 0) {
                kinkLeft -= dt;
                if (kinkLeft <= 0) {
                    nextKink = 3f + random.nextFloat() * 2f;
                    fill = Math.max(0, fill - 0.08f);
                    error("Trop lent : le tuyau a lâché !");
                }
            } else if (fill > 0.05f && fill < 0.95f) {
                nextKink -= dt;
                if (nextKink <= 0) {
                    kink = KEYS[random.nextInt(KEYS.length)];
                    kinkLeft = 1.6f;
                    holding = false;
                    sound(SoundEvents.ITEM_BREAK, 0.6f, 0.4f);
                    say("Le tuyau se plie ! Tape " + kink + " !", 0xFFFFC266);
                }
            }
            if (fill >= 1f) {
                good("Jerrican plein !");
                end(true);
            }
        } else if (step == 0) {
            flow = Math.min(1f, turns / 3f);
            if (turns >= 3f) {
                step = 1;
                holding = false;
                sound(SoundEvents.BUCKET_FILL, 0.8f, 0.6f);
                say("Ça coule ! Clique pour refermer la vanne quand le jerrican est dans le vert.", 0xFFE6E8EB);
            }
        } else {
            // La vanne grande ouverte : le débit varie un peu.
            float rate = 0.16f + 0.07f * Mth.sin(elapsed * 2.3f) + 0.03f * Mth.sin(elapsed * 7.1f);
            fill += rate * dt;
            glug -= dt;
            if (glug <= 0) { sound(SoundEvents.BUCKET_EMPTY, 1.2f + fill * 0.6f, 0.25f); glug = 0.3f; }
            if (random.nextFloat() < 0.6f) drops.add(new float[] {width / 2f + 78, height / 2f - 60, 0, 40, 0, 0.3f});
            if (fill > 1.04f) {
                fill = 0.62f;
                error("Ça déborde ! Du gazole partout.");
            }
        }
    }

    // ---- dessins ----

    /** Pompe rotative rouge vue de face + manivelle qui suit les tours. */
    private void drawPump(GuiGraphics g) {
        int x = wheelX(), y = wheelY();
        // tube d'aspiration vers le bas, sortie vers le jerrican
        g.fill(x - 4, y + 20, x + 4, y + 70, 0xFFA1A6AA);
        g.fill(x + 24, y - 8, x + 120, y - 2, 0xFF151515);
        g.fill(x + 116, y - 8, x + 122, y - 54, 0xFF151515);
        Ui.smoothRound(g, x - 30, y - 30, 60, 60, 30, 0xFF3A1410);
        Ui.smoothRound(g, x - 26, y - 26, 52, 52, 26, 0xFF8B3727);
        Ui.smoothRound(g, x - 18, y - 18, 36, 36, 18, 0xFF782C20);
        for (int k = 0; k < 6; k++) {
            double a = k * Math.PI / 3;
            int bx = x + (int) (Math.cos(a) * 21), by = y + (int) (Math.sin(a) * 21);
            g.fill(bx - 2, by - 2, bx + 2, by + 2, 0xFF1E1F22);
        }
        drawArm(g, x, y, 34, true);
    }

    /** Volant rouge de la vanne + bec. */
    private void drawValve(GuiGraphics g) {
        int x = wheelX(), y = wheelY();
        Ui.smoothRound(g, x - 60, y - 70, 120, 30, 8, 0xFFBAB7AD);          // bout de la cuve
        g.drawString(font, Ui.modernBold("GAZOLE"), x - font.width(Ui.modernBold("GAZOLE")) / 2, y - 60, 0xFF2A2622, false);
        g.fill(x - 6, y - 40, x + 6, y + 20, 0xFF40454C);
        g.fill(x + 6, y + 6, x + 126, y + 14, 0xFF40454C);                  // tuyau vers le bec
        g.fill(x + 118, y + 14, x + 128, y - 50, 0xFF40454C);
        Ui.smoothRound(g, x - 12, y - 12, 24, 24, 4, 0xFF283A29);
        // volant : couronne + rayons qui tournent
        for (int k = 0; k < 36; k++) {
            double a = k * Math.PI / 18;
            int px = x + (int) (Math.cos(a) * 30), py = y + (int) (Math.sin(a) * 30);
            g.fill(px - 3, py - 3, px + 3, py + 3, 0xFFB52D20);
        }
        for (int k = 0; k < 3; k++) {
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            g.pose().mulPose(Axis.ZP.rotationDegrees(crank + k * 120));
            g.fill(0, -2, 30, 2, 0xFF992219);
            g.pose().popPose();
        }
        Ui.smoothRound(g, x - 5, y - 5, 10, 10, 5, 0xFF8A8E93);
        // ouverture de la vanne (étape 1)
        if (step == 0) {
            int bw = 120, bx = x - bw / 2, by = y + 46;
            Ui.smoothRound(g, bx - 2, by - 2, bw + 4, 10, 4, 0xFF4A4D52);
            Ui.smoothRound(g, bx, by, Math.max(4, (int) (bw * flow)), 6, 3, 0xFFFFC266);
            Component t = Ui.modern("Ouverture " + (int) (flow * 100) + " %");
            g.drawString(font, t, x - font.width(t) / 2, by + 10, 0xFFB0B4B9, false);
        }
    }

    private void drawArm(GuiGraphics g, int x, int y, int len, boolean handle) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(crank - 90));
        g.fill(-3, -3, len, 3, 0xFF6F757B);
        if (handle) Ui.smoothRound(g, len - 6, -7, 14, 14, 4, 0xFF624026);
        g.pose().popPose();
        Ui.smoothRound(g, x - 5, y - 5, 10, 10, 5, 0xFFA0A6AC);
    }

    /** Jerrican qui se remplit, avec la bande verte (vanne). */
    private void drawCan(GuiGraphics g, int x, int y) {
        int w = 56, h = 84;
        Ui.smoothRound(g, x + 4, y - 10, 30, 12, 4, 0xFF5A1C15);           // poignées
        Ui.smoothRound(g, x - 3, y - 3, w + 6, h + 6, 6, 0xFF3F1410);
        Ui.smoothRound(g, x, y, w, h, 4, 0xFF0E0F11);
        int lvl = (int) (Math.min(1f, fill) * (h - 4));
        g.fillGradient(x + 2, y + h - 2 - lvl, x + w - 2, y + h - 2, 0xFFE8B23A, 0xFF8A5A10);
        if (mode == Pompage.VANNE) {
            int b0 = y + h - 2 - (int) ((h - 4) * 1.0f), b1 = y + h - 2 - (int) ((h - 4) * BAND);
            g.fill(x - 8, b0, x, b1, 0xFF3FAE4A);
        }
        // X embouti
        for (int i = 0; i < 40; i++) {
            int px = x + 8 + i, py1 = y + 10 + (int) (i * 1.6f), py2 = y + h - 10 - (int) (i * 1.6f);
            if (py1 < y + h - 8) g.fill(px, py1, px + 1, py1 + 1, 0x55FFFFFF);
            if (py2 > y + 8) g.fill(px, py2, px + 1, py2 + 1, 0x55FFFFFF);
        }
        Component t = Ui.modernBold((int) (Math.min(1f, fill) * Pompage.JERRICAN) + " / " + Pompage.JERRICAN + " L");
        g.drawString(font, t, x + w / 2 - font.width(t) / 2, y + h + 8, 0xFFFFFFFF, false);
        if (kinkLeft > 0) {
            int kx = x - 40, ky = y - 30;
            float left = kinkLeft / 1.6f;
            int n = 24, on = (int) Math.ceil(n * left);
            for (int k = 0; k < n; k++) {
                double a = -Math.PI / 2 + k * 2 * Math.PI / n;
                int px = kx + (int) (Math.cos(a) * 19), py = ky + (int) (Math.sin(a) * 19);
                g.fill(px - 1, py - 1, px + 2, py + 2, k < on ? 0xFFFFC266 : 0x30FFFFFF);
            }
            Ui.smoothRound(g, kx - 12, ky - 12, 24, 23, 5, 0xFFECE8DC);
            Component k = Ui.modernBold(String.valueOf(kink));
            g.drawString(font, k, kx - font.width(k) / 2, ky - 4, 0xFF16181C, false);
        }
    }

    private void drawHud(GuiGraphics g) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 950);
        int x = width / 2;
        Ui.smoothRound(g, x - 180, 6, 360, 46, 10, 0xB0101216);
        Component t = Ui.modernBold(mode == Pompage.POMPE ? "Vidange de la draisine · pompe à main" : "Cuve du dépôt · vanne");
        g.drawString(font, t, x - font.width(t) / 2, 12, 0xFFFFFFFF, false);
        Component h = Ui.modern(hint);
        g.drawString(font, h, x - font.width(h) / 2, 25, hintColor, false);
        int bw = 220, bx = x - bw / 2;
        float left = Math.max(0f, 1f - elapsed / LIMIT);
        Ui.smoothRound(g, bx, 40, bw, 5, 2, 0x40FFFFFF);
        if (left > 0f) Ui.smoothRound(g, bx, 40, Math.max(4, (int) (bw * left)), 5, 2, left < 0.25f ? 0xFFFF6B5E : 0xFFE6E8EB);
        int yy = height - 22;
        Ui.smoothRound(g, x - 90, yy - 8, 180, 22, 8, 0xB0101216);
        g.drawString(font, Ui.modern("Réserve " + liters + " / " + max + " L"), x - 84, yy - 1, 0xFFB0B4B9, false);
        for (int i = 0; i < LIVES; i++) Ui.smoothRound(g, x + 26 + i * 18, yy - 2, 10, 10, 5, i < LIVES - errors ? 0xFFFFC266 : 0x40FFFFFF);
        if (mode == Pompage.POMPE && endTimer < 0) {
            int sw = 120, sx = x - 60 - sw / 2, sy = height / 2 + 60;
            float s = Math.min(1f, speed / TOO_FAST);
            Ui.smoothRound(g, sx, sy, sw, 6, 3, 0x40FFFFFF);
            Ui.smoothRound(g, sx, sy, Math.max(4, (int) (sw * s)), 6, 3, s > 0.8f ? 0xFFFF6B5E : s > 0.55f ? 0xFFFFC266 : 0xFF7BD389);
            Component c = Ui.modern("Cadence");
            g.drawString(font, c, sx + sw / 2 - font.width(c) / 2, sy + 9, 0xFFB0B4B9, false);
        }
        if (endTimer >= 0) {
            Component e = Ui.modernBig(endOk ? "Jerrican rempli !" : "Raté...");
            g.drawString(font, e, x - font.width(e) / 2, height / 2 - 110, endOk ? 0xFF7BD389 : 0xFFFF6B5E, true);
        }
        g.pose().popPose();
    }

    private void end(boolean ok) {
        if (endTimer >= 0) return;
        endTimer = 0f;
        endOk = ok;
        holding = false;
        sound(ok ? SoundEvents.PLAYER_LEVELUP : SoundEvents.ANVIL_LAND, ok ? 1.4f : 0.8f, 0.5f);
    }

    private void finish(boolean ok) {
        if (sent) return;
        sent = true;
        PacketDistributor.sendToServer(new Pompage.Result(pos, ok));
        onClose();
    }

    @Override
    public void removed() {
        if (!sent) {
            sent = true;
            PacketDistributor.sendToServer(new Pompage.Result(pos, endTimer >= 0 && endOk));
        }
        super.removed();
    }
}
