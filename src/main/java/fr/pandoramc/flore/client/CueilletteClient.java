package fr.pandoramc.flore.client;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.flore.Cueillette;
import fr.pandoramc.flore.FloreBlock;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Cueillette côté client. Le mini-jeu, sans écran, à côté de la plante : maintenir le clic gauche tire (la jauge monte),
 * relâcher détend (elle descend). Dans la zone verte la plante sort peu à peu ; tout en haut la tige craque,
 * et après quelques craquements (3 au départ, réglable) elle casse. S'éloigner ou attendre trop longtemps = abandon, la plante reste.
 * Au couteau, comme au dépeçage : des lignes en pointillés en travers de la tige, la lame va et vient sur chacune, et un clic gauche
 * dans le vert la coupe. Trop de coupes ratées : la tige est abîmée. Une main tient la plante, l'autre coupe.
 * La plante qui bouge et les bras qui tirent sont vus par tous les joueurs proches.
 */
public final class CueilletteClient {
    private static final float RISE = 0.85F, FALL = 0.7F, ZONE_HALF = 0.15F;
    /** Au couteau : durée d'un aller-retour de la lame, et premiers instants où le clic qui a lancé le mini-jeu ne compte pas. */
    private static final float LAME_S = 1.3F;
    private static final long GRACE_MS = 300;
    private static final long SORTIE_MS = 380, BRAS_MS = 220;
    /** Milieu du manche des couteaux, une fois placés en main (en blocs). */
    private static final Vector3f MANCHE = new Vector3f(0.14F, 0.15F, -0.04F);
    private static final float DEG = Mth.DEG_TO_RAD;

    private static Game game = null;

    private CueilletteClient() {}

    public static void init() {
        Cueillette.opener = CueilletteClient::open;
        Cueillette.receiver = CueilletteClient::see;
    }

    // ---- ce que voient les joueurs proches ----

    /** La cueillette d'un joueur : les valeurs affichées rejoignent en douceur celles reçues. */
    private static final class Vue {
        final BlockPos pos;
        final BlockState state;
        float progres, tension, butProgres, butTension;
        int etape = Cueillette.TIRE;
        final long startAt = Util.getMillis();
        long endAt = 0, crackAt = -10_000;

        Vue(BlockPos pos, BlockState state) {
            this.pos = pos;
            this.state = state;
        }

        /** Temps pendant lequel la plante reste dessinée après la fin. */
        boolean over(long now) {
            return etape != Cueillette.TIRE && now - endAt > (etape == Cueillette.OK ? SORTIE_MS : BRAS_MS);
        }
    }

    private static final Map<Integer, Vue> VUES = new HashMap<>();
    private static long lastFrame = 0;

