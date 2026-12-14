package fr.pandoramc.station.client;

import java.util.Random;

import fr.pandoramc.station.StationRecipe;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

/**
 * Mini-jeux (QTE) joués à la station avant de lancer une recette.
 * <ul>
 *   <li><b>Frappe</b> (forge, métal) : arrêter le curseur dans la zone, 3 fois ;</li>
 *   <li><b>Séquence</b> (assemblage, cuisine) : taper les flèches dans l'ordre, à temps ;</li>
 *   <li><b>Équilibre</b> (alchimie, distillation) : garder la jauge dans une zone qui bouge.</li>
 * </ul>
 */
abstract class Qte {
    static final int W = 190;
    static final int H = 78;
    private static final int SPACE = 32;

    enum State { RUNNING, SUCCESS, FAIL }

    final Random random = new Random();
    final long start = Util.getMillis();
    State state = State.RUNNING;
    /** Retour visuel bref (vert = réussi, rouge = raté). */
    long flashAt = 0;
    boolean flashGood = false;

    static Qte create(int type) {
        return switch (type) {
            case StationRecipe.QTE_SEQUENCE -> new Sequence();
            case StationRecipe.QTE_BALANCE -> new Balance();
            default -> new Strike();
        };
    }

    abstract String title();

    abstract String hint();

    /** Dessine le jeu dans la zone W × H. */
    abstract void draw(GuiGraphics g, Font font, int x, int y, long now);

    void press(int key) {}

    void release(int key) {}

    void click(int button) {}

    void unclick(int button) {}

    long elapsed(long now) {
        return now - start;
    }

    void flash(boolean good) {
        flashAt = Util.getMillis();
        flashGood = good;
        sound(good ? SoundEvents.NOTE_BLOCK_PLING.value() : SoundEvents.NOTE_BLOCK_BASS.value(), good ? 1.6F : 0.7F);
    }

