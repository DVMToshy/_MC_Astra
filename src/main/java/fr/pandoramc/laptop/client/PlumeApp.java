package fr.pandoramc.laptop.client;

import java.util.ArrayList;
import java.util.List;

import org.lwjgl.glfw.GLFW;

import com.mojang.math.Axis;

import fr.pandoramc.laptop.client.LaptopScreen.Hit;
import fr.pandoramc.laptop.client.LaptopScreen.HitKind;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

/**
 * « Plume » : un petit oiseau bat des ailes pour passer entre des colonnes de pierre (maquette Claude Design, planche
 * JeuPlume). Le jeu tourne dans un terrain logique de 492×394 (celui de la maquette), mis à l'échelle de la fenêtre.
 */
final class PlumeApp implements PcJeu {
    private static final float PW = 492, PH = 394, SOL = 40, BX = 120, BR = 12, CW = 64, GAP = 118, ESP = 220, VIT = 150,
            GRAV = 1500, BAT = -430;
    private static final int SKY = 0xFFBFE6F5, SAND = 0xFFD8C39A, SAND_D = 0xFFCBB388, SAND_L = 0xFFE3D1AB, CAP = 0xFFB89A6A,
            GRASS = 0xFF8FBF5A, GRASS_D = 0xFF7FB04C, GRASS_TOP = 0xFF6A9A3C, NAVY = 0xFF16324A, TEAL = 0xFF2F9FC4;
    private static int best;

    private enum St { READY, PLAY, OVER }

    private static final class Col {
        float x, gap;
        boolean passed;
    }

    private final LaptopScreen s;
    private St st = St.READY;
    private float y = PH / 2 - 30, vy, t, sol, c1 = 300, c2 = 60, wing, deadT;
    private int score;
    private boolean record;
    private final List<Col> cols = new ArrayList<>();
    private long last;
    /** Terrain à l'écran (coordonnées virtuelles), pour les clics. */
    private int fx, fy, fw, fh;

    PlumeApp(LaptopScreen s) {
        this.s = s;
    }

    private static float gap() {
        return 70 + (float) Math.random() * (PH - SOL - 140 - GAP) + GAP / 2;
    }

    private void reset() {
        st = St.READY;
        y = PH / 2 - 30;
        vy = 0;
        cols.clear();
        score = 0;
        record = false;
        deadT = 0;
    }

    private void flap() {
        if (st == St.OVER) {
            if (deadT > 0.5F) reset();
            return;
        }
        if (st == St.READY) {
            st = St.PLAY;
            Col k = new Col();
            k.x = PW + 40;
            k.gap = gap();
            cols.add(k);
        }
        vy = BAT;
        wing = -40;
        sound(SoundEvents.WOOL_STEP, 1.8F, 0.35F);
    }

