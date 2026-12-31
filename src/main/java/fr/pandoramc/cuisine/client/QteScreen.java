package fr.pandoramc.cuisine.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Mini-jeu de cuisine, vu de près avec les vrais modèles, sans le feu de camp :
 * marmite (vue de haut) = touiller en rond avec la cuillère en bois, ni trop lent ni trop vite ; seuls les ingrédients tournent ;
 * poêle = la secouer de gauche à droite (la poêle bouge, les ingrédients sautent) ;
 * planche = trancher au couteau, un coup (clic) sur chaque trait, de gauche à droite.
 */
public class QteScreen extends Screen {
    private static final ResourceLocation SPOON = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "cuillere_en_bois");
    private static final ResourceLocation KNIFE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "couteau_de_cuisine");
    private static final ResourceLocation MARMITE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "marmite");
    private static final ResourceLocation POELE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "poele");
    /** Centre (x, z) et rayon intérieur des modèles seuls, en pixels : marmite et poêle. */
    private static final float[] POT = {7.67f, 7.5f, 4.2f};
    private static final float[] PAN = {4.97f, 7.5f, 4.2f};
    /** La poêle est tournée pour que le manche vienne vers nous, en bas à droite. */
    private static final float PAN_YAW = -30f;

    private final BlockPos pos;
    private final int kind;
    private final List<ItemStack> shown = new ArrayList<>();
    private final ItemStack dish;
    private final float fill;
    private final float limit;
    private final Random random = new Random();
    /** Difficulté réglée par les administrateurs (Systèmes › Nourriture › Mini-jeux). */
    private final fr.pandoramc.food.FoodSettings.QteTuning tune = fr.pandoramc.food.FoodSettings.get().qteTuning();
    private final int maxMisses;

    private long last = System.nanoTime();
    private float elapsed, progress, speed, swirl, jump, splash, shake;
    /** Vitesse affichée sur la jauge de droite (suit la vraie vitesse en douceur). */
    private float gauge;
    /** Chemin fait par la cuillère depuis le dernier bruit (en radians). */
    private float stirred;
    private boolean holding, sent;
    private double lastAngle = Double.NaN, lastX = Double.NaN;
    private String hint = "";
    private int hintColor = 0xFFE6E8EB;
    private float endTimer = -1f;
    private boolean endOk;

    // Poêle : position et inclinaison de la poêle (elle suit la main)
    private float panX, panRoll, panVel;

    // Planche : positions des coupes (0..1 le long de la rangée), coupes faites, coup de couteau en cours
    private final List<Float> marks = new ArrayList<>();
    private int done, misses;
    private float chop;
    private final float[] apart;

    /** Petites choses en 2D : bulles, vapeur, gouttes, miettes. {x, y, vx, vy, âge, durée, taille, couleur (octet haut = sorte)} */
    private final List<float[]> bits = new ArrayList<>();

    // Vue : point regardé (en blocs, dans le modèle), échelle (pixels par bloc), inclinaison, rayon intérieur
    private float px, py, pz, scale, tilt, radius, ox;
    private BlockState viewState = Blocks.AIR.defaultBlockState();

    public static void open(Qte.Start start) {
        Minecraft.getInstance().setScreen(new QteScreen(start.pos(), start.kind()));
    }

    private QteScreen(BlockPos pos, int kind) {
        super(Component.literal(kind == Qte.MARMITE ? "Touille !" : kind == Qte.POELE ? "Fais sauter !" : "Découpe !"));
        this.pos = pos;
        this.kind = kind;
        var level = Minecraft.getInstance().level;
        ItemStack d = ItemStack.EMPTY;
        float f = 0.5f;
        if (level != null && level.getBlockEntity(pos) instanceof PotBlockEntity pot) {
            for (ItemStack s : pot.items()) if (!s.isEmpty()) shown.add(s);
            d = pot.dish();
            f = pot.level(0f);
            Block own = pot.getBlockState().getBlock();
            viewState = switch (kind) {
                case Qte.MARMITE -> block(MARMITE, own);
                case Qte.POELE -> block(POELE, own);
                default -> own.defaultBlockState();
            };
        }
        this.dish = d;
        this.fill = f;
        this.limit = kind == Qte.PLANCHE ? tune.cutTime() : kind == Qte.MARMITE ? tune.potTime() : tune.panTime();
        this.maxMisses = tune.cutMiss();
        int cuts = tune.cutCount() > 0 ? tune.cutCount() : Math.min(8, 3 + shown.size());
        for (int i = 1; i <= cuts; i++) marks.add(i / (float) (cuts + 1));
        this.apart = new float[cuts + 1];
    }

    private static BlockState block(ResourceLocation id, Block fallback) {
        Block b = BuiltInRegistries.BLOCK.get(id);
        return (b == Blocks.AIR ? fallback : b).defaultBlockState();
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

    private void setupView(PotBlockEntity pot) {
        int m = Math.min(width, height);
        switch (kind) {
            case Qte.MARMITE -> {
                px = POT[0] / 16f;
                pz = POT[1] / 16f;
                py = PotRenderer.dishTop(dish, true, fill);
                radius = POT[2] / 16f;
                tilt = 76f;
                scale = m * 0.24f / radius;
                ox = 0f;
            }
            case Qte.POELE -> {
                px = PAN[0] / 16f;
                pz = PAN[1] / 16f;
                py = 1.0f / 16f;
                radius = PAN[2] / 16f;
                tilt = 60f;
                scale = m * 0.25f / radius;
                ox = -24f;
            }
            default -> {
                PotBlock.Spec spec = pot.spec();
                px = (spec == null ? 8 : spec.x()) / 16f;
                pz = (spec == null ? 8 : spec.z()) / 16f;
                py = (spec == null ? 1 : spec.height()) / 16f;
                radius = (spec == null ? 4.2f : spec.radius()) / 16f;
                tilt = 60f;
                scale = Math.min(width * 0.8f / 0.9f, height * 0.62f / (0.6f * Mth.sin(tilt * Mth.DEG_TO_RAD) + 0.1f));
                ox = 0f;
            }
        }
    }

    private float sinT() {
        return Mth.sin(tilt * Mth.DEG_TO_RAD);
    }

    private float cosT() {
        return Mth.cos(tilt * Mth.DEG_TO_RAD);
    }

    private int viewY() {
        return height / 2 + 14;
    }

    /** Centre de la vue sur l'écran (la poêle est un peu décalée pour laisser la place au manche). */
    private float cx() {
        return width / 2f + ox;
    }

    /** Ce qui est déjà dessiné en 3D ne cache plus rien : la suite passe par-dessus. */
    private static void clearDepth(GuiGraphics g) {
        g.flush();
        RenderSystem.clear(256, Minecraft.ON_OSX);
    }

    /** Point de l'écran → point sur le plan regardé (en blocs, par rapport au point regardé). */
    private float[] toPlane(double mx, double my) {
        return new float[] {(float) (mx - cx()) / scale, (float) (my - viewY()) / (scale * sinT())};
    }

    /** Point du modèle (en blocs) → point de l'écran. */
    private float[] toScreen(float x, float y, float z) {
        float dx = x - px, dy = y - py, dz = z - pz;
        return new float[] {cx() + dx * scale, viewY() - (dy * cosT() - dz * sinT()) * scale};
    }

    private void beginView(GuiGraphics g, float sway) {
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(cx() + sway, viewY(), 400);
        ps.scale(scale, -scale, scale);
        ps.mulPose(Axis.XP.rotationDegrees(tilt));
        ps.translate(-px, -py, -pz);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        // Position exacte de la souris (pas arrondie au pixel de l'interface) : mouvements plus fluides
        Minecraft mc0 = Minecraft.getInstance();
        double mx = mc0.mouseHandler.xpos() * width / Math.max(1, mc0.getWindow().getScreenWidth());
        double my = mc0.mouseHandler.ypos() * height / Math.max(1, mc0.getWindow().getScreenHeight());
        long now = System.nanoTime();
        float dt = Math.min(0.1f, (now - last) / 1e9f);
        last = now;
        PotBlockEntity pot = pot();
        if (pot == null) {
            if (!sent) finish(false);
            return;
        }
        setupView(pot);
        if (endTimer < 0) {
            elapsed += dt;
            switch (kind) {
                case Qte.MARMITE -> tickStir(mx, my, dt);
                case Qte.POELE -> tickToss(mx, dt);
                default -> tickCut(dt);
            }
            if (progress >= 1f) end(true);
            else if (elapsed >= limit || misses >= maxMisses) end(false);
        } else {
            endTimer += dt;
            if (endTimer > 0.9f) finish(endOk);
        }
        gauge += (speed - gauge) * ease(dt, 0.1f);
        tickBits(dt);
        switch (kind) {
            case Qte.MARMITE -> drawPot(g, mx, my);
            case Qte.POELE -> drawPan(g);
            default -> drawBoard(g, mx);
        }
        drawBits(g);
        drawHud(g);
    }

    /** Ombre douce sous un objet, posée à la hauteur y (ovale aplati par l'inclinaison). */
    private void shadow(GuiGraphics g, float x, float y, float z, float rx, float rz, float alpha, float round) {
        float[] c = toScreen(x, y, z);
        for (int k = 0; k < 3; k++) {
            float grow = 1f + k * 0.04f;
            int w = (int) (rx * 2 * scale * grow), h = (int) (rz * 2 * scale * sinT() * grow);
            Ui.smoothRound(g, (int) c[0] - w / 2, (int) c[1] - h / 2, w, h, (int) (Math.min(w, h) / 2 * round), Ui.alpha(0x000000, alpha / (k + 1)));
        }
    }

    /** Lueur chaude sous l'ustensile : ça chauffe. */
    private void glow(GuiGraphics g, float x, float y, float z, float size) {
        float[] c = toScreen(x, y, z);
        int glow = (int) (size * scale);
        for (int k = 0; k < 4; k++) {
            int w = glow - k * glow / 5, h = (int) (w * sinT());
            Ui.smoothRound(g, (int) c[0] - w / 2, (int) c[1] - h / 2, w, h, h / 2,
                    Ui.alpha(0xFF8A2A, 0.05f + 0.02f * Mth.sin(elapsed * 6f + k)));
        }
    }

    private void renderBlock(GuiGraphics g, Minecraft mc) {
        mc.getBlockRenderer().renderSingleBlock(viewState, g.pose(), g.bufferSource(), LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
    }

    // ---- marmite : vue de haut, on touille ----

    private void drawPot(GuiGraphics g, double mx, double my) {
        Minecraft mc = Minecraft.getInstance();
        // Lueur chaude sous la marmite, puis son ombre
        glow(g, px, 0f, pz, radius * 3.2f);
        shadow(g, px, 0f, pz, radius * 1.35f, radius * 1.35f, 0.45f, 1f);
        Lighting.setupFor3DItems();
        beginView(g, 0f);
        PoseStack ps = g.pose();
        renderBlock(g, mc);
        PotRenderer.drawDish(mc.level, dish, true, fill, swirl, ps, g.bufferSource(), LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        g.flush();
        // Seuls les morceaux du dessus tournent avec la cuillère (plat sans morceaux en 3D : on montre les ingrédients)
        int n = PotRenderer.hasTop(dish, true) ? 0 : shown.size();
        for (int i = 0; i < n; i++) {
            float a = swirl * Mth.DEG_TO_RAD + i * Mth.TWO_PI / n;
            float ring = n == 1 ? radius * 0.25f : radius * (0.42f + 0.08f * (i % 2));
            ps.pushPose();
            ps.translate(px + Mth.cos(a) * ring, py + 0.004f + 0.003f * Mth.sin(elapsed * 4f + i * 1.7f), pz + Mth.sin(a) * ring);
            ps.mulPose(Axis.YP.rotationDegrees(-swirl * 1.4f + i * 67f));
            ps.mulPose(Axis.XP.rotationDegrees(Mth.sin(elapsed * 3f + i) * 6f));
            GrillRenderer.draw(mc.getItemRenderer(), shown.get(i), ps, g.bufferSource(), LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY,
                    radius * 0.75f, radius * 0.75f, 1f, 1f, null, i);
            ps.popPose();
        }
        ps.popPose();
        // La cuillère passe par-dessus le bord de la marmite
        clearDepth(g);
        beginView(g, 0f);
        drawSpoon(g, mc, mx, my);
        g.pose().popPose();
        g.flush();
        Lighting.setupFor3DItems();
    }

    /** La cuillère en bois : le cuilleron dans la soupe sous la souris, le manche qui vient vers nous. */
    private void drawSpoon(GuiGraphics g, Minecraft mc, double mx, double my) {
        float[] p = toPlane(mx, my);
        float d = Mth.sqrt(p[0] * p[0] + p[1] * p[1]);
        if (d > radius * 0.8f) {
            p[0] *= radius * 0.8f / d;
            p[1] *= radius * 0.8f / d;
        }
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(px + p[0], py + 0.004f, pz + p[1]);
        // Manche vers nous (on tient la cuillère), un peu en éventail selon le côté ; le creux du cuilleron vers le haut.
        float out = (float) Math.toDegrees(Math.atan2(p[0], radius * 1.6f));
        ps.mulPose(Axis.YP.rotationDegrees(out));
        ps.mulPose(Axis.XP.rotationDegrees(40f + (holding ? Mth.sin(elapsed * 14f) * 3f : 0f)));
        ps.mulPose(Axis.YP.rotationDegrees(-90f));
        ps.mulPose(Axis.ZP.rotationDegrees(180f));
        ps.scale(0.62f, 0.62f, 0.62f);
        ps.translate(0, -12.2f / 16f, 0.75f / 16f);
        ItemStack spoon = new ItemStack(BuiltInRegistries.ITEM.get(SPOON));
        mc.getItemRenderer().renderStatic(spoon, ItemDisplayContext.NONE, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY,
                ps, g.bufferSource(), mc.level, 0);
        ps.popPose();
        g.flush();
    }

    /** Vitesse visée (en radians par seconde) : elle bouge un peu, pour suivre le rythme. */
    private float target() {
        return (6.5f + 2f * Mth.sin(elapsed * 0.7f)) * tune.potSpeed() / 100f;
    }

    /** Demi-largeur de la zone verte (marmite) : elle suit la vitesse demandée et le réglage de largeur. */
    private float potBand() {
        return 2.2f * tune.potSpeed() / 100f * tune.potZone() / 100f;
    }

    private float panBand() {
        return 1.8f * tune.panSpeed() / 100f * tune.panZone() / 100f;
    }

    private void tickStir(double mx, double my, float dt) {
        float[] p = toPlane(mx, my);
        double dist = Math.sqrt(p[0] * p[0] + p[1] * p[1]);
        float inst = 0f;
        boolean edge = dist > radius * 1.1f, centre = dist < radius * 0.18f;
        if (holding && !edge && !centre) {
            double a = Math.atan2(p[1], p[0]);
            if (!Double.isNaN(lastAngle)) {
                double d = a - lastAngle;
                while (d > Math.PI) d -= Math.PI * 2;
                while (d < -Math.PI) d += Math.PI * 2;
                inst = (float) (Math.abs(d) / Math.max(dt, 1e-3));
                swirl += (float) Math.toDegrees(d) * 0.7f;
            }
            lastAngle = a;
            // La cuillère : un frottement à chaque demi-tour, et parfois un petit coup contre la paroi
            stirred += inst * dt;
            if (stirred > Math.PI) {
                stirred = 0f;
                sound(fr.pandoramc.cuisine.Sons.TOUILLE.get(), 0.9f + random.nextFloat() * 0.2f, 0.55f);
                if (dist > radius * 0.7f && random.nextInt(3) == 0) sound(fr.pandoramc.cuisine.Sons.TOC.get(), 0.9f + random.nextFloat() * 0.2f, 0.25f);
            }
        } else {
            lastAngle = Double.NaN;
        }
        // Moyenne sur environ un quart de seconde, quelle que soit la fluidité du jeu (images par seconde)
        speed += (inst - speed) * ease(dt, 0.25f);
        float t = target(), band = potBand(), lo = t - band, hi = t + band;
        boolean good = false;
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
            if (splash <= 0f) {
                sound(SoundEvents.GENERIC_SPLASH, 1.4f, 0.4f);
                // Gouttes qui sautent par-dessus le bord
                for (int i = 0; i < 8; i++) {
                    float a = random.nextFloat() * Mth.TWO_PI;
                    float[] s = toScreen(px + Mth.cos(a) * radius, py, pz + Mth.sin(a) * radius);
                    bits.add(new float[] {s[0], s[1], Mth.cos(a) * 60f, -60f - random.nextFloat() * 60f, 0f, 0.6f, 3f, 0xFF000000 | PotRenderer.sauce(dish)});
                }
            }
            splash = 0.4f;
        } else {
            setHint("Parfait, continue comme ça", 0xFF9BE59B);
            progress += dt / (tune.potHold() / 10f);
            good = true;
        }
        splash = Math.max(0f, splash - dt);
        // Bulles à la surface (plus quand on touille bien) et vapeur
        if (random.nextFloat() < dt * (good ? 9f : 4f)) {
            float a = random.nextFloat() * Mth.TWO_PI, r = Mth.sqrt(random.nextFloat()) * radius * 0.85f;
            float[] s = toScreen(px + Mth.cos(a) * r, py, pz + Mth.sin(a) * r);
            bits.add(new float[] {s[0], s[1], 0f, 0f, 0f, 0.5f + random.nextFloat() * 0.4f, 2f + random.nextFloat() * 3f, 0x00FFFFFF});
            if (good && random.nextInt(3) == 0) sound(SoundEvents.BUBBLE_COLUMN_BUBBLE_POP, 0.8f + random.nextFloat() * 0.4f, 0.35f);
        }
        if (random.nextFloat() < dt * 5f) {
            float a = random.nextFloat() * Mth.TWO_PI, r = random.nextFloat() * radius * 0.7f;
            float[] s = toScreen(px + Mth.cos(a) * r, py, pz + Mth.sin(a) * r);
            bits.add(new float[] {s[0], s[1], (random.nextFloat() - 0.5f) * 8f, -14f - random.nextFloat() * 10f, 0f, 1.6f, 8f + random.nextFloat() * 6f, 0x01FFFFFF});
        }
    }

    // ---- poêle : c'est la poêle qui bouge ----

    private float panTarget() {
        return (4.5f + 1.5f * Mth.sin(elapsed * 0.8f)) * tune.panSpeed() / 100f;
    }

    private void tickToss(double mx, float dt) {
        float inst = 0f;
        float ref = Math.min(width, height) * 0.30f;
        float vx = 0f;
        if (holding) {
            if (!Double.isNaN(lastX)) {
                vx = (float) ((mx - lastX) / Math.max(dt, 1e-3));
                inst = Math.abs(vx) / ref;
            }
            lastX = mx;
        } else {
            lastX = Double.NaN;
        }
        // Moyenne sur un aller-retour de poêle : la jauge ne saute pas à chaque changement de sens
        speed += (inst - speed) * ease(dt, 0.4f);
        // La poêle suit la main (un peu) et penche dans le sens du mouvement
        float goalX = holding ? Mth.clamp((float) ((mx - width / 2.0) / scale) * 0.45f, -0.12f, 0.12f) : 0f;
        panX += (goalX - panX) * Math.min(1f, dt * 14f);
        panVel += (vx - panVel) * ease(dt, 0.06f);
        float goalRoll = Mth.clamp(-panVel / ref * 3.5f, -12f, 12f);
        panRoll += (goalRoll - panRoll) * Math.min(1f, dt * 12f);
        float t = panTarget(), band = panBand(), lo = t - band, hi = t + band;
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
            progress += dt / (tune.panHold() / 10f);
        }
        float push = Math.min(1f, speed / Math.max(1f, hi));
        // Un saut, puis un petit temps posés dans la poêle avant le suivant
        jump = Math.max(-0.3f, jump - dt * 2.2f);
        if (push > 0.5f && jump <= -0.3f) {
            jump = 1f;
            sound(fr.pandoramc.cuisine.Sons.SAUT.get(), 0.92f + random.nextFloat() * 0.16f, 0.6f);
            // Gouttes d'huile qui grésillent
            for (int i = 0; i < 5; i++) {
                float a = random.nextFloat() * Mth.TWO_PI, r = random.nextFloat() * radius;
                float[] s = toScreen(px + panX + Mth.cos(a) * r, py, pz + Mth.sin(a) * r);
                bits.add(new float[] {s[0], s[1], (random.nextFloat() - 0.5f) * 80f, -50f - random.nextFloat() * 50f, 0f, 0.45f, 2f, 0xFFF3D27A});
            }
        }
        if (random.nextFloat() < dt * 4f) {
            float a = random.nextFloat() * Mth.TWO_PI, r = random.nextFloat() * radius * 0.8f;
            float[] s = toScreen(px + panX + Mth.cos(a) * r, py, pz + Mth.sin(a) * r);
            bits.add(new float[] {s[0], s[1], (random.nextFloat() - 0.5f) * 8f, -16f, 0f, 1.3f, 7f + random.nextFloat() * 5f, 0x01FFFFFF});
        }
    }

    private void drawPan(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        glow(g, px + panX, -0.3f, pz, radius * 3f);
        shadow(g, px + panX + 0.04f, -0.3f, pz, radius * 1.2f, radius * 1.1f, 0.28f, 1f);
        Lighting.setupFor3DItems();
        beginView(g, 0f);
        PoseStack ps = g.pose();
        // La poêle : décalée et penchée autour de son centre, manche vers nous
        ps.translate(px + panX, py, pz);
        ps.mulPose(Axis.ZP.rotationDegrees(panRoll));
        ps.mulPose(Axis.YP.rotationDegrees(PAN_YAW));
        ps.translate(-px, -py, -pz);
        renderBlock(g, mc);
        g.flush();
        PotBlockEntity pot = pot();
        float t = pot == null ? 0f : pot.progress(0f);
        float[] tint = {1f - 0.3f * t, 1f - 0.42f * t, 1f - 0.5f * t};
        boolean pieces = PotRenderer.hasPanTop(dish);
        if (pieces) PotRenderer.drawPanDish(mc.level, dish, jump, ps, g.bufferSource(), LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        int n = pieces ? 0 : shown.size();   // plat sans morceaux en 3D : on montre les ingrédients
        float size = n == 1 ? radius * 1.2f : n <= 3 ? radius * 0.9f : radius * 0.75f;
        float ring = n == 1 ? 0f : radius * 0.5f;
        for (int i = 0; i < n; i++) {
            float a = Mth.TWO_PI * i / n + 0.4f + elapsed * 0.25f;
            float j = Math.max(0f, jump - i * 0.06f);
            float h = j <= 0f ? 0f : Mth.sin(j * Mth.PI) * radius * (1.1f + 0.4f * (i % 2));
            ps.pushPose();
            ps.translate(px + Mth.cos(a) * ring, py + 0.004f + i * 0.003f + h, pz + Mth.sin(a) * ring);
            ps.mulPose(Axis.YP.rotationDegrees(i * 137.5f + 20f));
            ps.mulPose(Axis.XP.rotationDegrees(j * 360f * (i % 2 == 0 ? 1 : -1)));
            GrillRenderer.draw(mc.getItemRenderer(), shown.get(i), ps, g.bufferSource(), LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY,
                    size, size, 1f, 1f, tint, i);
            ps.popPose();
        }
        g.flush();
        ps.popPose();
        Lighting.setupFor3DItems();
    }

    // ---- planche : trancher au couteau ----

    private float rowWidth() {
        return Math.min(0.72f, 0.3f * Math.max(1, shown.size()) + 0.04f);
    }

    private float markX(int i) {
        return px - rowWidth() / 2f + rowWidth() * marks.get(i);
    }

    private void chopAt(double mx) {
        chop = 1f;
        if (done >= marks.size()) return;
        float wx = px + toPlane(mx, viewY())[0];
        float gap = Math.abs(wx - markX(done));
        float tol = rowWidth() / (marks.size() + 1) * Math.min(0.5f, 0.35f * tune.cutTol() / 100f);
        if (gap <= tol) {
            float[] s = toScreen(markX(done), py, pz);
            done++;
            progress = done / (float) marks.size();
            sound(SoundEvents.SHEEP_SHEAR, 1.1f + done * 0.06f, 0.7f);
            sound(SoundEvents.WOOD_HIT, 1.4f, 0.4f);
            setHint(done < marks.size() ? "Tchac ! Encore " + (marks.size() - done) : "Tchac !", 0xFF9BE59B);
            // Petits morceaux et gouttes de jus
            for (int i = 0; i < 9; i++) {
                int col = i % 3 == 0 ? 0xFFF4F1E4 : (i % 3 == 1 ? 0xFFB8D98A : 0xFFE36B5A);
                bits.add(new float[] {s[0] + (random.nextFloat() - 0.5f) * 6f, s[1] + (random.nextFloat() - 0.5f) * 20f,
                        (random.nextFloat() - 0.5f) * 90f, -40f - random.nextFloat() * 50f, 0f, 0.5f, 2f, col});
            }
        } else {
            misses++;
            shake = 0.25f;
            sound(SoundEvents.WOOD_HIT, 0.8f, 0.7f);
            setHint("À côté ! (" + misses + " / " + maxMisses + ")", 0xFFFF8A80);
        }
    }

    private void tickCut(float dt) {
        if (done == 0 && misses == 0) setHint("Clique pour trancher sur le trait, de gauche à droite", 0xFFE6E8EB);
        chop = Math.max(0f, chop - dt * 5f);
        shake = Math.max(0f, shake - dt);
        for (int i = 0; i <= done && i < apart.length; i++) {
            float goal = (done - i) * 0.022f;
            apart[i] += (goal - apart[i]) * Math.min(1f, dt * 10f);
        }
    }

    private void drawBoard(GuiGraphics g, double mx) {
        Minecraft mc = Minecraft.getInstance();
        float shakeX = shake > 0f ? Mth.sin(elapsed * 90f) * shake * 8f : 0f;
        shadow(g, px + shakeX / scale + 0.01f, 0f, pz + 0.035f, 0.45f, 0.29f, 0.26f, 0.2f);
        Lighting.setupFor3DItems();
        beginView(g, shakeX);
        renderBlock(g, mc);
        g.flush();
        g.pose().popPose();
        float row = rowWidth();
        float each = row / Math.max(1, shown.size());
        int n = marks.size();
        int top = (int) (viewY() - each * scale * sinT() * 0.8f) - 20, bottom = (int) (viewY() + each * scale * sinT() * 0.8f) + 20;
        for (int s = 0; s <= n; s++) {
            // Tranche s : entre le trait s-1 et le trait s (les traits pas encore coupés ne séparent rien).
            float from = s == 0 ? -1f : marks.get(s - 1), to = s == n ? 2f : marks.get(s);
            if (s > done) {
                if (s > done + 1) continue;
                to = 2f;
            }
            float off = -apart[Math.min(s, apart.length - 1)];
            int x0 = (int) (cx() + shakeX + (-row / 2f + row * Math.max(-1f, from) + off) * scale);
            int x1 = (int) (cx() + shakeX + (-row / 2f + row * Math.min(2f, to) + off) * scale);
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
        // Traits à couper (le prochain clignote), par-dessus la planche
        clearDepth(g);
        for (int i = done; i < n; i++) {
            int sx = (int) (cx() + shakeX + (markX(i) - px) * scale);
            boolean next = i == done;
            int col = next ? Ui.alpha(0xFFFFFF, 0.55f + 0.4f * Mth.sin(elapsed * 8f)) : 0x55FFFFFF;
            for (int y = top + 14; y < bottom - 14; y += 6) g.fill(sx, y, sx + 1, y + 3, col);
        }
        // Couteau : son ombre sur la planche, puis la lame qui descend d'un coup quand on clique
        float[] p = toPlane(mx, viewY());
        float lift = 0.1f * (1f - chop) + 0.004f;
        float[] sh = toScreen(px + p[0] + lift * 0.4f, py, pz + 0.02f);
        int sw = Math.max(2, (int) (0.035f * scale)), shh = (int) (0.4f * scale * sinT());
        Ui.smoothRound(g, (int) sh[0] - sw / 2, (int) sh[1] - shh / 2, sw, shh, sw / 2, Ui.alpha(0x000000, Math.max(0.08f, 0.22f - lift * 1.5f)));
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
        Lighting.setupFor3DItems();
    }

    // ---- petites choses en 2D ----

    private void tickBits(float dt) {
        for (int i = bits.size() - 1; i >= 0; i--) {
            float[] b = bits.get(i);
            b[4] += dt;
            if (b[4] >= b[5]) {
                bits.remove(i);
                continue;
            }
            int type = ((int) b[7]) >>> 24;
            b[0] += b[2] * dt;
            b[1] += b[3] * dt;
            if (type == 0xFF) b[3] += 260f * dt;          // gouttes et miettes : elles retombent
        }
    }

    private void drawBits(GuiGraphics g) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 900);
        for (float[] b : bits) {
            float life = b[4] / b[5];
            int col = (int) b[7], type = col >>> 24;
            if (type == 0x00) {
                if (kind == Qte.MARMITE) {
                    bubble(g, b, life);
                    continue;
                }
                // Bulle : grossit puis éclate
                int s = Math.max(1, (int) (b[6] * (0.5f + life)));
                int a = (int) (200 * (1f - life * life));
                Ui.smoothRound(g, (int) b[0] - s, (int) (b[1] - s * 0.6f), s * 2, (int) (s * 1.2f) + 1, s, (a << 24) | 0xFFF1E0);
            } else if (type == 0x01) {
                // Vapeur / fumée : monte et s'efface
                int s = Math.max(1, (int) (b[6] * (0.6f + life)));
                float a = 0.22f * Mth.sin(life * Mth.PI);
                Ui.smoothRound(g, (int) b[0] - s, (int) b[1] - s, s * 2, s * 2, s, Ui.alpha(0xFFFFFF, a));
            } else {
                int s = (int) b[6];
                g.fill((int) b[0] - s / 2, (int) b[1] - s / 2, (int) b[0] + s / 2 + 1, (int) b[1] + s / 2 + 1,
                        Ui.alpha(col & 0xFFFFFF, 1f - life * 0.6f));
            }
        }
        g.pose().popPose();
    }

    /** Bulle en gros pixels, de la couleur de la sauce : elle gonfle, brille en haut à gauche, puis éclate en miettes. */
    private void bubble(GuiGraphics g, float[] b, float life) {
        int sauce = PotRenderer.sauce(dish);
        float px1 = scale / 128f;                       // un pixel de la texture du plat
        float r = 1f + b[6] * 0.55f * Math.min(1f, life / 0.7f);
        boolean pop = life > 0.75f;
        int n = (int) r + 1;
        for (int i = -n; i <= n; i++) {
            for (int j = -n; j <= n; j++) {
                float d = Mth.sqrt(i * i + j * j);
                boolean rim = d > r - 0.7f;
                if (d > r + 0.3f || pop && (!rim || (i + j & 1) != 0)) continue;
                float t = !pop && r > 1.8f && i == -1 && j == -1 ? 2.2f : rim ? (i + j < 0 ? 1.35f : 0.62f) : 1.05f;
                int c = 0xFF000000 | Math.min(255, (int) ((sauce >> 16 & 255) * t)) << 16
                        | Math.min(255, (int) ((sauce >> 8 & 255) * t)) << 8 | Math.min(255, (int) ((sauce & 255) * t));
                fillF(g, b[0] + i * px1, b[1] + j * px1 * sinT(), px1, px1 * sinT(), c);
            }
        }
    }

    // ---- commun ----

    private void drawHud(GuiGraphics g) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 950);
        int cx = width / 2;
        Ui.smoothRound(g, cx - 130, 6, 260, 46, 10, 0xB0101216);
        Component t = Ui.modernBold(title.getString());
        g.drawString(font, t, cx - font.width(t) / 2, 12, 0xFFFFFFFF, false);
        Component h = Ui.modern(hint);
        g.drawString(font, h, cx - font.width(h) / 2, 25, hintColor, false);
        int bw = 200, bx = cx - bw / 2, by = 40;
        float left = Math.max(0f, 1f - elapsed / limit);
        Ui.smoothRound(g, bx, by, bw, 5, 2, 0x40FFFFFF);
        if (left > 0f) Ui.smoothRound(g, bx, by, Math.max(4, (int) (bw * left)), 5, 2, left < 0.25f ? 0xFFFF6B5E : 0xFFE6E8EB);
        int py2 = height - 22;
        Ui.smoothRound(g, bx - 8, py2 - 14, bw + 16, 30, 8, 0xB0101216);
        Component pr = Ui.modern("Préparation");
        g.drawString(font, pr, cx - font.width(pr) / 2, py2 - 10, 0xFFB4B8BE, false);
        Ui.smoothRound(g, bx, py2 + 2, bw, 7, 3, 0x40FFFFFF);
        if (progress > 0.01f) Ui.smoothRound(g, bx, py2 + 2, Math.max(6, (int) (bw * Math.min(1f, progress))), 7, 3, 0xFF7BD389);
        if (kind == Qte.PLANCHE) {
            for (int i = 0; i < maxMisses; i++) {
                int x = bx + bw + 18 + i * 12;
                Ui.smoothRound(g, x, py2 + 1, 9, 9, 4, i < misses ? 0xFFFF6B5E : 0x40FFFFFF);
            }
        } else {
            // Jauge de vitesse : la zone verte bouge, il faut rester dedans.
            // Positions en fractions de pixel : la zone et le curseur glissent au lieu de sauter.
            int gh = 120, gx = width - 46, gy = viewY() - gh / 2;
            float tg = kind == Qte.MARMITE ? target() : panTarget();
            float band = kind == Qte.MARMITE ? potBand() : panBand();
            // Haut de la jauge : 14 (marmite) / 10 (poêle) avec les réglages normaux, sinon assez pour voir toute la zone.
            float sp = (kind == Qte.MARMITE ? tune.potSpeed() : tune.panSpeed()) / 100f;
            float max = Math.max((kind == Qte.MARMITE ? 14f : 10f) * sp, ((kind == Qte.MARMITE ? 8.5f : 6f) * sp + band) * 1.15f);
            Ui.smoothRound(g, gx - 8, gy - 8, 30, gh + 30, 8, 0xB0101216);
            g.fill(gx, gy, gx + 14, gy + gh, 0x40FFFFFF);
            float zTop = gy + gh - gh * Math.min(1f, (tg + band) / max);
            float zBot = gy + gh - gh * Math.max(0f, (tg - band) / max);
            fillF(g, gx, zTop, 14, zBot - zTop, 0xCC7BD389);
            float ny = gy + gh - gh * Mth.clamp(gauge / max, 0f, 1f);
            fillF(g, gx - 4, ny - 1.5f, 22, 3, 0xFFFFFFFF);
            Component lb = Ui.modern(kind == Qte.MARMITE ? "Vitesse" : "Rythme");
            g.drawString(font, lb, gx + 7 - font.width(lb) / 2, gy + gh + 5, 0xFFB4B8BE, false);
        }
        if (endTimer >= 0) {
            float a = Math.min(1f, 0.5f + endTimer * 4f);
            Ui.smoothRound(g, cx - 120, viewY() - 18, 240, 36, 10, Ui.alpha(0x101216, 0.85f * a));
            String msg = endOk ? (kind == Qte.PLANCHE ? "Joli travail !" : "Parfait, la cuisson continue !")
                    : (kind == Qte.PLANCHE ? "Découpe ratée…" : "Raté… le plat est fichu.");
            Component m = Ui.modernBold(msg);
            g.drawString(font, m, cx - font.width(m) / 2, viewY() - 4, endOk ? 0xFF9BE59B : 0xFFFF8A80, false);
        }
        g.pose().popPose();
    }

    /** Part du chemin à faire en dt secondes pour suivre une valeur (lissage qui ne dépend pas des images par seconde). */
    private static float ease(float dt, float tau) {
        return 1f - (float) Math.exp(-dt / tau);
    }

    /** Rectangle plein à une position en fractions de pixel. */
    private static void fillF(GuiGraphics g, float x, float y, float w, float h, int color) {
        if (w <= 0f || h <= 0f) return;
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(x, y, 0f);
        ps.scale(w, h, 1f);
        g.fill(0, 0, 1, 1, color);
        ps.popPose();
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
        super.removed();
    }

    private static void sound(SoundEvent event, float pitch, float volume) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(event, pitch, volume));
    }
}