    static void sound(SoundEvent event, float pitch) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(event, pitch));
    }

    /** Cadre commun : fond, titre, consigne, liseré coloré au moment d'un retour. */
    final void render(GuiGraphics g, Font font, int x, int y) {
        long now = Util.getMillis();
        g.fill(x, y, x + W, y + H, 0xF0141518);
        float flash = Math.max(0F, 1F - (now - flashAt) / 300F);
        Ui.outline(g, x, y, W, H, flash > 0 ? Ui.alpha(flashGood ? Ui.GOOD : Ui.BAD, 0.3F + 0.7F * flash) : 0x40FFFFFF);
        g.drawString(font, title(), x + 8, y + 7, Ui.TEXT, false);
        g.drawString(font, hint(), x + W - 8 - font.width(hint()), y + 7, Ui.MUTED, false);
        g.fill(x + 8, y + 18, x + W - 8, y + 19, 0x20FFFFFF);
        if (state == State.RUNNING) draw(g, font, x, y, now);
    }

    static boolean isSpace(int key) {
        return key == SPACE;
    }

    /** Petits points de score : {@code done} pleins sur {@code total}. */
    static void dots(GuiGraphics g, int x, int y, int done, int total, int color) {
        for (int i = 0; i < total; i++) {
            int dx = x + i * 9;
            g.fill(dx, y, dx + 6, y + 6, i < done ? color : 0x30FFFFFF);
        }
    }

    // --- Frappe ---------------------------------------------------------------------------

    /** Un curseur fait des allers-retours ; il faut frapper quand il est dans la zone claire. */
    static final class Strike extends Qte {
        private static final int TRACK = W - 24;
        private static final int HITS = 3;
        private static final int MISSES = 2;
        private static final long LIMIT = 15000;
        private int hits = 0;
        private int misses = 0;
        private float phase = 0;
        private long last = start;
        private int zone;
        private final int zoneW = 26;

        Strike() {
            newZone();
        }

        private void newZone() {
            zone = 10 + random.nextInt(TRACK - zoneW - 20);
        }

        @Override
        String title() {
            return "Frappe";
        }

        @Override
        String hint() {
            return "Espace ou clic";
        }

        private int cursor() {
            float t = phase % 2F;
            return Math.round((t < 1F ? t : 2F - t) * (TRACK - 2));
        }

        @Override
        void draw(GuiGraphics g, Font font, int x, int y, long now) {
            float speed = 0.0011F * (1F + hits * 0.35F);
            phase += (now - last) * speed;
            last = now;
            if (elapsed(now) > LIMIT) {
                state = State.FAIL;
                return;
            }
            int tx = x + 12;
            int ty = y + 34;
            g.fill(tx, ty, tx + TRACK, ty + 10, 0x30FFFFFF);
            g.fill(tx + zone, ty, tx + zone + zoneW, ty + 10, 0x90FFFFFF);
            int c = tx + cursor();
            g.fill(c, ty - 4, c + 2, ty + 14, 0xFFFFFFFF);
            dots(g, tx, y + 58, hits, HITS, Ui.GOOD);
            dots(g, tx + TRACK - 15, y + 58, misses, MISSES, Ui.BAD);
            g.drawString(font, "réussites", tx + 30, y + 57, Ui.MUTED, false);
        }

        private void strike() {
            int c = cursor();
            if (c + 2 >= zone && c <= zone + zoneW) {
                hits++;
                flash(true);
                if (hits >= HITS) state = State.SUCCESS;
                else newZone();
            } else {
                misses++;
                flash(false);
                if (misses >= MISSES) state = State.FAIL;
            }
        }

        @Override
        void press(int key) {
            if (isSpace(key)) strike();
        }

        @Override
        void click(int button) {
            if (button == 0) strike();
        }
    }

    // --- Séquence -------------------------------------------------------------------------

    /** Des flèches à taper dans l'ordre avant la fin du temps (flèches, ZQSD ou WASD). */
    static final class Sequence extends Qte {
        private static final String[] ARROWS = {"↑", "→", "↓", "←"};
        private static final int LENGTH = 6;
        private static final long LIMIT = 7000;
        private final int[] keys = new int[LENGTH];
        private int done = 0;
        private int errors = 0;

        Sequence() {
            for (int i = 0; i < LENGTH; i++) keys[i] = random.nextInt(4);
        }

        @Override
        String title() {
            return "Séquence";
        }

        @Override
        String hint() {
            return "Flèches ou ZQSD";
        }

        private static int direction(int key) {
            return switch (key) {
                case 265, 87, 90 -> 0; // haut, W, Z
                case 262, 68 -> 1;     // droite, D
                case 264, 83 -> 2;     // bas, S
                case 263, 65, 81 -> 3; // gauche, A, Q
                default -> -1;
            };
        }

        @Override
        void draw(GuiGraphics g, Font font, int x, int y, long now) {
            long left = LIMIT - elapsed(now);
            if (left <= 0) {
                state = State.FAIL;
                return;
            }
            int box = 22;
            int gap = 6;
            int bx = x + (W - (LENGTH * box + (LENGTH - 1) * gap)) / 2;
            int by = y + 28;
            for (int i = 0; i < LENGTH; i++) {
                int px = bx + i * (box + gap);
                boolean current = i == done;
                int lift = current ? (int) Math.round(Math.sin(now / 120.0) * 1.5) : 0;
                int bg = i < done ? Ui.alpha(Ui.GOOD, 0.45F) : current ? 0x50FFFFFF : 0x22FFFFFF;
                g.fill(px, by + lift, px + box, by + box + lift, bg);
                if (current) Ui.outline(g, px, by + lift, box, box, 0xC0FFFFFF);
                g.drawCenteredString(font, ARROWS[keys[i]], px + box / 2, by + 7 + lift, i < done ? 0xFFFFFFFF : Ui.TEXT);
            }
            int barW = W - 24;
            g.fill(x + 12, y + 60, x + 12 + barW, y + 62, 0x25FFFFFF);
            g.fill(x + 12, y + 60, x + 12 + (int) (barW * left / LIMIT), y + 62, left < 2000 ? Ui.BAD : 0xC0FFFFFF);
            dots(g, x + W - 12 - 15, y + 66, errors, 2, Ui.BAD);
        }

        @Override
        void press(int key) {
            int dir = direction(key);
            if (dir < 0) return;
            if (dir == keys[done]) {
                done++;
                sound(SoundEvents.NOTE_BLOCK_HAT.value(), 1.0F + done * 0.1F);
                if (done >= LENGTH) {
                    flash(true);
                    state = State.SUCCESS;
                }
            } else {
                errors++;
                flash(false);
                if (errors >= 2) state = State.FAIL;
            }
        }
    }

    // --- Équilibre ------------------------------------------------------------------------

    /** Maintenir Espace (ou le clic) fait monter la jauge ; il faut rester dans la zone qui bouge. */
    static final class Balance extends Qte {
        private static final int TRACK = W - 24;
        private static final long NEEDED = 3500;
        private static final long LIMIT = 12000;
        private boolean holding = false;
        private float position = 0.2F;
        private float speed = 0F;
        private long inside = 0;
        private long last = start;
        private final float seed = random.nextFloat() * 10F;

        @Override
        String title() {
            return "Équilibre";
        }

        @Override
        String hint() {
            return "Maintiens Espace";
        }

        private float zoneCenter(long now) {
            double t = (now - start) / 1000.0 + seed;
            return (float) (0.5 + 0.28 * Math.sin(t * 0.9) * Math.cos(t * 0.37));
        }

        @Override
        void draw(GuiGraphics g, Font font, int x, int y, long now) {
            float dt = Math.min(0.05F, (now - last) / 1000F);
            last = now;
            speed += (holding ? 1.9F : -1.6F) * dt;
            speed *= 0.97F;
            position += speed * dt;
            if (position < 0F || position > 1F) {
                position = Math.clamp(position, 0F, 1F);
                speed = 0F;
            }
            float center = zoneCenter(now);
            float half = 0.11F;
            boolean in = Math.abs(position - center) <= half;
            if (in) inside += (long) (dt * 1000F);
            if (inside >= NEEDED) {
                flash(true);
                state = State.SUCCESS;
                return;
            }
            if (elapsed(now) > LIMIT) {
                state = State.FAIL;
                return;
            }

            int tx = x + 12;
            int ty = y + 32;
            g.fill(tx, ty, tx + TRACK, ty + 12, 0x30FFFFFF);
            int zx = tx + Math.round((center - half) * TRACK);
            g.fill(zx, ty, zx + Math.round(half * 2 * TRACK), ty + 12, in ? Ui.alpha(Ui.GOOD, 0.55F) : 0x70FFFFFF);
            int px = tx + Math.round(position * (TRACK - 3));
            g.fill(px, ty - 3, px + 3, ty + 15, 0xFFFFFFFF);

            g.drawString(font, "Stabilité", tx, y + 53, Ui.MUTED, false);
            int barX = tx + 50;
            int barW = TRACK - 50;
            g.fill(barX, y + 56, barX + barW, y + 58, 0x25FFFFFF);
            g.fill(barX, y + 56, barX + (int) (barW * Math.min(1F, inside / (float) NEEDED)), y + 58, Ui.GOOD);
            long left = LIMIT - elapsed(now);
            g.fill(tx, y + 66, tx + (int) (TRACK * left / LIMIT), y + 67, 0x40FFFFFF);
        }

        @Override
        void press(int key) {
            if (isSpace(key)) holding = true;
        }

        @Override
        void release(int key) {
            if (isSpace(key)) holding = false;
        }

        @Override
        void click(int button) {
            if (button == 0) holding = true;
        }

        @Override
        void unclick(int button) {
            if (button == 0) holding = false;
        }
    }
}