    private static void see(Cueillette.Vue p) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        Vue v = VUES.get(p.entity());
        if (p.etape() != Cueillette.TIRE) {
            if (v == null || !v.pos.equals(p.pos())) return;
            v.etape = p.etape();
            v.endAt = Util.getMillis();
            v.butTension = 0;
            if (p.etape() == Cueillette.ABANDON) {
                v.butProgres = 0;
                if (isLocal(p.entity()) && game != null && game.result < 0 && game.pos.equals(p.pos())) game = null;
            }
            return;
        }
        if (v == null || !v.pos.equals(p.pos()) || v.etape != Cueillette.TIRE) {
            BlockState state = level.getBlockState(p.pos());
            if (!(state.getBlock() instanceof FloreBlock)) return;
            VUES.put(p.entity(), v = new Vue(p.pos(), state));
        }
        v.butProgres = p.progres();
        v.butTension = p.tension();
    }

    /**
     * Balancement de -1 à 1 ({@code speed} en radians par seconde). Calculé en double : l'horloge compte depuis l'allumage
     * de l'ordinateur, et en float les mouvements deviennent saccadés après quelques jours.
     */
    private static float wave(long now, double speed, double phase) {
        return (float) Math.sin(now / 1000.0 * speed + phase);
    }

    private static boolean isLocal(int entity) {
        LocalPlayer player = Minecraft.getInstance().player;
        return player != null && player.getId() == entity;
    }

    private static Vue pulling(LivingEntity entity) {
        if (VUES.isEmpty()) return null;
        Vue v = VUES.get(entity.getId());
        return v != null && v.etape == Cueillette.TIRE ? v : null;
    }

    // ---- mini-jeu ----

    private static final class Game {
        final BlockPos pos;
        final float seconds, phase;
        final long startAt = Util.getMillis();
        float tension = 0, progres = 0;
        int cracks = 0;
        /** -1 en cours, 1 réussi, 0 raté. */
        int result = -1;
        long endAt = 0, slackUntil = 0, last = startAt;

        final float zoneHalf, speed;
        final int maxCracks;
        /** Au couteau : nombre de lignes, celles déjà coupées, puis hauteur sur la tige, inclinaison et milieu du vert de chacune. */
        final boolean couteau;
        final int coupes;
        /** Le couteau tenu, dessiné sur la ligne. */
        final ItemStack lame;
        final float[] haut, pente, vert;
        int faites = 0;
        long coupeAt = startAt, flashAt = -10_000;
        boolean flashOk = false;
        /** Dernier tick où le clic gauche était enfoncé : le garder appuyé ne coupe qu'une fois. */
        int clic = -10;
        final long limitMs;

        Game(Cueillette.Open p) {
            this.pos = p.pos();
            this.seconds = Math.max(10, p.ticks()) / 20F;
            this.zoneHalf = ZONE_HALF * p.zone() / 100F;
            this.speed = p.vitesse() / 100F;
            this.maxCracks = Math.max(1, p.craquements());
            this.limitMs = p.temps() * 1000L;
            this.coupes = p.coupes();
            this.couteau = coupes > 0;
            LocalPlayer me = Minecraft.getInstance().player;
            InteractionHand main = me == null ? null : Cueillette.knife(me);
            this.lame = main == null ? ItemStack.EMPTY : me.getItemInHand(main).copy();
            RandomSource random = RandomSource.create();
            this.phase = random.nextFloat() * 6.28F;
            haut = new float[coupes];
            pente = new float[coupes];
            vert = new float[coupes];
            for (int i = 0; i < coupes; i++) {   // de haut en bas : la dernière détache la tige au pied
                haut[i] = coupes == 1 ? 0.2F : 0.5F - 0.42F * i / (coupes - 1);
                pente[i] = (random.nextFloat() - 0.5F) * 24F;
                vert[i] = 0.25F + random.nextFloat() * 0.5F;
            }
        }

        /** Milieu de la zone verte, qui se déplace lentement. */
        float zone(long now) {
            float t = (now - startAt) / 1000F * speed;
            return 0.58F + 0.12F * Mth.sin(t * 0.9F + phase) + 0.05F * Mth.sin(t * 2.1F + phase * 2);
        }

        /** Place de la lame sur la ligne (0 à 1) : un va-et-vient, un peu plus rapide à chaque coupe. */
        float lame(long now) {
            double t = (now - coupeAt) / 1000.0 / (LAME_S / speed * Math.pow(0.9, faites));
            return (float) (1 - Math.abs(2 * (t - Math.floor(t)) - 1));
        }

        boolean inZone(long now) {
            return Math.abs(tension - zone(now)) <= zoneHalf;
        }
    }

    private static void open(Cueillette.Open p) {
        game = new Game(p);
        hud();
    }

    private static void send(Game g, int etape) {
        PacketDistributor.sendToServer(new Cueillette.Effort(g.pos, etape, Mth.clamp(g.progres, 0, 1),
                etape == Cueillette.OK ? g.cracks / (float) g.maxCracks : Mth.clamp(g.tension, 0, 1)));   // à la fin : part de coups ratés, pour la note
    }

    private static void end(Game g, boolean ok) {
        g.result = ok ? 1 : 0;
        g.endAt = Util.getMillis();
        send(g, ok ? Cueillette.OK : Cueillette.FAIL);
    }

    private static void play(SoundEvent sound, float volume, float pitch) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, volume));
    }

    /** Avance le mini-jeu, à chaque image (la jauge reste fluide). */
    private static void step(Game g, long now) {
        float dt = Math.min(0.1F, (now - g.last) / 1000F);
        g.last = now;
        if (g.result >= 0) return;
        if (g.couteau) {   // la tension retombe après chaque coup de lame
            g.tension = Math.max(0, g.tension - dt * 1.8F);
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        boolean pull = mc.screen == null && now > g.slackUntil && mc.options.keyAttack.isDown();
        g.tension = Mth.clamp(g.tension + (pull ? RISE : -FALL) * g.speed * dt, 0, 1);
        if (g.inZone(now)) g.progres = Math.min(1, g.progres + dt / g.seconds);
        else g.progres = Math.max(0, g.progres - dt * 0.06F);
        if (g.tension >= 1) {
            g.cracks++;
            g.slackUntil = now + 450;
            g.tension = 0.35F;
            g.progres = Math.max(0, g.progres - 0.12F);
            Vue v = mc.player == null ? null : VUES.get(mc.player.getId());
            if (v != null) v.crackAt = now;
            play(SoundEvents.BAMBOO_WOOD_BREAK, 0.7F, 1.5F);
            if (g.cracks >= g.maxCracks) end(g, false);
        }
        if (g.result < 0 && g.progres >= 1) end(g, true);
    }

    /** Clic gauche au couteau : la ligne est coupée si la lame est dans le vert. */
    private static void couper(Game g) {
        long now = Util.getMillis();
        if (g.result >= 0 || now - g.startAt < GRACE_MS) return;
        g.flashAt = now;
        g.flashOk = Math.abs(g.lame(now) - g.vert[g.faites]) <= Math.min(0.5F, g.zoneHalf * 0.87F);
        g.tension = 1;
        if (g.flashOk) {
            g.faites++;
            g.coupeAt = now;
            g.progres = g.faites / (float) g.coupes;
            play(SoundEvents.SHEEP_SHEAR, 0.9F, 1.2F);
            if (g.faites >= g.coupes) end(g, true);
        } else {
            g.cracks++;
            LocalPlayer me = Minecraft.getInstance().player;
            Vue v = me == null ? null : VUES.get(me.getId());
            if (v != null) v.crackAt = now;
            play(SoundEvents.BAMBOO_WOOD_BREAK, 0.7F, 1.5F);
            if (g.cracks >= g.maxCracks) end(g, false);
        }
        hud();
    }

    private static void hud() {
        Game g = game;
        LocalPlayer player = Minecraft.getInstance().player;
        if (g == null || player == null || g.result >= 0) return;
        String text = "Maintiens le clic gauche pour tirer, reste dans le vert";
        if (g.couteau) {
            long left = Math.max(0, (g.limitMs - (Util.getMillis() - g.startAt) + 999) / 1000);
            text = "Coupes " + g.faites + "/" + g.coupes + "   Ratés " + "●".repeat(g.cracks) + "○".repeat(Math.max(0, g.maxCracks - g.cracks)) + "   " + left + " s   ·   clic gauche dans le vert";
        }
        player.displayClientMessage(Component.literal(text).withColor(0xEDEDED), true);
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            game = null;
            VUES.clear();
            return;
        }
        long now = Util.getMillis();
        for (Iterator<Map.Entry<Integer, Vue>> it = VUES.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            Vue v = e.getValue();
            boolean gone = v.etape == Cueillette.TIRE
                    && (mc.level.getEntity(e.getKey()) == null || !mc.level.getBlockState(v.pos).is(v.state.getBlock()));
            if (v.over(now) || gone) it.remove();
            else if (v.etape == Cueillette.TIRE) effects(mc.level, v, mc.level.getEntity(e.getKey()) instanceof LivingEntity who && Cueillette.knife(who) != null);
        }
        Game g = game;
        if (g == null) return;
        if (g.result >= 0) {
            if (now - g.endAt > 500) game = null;
            return;
        }
        if (!mc.level.getBlockState(g.pos).hasProperty(FloreBlock.CUEILLIE)) {   // cassée par quelqu'un d'autre
            game = null;
            return;
        }
        boolean far = player.distanceToSqr(Vec3.atCenterOf(g.pos)) > 6 * 6 || !player.isAlive();
        if (g.couteau && Cueillette.knife(player) == null) {
            send(g, Cueillette.ABANDON);
            player.displayClientMessage(Component.literal("Couteau rangé : cueillette abandonnée"), true);
            game = null;
            return;
        }
        if (far || now - g.startAt > g.limitMs) {
            send(g, Cueillette.ABANDON);
            player.displayClientMessage(Component.literal(far ? "Cueillette abandonnée" : "Trop long : la plante tient encore"), true);
            game = null;
            return;
        }
        if (player.tickCount % 4 == 0) send(g, Cueillette.TIRE);
        if (player.tickCount % 20 == 0) hud();
    }

    /** Pendant qu'on tire, la terre (ou le mur) s'effrite au pied de la plante ; au couteau, des brins de la tige tombent. */
    private static void effects(ClientLevel level, Vue v, boolean knife) {
        RandomSource r = level.random;
        if (v.tension < 0.25F || r.nextFloat() > v.tension * 0.7F) return;
        Direction out = FloreBlock.outward(v.state);
        BlockState ground = knife ? v.state : level.getBlockState(v.pos.relative(out.getOpposite()));
        if (ground.isAir()) return;
        Vec3 p = Vec3.atCenterOf(v.pos).relative(out, -0.46)
                .add((r.nextFloat() - 0.5) * 0.4, (r.nextFloat() - 0.5) * (out.getAxis().isVertical() ? 0.02 : 0.4), (r.nextFloat() - 0.5) * 0.4);
        level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, ground), p.x, p.y, p.z, out.getStepX() * 0.1, 0.05 + out.getStepY() * 0.05, out.getStepZ() * 0.1);
        if (knife) {
            if (r.nextInt(4) == 0) level.playLocalSound(v.pos, SoundEvents.GROWING_PLANT_CROP, net.minecraft.sounds.SoundSource.PLAYERS, 0.35F, 1.2F + v.tension * 0.4F, false);
        } else if (r.nextInt(7) == 0) {
            level.playLocalSound(v.pos, SoundEvents.ROOTED_DIRT_HIT, net.minecraft.sounds.SoundSource.PLAYERS, 0.5F, 0.7F + v.tension * 0.4F, false);
        }
    }

    /** Pendant le mini-jeu, les clics ne frappent pas et n'utilisent rien. */
    @SubscribeEvent
    public static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        if (game == null || event.isPickBlock()) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        LocalPlayer player = Minecraft.getInstance().player;
        if (!event.isAttack() || !game.couteau || player == null) return;
        boolean nouveau = player.tickCount - game.clic > 1;
        game.clic = player.tickCount;
        if (nouveau) couper(game);
    }

    /** Pas de contour de bloc pendant le mini-jeu (il resterait immobile autour de la plante qui bouge), ni jamais autour des buissons. */
    @SubscribeEvent
    public static void onHighlight(RenderHighlightEvent.Block event) {
        Minecraft mc = Minecraft.getInstance();
        if (game != null || mc.level != null && mc.level.getBlockState(event.getTarget().getBlockPos()).getBlock() instanceof FloreBlock b && !b.outlined()) event.setCanceled(true);
    }

    // ---- la plante qui bouge ----

    private static boolean onScreen = false;
    private static float scrX, scrY, scrR;
    /** Au couteau : pied de la plante à l'écran, et sa tige (direction et longueur). */
    private static float piedX, piedY, tigeX, tigeY, tigeL;

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) plants(event);
        else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) locate(event);
    }

    private static void plants(RenderLevelStageEvent event) {
        long now = Util.getMillis();
        float dt = Math.min(0.1F, (now - lastFrame) / 1000F);
        lastFrame = now;
        Minecraft mc = Minecraft.getInstance();
        if (game != null) step(game, now);
        if (VUES.isEmpty() || mc.level == null) return;
        Vec3 cam = event.getCamera().getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        for (Map.Entry<Integer, Vue> e : VUES.entrySet()) {
            Vue v = e.getValue();
            if (v.over(now) || v.etape == Cueillette.FAIL) continue;
            if (isLocal(e.getKey()) && game != null && game.result < 0) {   // sans attendre le serveur
                v.progres = game.progres;
                v.tension = game.tension;
            } else {
                float k = 1 - (float) Math.exp(-dt * 9);
                v.progres += (v.butProgres - v.progres) * k;
                v.tension += (v.butTension - v.tension) * k;
            }
            plant(event.getPoseStack(), buffers, mc, v, mc.level.getEntity(e.getKey()), cam, partial, now);
        }
        buffers.endBatch();
    }

    /** La plante tourne autour de son pied, s'étire quand on tire, se soulève peu à peu, puis sort vers le joueur. */
    private static void plant(PoseStack ps, MultiBufferSource buffers, Minecraft mc, Vue v, Entity who, Vec3 cam, float partial, long now) {
        Direction out = FloreBlock.outward(v.state);
        Vec3 foot = Vec3.atCenterOf(v.pos).relative(out, -0.5);
        float crack = Math.max(0, 1 - (now - v.crackAt) / 300F);
        boolean knife = who instanceof LivingEntity l && Cueillette.knife(l) != null;
        float lift = (knife ? 0.03F : 0.14F) * v.progres + (knife ? 0 : 0.03F * v.tension);   // coupée, elle ne sort pas de terre
        float swing = (2F + 5F * v.tension + 5F * v.progres + 14F * crack) * (v.etape == Cueillette.TIRE ? 1 : 0.3F);
        float scale = 1;
        Vec3 move = Vec3.ZERO;
        if (v.etape == Cueillette.OK && who != null) {
            float k = Mth.clamp((now - v.endAt) / (float) SORTIE_MS, 0, 1);
            float ease = k * k * (3 - 2 * k);
            Vec3 hand = who.getEyePosition(partial).add(0, -0.45, 0).add(who.getViewVector(partial).scale(0.35));
            move = hand.subtract(foot).scale(ease).add(0, 0.35 * Mth.sin(k * Mth.PI), 0);
            scale = 1 - 0.75F * ease;
        }
        ps.pushPose();
        ps.translate(foot.x - cam.x + move.x, foot.y - cam.y + move.y, foot.z - cam.z + move.z);
        ps.translate(out.getStepX() * lift, out.getStepY() * lift, out.getStepZ() * lift);
        float a = swing * wave(now, 11, 0), b = swing * 0.7F * wave(now, 7.3, 1);
        if (out.getAxis() != Direction.Axis.X) ps.mulPose(Axis.XP.rotationDegrees(out.getAxis() == Direction.Axis.Z ? 0 : a));
        if (out.getAxis() != Direction.Axis.Z) ps.mulPose(Axis.ZP.rotationDegrees(b));
        if (out.getAxis().isHorizontal()) {
            ps.mulPose(Axis.YP.rotationDegrees(a));
            if (out.getAxis() == Direction.Axis.Z) ps.mulPose(Axis.XP.rotationDegrees(b));
        }
        float stretch = scale * (1 + 0.10F * v.tension), thin = scale * (1 - 0.05F * v.tension);
        ps.scale(out.getAxis() == Direction.Axis.X ? stretch : thin, out.getAxis() == Direction.Axis.Y ? stretch : thin,
                out.getAxis() == Direction.Axis.Z ? stretch : thin);
        ps.translate(v.pos.getX() - foot.x, v.pos.getY() - foot.y, v.pos.getZ() - foot.z);
        BakedModel model = PousseModel.plant(mc.getBlockRenderer().getBlockModelShaper(), v.state);   // sans les racines : elles restent au sol
        RandomSource random = RandomSource.create();
        long seed = v.state.getSeed(v.pos);
        random.setSeed(seed);
        for (RenderType type : model.getRenderTypes(v.state, random, ModelData.EMPTY)) {
            mc.getBlockRenderer().getModelRenderer().tesselateBlock(mc.level, model, v.state, v.pos, ps, buffers.getBuffer(type),
                    false, random, seed, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, type);
        }
        ps.popPose();
    }

    // ---- la jauge ----

    /** Où est la plante à l'écran (en pixels d'interface). */
    private static void locate(RenderLevelStageEvent event) {
        onScreen = false;
        Game g = game;
        Minecraft mc = Minecraft.getInstance();
        if (g == null || mc.level == null) return;
        Vec3 c = Vec3.atCenterOf(g.pos).subtract(event.getCamera().getPosition());
        Vec3 left = new Vec3(event.getCamera().getLeftVector());
        Matrix4f m = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).mul(event.getPoseStack().last().pose());
        float[] p = project(m, c), q = project(m, c.subtract(left.scale(0.5)));
        if (p == null || q == null) return;
        float w = mc.getWindow().getGuiScaledWidth(), h = mc.getWindow().getGuiScaledHeight();
        scrX = (p[0] + 1) / 2 * w;
        scrY = (1 - p[1]) / 2 * h;
        scrR = Mth.clamp(Math.abs(q[0] - p[0]) / 2 * w, 18, 90);
        BlockState state = mc.level.getBlockState(g.pos);
        if (g.couteau && state.getBlock() instanceof FloreBlock) {
            Direction out = FloreBlock.outward(state);
            double size = Math.min(1.2, state.getShape(mc.level, g.pos).bounds().getSize() * 1.1);
            Vec3 foot = c.relative(out, -0.5);
            float[] a = project(m, foot), b = project(m, foot.relative(out, size));
            if (a == null || b == null) return;
            piedX = (a[0] + 1) / 2 * w;
            piedY = (1 - a[1]) / 2 * h;
            tigeX = (b[0] + 1) / 2 * w - piedX;
            tigeY = (1 - b[1]) / 2 * h - piedY;
            tigeL = Mth.sqrt(tigeX * tigeX + tigeY * tigeY);
            if (tigeL < 1) {   // vue dans l'axe de la tige
                tigeX = 0;
                tigeY = -1;
            } else {
                tigeX /= tigeL;
                tigeY /= tigeL;
            }
            tigeL = Math.max(tigeL, 46);
        }
        onScreen = true;
    }

    private static float[] project(Matrix4f m, Vec3 p) {
        Vector4f v = m.transform(new Vector4f((float) p.x, (float) p.y, (float) p.z, 1F));
        return v.w <= 0.05F ? null : new float[]{v.x / v.w, v.y / v.w};
    }

    private static final int H = 84, W = 10;

    @SubscribeEvent
    public static void onGui(RenderGuiEvent.Post event) {
        Game g = game;
        if (g == null || !onScreen) return;
        GuiGraphics gr = event.getGuiGraphics();
        long now = Util.getMillis();
        if (g.couteau) {
            lignes(g, gr, now);
            return;
        }
        int x = Mth.clamp(Math.round(scrX + scrR + 8), 8, gr.guiWidth() - W - 20);
        // la jauge et ses craquements restent au-dessus du texte d'aide
        int y = Mth.clamp(Math.round(scrY) - H / 2, 8, Math.max(8, gr.guiHeight() - 78 - H - (g.maxCracks + 2) / 3 * 6));
        boolean in = g.result < 0 && g.inZone(now);
        // jauge de tension : zone verte mobile, haut rouge
        gr.fill(x - 1, y - 1, x + W + 1, y + H + 1, 0xFF0E1210);
        gr.fill(x, y, x + W, y + H, 0xD02A302C);
        gr.fill(x, y, x + W, y + 7, 0xFFB23A3A);
        float z = g.zone(now);
        float haut = Math.min(1, z + g.zoneHalf), bas = Math.max(0, z - g.zoneHalf);
        smooth(gr, x, y + H * (1 - haut), W, H * (haut - bas), in ? 0xFF4FD58A : 0xFF2F8F5B);
        float ty = y + H * (1 - g.tension);
        smooth(gr, x - 3, ty - 1.5F, W + 6, 3, 0xFFFFFFFF);
        // avancée : la plante sort de terre
        int px = x + W + 5;
        gr.fill(px - 1, y - 1, px + 5, y + H + 1, 0xFF0E1210);
        gr.fill(px, y, px + 4, y + H, 0xD02A302C);
        smooth(gr, px, y + H * (1 - g.progres), 4, H * g.progres, 0xFFF1D27A);
        // craquements de la tige
        for (int i = 0; i < g.maxCracks; i++) {
            int cx = x + 1 + i % 3 * 6, cy = y + H + 4 + i / 3 * 6;
            gr.fill(cx - 1, cy, cx + 5, cy + 6, 0xFF0E1210);
            gr.fill(cx, cy + 1, cx + 4, cy + 5, i < g.cracks ? 0xFFE0565B : 0xFF4A524D);
        }
    }

    /** Au couteau : les lignes en travers de la tige, dessinées sur la plante. */
    private static void lignes(Game g, GuiGraphics gr, long now) {
        float w = Mth.clamp(scrR * 1.5F, 44, 110), half = w / 2;
        float angle = (float) Math.toDegrees(Math.atan2(tigeX, -tigeY));   // 0 : la tige monte à l'écran
        long since = now - g.flashAt;
        for (int i = 0; i < g.coupes; i++) {
            if (g.result == 0 && i >= g.faites) break;
            gr.pose().pushPose();
            gr.pose().translate(piedX + tigeX * tigeL * g.haut[i], piedY + tigeY * tigeL * g.haut[i], 0);
            // jamais la tête en bas : le vert et la lame restent dans le même sens quand la plante pend du plafond
            gr.pose().mulPose(Axis.ZP.rotationDegrees((Math.abs(angle) > 90 ? angle + 180 : angle) + g.pente[i]));
            float z = (g.vert[i] - 0.5F) * w, zh = Math.min(0.5F, g.zoneHalf * 0.87F) * w;
            if (i < g.faites) {   // entaille
                float e = Math.min(1, (now - (i == g.faites - 1 ? g.coupeAt : 0)) / 120F) * w * 0.3F;
                smooth(gr, -e, -1.5F, 2 * e, 3, 0xD0182A14);
                smooth(gr, -e + 1, -0.5F, 2 * e - 2, 1, 0xFFE4F2C0);
            } else if (i > g.faites) {
                for (float d = -half; d < half; d += 6) smooth(gr, d, -0.5F, 3, 1, 0x60FFFFFF);
            } else {
                for (float d = -half; d < half; d += 6) smooth(gr, d, -0.5F, 3, 1, 0xE0FFFFFF);
                float a = Math.max(-half, z - zh), b = Math.min(half, z + zh);
                smooth(gr, a, -4, b - a, 8, 0x7030A55E);
                smooth(gr, a, -4, 1, 8, 0xFF4FD58A);
                smooth(gr, b - 1, -4, 1, 8, 0xFF4FD58A);
                if (g.result < 0) {
                    float k = (g.lame(now) - 0.5F) * w;
                    smooth(gr, k - 1.5F, -8, 3, 16, 0xFF0E1210);
                    smooth(gr, k - 0.5F, -7, 1, 14, 0xFFFFFFFF);
                    if (!g.lame.isEmpty()) {
                        gr.pose().pushPose();
                        gr.pose().translate(k + 1, -20, 0);
                        gr.pose().scale(0.8F, 0.8F, 1);
                        gr.renderItem(g.lame, 0, 0);
                        gr.pose().popPose();
                    }
                }
                if (since < 250 && !g.flashOk) smooth(gr, -half, -5, w, 10, (int) (0x90 * (1 - since / 250F)) << 24 | 0xD0464B);
            }
            gr.pose().popPose();
        }
    }

    /** Rectangle placé au pixel d'écran près (pas au pixel d'interface), pour un mouvement fluide. */
    private static void smooth(GuiGraphics gr, float x, float y, float w, float h, int color) {
        if (h <= 0) return;
        gr.pose().pushPose();
        gr.pose().translate(x, y, 0);
        gr.pose().scale(w, h, 1);
        gr.fill(0, 0, 1, 1, color);
        gr.pose().popPose();
    }

    // ---- les bras ----

    /** Appelé à la fin de HumanoidModel.setupAnim : les deux bras tendus vers la plante, le corps qui tire en arrière. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        Vue v = pulling(entity);
        if (v == null) return;
        float shake = wave(Util.getMillis(), 22, 0) * 2.5F * v.tension;
        float bend = 16F * v.tension;
        InteractionHand knife = Cueillette.knife(entity);
        boolean knifeRight = rightSide(entity, knife);
        for (boolean right : new boolean[]{true, false}) {
            var arm = right ? model.rightArm : model.leftArm;
            float s = right ? 1 : -1;
            arm.xRot = model.head.xRot - (84F - bend + shake) * DEG;
            arm.yRot = model.head.yRot - s * (16F - 6F * v.tension) * DEG;
            arm.zRot = 0;
            if (knife != null) {   // une main tient la plante, l'autre fait aller et venir la lame
                arm.xRot = model.head.xRot - (right == knifeRight ? 62F - 9F * saw(v) : 84F) * DEG;
                arm.yRot = model.head.yRot - s * (right == knifeRight ? 20F + 7F * saw(v) : 16F) * DEG;
            }
        }
        if (model instanceof PlayerModel<?> pm) {
            pm.leftSleeve.copyFrom(model.leftArm);
            pm.rightSleeve.copyFrom(model.rightArm);
        }
    }

    private static boolean rightSide(LivingEntity entity, InteractionHand hand) {
        return hand != null && (entity.getMainArm() == HumanoidArm.RIGHT) == (hand == InteractionHand.MAIN_HAND);
    }

    /** Va-et-vient de la lame (-1 à 1), seulement quand on coupe. */
    private static float saw(Vue v) {
        return wave(Util.getMillis(), 13.3, 0) * Math.min(1, v.tension * 2.5F);
    }

    /**
     * 1re personne : les deux bras partent du bas de l'écran et se tendent vers la plante, puis reculent et tremblent en tirant.
     * Au couteau, une main tient la plante et l'autre serre le manche et fait aller et venir la lame.
     */
    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        AbstractClientPlayer player = Minecraft.getInstance().player;
        Vue v = player == null ? null : VUES.get(player.getId());
        if (v == null || v.etape == Cueillette.OK) return;
        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        long now = Util.getMillis();
        float crack = Math.max(0, 1 - (now - v.crackAt) / 300F);
        // les bras montent au début et redescendent à la fin, sans apparaître d'un coup
        float k = Mth.clamp((now - v.startAt) / (float) BRAS_MS, 0, 1);
        if (v.etape != Cueillette.TIRE) k = Math.min(k, 1 - Mth.clamp((now - v.endAt) / (float) BRAS_MS, 0, 1));
        k = k * k * (3 - 2 * k);
        PoseStack ps = event.getPoseStack();
        InteractionHand knife = Cueillette.knife(player);
        boolean knifeRight = rightSide(player, knife);
        ps.pushPose();
        ps.translate(0, -0.7F * (1 - k), 0.25F * (1 - k));
        for (boolean right : new boolean[]{true, false}) {
            float s = right ? 1 : -1;
            float shake = wave(now, 26, s) * 0.008F * v.tension;
            if (knife != null && right == knifeRight) {
                float saw = saw(v);
                Vector3f main = new Vector3f(s * (0.30F + 0.05F * saw), -0.36F + 0.04F * crack, -0.86F - 0.07F * saw);
                ps.pushPose();
                ps.translate(main.x, main.y, main.z);
                ps.mulPose(Axis.YP.rotationDegrees(s * 22F));
                ps.mulPose(Axis.ZP.rotationDegrees(s * 52F));
                ps.mulPose(Axis.XP.rotationDegrees(-30F));
                ps.mulPose(Axis.YP.rotationDegrees(-s * 65F));   // le plat de la lame vers le joueur
                ps.translate(-s * MANCHE.x, -MANCHE.y, -MANCHE.z);   // le manche au creux de la main
                Minecraft.getInstance().getEntityRenderDispatcher().getItemInHandRenderer().renderItem(player, player.getItemInHand(knife),
                        right ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND, !right,
                        ps, event.getMultiBufferSource(), event.getPackedLight());
                ps.popPose();
                arm(ps, event, player, right, main, new Vector3f(s * 0.72F, -0.95F, -0.30F));
                continue;
            }
            float back = 0.16F * v.tension + 0.10F * crack;
            Vector3f main = new Vector3f(s * (knife != null ? 0.24F : 0.21F) + shake, -0.33F - 0.05F * v.tension + shake, -1.0F + (knife != null ? 0.03F * v.tension : back));
            arm(ps, event, player, right, main, new Vector3f(s * 0.62F, -1.0F, -0.40F + (knife != null ? 0 : back)));
        }
        ps.popPose();
    }

    /** Bras du joueur, de son coude à sa main (positions devant la caméra). */
    private static void arm(PoseStack ps, RenderHandEvent event, AbstractClientPlayer player, boolean right, Vector3f main, Vector3f coude) {
        Vector3f dir = new Vector3f(main).sub(coude).normalize();
        ps.pushPose();
        ps.translate(main.x, main.y, main.z);
        ps.mulPose(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), dir));
        // dans le modèle, l'épaule est à 2 pixels et le bout de la main à 12, à 6 pixels du milieu du corps
        ps.translate((right ? 6 : -6) / 16F, -10.5F / 16F, 0);
        PlayerRenderer renderer = (PlayerRenderer) Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player);
        if (right) renderer.renderRightHand(ps, event.getMultiBufferSource(), event.getPackedLight(), player);
        else renderer.renderLeftHand(ps, event.getMultiBufferSource(), event.getPackedLight(), player);
        ps.popPose();
    }
}
