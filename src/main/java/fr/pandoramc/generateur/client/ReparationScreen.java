package fr.pandoramc.generateur.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.generateur.GeneratorBlock;
import fr.pandoramc.generateur.Modele;
import fr.pandoramc.generateur.Reparation;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Mini-jeu de réparation du groupe électrogène, face au vrai pupitre de commande :
 * 1. dévisser les 4 vis du capot (cliquer sur une vis et tourner la souris dans le sens inverse des aiguilles d'une montre) ;
 * 2. rebrancher les 4 fils sur le bornier (glisser chaque fil sur la borne de sa couleur) ;
 * 3. relancer le moteur : maintenir le clic, lâcher quand l'aiguille est dans la zone verte, 3 fois de suite
 *    (la zone verte rétrécit et change de place à chaque fois : le moteur tousse, puis repart).
 * Pendant les étapes 1 et 2, un court-circuit peut surgir : une lettre s'affiche, il faut taper vite cette touche.
 * 3 erreurs (mauvais fil, moteur qui cale, court-circuit raté) ou 85 s écoulées = raté. Échap = abandon.
 */
public class ReparationScreen extends Screen {
    private static final ResourceLocation TOURNEVIS = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "tournevis");
    /** Pupitre (pixels du modèle) : x 12.8..22.6, y 16..25, face avant en z = 3. */
    private static final float X0 = 12.8f, X1 = 22.6f, Y0 = 16f, Y1 = 25f;
    private static final float[][] SCREWS = {{13.35f, 24.45f}, {22.05f, 24.45f}, {13.35f, 16.55f}, {22.05f, 16.55f}};
    private static final float TURNS = 2f;            // tours pour sortir une vis
    private static final float LIMIT = 85f;
    private static final int LIVES = 3;

    private static final int VIS = 0, FILS = 1, DEMARRAGE = 2;
    /** Fils : marron (phase), noir (phase), bleu (neutre), vert-jaune (terre). */
    private static final int[] WIRE = {0xFF7A4A2A, 0xFF26262A, 0xFF2F6FD0, 0xFF3FAE4A};
    private static final String[] WIRE_NAME = {"L1", "L2", "N", "PE"};

    private final BlockPos pos;
    private final Random random = new Random();
    private final ItemStack tool;
    private final GeneratorBlock bloc;
    private BlockState view = Blocks.AIR.defaultBlockState();

    private long last = System.nanoTime();
    private float elapsed;
    private int phase = VIS, errors;
    private boolean holding, sent, shock;
    private String hint = "Clique sur une vis et tourne la souris (sens inverse des aiguilles d'une montre).";
    private int hintColor = 0xFFE6E8EB;
    private float endTimer = -1f, phaseTimer = -1f, shake;
    private boolean endOk;

    // Vue : pixels de l'écran par bloc, centre du pupitre à l'écran
    private float scale, cx, cy;

    // Vis : tours faits (0..TURNS), sorties ou non, vis qu'on tourne, dernier angle de la souris autour d'elle
    private final float[] turned = new float[4];
    private final float[][] fall = new float[4][];      // {x, y, vy, rotation} une fois sortie
    private int active = -1;
    private double lastAngle = Double.NaN;
    private float squeak;

    // Fils : ordre des bornes (mélangé), fil branché sur chaque borne, fil tenu
    private final List<Integer> terminals = new ArrayList<>(List.of(0, 1, 2, 3));
    private final boolean[] plugged = new boolean[4];
    private int dragged = -1;

    // Démarrage : régime (0..1), zone verte (centre, demi-largeur), temps depuis le dernier "teuf", lancers réussis
    private float rpm, zone = 0.72f, chug;
    private static final float[] ZONE_W = {0.085f, 0.065f, 0.048f};
    private int cranks;
    private float flash;
    private int flashColor;

    // Court-circuit (QTE) : touche à taper, temps restant, durée, position à l'écran, délai avant le prochain
    private static final char[] QTE_KEYS = {'E', 'R', 'F', 'C', 'V', 'X'};
    private char qteKey;
    private float qteLeft = -1f, qteDur = 1.5f, qteX, qteY, qteNext = 5f + new Random().nextFloat() * 4f;
    private int qtePhase = -1;
    private float qteDone = -1f;
    private boolean qteOk;

    /** Étincelles en 2D : {x, y, vx, vy, âge, durée} */
    private final List<float[]> sparks = new ArrayList<>();

    public static void open(Reparation.Start start) {
        Minecraft.getInstance().setScreen(new ReparationScreen(start.pos()));
    }

    private ReparationScreen(BlockPos pos) {
        super(Component.literal("Réparer le générateur"));
        this.pos = pos;
        var level = Minecraft.getInstance().level;
        bloc = level != null && level.getBlockState(pos).getBlock() instanceof GeneratorBlock g ? g : null;
        if (bloc != null) view = bloc.vue(false);
        tool = new ItemStack(BuiltInRegistries.ITEM.get(TOURNEVIS));
        Collections.shuffle(terminals, random);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- géométrie ----

    private void layout() {
        float pw = (X1 - X0) / 16f, ph = (Y1 - Y0) / 16f;
        scale = Math.min(width * 0.55f / pw, (height - 110) * 0.95f / ph);
        cx = width / 2f + (random.nextFloat() - 0.5f) * shake * 6f;
        cy = height / 2f + 6 + (random.nextFloat() - 0.5f) * shake * 6f;
    }

    /** Point du pupitre (pixels du modèle) → écran. Vu de face, le x du modèle est inversé. */
    private float sx(float x) {
        return cx - (x - (X0 + X1) / 2f) / 16f * scale;
    }

    private float sy(float y) {
        return cy - (y - (Y0 + Y1) / 2f) / 16f * scale;
    }

    private float px(float px) {
        return px / 16f * scale;
    }

    // Intérieur du pupitre à l'écran (capot retiré)
    private float inL() { return sx(X1) + px(0.5f); }
    private float inR() { return sx(X0) - px(0.5f); }
    private float inT() { return sy(Y1) + px(0.5f); }
    private float inB() { return sy(Y0) - px(0.5f); }

    /** Bout d'un fil débranché : ils pendent côte à côte, en éventail, au-dessus de leur passe-câble. */
    private float[] wireRest(int w) {
        float h = inB() - inT(), wd = inR() - inL();
        return new float[] {inL() + wd * (0.1f + w * 0.11f), inT() + h * (0.42f + (w % 2) * 0.1f)};
    }

    private float[] terminal(int slot) {
        float h = inB() - inT();
        return new float[] {inL() + (inR() - inL()) * 0.8f, inT() + h * (0.22f + slot * 0.18f)};
    }

    /** Passe-câble (en bas) d'où sort chaque fil. */
    private float[] anchor(int w) {
        return new float[] {inL() + (inR() - inL()) * (0.1f + w * 0.11f), inB() - 6};
    }

    // ---- souris ----

    private double mx, my;

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        holding = true;
        if (endTimer >= 0 || phaseTimer >= 0 || qteLeft >= 0) return true;
        if (phase == VIS) {
            active = -1;
            float best = px(1.6f);
            for (int i = 0; i < 4; i++) {
                if (fall[i] != null) continue;
                float d = (float) Math.hypot(x - sx(SCREWS[i][0]), y - sy(SCREWS[i][1]));
                if (d < best) { best = d; active = i; }
            }
            lastAngle = Double.NaN;
            if (active < 0) say("Vise une vis du capot.", 0xFFB4B8BE);
        } else if (phase == FILS) {
            dragged = -1;
            for (int w = 0; w < 4; w++) {
                if (plugged[w]) continue;
                float[] r = wireRest(w);
                if (Math.hypot(x - r[0], y - r[1]) < 14) { dragged = w; sound(SoundEvents.ITEM_PICKUP, 1.6f, 0.3f); break; }
            }
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        holding = false;
        if (endTimer >= 0 || phaseTimer >= 0) return true;
        if (phase == VIS) active = -1;
        else if (phase == FILS && dragged >= 0) dropWire(x, y);
        else if (phase == DEMARRAGE && rpm > 0.05f) release();
        return true;
    }

    // ---- boucle ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        Minecraft mc = Minecraft.getInstance();
        mx = mc.mouseHandler.xpos() * width / Math.max(1, mc.getWindow().getScreenWidth());
        my = mc.mouseHandler.ypos() * height / Math.max(1, mc.getWindow().getScreenHeight());
        long now = System.nanoTime();
        float dt = Math.min(0.1f, (now - last) / 1e9f);
        last = now;
        if (mc.level == null || !(mc.level.getBlockState(pos).getBlock() instanceof fr.pandoramc.generateur.GeneratorBlock)) {
            if (!sent) finish(false);
            return;
        }
        shake = Math.max(0f, shake - dt * 3f);
        layout();
        if (endTimer < 0) {
            elapsed += dt;
            if (phaseTimer >= 0) {
                phaseTimer += dt;
                if (phaseTimer > 0.7f) { phaseTimer = -1f; phase++; startPhase(); }
            } else {
                switch (phase) {
                    case VIS -> tickScrews(dt);
                    case FILS -> { }
                    default -> tickStart(dt);
                }
                if (phase != DEMARRAGE) tickQte(dt);
            }
            if (errors >= LIVES || elapsed >= LIMIT) end(false);
        } else {
            endTimer += dt;
            if (endTimer > 1.2f) finish(endOk);
        }
        tickSparks(dt);
        tickFalling(dt);
        flash = Math.max(0f, flash - dt * 2.5f);
        if (qteDone >= 0f) qteDone += dt;

        Ui.smoothRound(g, 0, 0, width, height, 0, 0x90000000);
        drawGenerator(g, mc);
        if (phase == FILS) drawInside(g);
        else drawScrews(g);
        if (phase == DEMARRAGE) drawStart(g);
        drawSparks(g);
        drawTool(g, mc);
        drawQte(g);
        if (flash > 0f) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 900);
            g.fill(0, 0, width, height, Ui.alpha(flashColor, 0.22f * flash));
            g.pose().popPose();
        }
        drawHud(g);
    }

    private void startPhase() {
        if (phase == FILS) {
            say("Glisse chaque fil sur la borne de sa couleur.", 0xFFE6E8EB);
        } else if (phase == DEMARRAGE) {
            zone = 0.62f + random.nextFloat() * 0.2f;
            say("Maintiens le clic pour lancer le moteur, lâche dans la zone verte.", 0xFFE6E8EB);
        }
    }

    private void say(String text, int color) {
        hint = text;
        hintColor = color;
    }

    // ---- 1. vis ----

    private void tickScrews(float dt) {
        squeak = Math.max(0f, squeak - dt);
        if (!holding || active < 0 || fall[active] != null) return;
        double a = Math.atan2(my - sy(SCREWS[active][1]), mx - sx(SCREWS[active][0]));
        if (Math.hypot(mx - sx(SCREWS[active][0]), my - sy(SCREWS[active][1])) < 3) return;
        if (!Double.isNaN(lastAngle)) {
            double d = a - lastAngle;
            if (d > Math.PI) d -= 2 * Math.PI;
            if (d < -Math.PI) d += 2 * Math.PI;
            // À l'écran, y vers le bas : un angle qui diminue = sens inverse des aiguilles d'une montre = on dévisse.
            float turn = (float) (-d / (2 * Math.PI));
            turned[active] = Mth.clamp(turned[active] + turn, 0f, TURNS);
            if (turn < -0.02f) say("Dans l'autre sens ! (inverse des aiguilles d'une montre)", 0xFFFFC266);
            else if (turn > 0.005f) say("Ça vient...", 0xFFE6E8EB);
            if (Math.abs(turn) > 0.01f && squeak <= 0f) {
                sound(SoundEvents.CHAIN_STEP, 1.6f + random.nextFloat() * 0.3f, 0.35f);
                squeak = 0.18f;
            }
            if (turned[active] >= TURNS) {
                fall[active] = new float[] {sx(SCREWS[active][0]), sy(SCREWS[active][1]), -60f, 0f};
                sound(SoundEvents.ITEM_PICKUP, 1.4f, 0.6f);
                active = -1;
                int left = 0;
                for (float[] f : fall) if (f == null) left++;
                if (left == 0) {
                    say("Capot retiré !", 0xFF7BD389);
                    sound(SoundEvents.IRON_TRAPDOOR_OPEN, 1.2f, 0.6f);
                    phaseTimer = 0f;
                } else {
                    say("Encore " + left + " vis.", 0xFFE6E8EB);
                }
            }
        }
        lastAngle = a;
    }

    private void tickFalling(float dt) {
        for (float[] f : fall) {
            if (f == null) continue;
            f[2] += 600f * dt;
            f[1] += f[2] * dt;
            f[0] += 20f * dt;
            f[3] += 400f * dt;
        }
    }

    private void drawScrew(GuiGraphics g, float x, float y, float r, float angle, float lift) {
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(x, y, 500);
        int rr = Math.max(3, (int) r);
        if (lift > 0) Ui.smoothRound(g, -rr + 2, -rr + 3, rr * 2, rr * 2, rr, 0x60000000);   // ombre (la vis sort)
        ps.translate(-lift, -lift, 0);
        Ui.smoothRound(g, -rr, -rr, rr * 2, rr * 2, rr, 0xFF6F757B);
        Ui.smoothRound(g, -rr + 1, -rr + 1, rr * 2 - 2, rr * 2 - 2, rr - 1, 0xFFA9AFB5);
        Ui.smoothRound(g, -rr + 2, -rr + 2, rr * 2 - 4, rr * 2 - 5, rr - 2, 0xFFC9CED2);
        ps.mulPose(Axis.ZP.rotation(angle));
        int w = Math.max(1, rr / 4);
        g.fill(-rr + 2, -w, rr - 2, w, 0xFF2A2C30);
        ps.popPose();
    }

    private void drawScrews(GuiGraphics g) {
        if (phase != VIS) return;
        float r = px(0.42f);
        for (int i = 0; i < 4; i++) {
            if (fall[i] != null) continue;
            float lift = turned[i] / TURNS * 3f;
            float ang = (float) (-turned[i] * 2 * Math.PI) + 0.6f + i;
            drawScrew(g, sx(SCREWS[i][0]), sy(SCREWS[i][1]), r, ang, lift);
            if (i == active || (active < 0 && Math.hypot(mx - sx(SCREWS[i][0]), my - sy(SCREWS[i][1])) < px(1.6f))) {
                int rr = (int) (r + 4);
                g.pose().pushPose();
                g.pose().translate(sx(SCREWS[i][0]), sy(SCREWS[i][1]), 499);
                Ui.smoothRound(g, -rr, -rr, rr * 2, rr * 2, rr, Ui.alpha(0xFFFFFF, 0.18f + 0.08f * Mth.sin(elapsed * 8f)));
                g.pose().popPose();
            }
            // petit anneau de progression autour de la vis
            if (turned[i] > 0.01f) {
                int n = 24, done = (int) (n * turned[i] / TURNS);
                for (int k = 0; k < n; k++) {
                    double a = -Math.PI / 2 - k * 2 * Math.PI / n;
                    float x = sx(SCREWS[i][0]) + (float) Math.cos(a) * (r + 7), y = sy(SCREWS[i][1]) + (float) Math.sin(a) * (r + 7);
                    g.pose().pushPose();
                    g.pose().translate(0, 0, 501);
                    g.fill((int) x - 1, (int) y - 1, (int) x + 1, (int) y + 1, k < done ? 0xFF7BD389 : 0x50FFFFFF);
                    g.pose().popPose();
                }
            }
        }
        for (float[] f : fall) {
            if (f == null || f[1] > height + 20) continue;
            drawScrew(g, f[0], f[1], r, f[3] * Mth.DEG_TO_RAD, 0f);
        }
    }

    // ---- 2. fils ----

    private void dropWire(double x, double y) {
        int w = dragged;
        dragged = -1;
        for (int slot = 0; slot < 4; slot++) {
            float[] t = terminal(slot);
            if (Math.hypot(x - t[0], y - t[1]) > 14) continue;
            int want = terminals.get(slot);
            boolean taken = false;
            for (int o = 0; o < 4; o++) if (plugged[o] && terminals.indexOf(o) == slot) taken = true;
            if (taken) return;
            if (want == w) {
                plugged[w] = true;
                sound(SoundEvents.STONE_BUTTON_CLICK_ON, 1.4f, 0.7f);
                boolean all = true;
                for (boolean p : plugged) all &= p;
                if (all) {
                    say("Tout est rebranché !", 0xFF7BD389);
                    sound(SoundEvents.IRON_TRAPDOOR_CLOSE, 1.2f, 0.6f);
                    phaseTimer = 0f;
                } else {
                    say("Bien. Au suivant.", 0xFF7BD389);
                }
            } else {
                zap(t[0], t[1], "Mauvaise borne ! Décharge.");
            }
            return;
        }
    }

    private void zap(float x, float y, String text) {
        errors++;
        shock = true;
        shake = 1f;
        flash(0xFF3A2E);
        for (int i = 0; i < 26; i++) {
            float a = random.nextFloat() * Mth.TWO_PI, v = 60 + random.nextFloat() * 160;
            sparks.add(new float[] {x, y, Mth.cos(a) * v, Mth.sin(a) * v - 40, 0, 0.3f + random.nextFloat() * 0.4f});
        }
        sound(SoundEvents.FIRE_EXTINGUISH, 1.9f, 0.7f);
        sound(SoundEvents.REDSTONE_TORCH_BURNOUT, 1.4f, 0.8f);
        say(text + " (" + (LIVES - errors) + " essai" + (LIVES - errors > 1 ? "s" : "") + " restant" + (LIVES - errors > 1 ? "s" : "") + ")", 0xFFFF6B5E);
    }

    /** Fil souple : courbe de Bézier du passe-câble (en bas) jusqu'au bout du fil, tracée en continu
     *  (contour sombre, gaine de couleur, reflet), puis l'embout en cuivre et une bague avec le nom du fil. */
    private void drawWire(GuiGraphics g, float[] a, float[] b, int color, String name, boolean lifted) {
        float dist = (float) Math.hypot(b[0] - a[0], b[1] - a[1]);
        float rise = Math.max(18f, Math.min(dist * 0.55f, 70f));
        // le fil monte du passe-câble, puis arrive par le bas sur son bout
        float c1x = a[0], c1y = a[1] - rise, c2x = b[0] - (b[0] - a[0]) * 0.15f, c2y = b[1] + rise * 0.6f;
        int steps = Math.max(24, (int) (dist * 1.2f));
        float[] xs = new float[steps + 1], ys = new float[steps + 1];
        for (int i = 0; i <= steps; i++) {
            float t = i / (float) steps, u = 1 - t;
            xs[i] = u * u * u * a[0] + 3 * u * u * t * c1x + 3 * u * t * t * c2x + t * t * t * b[0];
            ys[i] = u * u * u * a[1] + 3 * u * u * t * c1y + 3 * u * t * t * c2y + t * t * t * b[1];
        }
        int th = Math.max(4, (int) px(0.22f)), r = th / 2;
        if (lifted) {       // ombre portée du fil tenu
            for (int i = 0; i <= steps; i++) g.fill((int) xs[i] - r + 3, (int) ys[i] - r + 4, (int) xs[i] + r + 3, (int) ys[i] + r + 4, 0x30000000);
        }
        for (int i = 0; i <= steps; i++) g.fill((int) xs[i] - r - 1, (int) ys[i] - r - 1, (int) xs[i] + r + 1, (int) ys[i] + r + 1, 0xFF0C0C0E);
        float along = 0f;
        for (int i = 0; i <= steps; i++) {
            if (i > 0) along += (float) Math.hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1]);
            int c = color;
            if (color == WIRE[3] && ((int) (along / 6)) % 2 == 0) c = 0xFFE2C23A;     // vert-jaune
            g.fill((int) xs[i] - r, (int) ys[i] - r, (int) xs[i] + r, (int) ys[i] + r, c);
        }
        for (int i = 0; i <= steps; i++) g.fill((int) xs[i] - r + 1, (int) ys[i] - r + 1, (int) xs[i], (int) ys[i] - r + 2, 0x38FFFFFF);
        // bague de repère (nom du fil) juste avant l'embout
        int k = Math.max(0, steps - Math.max(6, steps / 8));
        Component n = Ui.modern(name);
        int nw = font.width(n) + 4;
        Ui.smoothRound(g, (int) xs[k] - nw / 2, (int) ys[k] - 5, nw, 10, 3, 0xFFECE8DC);
        g.drawString(font, n, (int) xs[k] - nw / 2 + 2, (int) ys[k] - 4, 0xFF16181C, false);
        // embout serti (cuivre) au bout
        int e = Math.max(3, r + 1);
        g.fill((int) b[0] - e, (int) b[1] - e - 2, (int) b[0] + e, (int) b[1] + 2, 0xFF8A5A22);
        g.fill((int) b[0] - e + 1, (int) b[1] - e - 1, (int) b[0] + e - 1, (int) b[1] + 1, 0xFFD08A3E);
        g.fill((int) b[0] - e + 1, (int) b[1] - e - 1, (int) b[0] - e + 2, (int) b[1] + 1, 0x60FFFFFF);
    }

    private void drawInside(GuiGraphics g) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 500);
        int l = (int) inL(), r = (int) inR(), t = (int) inT(), b = (int) inB();
        Ui.smoothRound(g, l - 3, t - 3, r - l + 6, b - t + 6, 4, 0xFF8C6810);
        g.fill(l, t, r, b, 0xFF1B1D20);
        for (int y = t + 2; y < b; y += 6) g.fill(l, y, r, y + 1, 0xFF202327);                 // tôle du fond
        // rail + disjoncteur + presse-étoupe
        int rail = t + (b - t) / 10;
        g.fill(l + 4, rail, r - 4, rail + 4, 0xFF9AA0A6);
        for (int k = 0; k < 3; k++) {
            int x = l + 8 + k * (int) px(1.3f);
            g.fill(x, rail - 6, x + (int) px(1.1f), rail + 10, 0xFFE6E2D6);
            g.fill(x + 3, rail - 2, x + (int) px(1.1f) - 3, rail + 2, k == 1 ? 0xFFC0261C : 0xFF2A2C30);
        }
        // un passe-câble en caoutchouc par fil
        for (int w = 0; w < 4; w++) {
            float[] an = anchor(w);
            int gx = (int) an[0], gy = (int) an[1];
            Ui.smoothRound(g, gx - 7, gy - 2, 14, 10, 4, 0xFF0A0A0B);
            Ui.smoothRound(g, gx - 5, gy - 1, 10, 7, 3, 0xFF2A2C30);
        }
        // bornier : une borne par couleur (ordre mélangé), repère de couleur au-dessus
        for (int slot = 0; slot < 4; slot++) {
            float[] p = terminal(slot);
            int x = (int) p[0], y = (int) p[1], s = Math.max(7, (int) px(0.45f));
            g.fill(x - s - 4, y - s - 2, x + s + 10, y + s + 2, 0xFF3A3E44);
            Ui.smoothRound(g, x - s, y - s, s * 2, s * 2, 3, 0xFF6F757B);
            Ui.smoothRound(g, x - s + 2, y - s + 2, s * 2 - 4, s * 2 - 4, 2, 0xFF0B0B0C);
            int want = terminals.get(slot);
            int col = WIRE[want];
            g.fill(x + s + 2, y - s, x + s + 8, y + s, col == WIRE[1] ? 0xFF55585E : col);
            if (want == 3) for (int k = y - s; k < y + s; k += 4) g.fill(x + s + 2, k, x + s + 8, k + 2, 0xFFE2C23A);
            Component name = Ui.modern(WIRE_NAME[want]);
            g.drawString(font, name, x + s + 12, y - 4, 0xFFB4B8BE, false);
            // borne qui grésille tant qu'elle est libre
            boolean free = true;
            for (int o = 0; o < 4; o++) if (plugged[o] && terminals.indexOf(o) == slot) free = false;
            if (free && random.nextInt(40) == 0) sparks.add(new float[] {x, y, (random.nextFloat() - 0.5f) * 80, -40 - random.nextFloat() * 40, 0, 0.25f});
        }
        // borne visée par le fil tenu : surlignée
        if (dragged >= 0) {
            for (int slot = 0; slot < 4; slot++) {
                float[] tp = terminal(slot);
                if (Math.hypot(mx - tp[0], my - tp[1]) > 14) continue;
                int sz = Math.max(7, (int) px(0.45f)) + 4;
                Ui.smoothRound(g, (int) tp[0] - sz, (int) tp[1] - sz, sz * 2, sz * 2, 5, Ui.alpha(0xFFFFFF, 0.25f + 0.1f * Mth.sin(elapsed * 10f)));
            }
        }
        // fils : branchés sur leur borne, au repos, puis le fil tenu à la souris (dessiné par-dessus)
        for (int w = 0; w < 4; w++) {
            if (w == dragged) continue;
            float[] end = plugged[w] ? terminal(terminals.indexOf(w)) : wireRest(w);
            drawWire(g, anchor(w), end, WIRE[w], WIRE_NAME[w], false);
            if (!plugged[w] && Math.hypot(mx - end[0], my - end[1]) < 14) {
                Ui.smoothRound(g, (int) end[0] - 9, (int) end[1] - 9, 18, 18, 9, Ui.alpha(0xFFFFFF, 0.22f));
            }
        }
        if (dragged >= 0) drawWire(g, anchor(dragged), new float[] {(float) mx, (float) my}, WIRE[dragged], WIRE_NAME[dragged], true);
        g.pose().popPose();
    }

    // ---- 3. démarrage ----

    private void tickStart(float dt) {
        if (holding) {
            // Le démarreur lance le moteur : le régime monte par à-coups.
            rpm += (0.32f + 0.22f * Mth.sin(elapsed * 11f)) * dt;
            chug -= dt;
            if (chug <= 0f) {
                sound(SoundEvents.PISTON_EXTEND, 0.5f + rpm * 0.9f, 0.35f);
                chug = 0.22f - rpm * 0.12f;
            }
            if (rpm > 1f) {
                rpm = 0f;
                zap(sx(21.0f), sy(17.4f), "Trop longtemps : le moteur cale !");
                holding = false;
            }
        } else {
            rpm = Math.max(0f, rpm - dt * 0.8f);
        }
    }

    /** Demi-largeur de la zone verte : elle rétrécit à chaque lancer réussi. */
    private float zw() {
        return ZONE_W[Math.min(cranks, ZONE_W.length - 1)];
    }

    private void release() {
        if (Math.abs(rpm - zone) <= zw()) {
            cranks++;
            flash(0x7BD389);
            if (cranks >= ZONE_W.length) {
                say("Le moteur repart !", 0xFF7BD389);
                if (bloc != null) view = bloc.vue(true);
                end(true);
            } else {
                say(cranks == 1 ? "Il tousse... Encore ! (" + cranks + "/3)" : "Presque ! Une dernière fois. (" + cranks + "/3)", 0xFF7BD389);
                sound(SoundEvents.FIREWORK_ROCKET_BLAST, 0.6f, 0.6f);
                sound(SoundEvents.PISTON_CONTRACT, 0.5f, 0.5f);
                for (int i = 0; i < 14; i++) {
                    float a = random.nextFloat() * Mth.TWO_PI, v = 30 + random.nextFloat() * 60;
                    sparks.add(new float[] {sx(21.0f), sy(17.4f), Mth.cos(a) * v, Mth.sin(a) * v - 60, 0, 0.4f, 1});
                }
                rpm = 0.25f;
                zone = 0.55f + random.nextFloat() * 0.27f;
            }
        } else if (rpm < zone) {
            say("Trop tôt : maintiens un peu plus longtemps.", 0xFFFFC266);
            sound(SoundEvents.DISPENSER_FAIL, 0.8f, 0.6f);
        }
    }

    private void drawStart(GuiGraphics g) {
        // Bouton MARCHE qui clignote
        float bx = sx(21.0f), by = sy(17.4f);
        int rr = (int) px(0.9f);
        g.pose().pushPose();
        g.pose().translate(bx, by, 500);
        Ui.smoothRound(g, -rr, -rr, rr * 2, rr * 2, rr, Ui.alpha(0x7BD389, holding ? 0.45f : 0.2f + 0.15f * Mth.sin(elapsed * 6f)));
        g.pose().popPose();
        // Grand compte-tours à droite du pupitre
        int R = (int) Math.min(px(3.2f), width * 0.12f);
        int gx = (int) Math.min(width - R - 16, sx(X0) + R + 26), gy = (int) cy;
        g.pose().pushPose();
        g.pose().translate(gx, gy, 520);
        Ui.smoothRound(g, -R - 6, -R - 6, R * 2 + 12, R * 2 + 12, R + 6, 0xE0101216);
        Ui.smoothRound(g, -R, -R, R * 2, R * 2, R, 0xFFECE8DC);
        // arc : graduations, zone verte, zone rouge (au-delà = ça cale)
        for (int k = 0; k <= 60; k++) {
            float v = k / 60f;
            double a = Math.toRadians(150 + v * 240);
            int col = v > 0.9f ? 0xFFC0261C : Math.abs(v - zone) <= zw() ? 0xFF3FAE4A : 0xFF2A2C30;
            float r1 = R * 0.72f, r2 = R * (k % 6 == 0 ? 0.92f : 0.84f);
            if (Math.abs(v - zone) <= zw() || v > 0.9f) r1 = R * 0.66f;
            for (float rr2 = r1; rr2 < r2; rr2 += 1f) {
                int x = (int) (Math.cos(a) * rr2), y = (int) (Math.sin(a) * rr2);
                g.fill(x - 1, y - 1, x + 1, y + 1, col);
            }
        }
        double na = Math.toRadians(150 + Math.min(1f, rpm) * 240);
        for (float rr2 = 0; rr2 < R * 0.8f; rr2 += 1f) {
            int x = (int) (Math.cos(na) * rr2), y = (int) (Math.sin(na) * rr2);
            g.fill(x - 1, y - 1, x + 1, y + 1, 0xFFC0261C);
        }
        Ui.smoothRound(g, -4, -4, 8, 8, 4, 0xFF141414);
        Component t = Ui.modern("tr/min");
        g.drawString(font, t, -font.width(t) / 2, R / 3, 0xFF555A60, false);
        // lancers réussis : 3 voyants sous le cadran
        for (int i = 0; i < ZONE_W.length; i++) {
            Ui.smoothRound(g, -22 + i * 16, R + 12, 12, 12, 6, 0xFF101216);
            Ui.smoothRound(g, -20 + i * 16, R + 14, 8, 8, 4, i < cranks ? 0xFF7BD389 : 0xFF2A2C30);
        }
        g.pose().popPose();
    }

    // ---- dessin commun ----

    private void drawGenerator(GuiGraphics g, Minecraft mc) {
        if (view.isAir()) return;
        Lighting.setupFor3DItems();
        PoseStack ps = g.pose();
        ps.pushPose();
        float wobble = phase == DEMARRAGE && holding ? Mth.sin(elapsed * 40f) * 1.2f : 0f;
        ps.translate(cx + wobble, cy, 200);
        ps.scale(scale, -scale, scale);
        ps.mulPose(Axis.YP.rotationDegrees(180));
        // Même pupitre sur les trois tailles, posé ailleurs et parfois agrandi.
        Modele m = bloc.modele();
        float k = (float) m.pupitreTaille;
        ps.scale(1 / k, 1 / k, 1 / k);
        ps.translate(-(m.pupitreX + k * (X1 - X0) / 2) / 16, -(m.pupitreY + k * (Y1 - Y0) / 2) / 16, -3f / 16f);
        mc.getBlockRenderer().renderSingleBlock(view, ps, g.bufferSource(), LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        g.flush();
        ps.popPose();
        RenderSystem.clear(256, Minecraft.ON_OSX);
        Lighting.setupFor3DItems();
    }

    private void drawTool(GuiGraphics g, Minecraft mc) {
        if (tool.isEmpty() || phase != VIS || endTimer >= 0) return;
        PoseStack ps = g.pose();
        ps.pushPose();
        // la pointe du tournevis (coin haut droit de l'icône) sur la souris ; il tourne avec la vis
        ps.translate(mx, my, 700);
        if (active >= 0) ps.mulPose(Axis.ZP.rotation(Mth.sin(elapsed * 25f) * 0.08f));
        ps.scale(3f, 3f, 1f);
        ps.translate(-14.5f, -1.5f, 0);
        g.renderItem(tool, 0, 0);
        ps.popPose();
    }

    private void tickSparks(float dt) {
        for (float[] s : sparks) {
            s[0] += s[2] * dt;
            s[1] += s[3] * dt;
            s[3] += 300f * dt;
            s[4] += dt;
        }
        sparks.removeIf(s -> s[4] > s[5]);
    }

    private void drawSparks(GuiGraphics g) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 800);
        for (float[] s : sparks) {
            float k = 1 - s[4] / s[5];
            int c = k > 0.6f ? 0xFFFFFFFF : k > 0.3f ? 0xFFFFE27A : 0xFFFF9A2E;
            int sz = k > 0.5f ? 2 : 1;
            if (s.length > 6) { c = Ui.alpha(0x3A3C40, 0.8f * k); sz = 2 + (int) ((1 - k) * 5); }   // bouffée de fumée
            g.fill((int) s[0] - sz, (int) s[1] - sz, (int) s[0] + sz, (int) s[1] + sz, c);
        }
        g.pose().popPose();
    }

    private void drawHud(GuiGraphics g) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 950);
        int x = width / 2;
        Ui.smoothRound(g, x - 170, 6, 340, 46, 10, 0xB0101216);
        String[] steps = {"1/3  Dévisse le capot", "2/3  Rebranche les fils", "3/3  Relance le moteur"};
        Component t = Ui.modernBold(steps[Math.min(2, phase)]);
        g.drawString(font, t, x - font.width(t) / 2, 12, 0xFFFFFFFF, false);
        Component h = Ui.modern(hint);
        g.drawString(font, h, x - font.width(h) / 2, 25, hintColor, false);
        int bw = 220, bx = x - bw / 2, by = 40;
        float left = Math.max(0f, 1f - elapsed / LIMIT);
        Ui.smoothRound(g, bx, by, bw, 5, 2, 0x40FFFFFF);
        if (left > 0f) Ui.smoothRound(g, bx, by, Math.max(4, (int) (bw * left)), 5, 2, left < 0.25f ? 0xFFFF6B5E : 0xFFE6E8EB);
        // essais restants
        int yy = height - 22;
        Ui.smoothRound(g, x - 60, yy - 8, 120, 22, 8, 0xB0101216);
        for (int i = 0; i < LIVES; i++) {
            Ui.smoothRound(g, x - 24 + i * 18, yy - 2, 10, 10, 5, i < LIVES - errors ? 0xFFFFC266 : 0x40FFFFFF);
        }
        if (endTimer >= 0) {
            Component e = Ui.modernBig(endOk ? "Réparé !" : "Raté...");
            g.drawString(font, e, x - font.width(e) / 2, height / 2 - 4, endOk ? 0xFF7BD389 : 0xFFFF6B5E, true);
            String detail = endOk ? "en " + (int) elapsed + " s" + (errors == 0 ? " · sans erreur" : "")
                    : errors >= LIVES ? "trop d'erreurs" : elapsed >= LIMIT ? "temps écoulé" : "";
            Component d = Ui.modern(detail);
            g.drawString(font, d, x - font.width(d) / 2, height / 2 + 14, 0xFFE6E8EB, true);
        }
        g.pose().popPose();
    }

    // ---- court-circuit (QTE) ----

    private void flash(int rgb) {
        flash = 1f;
        flashColor = rgb;
    }

    /** Un court-circuit par étape (dévissage, puis fils), à un moment au hasard ; il faut taper la lettre affichée à temps. */
    private void tickQte(float dt) {
        if (qteLeft >= 0f) {
            qteLeft -= dt;
            if (random.nextInt(3) == 0) {
                float a = random.nextFloat() * Mth.TWO_PI, v = 40 + random.nextFloat() * 90;
                sparks.add(new float[] {qteX, qteY, Mth.cos(a) * v, Mth.sin(a) * v - 30, 0, 0.25f});
            }
            if (qteLeft < 0f) {
                qteLeft = -1f;
                qteDone = 0f;
                qteOk = false;
                zap(qteX, qteY, "Trop lent : court-circuit !");
            }
            return;
        }
        if (qtePhase == phase) return;
        qteNext -= dt;
        if (qteNext > 0f) return;
        qtePhase = phase;
        qteKey = QTE_KEYS[random.nextInt(QTE_KEYS.length)];
        qteDur = 1.6f - phase * 0.25f;
        qteLeft = qteDur;
        qteX = sx(X0 + 1.5f + random.nextFloat() * (X1 - X0 - 3f));
        qteY = sy(Y0 + 2f + random.nextFloat() * (Y1 - Y0 - 4f));
        qteNext = 4f + random.nextFloat() * 6f;           // pour l'étape suivante
        holding = false;
        active = -1;
        dragged = -1;
        sound(SoundEvents.REDSTONE_TORCH_BURNOUT, 1.8f, 0.7f);
        sound(SoundEvents.NOTE_BLOCK_BIT.value(), 1.8f, 0.6f);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (qteLeft < 0f || endTimer >= 0) return super.charTyped(c, modifiers);
        if (Character.toUpperCase(c) == qteKey) {
            qteLeft = -1f;
            qteDone = 0f;
            qteOk = true;
            flash(0x7BD389);
            say("Bien réagi ! Court-circuit coupé.", 0xFF7BD389);
            sound(SoundEvents.STONE_BUTTON_CLICK_OFF, 1.6f, 0.8f);
            sound(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.2f, 0.5f);
        } else if (Character.isLetter(c)) {
            qteLeft = -1f;
            qteDone = 0f;
            qteOk = false;
            zap(qteX, qteY, "Mauvaise touche : court-circuit !");
        }
        return true;
    }

    private void drawQte(GuiGraphics g) {
        boolean live = qteLeft >= 0f, after = qteDone >= 0f && qteDone < 0.6f;
        if (!live && !after) return;
        g.pose().pushPose();
        g.pose().translate(qteX, qteY, 900);
        float pop = live ? Math.min(1f, (qteDur - qteLeft) * 8f) : 1f + qteDone * 0.8f;
        g.pose().scale(pop, pop, 1f);
        int R = 22;
        int ring = live ? 0xFFFFC266 : qteOk ? 0xFF7BD389 : 0xFFFF6B5E;
        float a = live ? 1f : 1f - qteDone / 0.6f;
        Ui.smoothRound(g, -R - 4, -R - 4, R * 2 + 8, R * 2 + 8, R + 4, Ui.alpha(0x101216, 0.85f * a));
        // anneau de temps : se vide dans le sens des aiguilles d'une montre
        int n = 40, on = live ? (int) Math.ceil(n * qteLeft / qteDur) : n;
        for (int k = 0; k < n; k++) {
            double ang = -Math.PI / 2 + k * 2 * Math.PI / n;
            int x = (int) (Math.cos(ang) * R), y = (int) (Math.sin(ang) * R);
            g.fill(x - 2, y - 2, x + 2, y + 2, k < on ? Ui.alpha(ring & 0xFFFFFF, a) : Ui.alpha(0xFFFFFF, 0.12f * a));
        }
        // touche
        Ui.smoothRound(g, -12, -13, 24, 25, 5, Ui.alpha(0x6F757B, a));
        Ui.smoothRound(g, -12, -13, 24, 23, 5, Ui.alpha(0xECE8DC, a));
        Component k = Ui.modernBig(String.valueOf(qteKey));
        g.drawString(font, k, -font.width(k) / 2, -6, Ui.alpha(0x16181C, a), false);
        if (live) {
            Component t = Ui.modernBold("Court-circuit ! Tape " + qteKey);
            int w = font.width(t);
            Ui.smoothRound(g, -w / 2 - 6, R + 8, w + 12, 14, 6, 0xD0101216);
            g.drawString(font, t, -w / 2, R + 11, 0xFFFFC266, false);
        }
        g.pose().popPose();
    }

    private void end(boolean ok) {
        endTimer = 0f;
        endOk = ok;
        sound(ok ? SoundEvents.PLAYER_LEVELUP : SoundEvents.FIRE_EXTINGUISH, ok ? 1.4f : 0.8f, 0.5f);
    }

    private void finish(boolean ok) {
        if (sent) return;
        sent = true;
        PacketDistributor.sendToServer(new Reparation.Result(pos, ok, shock));
        onClose();
    }

    @Override
    public void removed() {
        // Fermé avant la fin (Échap) : abandon.
        if (!sent) {
            sent = true;
            PacketDistributor.sendToServer(new Reparation.Result(pos, endTimer >= 0 && endOk, shock));
        }
        super.removed();
    }

    private static void sound(SoundEvent event, float pitch, float volume) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(event, pitch, volume));
    }
}