    private static void sound(SoundEvent e, float pitch, float vol) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(e, pitch, vol));
    }

    private void scenery(float dt) {
        sol = (sol + VIT * dt) % 24;
        c1 = (c1 - 12 * dt + 600) % 600 - 100 + 100;
        c2 = (c2 - 7 * dt + 600) % 600;
    }

    private void tick(float dt) {
        t += dt;
        if (st == St.READY) {
            y = PH / 2 - 30 + Mth.sin(t * 3) * 8;
            wing = Mth.sin(t * 14) * 28;
            scenery(dt);
            return;
        }
        if (st == St.OVER) {
            deadT += dt;
            if (y + BR < PH - SOL) {
                vy = Math.min(700, vy + GRAV * dt);
                y = Math.min(PH - SOL - BR, y + vy * dt);
            }
            return;
        }
        wing = Math.min(25, wing + 220 * dt);
        vy = Math.min(620, vy + GRAV * dt);
        y += vy * dt;
        if (y < BR) {
            y = BR;
            vy = 0;
        }
        scenery(dt);
        for (Col k : cols) {
            k.x -= VIT * dt;
            if (!k.passed && k.x + CW < BX - BR) {
                k.passed = true;
                score++;
                sound(SoundEvents.NOTE_BLOCK_PLING.value(), 2F, 0.4F);
            }
        }
        cols.removeIf(k -> k.x < -CW - 4);
        Col lastCol = cols.isEmpty() ? null : cols.get(cols.size() - 1);
        if (lastCol == null || lastCol.x < PW - ESP) {
            Col k = new Col();
            k.x = (lastCol == null ? PW : lastCol.x) + ESP;
            k.gap = gap();
            cols.add(k);
        }
        float r = BR - 2;
        boolean hit = y + r >= PH - SOL;
        for (Col k : cols)
            if (BX + r > k.x && BX - r < k.x + CW && (y - r < k.gap - GAP / 2 || y + r > k.gap + GAP / 2)) hit = true;
        if (hit) {
            st = St.OVER;
            deadT = 0;
            vy = Math.max(vy, 120);
            record = score > best && score > 0;
            best = Math.max(best, score);
            sound(SoundEvents.NOTE_BLOCK_BASS.value(), 0.7F, 0.6F);
        }
    }

    @Override
    public boolean key(int k) {
        if (k == GLFW.GLFW_KEY_SPACE || k == GLFW.GLFW_KEY_UP || k == GLFW.GLFW_KEY_W || k == GLFW.GLFW_KEY_Z
                || k == GLFW.GLFW_KEY_ENTER || k == GLFW.GLFW_KEY_KP_ENTER) {
            flap();
            return true;
        }
        return false;
    }

    @Override
    public boolean press(double mx, double my, Hit h) {
        if (h != null && h.kind() == HitKind.CLICK) return false;
        if (mx >= fx && mx < fx + fw && my >= fy && my < fy + fh) {
            flap();
            return true;
        }
        return false;
    }

    @Override
    public void render(GuiGraphics g, int x, int y0, int w, int h, long now) {
        float dt = last == 0 ? 0 : Math.min(0.05F, (now - last) / 1000F);
        last = now;
        tick(dt);
        int pad = 7;
        float k = Math.min((w - 2 * pad) / PW, (h - 2 * pad - 4) / PH);
        fw = Math.round(PW * k);
        fh = Math.round(PH * k);
        fx = x + (w - fw) / 2;
        fy = y0 + pad;
        s.clipBegin(g, fx, fy, fx + fw, fy + fh);
        g.pose().pushPose();
        g.pose().translate(fx, fy, 0);
        g.pose().scale(k, k, 1);
        g.fill(0, 0, (int) PW, (int) PH, SKY);
        Ui.smoothRound(g, Math.round(c1 - 100), 40, 90, 26, 13, 0xE6FFFFFF);
        Ui.smoothRound(g, Math.round(c2 - 100 + 250) % 600 - 100, 96, 60, 18, 9, 0xBFFFFFFF);
        LaptopScreen.image(g, LaptopScreen.tex("plume_collines"), 0, (int) (PH - SOL - 120), (int) PW, 120, 492, 120, 1F);
        for (Col c : cols) column(g, Math.round(c.x), Math.round(c.gap - GAP / 2), Math.round(c.gap + GAP / 2));
        // sol qui défile
        int gy = (int) (PH - SOL);
        g.fill(0, gy, (int) PW, (int) PH, GRASS);
        for (int sx = -Math.round(sol); sx < PW; sx += 24) g.fill(sx, gy + 4, sx + 12, (int) PH, GRASS_D);
        g.fill(0, gy, (int) PW, gy + 4, GRASS_TOP);
        // l'oiseau
        g.pose().pushPose();
        g.pose().translate(BX, this.y, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(Mth.clamp(vy / 9F, -25, 70)));
        String frame = wing < -8 ? "plume_oiseau_haut" : "plume_oiseau_bas";
        LaptopScreen.image(g, LaptopScreen.tex(frame), -22, -19, 44, 38, 88, 76, 1F);
        g.pose().popPose();
        g.pose().popPose();
        s.clipEnd(g);
        // score : chiffres blancs sur une pastille sombre (lisible sur le ciel comme sur un nuage)
        if (st != St.READY || score > 0) {
            String sc = String.valueOf(score);
            int tw = s.width(sc, 2), bw = tw * 2 + 14;
            Ui.smoothRound(g, Math.round(fx + fw / 2F - bw / 2F), fy + 5, bw, 22, 8, 0xB316324A);
            g.pose().pushPose();
            g.pose().translate(fx + fw / 2F, fy + 9, 0);
            g.pose().scale(2F, 2F, 1);
            s.text(g, sc, -tw / 2, 0, LaptopScreen.WHITE, 2, false);
            g.pose().popPose();
        }
        if (st == St.READY) intro(g);
        if (st == St.OVER && (deadT > 0.45F || this.y + BR >= PH - SOL - 1)) over(g);
    }

    private static void column(GuiGraphics g, int x, int top, int bot) {
        int end = (int) (PH - SOL);
        body(g, x + 6, 0, top);
        body(g, x + 6, bot + 16, end);
        cap(g, x, top - 16);
        cap(g, x, bot);
    }

    private static void body(GuiGraphics g, int x, int y0, int y1) {
        if (y1 <= y0) return;
        g.fill(x, y0, x + 52, y1, SAND);
        for (int k = 0; k < 52; k += 25) {
            g.fill(x + k + 10, y0, Math.min(x + 52, x + k + 13), y1, SAND_D);
            g.fill(x + k + 13, y0, Math.min(x + 52, x + k + 22), y1, SAND_L);
            if (k + 22 < 52) g.fill(x + k + 22, y0, Math.min(x + 52, x + k + 25), y1, SAND_D);
        }
    }

    private static void cap(GuiGraphics g, int x, int y) {
        Ui.smoothRound(g, x, y, 64, 16, 4, CAP);
        g.fill(x + 2, y + 1, x + 62, y + 4, 0x59FFFFFF);
        g.fill(x + 2, y + 13, x + 62, y + 15, 0x26000000);
    }

    private void intro(GuiGraphics g) {
        int px = fx + Math.round(fw * 0.28F), pw = fx + fw - Math.round(fw * 0.05F) - px;
        List<FormattedCharSequence> ls = s.wrap("Clique ou appuie sur Espace pour battre des ailes. Passe entre les colonnes sans les toucher.", pw - 14, 0);
        int ph = 22 + ls.size() * 9 + 6, py = fy + fh / 2 - ph / 2 + 10;
        Ui.smoothRound(g, px, py, pw, ph, 7, 0xD116324A);
        s.text(g, "Plume", px + 7, py + 6, LaptopScreen.WHITE, 2, false);
        int ly = py + 20;
        for (FormattedCharSequence l : ls) {
            g.drawString(s.font(), l, px + 7, ly, 0xFFDBE9F2, false);
            ly += 9;
        }
    }

    private void over(GuiGraphics g) {
        int pw = Math.min(fw - 30, 160), ph = record ? 100 : 88, px = fx + (fw - pw) / 2, py = fy + (fh - ph) / 2;
        g.pose().pushPose();
        g.pose().translate(0, 0, 10);
        Ui.smoothRound(g, px - 1, py + 2, pw + 2, ph + 2, 9, 0x40000000);
        Ui.smoothRound(g, px, py, pw, ph, 8, LaptopScreen.PAPER);
        s.textC(g, "Partie terminée", px + pw / 2, py + 8, LaptopScreen.INK, 2, false);
        int cy = py + 22;
        if (record) {
            int rw = s.width("Nouveau record", 1) + 12;
            Ui.smoothRound(g, px + pw / 2 - rw / 2, cy, rw, 11, 5, 0xFFFFF1CC);
            s.textC(g, "Nouveau record", px + pw / 2, cy + 2, 0xFF7A5200, 1, false);
            cy += 14;
        }
        int bw = (pw - 20) / 2;
        box(g, px + 8, cy, bw, "Score", score);
        box(g, px + 12 + bw, cy, bw, "Meilleur", best);
        s.button(g, px + pw / 2 - 32, py + ph - 26, 64, 20, "Rejouer", TEAL, LaptopScreen.WHITE, this::reset);
        g.pose().popPose();
    }

    private void box(GuiGraphics g, int x, int y, int w, String label, int v) {
        Ui.smoothRound(g, x, y, w, 26, 5, LaptopScreen.WHITE);
        s.text(g, label, x + 5, y + 3, LaptopScreen.MUTED_INK, 0, false);
        s.text(g, String.valueOf(v), x + 5, y + 13, LaptopScreen.INK, 2, false);
    }
}
