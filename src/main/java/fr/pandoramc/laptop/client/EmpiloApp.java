package fr.pandoramc.laptop.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import org.lwjgl.glfw.GLFW;

import fr.pandoramc.laptop.client.LaptopScreen.Hit;
import fr.pandoramc.laptop.client.LaptopScreen.HitKind;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;

/**
 * « Empilo » : des blocs tombent, on complète des lignes pour les effacer (maquette Claude Design, planche JeuEmpilo).
 * Jeu original du PC : 7 pièces aux couleurs du PC, pièce fantôme, sac de 7, un niveau toutes les 10 lignes.
 */
final class EmpiloApp implements PcJeu {
    private static final int COLS = 10, ROWS = 18;
    private static final int[] PTS = {0, 100, 300, 500, 800};
    private static final String ORDER = "IOTSZJL";
    private static final int[] COLOR = {0xFF3D8BD9, 0xFFF2B33D, 0xFFE5484D, 0xFF2FB67C, 0xFFE8702A, 0xFF0F9FB0, 0xFFD9488F};
    private static final int[] SIZE = {4, 2, 3, 3, 3, 3, 3};
    private static final int[][][] SHAPE = {
            {{1, 0}, {1, 1}, {1, 2}, {1, 3}}, {{0, 0}, {0, 1}, {1, 0}, {1, 1}}, {{0, 1}, {1, 0}, {1, 1}, {1, 2}},
            {{0, 1}, {0, 2}, {1, 0}, {1, 1}}, {{0, 0}, {0, 1}, {1, 1}, {1, 2}}, {{0, 0}, {1, 0}, {1, 1}, {1, 2}},
            {{0, 2}, {1, 0}, {1, 1}, {1, 2}}};
    private static final int BOARD = 0xFF1B2433, FRAME = 0xFF2B3440, AMBER = 0xFFF2B33D;
    /** Meilleur score de la session de jeu. */
    private static int best;

    private enum St { READY, PLAY, PAUSE, OVER }

    private final LaptopScreen s;
    private int[][] grid = new int[ROWS][COLS];
    private final List<Integer> bag = new ArrayList<>();
    private int cur = -1, next = -1, r, c;
    private int[][] cells;
    private int score, lines;
    private St st = St.READY;
    private float acc, flashT;
    private List<Integer> flash;
    private long last;

    EmpiloApp(LaptopScreen s) {
        this.s = s;
    }

    private int level() {
        return lines / 10 + 1;
    }

    private int draw() {
        if (bag.isEmpty()) {
            for (int i = 0; i < 7; i++) bag.add(i);
            Collections.shuffle(bag);
        }
        return bag.remove(bag.size() - 1);
    }

    private boolean fits(int[][] sh, int rr, int cc) {
        for (int[] p : sh) {
            int y = rr + p[0], x = cc + p[1];
            if (x < 0 || x >= COLS || y >= ROWS) return false;
            if (y >= 0 && grid[y][x] != 0) return false;
        }
        return true;
    }

    private void spawn() {
        cur = next >= 0 ? next : draw();
        next = draw();
        cells = new int[4][];
        for (int i = 0; i < 4; i++) cells[i] = SHAPE[cur][i].clone();
        r = cur == 0 ? -1 : 0;
        c = cur == 1 ? 4 : 3;
        if (!fits(cells, r, c)) gameOver();
    }

    private void gameOver() {
        st = St.OVER;
        best = Math.max(best, score);
        cur = -1;
        sound(SoundEvents.NOTE_BLOCK_BASS.value(), 0.7F);
    }

    private void start() {
        if (st == St.PAUSE) {
            st = St.PLAY;
            return;
        }
        grid = new int[ROWS][COLS];
        bag.clear();
        next = -1;
        score = lines = 0;
        flash = null;
        acc = 0;
        st = St.PLAY;
        spawn();
    }

