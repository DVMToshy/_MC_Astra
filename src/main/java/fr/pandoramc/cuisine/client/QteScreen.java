package fr.pandoramc.cuisine.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.cuisine.PotBlock;
import fr.pandoramc.cuisine.PotBlockEntity;
import fr.pandoramc.cuisine.Qte;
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
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Mini-jeu de cuisine, vu de près avec les vrais modèles (le feu de camp, la marmite, la poêle, la planche) :
 * marmite = touiller en rond avec la cuillère en bois (clic maintenu), ni trop lent ni trop vite ;
 * poêle = la secouer de gauche à droite (clic maintenu) pour faire sauter ce qu'il y a dedans ;
 * planche = trancher au couteau, un coup de couteau (clic) sur chaque trait, de gauche à droite.
 */
public class QteScreen extends Screen {
    /** Ustensile du mini-jeu ouvert (le rendu du bloc s'en sert pour touiller / faire sauter / cacher). */
    public static BlockPos activePos;
    public static float activeSwirl, activeJump;
    public static boolean hideItems;

    private static final ResourceLocation SPOON = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "cuillere_en_bois");
    private static final ResourceLocation KNIFE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "couteau_de_cuisine");
    private static final int MAX_MISSES = 3;

    private final BlockPos pos;
    private final int kind;
    private final List<ItemStack> shown = new ArrayList<>();
    private final float limit;

    private long last = System.nanoTime();
    private float elapsed, progress, speed, swirl, jump, splash, shake;
    private boolean holding, sent;
    private double lastAngle = Double.NaN, lastX = Double.NaN;
    private String hint = "";
    private int hintColor = 0xFFE6E8EB;
    private float endTimer = -1f;
    private boolean endOk;

    // Planche : positions des coupes (0..1 le long de la rangée), coupes faites, coup de couteau en cours
    private final List<Float> marks = new ArrayList<>();
    private int done, misses;
    private float chop;          // 0 = couteau levé ; >0 = il descend (animation)
    private final float[] apart; // écart de chaque tranche après la coupe

    // Vue : centre de l'ustensile dans le bloc, échelle (pixels par bloc), inclinaison
    private float px, py, pz, scale, tilt;

    public static void open(Qte.Start start) {
        Minecraft.getInstance().setScreen(new QteScreen(start.pos(), start.kind()));
    }

    private QteScreen(BlockPos pos, int kind) {
        super(Component.literal(kind == Qte.MARMITE ? "Touille !" : kind == Qte.POELE ? "Fais sauter !" : "Découpe !"));
        this.pos = pos;
        this.kind = kind;
        var level = Minecraft.getInstance().level;
        if (level != null && level.getBlockEntity(pos) instanceof PotBlockEntity pot) {
            for (ItemStack s : pot.items()) if (!s.isEmpty()) shown.add(s);
        }
        this.limit = kind == Qte.PLANCHE ? 14f : 15f;
        int cuts = Math.min(8, 3 + shown.size());
        for (int i = 1; i <= cuts; i++) marks.add(i / (float) (cuts + 1));
        this.apart = new float[cuts + 1];
        activePos = pos;
        hideItems = kind == Qte.PLANCHE;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        holding = true;
        lastAngle = Double.NaN;
        lastX = Double.NaN;
        if (kind == Qte.PLANCHE && endTimer < 0 && chop <= 0f) chopAt(mx);
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        holding = false;
        return true;
    }

    // ---- vue 3D ----

    private PotBlockEntity pot() {
        var level = Minecraft.getInstance().level;
        return level != null && level.getBlockEntity(pos) instanceof PotBlockEntity p ? p : null;
    }

    private boolean setupView(PotBlockEntity pot) {
        PotBlock.Spec spec = pot.spec();
        if (spec == null) return false;
        float[] c = PotBlockEntity.worldCentre(pot.getBlockState(), spec);
        px = c[0];
        py = spec.height() / 16f;
        pz = c[1];
        float r = spec.radius() / 16f;
        if (kind == Qte.PLANCHE) {
            tilt = 52f;
            scale = Math.min(width * 0.78f / 0.9f, height * 0.62f / (0.6f * Mth.sin(tilt * Mth.DEG_TO_RAD) + 0.1f));
        } else {
            tilt = 62f;
            scale = Math.min(width, height) * 0.22f / r;
        }
        return true;
    }

    /** Point de l'écran → point sur le plan de l'ustensile (en blocs, par rapport à son centre). */
    private float[] toPlane(double mx, double my) {
        float u = (float) (mx - width / 2.0) / scale;
        float v = (float) (my - viewY()) / (scale * Mth.sin(tilt * Mth.DEG_TO_RAD));
        return new float[] {u, v};
    }

    private int viewY() {
        return height / 2 + 14;
    }

    private void beginView(GuiGraphics g, float sway) {
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(width / 2f + sway, viewY(), 400);
        ps.scale(scale, -scale, scale);
        ps.mulPose(Axis.XP.rotationDegrees(tilt));
        ps.translate(-px, -py, -pz);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        super.render(g, mx, my, partialTick);
        long now = System.nanoTime();
        float dt = Math.min(0.1f, (now - last) / 1e9f);
        last = now;
        PotBlockEntity pot = pot();
        if (pot == null || !setupView(pot)) {
            if (!sent) finish(false);
            return;
        }
        if (endTimer < 0) {
            elapsed += dt;
            switch (kind) {
                case Qte.MARMITE -> tickStir(mx, my, dt);
                case Qte.POELE -> tickToss(mx, dt);
                default -> tickCut(dt);
            }
            if (progress >= 1f) end(true);
            else if (elapsed >= limit || misses >= MAX_MISSES) end(false);
        } else {
            endTimer += dt;
            if (endTimer > 0.9f) finish(endOk);
        }
        activeSwirl = swirl;
        activeJump = jump;
        drawScene(g, pot, mx, my, partialTick);
        drawHud(g);
    }

    private void drawScene(GuiGraphics g, PotBlockEntity pot, int mx, int my, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        float sway = kind == Qte.POELE && holding && !Double.isNaN(lastX)
                ? Mth.clamp((float) (lastX - width / 2.0) * 0.06f, -18f, 18f) : 0f;
        Lighting.setupFor3DItems();
        beginView(g, sway);
        PoseStack ps = g.pose();
        var buffers = g.bufferSource();
        int light = LightTexture.FULL_BRIGHT;
        BlockState state = pot.getBlockState();
        mc.getBlockRenderer().renderSingleBlock(state, ps, buffers, light, OverlayTexture.NO_OVERLAY);
        mc.getBlockEntityRenderDispatcher().renderItem(pot, ps, buffers, light, OverlayTexture.NO_OVERLAY);
        g.flush();
        if (kind == Qte.MARMITE) drawSpoon(g, mc, mx, my);
        ps.popPose();
        if (kind == Qte.PLANCHE) drawBoardItems(g, mc, mx, my);
        g.flush();
        Lighting.setupFor3DItems();
    }

    /** La cuillère en bois : le cuilleron dans la soupe sous la souris, le manche penché vers l'extérieur. */
    private void drawSpoon(GuiGraphics g, Minecraft mc, int mx, int my) {
        float[] p = toPlane(mx, my);
        PotBlockEntity pot = pot();
        float r = pot == null || pot.spec() == null ? 0.2f : pot.spec().radius() / 16f;
        float d = Mth.sqrt(p[0] * p[0] + p[1] * p[1]);
        if (d > r * 0.85f) {
            p[0] *= r * 0.85f / d;
            p[1] *= r * 0.85f / d;
        }
        PoseStack ps = g.pose();
        ps.pushPose();
        float y = pot == null ? py : PotRenderer.surface(pot, 0f);
        ps.translate(px + p[0], y + 0.005f, pz + p[1]);
        float out = (float) Math.toDegrees(Math.atan2(p[0], p[1] + 0.05f));
        ps.mulPose(Axis.YP.rotationDegrees(out));
        ps.mulPose(Axis.XP.rotationDegrees(55f + (holding ? Mth.sin(elapsed * 14f) * 3f : 0f)));
        ps.mulPose(Axis.ZP.rotationDegrees(180f));
        ps.scale(0.75f, 0.75f, 0.75f);
        ps.translate(0, -12.2f / 16f, 0.75f / 16f);
        ItemStack spoon = new ItemStack(BuiltInRegistries.ITEM.get(SPOON));
        mc.getItemRenderer().renderStatic(spoon, ItemDisplayContext.NONE, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY,
                ps, g.bufferSource(), mc.level, 0);
        ps.popPose();
        g.flush();
    }

    // ---- marmite : touiller en rond ----

    /** Vitesse visée (tours de cuillère, en radians par seconde) : elle bouge un peu, pour suivre le rythme. */
    private float target() {
        return 6.5f + 2f * Mth.sin(elapsed * 0.7f);
    }

    private void tickStir(int mx, int my, float dt) {
        PotBlockEntity pot = pot();
        float r = pot == null || pot.spec() == null ? 0.2f : pot.spec().radius() / 16f;
        float[] p = toPlane(mx, my);
        double dist = Math.sqrt(p[0] * p[0] + p[1] * p[1]);
        float inst = 0f;
        boolean edge = dist > r * 1.05f, centre = dist < r * 0.2f;
        if (holding && !edge && !centre) {
            double a = Math.atan2(p[1], p[0]);
            if (!Double.isNaN(lastAngle)) {
                double d = a - lastAngle;
                while (d > Math.PI) d -= Math.PI * 2;
                while (d < -Math.PI) d += Math.PI * 2;
                inst = (float) (Math.abs(d) / Math.max(dt, 1e-3));
                swirl += (float) Math.toDegrees(d) * 0.6f;
            }
            lastAngle = a;
        } else {
            lastAngle = Double.NaN;
        }
        speed = speed * 0.88f + inst * 0.12f;
        float t = target(), lo = t - 2.2f, hi = t + 2.2f;
        if (!holding) {
            setHint("Maintiens le clic droit et touille en rond", 0xFFE6E8EB);
            progress = Math.max(0f, progress - dt * 0.06f);
        } else if (edge) {
            setHint("Reste dans la marmite !", 0xFFFFB86B);
        } else if (centre) {
            setHint("Touille plus large", 0xFFFFB86B);
        } else if (speed < lo) {
            setHint("Plus vite, ça attache !", 0xFFFFB86B);
            progress = Math.max(0f, progress - dt * 0.06f);
        } else if (speed > hi) {
            setHint("Trop fort, ça déborde !", 0xFFFF8A80);
            progress = Math.max(0f, progress - dt * 0.22f);
            if (splash <= 0f) sound(SoundEvents.GENERIC_SPLASH, 1.4f, 0.4f);
            splash = 0.4f;
        } else {
            setHint("Parfait, continue comme ça", 0xFF9BE59B);
            progress += dt / 4.5f;
            if ((int) (elapsed * 2) != (int) ((elapsed - dt) * 2)) sound(SoundEvents.BUBBLE_COLUMN_BUBBLE_POP, 0.8f, 0.5f);
        }
        splash = Math.max(0f, splash - dt);
    }

    // ---- poêle : secouer de gauche à droite ----

    private float panTarget() {
        return 4.5f + 1.5f * Mth.sin(elapsed * 0.8f);
    }

    private void tickToss(int mx, float dt) {
        float inst = 0f;
        float ref = Math.min(width, height) * 0.30f;
        if (holding) {
            if (!Double.isNaN(lastX)) inst = (float) (Math.abs(mx - lastX) / Math.max(dt, 1e-3) / ref);
            lastX = mx;
        } else {
            lastX = Double.NaN;
        }
        speed = speed * 0.9f + inst * 0.1f;
        float t = panTarget(), lo = t - 1.8f, hi = t + 1.8f;
        if (!holding) {
            setHint("Maintiens le clic et secoue la poêle de gauche à droite", 0xFFE6E8EB);
            progress = Math.max(0f, progress - dt * 0.06f);
        } else if (speed < lo) {
            setHint("Secoue plus vite, ça accroche !", 0xFFFFB86B);
            progress = Math.max(0f, progress - dt * 0.06f);
        } else if (speed > hi) {
            setHint("Doucement, tout va tomber !", 0xFFFF8A80);
            progress = Math.max(0f, progress - dt * 0.22f);
        } else {
            setHint("Ça saute bien, continue", 0xFF9BE59B);
            progress += dt / 4.5f;
        }
        // Les ingrédients sautent quand on secoue au bon rythme
        float push = Math.min(1f, speed / Math.max(1f, hi));
        jump = Math.max(0f, jump - dt * 2.2f);
        if (push > 0.5f && jump <= 0f) {
            jump = 0.6f + push * 0.4f;
            sound(SoundEvents.FIRE_EXTINGUISH, 1.8f, 0.25f);
        }
    }

    // ---- planche : trancher au couteau ----

    /** Largeur de la rangée d'ingrédients sur la planche (en blocs). */
    private float rowWidth() {
        return Math.min(0.72f, 0.3f * Math.max(1, shown.size()) + 0.04f);
    }

    private float markX(int i) {
        return px - rowWidth() / 2f + rowWidth() * marks.get(i);
    }

    /** Coup de couteau à la position de la souris : sur le trait suivant = tranche, sinon raté. */
    private void chopAt(double mx) {
        chop = 1f;
        if (done >= marks.size()) return;
        float wx = px + toPlane(mx, viewY())[0];
        float gap = Math.abs(wx - markX(done));
        float tol = rowWidth() / (marks.size() + 1) * 0.35f;
        if (gap <= tol) {
            done++;
            progress = done / (float) marks.size();
            sound(SoundEvents.SHEEP_SHEAR, 1.1f + done * 0.06f, 0.7f);
            sound(SoundEvents.WOOD_HIT, 1.4f, 0.4f);
            setHint(done < marks.size() ? "Tchac ! Encore " + (marks.size() - done) : "Tchac !", 0xFF9BE59B);
        } else {
            misses++;
            shake = 0.25f;
            sound(SoundEvents.WOOD_HIT, 0.8f, 0.7f);
            setHint("À côté ! (" + misses + " / " + MAX_MISSES + ")", 0xFFFF8A80);
        }
    }

    private void tickCut(float dt) {
        if (done == 0 && misses == 0) setHint("Clique pour trancher sur le trait, de gauche à droite", 0xFFE6E8EB);
        chop = Math.max(0f, chop - dt * 5f);
        shake = Math.max(0f, shake - dt);
        for (int i = 0; i <= done && i < apart.length; i++) {
            // chaque tranche coupée glisse un peu sur la gauche
            float goal = (done - i) * 0.022f;
            apart[i] += (goal - apart[i]) * Math.min(1f, dt * 10f);
        }
    }

    /** Les ingrédients sur la planche, coupés en tranches qui s'écartent, les traits à couper et le couteau. */
    private void drawBoardItems(GuiGraphics g, Minecraft mc, int mx, int my) {
        PotBlockEntity pot = pot();
        if (pot == null) return;
        float row = rowWidth();
        float each = row / Math.max(1, shown.size());
        float shakeX = shake > 0f ? Mth.sin(elapsed * 90f) * shake * 8f : 0f;
        int n = marks.size();
        float sinT = Mth.sin(tilt * Mth.DEG_TO_RAD);
        int top = (int) (viewY() - each * scale * sinT * 0.8f) - 20, bottom = (int) (viewY() + each * scale * sinT * 0.8f) + 20;
        for (int s = 0; s <= n; s++) {
            // Tranche s : entre le trait s-1 et le trait s (les traits pas encore coupés ne séparent rien).
            float from = s == 0 ? -1f : marks.get(s - 1), to = s == n ? 2f : marks.get(s);
            if (s > done) {
                if (s > done + 1) continue;            // déjà dessinée avec la précédente
                to = 2f;
            }
            float off = -apart[Math.min(s, apart.length - 1)];
            int x0 = (int) (width / 2f + shakeX + (px - row / 2f + row * Math.max(-1f, from) - px + off) * scale);
            int x1 = (int) (width / 2f + shakeX + (px - row / 2f + row * Math.min(2f, to) - px + off) * scale);
            if (s == 0) x0 = 0;
            if (to >= 2f) x1 = width;
            g.enableScissor(Math.max(0, x0), Math.max(0, top), Math.min(width, x1), Math.min(height, bottom));
            beginView(g, shakeX + off * scale);
            for (int i = 0; i < shown.size(); i++) {
                PoseStack ps = g.pose();
                ps.pushPose();
                ps.translate(px - row / 2f + each * (i + 0.5f), py + 0.004f, pz);
                GrillRenderer.draw(mc.getItemRenderer(), shown.get(i), ps, g.bufferSource(), LightTexture.FULL_BRIGHT,
                        OverlayTexture.NO_OVERLAY, each * 1.05f, each * 1.05f, 1f, 1f, null, i);
                ps.popPose();
            }
            g.flush();
            g.pose().popPose();
            g.disableScissor();
        }
        // Traits à couper (le prochain clignote)
        for (int i = done; i < n; i++) {
            int sx = (int) (width / 2f + (markX(i) - px) * scale);
            boolean next = i == done;
            int col = next ? Ui.alpha(0xFFFFFF, 0.55f + 0.4f * Mth.sin(elapsed * 8f)) : 0x55FFFFFF;
            for (int y = top + 14; y < bottom - 14; y += 6) g.fill(sx, y, sx + 1, y + 3, col);
        }
        // Couteau : suit la souris en x, descend d'un coup quand on clique
        float[] p = toPlane(mx, viewY());
        float lift = 0.1f * (1f - chop) + 0.004f;
        beginView(g, shakeX);
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(px + p[0], py + lift, pz + 0.02f);
        // Lame dans la longueur du trait (manche vers nous), tranchant en bas, un peu tournée pour qu'on voie le plat de la lame.
        ps.mulPose(Axis.ZP.rotationDegrees(40f));
        ps.mulPose(Axis.XP.rotationDegrees(-90f));
        ps.scale(0.34f, 0.34f, 0.34f);
        ps.translate(0, -8.5f / 16f, 4.64f / 16f);
        ItemStack knife = new ItemStack(BuiltInRegistries.ITEM.get(KNIFE));
        mc.getItemRenderer().renderStatic(knife, ItemDisplayContext.NONE, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY,
                ps, g.bufferSource(), mc.level, 0);
        ps.popPose();
        g.flush();
        g.pose().popPose();
    }

    // ---- commun ----

    private void drawHud(GuiGraphics g) {
        int cx = width / 2;
        // Bandeau du haut : titre, conseil, temps restant
        Ui.smoothRound(g, cx - 130, 6, 260, 46, 10, 0xB0101216);
        Component t = Ui.modernBold(title.getString());
        g.drawString(font, t, cx - font.width(t) / 2, 12, 0xFFFFFFFF, false);
        Component h = Ui.modern(hint);
        g.drawString(font, h, cx - font.width(h) / 2, 25, hintColor, false);
        int bw = 200, bx = cx - bw / 2, by = 40;
        float left = Math.max(0f, 1f - elapsed / limit);
        Ui.smoothRound(g, bx, by, bw, 5, 2, 0x40FFFFFF);
        if (left > 0f) Ui.smoothRound(g, bx, by, Math.max(4, (int) (bw * left)), 5, 2, left < 0.25f ? 0xFFFF6B5E : 0xFFE6E8EB);
        // Préparation
        int py2 = height - 22;
        Ui.smoothRound(g, bx - 8, py2 - 14, bw + 16, 30, 8, 0xB0101216);
        Component pr = Ui.modern("Préparation");
        g.drawString(font, pr, cx - font.width(pr) / 2, py2 - 10, 0xFFB4B8BE, false);
        Ui.smoothRound(g, bx, py2 + 2, bw, 7, 3, 0x40FFFFFF);
        if (progress > 0.01f) Ui.smoothRound(g, bx, py2 + 2, Math.max(6, (int) (bw * Math.min(1f, progress))), 7, 3, 0xFF7BD389);
        if (kind == Qte.PLANCHE) {
            // Ratés restants
            for (int i = 0; i < MAX_MISSES; i++) {
                int x = bx + bw + 18 + i * 12;
                Ui.smoothRound(g, x, py2 + 1, 9, 9, 4, i < misses ? 0xFFFF6B5E : 0x40FFFFFF);
            }
        } else {
            // Jauge de vitesse : la zone verte bouge, il faut rester dedans.
            int gh = 120, gx = width - 46, gy = viewY() - gh / 2;
            float max = kind == Qte.MARMITE ? 14f : 10f;
            float tg = kind == Qte.MARMITE ? target() : panTarget();
            float band = kind == Qte.MARMITE ? 2.2f : 1.8f;
            Ui.smoothRound(g, gx - 8, gy - 8, 30, gh + 30, 8, 0xB0101216);
            g.fill(gx, gy, gx + 14, gy + gh, 0x40FFFFFF);
            int zTop = gy + gh - (int) (gh * Math.min(1f, (tg + band) / max));
            int zBot = gy + gh - (int) (gh * Math.max(0f, (tg - band) / max));
            g.fill(gx, zTop, gx + 14, zBot, 0xCC7BD389);
            int ny = gy + gh - (int) (gh * Math.min(1f, speed / max));
            g.fill(gx - 4, ny - 1, gx + 18, ny + 2, 0xFFFFFFFF);
            Component lb = Ui.modern(kind == Qte.MARMITE ? "Vitesse" : "Rythme");
            g.drawString(font, lb, gx + 7 - font.width(lb) / 2, gy + gh + 5, 0xFFB4B8BE, false);
        }
        if (endTimer >= 0) {
            float a = Math.min(1f, endTimer * 4f);
            Ui.smoothRound(g, cx - 120, viewY() - 18, 240, 36, 10, Ui.alpha(0x101216, 0.85f * a));
            String msg = endOk ? (kind == Qte.PLANCHE ? "Joli travail !" : "Parfait, la cuisson continue !")
                    : (kind == Qte.PLANCHE ? "Découpe ratée…" : "Raté… le plat est fichu.");
            Component m = Ui.modernBold(msg);
            g.drawString(font, m, cx - font.width(m) / 2, viewY() - 4, endOk ? 0xFF9BE59B : 0xFFFF8A80, false);
        }
    }

    private void setHint(String text, int color) {
        hint = text;
        hintColor = color;
    }

    private void end(boolean ok) {
        endTimer = 0f;
        endOk = ok;
        sound(ok ? SoundEvents.PLAYER_LEVELUP : SoundEvents.FIRE_EXTINGUISH, ok ? 1.6f : 0.8f, 0.5f);
    }

    private void finish(boolean ok) {
        if (sent) return;
        sent = true;
        PacketDistributor.sendToServer(new Qte.Result(pos, ok));
        onClose();
    }

    @Override
    public void removed() {
        // Fermé avant la fin (Échap) : c'est raté.
        if (!sent) {
            sent = true;
            PacketDistributor.sendToServer(new Qte.Result(pos, endTimer >= 0 && endOk));
        }
        activePos = null;
        activeSwirl = activeJump = 0f;
        hideItems = false;
        super.removed();
    }

    private static void sound(SoundEvent event, float pitch, float volume) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(event, pitch, volume));
    }
}