    private void act(String a) {
        if (a.equals("pause")) {
            if (st == St.PLAY) st = St.PAUSE;
            else start();
            return;
        }
        if (st != St.PLAY || flash != null || cur < 0) return;
        switch (a) {
            case "left", "right" -> {
                int d = a.equals("left") ? -1 : 1;
                if (fits(cells, r, c + d)) c += d;
            }
            case "rot" -> {
                if (cur == 1) return;
                int n = SIZE[cur];
                int[][] rot = new int[4][];
                for (int i = 0; i < 4; i++) rot[i] = new int[] {cells[i][1], n - 1 - cells[i][0]};
                for (int k : new int[] {0, -1, 1, -2, 2}) {
                    if (fits(rot, r, c + k)) {
                        cells = rot;
                        c += k;
                        break;
                    }
                }
            }
            case "down" -> {
                if (fits(cells, r + 1, c)) {
                    r++;
                    score++;
                    acc = 0;
                } else lock();
            }
            case "drop" -> {
                int n = 0;
                while (fits(cells, r + 1, c)) {
                    r++;
                    n++;
                }
                score += 2 * n;
                lock();
            }
            default -> { }
        }
    }

    private void lock() {
        boolean out = false;
        for (int[] p : cells) {
            int y = r + p[0], x = c + p[1];
            if (y < 0) out = true;
            else grid[y][x] = cur + 1;
        }
        cur = -1;
        if (out) {
            gameOver();
            return;
        }
        List<Integer> full = new ArrayList<>();
        for (int y = 0; y < ROWS; y++) {
            boolean f = true;
            for (int x = 0; x < COLS; x++) f &= grid[y][x] != 0;
            if (f) full.add(y);
        }
        if (full.isEmpty()) spawn();
        else {
            flash = full;
            flashT = 0.22F;
            sound(SoundEvents.NOTE_BLOCK_PLING.value(), 1.2F + 0.2F * full.size());
        }
    }

    private void tick(float dt) {
        if (st != St.PLAY) return;
        if (flash != null) {
            flashT -= dt;
            if (flashT > 0) return;
            int[][] g2 = new int[ROWS][];
            int k = ROWS - 1;
            for (int y = ROWS - 1; y >= 0; y--) if (!flash.contains(y)) g2[k--] = grid[y];
            while (k >= 0) g2[k--] = new int[COLS];
            grid = g2;
            score += PTS[flash.size()] * level();
            lines += flash.size();
            flash = null;
            spawn();
            return;
        }
        acc += dt;
        float spd = Math.max(0.09F, 0.7F - (level() - 1) * 0.06F);
        if (acc < spd) return;
        acc = 0;
        if (fits(cells, r + 1, c)) r++;
        else lock();
    }

    private static void sound(net.minecraft.sounds.SoundEvent e, float pitch) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(e, pitch, 0.5F));
    }

    @Override
    public boolean key(int k) {
        String a = switch (k) {
            case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_A, GLFW.GLFW_KEY_Q -> "left";
            case GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_D -> "right";
            case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_W, GLFW.GLFW_KEY_Z -> "rot";
            case GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_S -> "down";
            case GLFW.GLFW_KEY_SPACE -> "drop";
            case GLFW.GLFW_KEY_P -> "pause";
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> "go";
            default -> null;
        };
        if (a == null) return false;
        if (st != St.PLAY && (a.equals("go") || a.equals("drop") || a.equals("pause"))) start();
        else if (!a.equals("go")) act(a);
        return true;
    }

    @Override
    public boolean press(double mx, double my, Hit h) {
        return false;
    }

    private static void cell(GuiGraphics g, int x, int y, int sz, int color) {
        g.fill(x, y, x + sz, y + sz, color);
        g.fill(x, y, x + sz, y + 1, 0x59FFFFFF);
        g.fill(x, y + sz - 1, x + sz, y + sz, 0x33000000);
    }

    private static void ghost(GuiGraphics g, int x, int y, int sz) {
        g.fill(x, y, x + sz, y + sz, 0x0FFFFFFF);
        LaptopScreen.outline(g, x, y, sz, sz, 0x59FFFFFF);
    }

    @Override
    public void render(GuiGraphics g, int x, int y, int w, int h, long now) {
        float dt = last == 0 ? 0 : Math.min(0.05F, (now - last) / 1000F);
        last = now;
        tick(dt);
        int pad = 7;
        int sz = Math.max(5, Math.min((h - 2 * pad - 6) / ROWS, (w - 2 * pad) * 45 / 100 / COLS));
        int bw = sz * COLS, bh = sz * ROWS;
        int fx = x + pad, fy = y + pad;
        Ui.smoothRound(g, fx, fy, bw + 6, bh + 6, 5, FRAME);
        g.fill(fx + 3, fy + 3, fx + 3 + bw, fy + 3 + bh, BOARD);
        int ox = fx + 3, oy = fy + 3;
        // ombre de la pièce (où elle tombera)
        int gr = r;
        if (cur >= 0) while (fits(cells, gr + 1, c)) gr++;
        for (int yy = 0; yy < ROWS; yy++) {
            boolean fl = flash != null && flash.contains(yy);
            for (int xx = 0; xx < COLS; xx++) {
                int px = ox + xx * sz, py = oy + yy * sz;
                int v = grid[yy][xx];
                if (fl) g.fill(px + 1, py + 1, px + sz - 1, py + sz - 1, 0xFFFFFFFF);
                else if (v != 0) cell(g, px + 1, py + 1, sz - 2, COLOR[v - 1]);
                else g.fill(px + sz / 2, py + sz / 2, px + sz / 2 + 1, py + sz / 2 + 1, 0x14FFFFFF);
            }
        }
        if (cur >= 0) {
            for (int[] p : cells) if (gr + p[0] >= 0 && gr != r) ghost(g, ox + (c + p[1]) * sz + 1, oy + (gr + p[0]) * sz + 1, sz - 2);
            for (int[] p : cells) if (r + p[0] >= 0) cell(g, ox + (c + p[1]) * sz + 1, oy + (r + p[0]) * sz + 1, sz - 2, COLOR[cur]);
        }
        if (st != St.PLAY) overlay(g, ox, oy, bw, bh);

        // Panneau de droite.
        int px = fx + bw + 6 + 8, pw = x + w - pad - px, py = fy;
        if (pw < 60) return;
        int half = (pw - 4) / 2;
        Ui.smoothRound(g, px, py, 50, 44, 5, LaptopScreen.WHITE);
        s.text(g, "Suivant", px + 5, py + 4, LaptopScreen.MUTED_INK, 0, false);
        if (next >= 0) {
            int m = 6, nx = px + 25 - (SIZE[next] == 2 ? 2 : SIZE[next]) * m / 2, ny = py + 18 + (next == 0 ? -m / 2 : 0);
            for (int[] p : SHAPE[next]) cell(g, nx + p[1] * m, ny + p[0] * m, m - 1, COLOR[next]);
        }
        int sx = px + 54, sw = (x + w - pad - sx - 4) / 2;
        stat(g, sx, py, sw, "Score", fmt(score));
        stat(g, sx + sw + 4, py, sw, "Lignes", fmt(lines));
        stat(g, px, py + 48, half, "Niveau", String.valueOf(level()));
        stat(g, px + half + 4, py + 48, half, "Meilleur", fmt(Math.max(best, score)));
        // Commandes à l'écran.
        int cy = py + 48 + 24 + 6, ch = Math.min(bh + 6 - (cy - py), 92);
        if (ch < 70) return;
        Ui.smoothRound(g, px, cy, pw, ch, 5, LaptopScreen.BAR_BG);
        int kw = 26, kh = 20, gap = 3, cx = px + pw / 2;
        int ky = cy + (ch - (3 * kh + 2 * gap)) / 2;
        key(g, cx - kw / 2, ky, kw, kh, "jeu_tourner", null, "rot");
        key(g, cx - kw / 2 - gap - kw, ky + kh + gap, kw, kh, "jeu_gauche", null, "left");
        key(g, cx - kw / 2, ky + kh + gap, kw, kh, "jeu_bas", null, "down");
        key(g, cx + kw / 2 + gap, ky + kh + gap, kw, kh, "jeu_droite", null, "right");
        int lw = (3 * kw + 2 * gap - gap) / 2;
        key(g, cx - kw / 2 - gap - kw, ky + 2 * (kh + gap), lw, kh, null, "Lâcher", "drop");
        key(g, cx - kw / 2 - gap - kw + lw + gap, ky + 2 * (kh + gap), lw, kh, null, st == St.PAUSE ? "Reprendre" : "Pause", "pause");
        int ty = cy + ch + 5;
        for (FormattedCharSequence l : s.wrap("Flèches pour jouer, Espace pour lâcher, P pour la pause.", pw, 0)) {
            if (ty + 8 > y + h - 8) break;
            g.drawString(s.font(), l, px + pw / 2 - s.font().width(l) / 2, ty, LaptopScreen.MUTED_INK, false);
            ty += 9;
        }
    }

    private static String fmt(int n) {
        return String.format(Locale.FRANCE, "%,d", n).replace(' ', ' ').replace(' ', ' ');
    }

    private void stat(GuiGraphics g, int x, int y, int w, String label, String value) {
        Ui.smoothRound(g, x, y, w, 20 + 0, 5, LaptopScreen.WHITE);
        s.text(g, label, x + 5, y + 3, LaptopScreen.MUTED_INK, 0, false);
        s.text(g, s.fit(value, w - 10, 2), x + 5, y + 11, LaptopScreen.INK, 2, false);
    }

    private void key(GuiGraphics g, int x, int y, int w, int h, String icon, String label, String action) {
        boolean hov = s.over(x, y, w, h);
        Ui.smoothRound(g, x, y, w, h, 4, hov ? LaptopScreen.brighten(LaptopScreen.INK) : LaptopScreen.INK);
        if (icon != null) LaptopScreen.icon(g, icon, x + w / 2 - 5, y + h / 2 - 5, 10);
        else s.textC(g, label, x + w / 2, y + (h - 7) / 2, LaptopScreen.WHITE, 1, false);
        s.hit(x, y, w, h, HitKind.CLICK, () -> {
            if (action.equals("pause") && (st == St.READY || st == St.OVER)) start();
            else act(action);
        });
    }

    private void overlay(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xC70F141E);
        String titre = st == St.OVER ? "Partie terminée" : st == St.PAUSE ? "Pause" : "Empilo";
        String sous = st == St.OVER ? "Score : " + fmt(score) + ". Les blocs ont touché le haut."
                : st == St.PAUSE ? "La partie t’attend." : "Complète des lignes pour les faire disparaître.";
        String bouton = st == St.OVER ? "Rejouer" : st == St.PAUSE ? "Reprendre" : "Jouer";
        List<FormattedCharSequence> ls = s.wrap(sous, w - 12, 0);
        int total = 26 + 14 + ls.size() * 9 + 6 + 20;
        int ty = y + (h - total) / 2;
        LaptopScreen.icon(g, "empilo", x + w / 2 - 11, ty, 22);
        s.textC(g, titre, x + w / 2, ty + 27, LaptopScreen.WHITE, 2, false);
        int ly = ty + 40;
        for (FormattedCharSequence l : ls) {
            g.drawString(s.font(), l, x + w / 2 - s.font().width(l) / 2, ly, 0xFFCFD8E3, false);
            ly += 9;
        }
        int bw = Math.max(54, s.width(bouton, 1) + 20);
        s.button(g, x + w / 2 - bw / 2, ly + 6, bw, 20, bouton, AMBER, BOARD, this::start);
    }
}
