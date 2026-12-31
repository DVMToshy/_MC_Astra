package fr.pandoramc.flore.client;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import com.mojang.math.Axis;

import fr.pandoramc.flore.Cueillette;
import fr.pandoramc.flore.FloreBlock;
import fr.pandoramc.mob.client.DepeceurClient;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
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
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Cueillette côté client. Le joueur vient contre la plante ({@link CueilleurClient} dessine ses gestes), rien n'est écrit à l'écran. Le mini-jeu, sans écran, à côté de la plante : maintenir le clic gauche tire (la jauge monte),
 * relâcher détend (elle descend). Dans la zone verte la plante sort peu à peu ; tout en haut la tige craque,
 * et après quelques craquements (3 au départ, réglable) elle casse. S'éloigner ou attendre trop longtemps = abandon, la plante reste.
 * Au couteau, comme au dépeçage : des lignes en pointillés en travers de la tige, la lame va et vient sur chacune, et un clic gauche
 * dans le vert la coupe. Trop de coupes ratées : la tige est abîmée. Une main tient la plante, l'autre coupe.
 */
public final class CueilletteClient {
    private static final float RISE = 0.85F, FALL = 0.7F, ZONE_HALF = 0.15F;
    /** Au couteau : durée d'un aller-retour de la lame, et premiers instants où le clic qui a lancé le mini-jeu ne compte pas. */
    private static final float LAME_S = 1.3F;
    private static final long GRACE_MS = 300;
    /** Distance à la tige où il s'installe, et temps pour y arriver. */
    private static final double PRES = 0.9, DEBOUT = 0.62;
    private static final int APPROCHE_TICKS = 40;
    /** Couleurs de l'aide, comme au dépeçage : tout va bien, attention, dernière chance. */
    private static final int BLANC = 0xD0FFFFFF, JAUNE = 0xF0FFC861, ROUGE = 0xF0E5484D, VERT = 0xFF3DDA6F;

    private static Game game = null;

    private CueilletteClient() {}

    public static void init() {
        Cueillette.opener = CueilletteClient::open;
        Cueillette.receiver = CueilleurClient::recevoir;
    }

    private static CueilleurClient.Vue mienne() {
        LocalPlayer me = Minecraft.getInstance().player;
        return me == null ? null : CueilleurClient.vue(me.getId());
    }

    /** Le serveur a arrêté sa cueillette. */
    static void arrete(BlockPos pos) {
        if (game != null && game.result < 0 && game.pos.equals(pos)) game = null;
    }

    /** Sa propre vue, sans attendre le serveur. */
    static void raconte(CueilleurClient.Vue v) {
        Game g = game;
        if (g == null || !g.pos.equals(v.pos)) return;
        v.butProgres = v.progres = g.progres;
        v.butTension = g.couteau ? g.lame(Util.getMillis()) : g.tension;
        if (!g.couteau) v.tension = g.tension;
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
        /** Au couteau : nombre de lignes, celles déjà coupées, puis milieu du vert de chacune ({@link Tige} dit où elles sont). */
        final boolean couteau;
        final int coupes;
        final float[] vert;
        int faites = 0;
        long coupeAt = startAt, flashAt = -10_000;
        boolean flashOk = false;
        /** Dernier tick où le clic gauche était enfoncé : le garder appuyé ne coupe qu'une fois. */
        int clic = -10;
        final long limitMs;
        /** Il avance jusqu'à la plante : ticks depuis le début, puis -1 une fois installé. */
        int approche = 0;
        /** Les touches de déplacement ont été relâchées depuis le début, et depuis combien de ticks on appuie de nouveau. */
        boolean relache = false;
        int bouge = 0;

        Game(Cueillette.Open p) {
            this.pos = p.pos();
            this.seconds = Math.max(10, p.ticks()) / 20F;
            this.zoneHalf = ZONE_HALF * p.zone() / 100F;
            this.speed = p.vitesse() / 100F;
            this.maxCracks = Math.max(1, p.craquements());
            this.limitMs = p.temps() * 1000L;
            this.coupes = p.coupes();
            this.couteau = coupes > 0;
            RandomSource random = RandomSource.create();
            this.phase = random.nextFloat() * 6.28F;
            vert = new float[coupes];
            for (int i = 0; i < coupes; i++) vert[i] = 0.25F + random.nextFloat() * 0.5F;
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
        Minecraft.getInstance().gui.setOverlayMessage(Component.empty(), false);
    }

    private static void send(Game g, int etape) {
        PacketDistributor.sendToServer(new Cueillette.Effort(g.pos, etape, Mth.clamp(g.progres, 0, 1),
                etape == Cueillette.OK ? g.cracks / (float) g.maxCracks : Mth.clamp(g.couteau ? g.lame(Util.getMillis()) : g.tension, 0, 1)));   // à la fin : part de coups ratés, pour la note
    }

    private static void end(Game g, boolean ok) {
        g.result = ok ? 1 : 0;
        g.endAt = Util.getMillis();
        CueilleurClient.finit(mienne(), ok ? Cueillette.OK : Cueillette.FAIL);
        send(g, ok ? Cueillette.OK : Cueillette.FAIL);
    }

    private static void play(SoundEvent sound, float volume, float pitch) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, volume));
    }

    /** La tige craque : on le voit sur la plante, et les autres aussi. */
    private static void rate(Game g) {
        CueilleurClient.Vue v = mienne();
        if (v != null) v.crackAt = Util.getMillis();
        g.flashAt = Util.getMillis();
        send(g, Cueillette.RATE);
    }

    /** Avance le mini-jeu, à chaque image (la jauge reste fluide). */
    private static void step(Game g, long now) {
        float dt = Math.min(0.1F, (now - g.last) / 1000F);
        g.last = now;
        if (g.result >= 0) return;
        if (g.couteau) return;
        Minecraft mc = Minecraft.getInstance();
        boolean pull = mc.screen == null && g.approche < 0 && now > g.slackUntil && mc.options.keyAttack.isDown();
        g.tension = Mth.clamp(g.tension + (pull ? RISE : -FALL) * g.speed * dt, 0, 1);
        if (g.inZone(now)) g.progres = Math.min(1, g.progres + dt / g.seconds);
        else g.progres = Math.max(0, g.progres - dt * 0.06F);
        if (g.tension >= 1) {
            g.cracks++;
            g.slackUntil = now + 450;
            g.tension = 0.35F;
            g.progres = Math.max(0, g.progres - 0.12F);
            rate(g);
            play(SoundEvents.BAMBOO_WOOD_BREAK, 0.7F, 1.5F);
            if (g.cracks >= g.maxCracks) end(g, false);
        }
        if (g.result < 0 && g.progres >= 1) end(g, true);
    }

    /** Clic gauche au couteau : la ligne est coupée si la lame est dans le vert. */
    private static void couper(Game g) {
        long now = Util.getMillis();
        if (g.result >= 0 || g.approche >= 0 || now - g.startAt < GRACE_MS) return;
        g.flashAt = now;
        g.flashOk = Math.abs(g.lame(now) - g.vert[g.faites]) <= Math.min(0.5F, g.zoneHalf * 0.87F);
        if (g.flashOk) {
            g.faites++;
            g.coupeAt = now;
            g.progres = g.faites / (float) g.coupes;
            play(SoundEvents.SHEEP_SHEAR, 0.9F, 1.2F);
            if (g.faites >= g.coupes) end(g, true);
        } else {
            g.cracks++;
            rate(g);
            play(SoundEvents.BAMBOO_WOOD_BREAK, 0.7F, 1.5F);
            if (g.cracks >= g.maxCracks) end(g, false);
        }
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        Game g = game;
        if (g == null) return;
        if (player == null || mc.level == null) {
            game = null;
            return;
        }
        long now = Util.getMillis();
        if (g.result >= 0) {
            if (now - g.endAt > 500) game = null;
            return;
        }
        if (!mc.level.getBlockState(g.pos).hasProperty(FloreBlock.CUEILLIE)) {   // cassée par quelqu'un d'autre
            game = null;
            CueilleurClient.finit(mienne(), Cueillette.ABANDON);
            return;
        }
        CueilleurClient.Vue v = mienne();
        boolean coince = v != null && g.approche >= 0 && !approche(g, player, v);
        // Couteau rangé, il s'éloigne, ou trop long : il lâche la plante, qui reste en place.
        if (coince || !player.isAlive() || g.couteau && Cueillette.knife(player) == null || g.bouge >= 5
                || player.distanceToSqr(Vec3.atCenterOf(g.pos)) > 6 * 6 || now - g.startAt > g.limitMs) {
            send(g, Cueillette.ABANDON);
            CueilleurClient.finit(v, Cueillette.ABANDON);
            game = null;
            return;
        }
        if (player.tickCount % 2 == 0) send(g, Cueillette.TIRE);
    }

    /** Il vient tout contre la plante (ou recule s'il est dessus) et pose son regard dessus. Faux : quelque chose le bloque. */
    private static boolean approche(Game g, LocalPlayer player, CueilleurClient.Vue v) {
        Vec3 prise = v.prise(), d = prise.subtract(player.position()).multiply(1, 0, 1);
        double loin = d.length(), veut = v.tige.sol ? PRES : DEBOUT, reste = loin - veut;
        Vec3 sens = loin > 0.05 ? d.scale(1 / loin) : Vec3.directionFromRotation(0, player.getYRot());
        boolean arrive = Math.abs(reste) < 0.06;
        if (!arrive) {
            Vec3 pas = sens.scale(Mth.clamp(reste, -0.14, 0.17));
            // Pas de chute : il ne passe pas au-dessus du vide.
            boolean vide = player.onGround() && player.level().noCollision(player, player.getBoundingBox().move(pas).expandTowards(0, -1.2, 0));
            if (!vide) player.move(MoverType.SELF, pas);
        }
        Vec3 oeil = player.position().add(0, v.genoux ? DepeceurClient.OEIL : player.getEyeHeight(), 0), r = v.tige.pied.add(new Vec3(v.tige.regard())).subtract(oeil);
        float yaw = (float) (Mth.atan2(r.z, r.x) * Mth.RAD_TO_DEG) - 90F, pitch = (float) (-Mth.atan2(r.y, r.horizontalDistance()) * Mth.RAD_TO_DEG);
        player.setYRot(player.getYRot() + Mth.wrapDegrees(yaw - player.getYRot()) * 0.3F);
        player.setXRot(Mth.lerp(0.3F, player.getXRot(), pitch));
        g.approche++;
        if (g.approche > 12 && (arrive || g.approche > APPROCHE_TICKS)) {
            if (loin > 1.7) return false;
            g.approche = -1;
            g.coupeAt = Util.getMillis();
        }
        return true;
    }

    /** Les mains sur la plante, on ne marche pas : appuyer de nouveau sur une touche de déplacement arrête la cueillette. */
    @SubscribeEvent
    public static void onMarche(MovementInputUpdateEvent event) {
        Game g = game;
        if (g == null || g.result >= 0) return;
        Input i = event.getInput();
        boolean marche = i.up || i.down || i.left || i.right;
        g.relache |= !marche;
        g.bouge = marche && g.relache ? g.bouge + 1 : 0;
        i.forwardImpulse = i.leftImpulse = 0;
        i.up = i.down = i.left = i.right = i.jumping = i.shiftKeyDown = false;
    }

    /** Pendant qu'on tire, la terre (ou le mur) s'effrite au pied de la plante ; au couteau, des brins de la tige tombent. */
    static void effects(ClientLevel level, CueilleurClient.Vue v) {
        RandomSource r = level.random;
        boolean knife = v.coupes > 0;
        float effort = knife ? v.taillade() : v.tension;
        if (effort < 0.25F || r.nextFloat() > effort * 0.7F) return;
        Direction out = FloreBlock.outward(v.state);
        BlockState ground = knife ? v.state : level.getBlockState(v.pos.relative(out.getOpposite()));
        if (ground.isAir()) return;
        Vec3 p = Vec3.atCenterOf(v.pos).relative(out, -0.46)
                .add((r.nextFloat() - 0.5) * 0.4, (r.nextFloat() - 0.5) * (out.getAxis().isVertical() ? 0.02 : 0.4), (r.nextFloat() - 0.5) * 0.4);
        level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, ground), p.x, p.y, p.z, out.getStepX() * 0.1, 0.05 + out.getStepY() * 0.05, out.getStepZ() * 0.1);
        if (knife) {
            if (r.nextInt(4) == 0) level.playLocalSound(v.pos, SoundEvents.GROWING_PLANT_CROP, net.minecraft.sounds.SoundSource.PLAYERS, 0.35F, 1.2F + effort * 0.4F, false);
        } else if (r.nextInt(7) == 0) {
            level.playLocalSound(v.pos, SoundEvents.ROOTED_DIRT_HIT, net.minecraft.sounds.SoundSource.PLAYERS, 0.5F, 0.7F + effort * 0.4F, false);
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

    // ---- l'aide, dessinée à côté de la plante ou sur la tige ----

    private static final int H = 76;
    /** Bas et haut de la jauge, ou les deux bouts de la ligne de coupe, à l'écran (null : pas visible). */
    private static float[] deA, deB;

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES && game != null) step(game, Util.getMillis());
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        deA = deB = null;
        Game g = game;
        CueilleurClient.Vue v = mienne();
        if (g == null || v == null || g.approche >= 0) return;
        Matrix4f m = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).mul(event.getPoseStack().last().pose());
        Vector3f pied = v.tige.pied.subtract(event.getCamera().getPosition()).toVector3f();
        if (g.couteau) {
            if (g.faites >= g.coupes || g.faites >= v.tige.lignes.length) return;
            deA = ecran(m, v.tige.ligne(g.faites, 0).add(pied));
            deB = ecran(m, v.tige.ligne(g.faites, 1).add(pied));
        } else {
            Vector3f milieu = new Vector3f(v.tige.dir).mul(v.tige.haut * 0.5F).add(pied);
            deA = ecran(m, milieu);
            deB = ecran(m, new Vector3f(v.tige.droite).mul(Mth.clamp(v.tige.large * 0.5F, 0.2F, 0.5F)).add(milieu));
        }
    }

    /** Un point du monde (par rapport à la caméra) à l'écran, en pixels d'interface. */
    private static float[] ecran(Matrix4f m, Vector3f p) {
        Vector4f v = m.transform(new Vector4f(p, 1F));
        var w = Minecraft.getInstance().getWindow();
        return v.w <= 0.05F ? null : new float[] {(v.x / v.w + 1) / 2 * w.getGuiScaledWidth(), (1 - v.y / v.w) / 2 * w.getGuiScaledHeight()};
    }

    /** Rien n'est écrit : le trait est blanc, jaune après une erreur, rouge quand la prochaine casse la tige. */
    private static int trait(Game g, long now) {
        if (g.cracks > 0 && !g.flashOk && now - g.flashAt < 250) return ROUGE;
        return g.cracks == 0 ? BLANC : g.cracks >= g.maxCracks - 1 ? ROUGE : JAUNE;
    }

    @SubscribeEvent
    public static void onGui(RenderGuiEvent.Post event) {
        Game g = game;
        if (g == null || g.result >= 0 || deA == null || deB == null) return;
        GuiGraphics gr = event.getGuiGraphics();
        long now = Util.getMillis();
        gr.pose().pushPose();
        if (g.couteau) {
            float dx = deB[0] - deA[0], dy = deB[1] - deA[1], w = Math.max(30, Mth.sqrt(dx * dx + dy * dy));
            gr.pose().translate((deA[0] + deB[0]) / 2, (deA[1] + deB[1]) / 2, 0);
            gr.pose().mulPose(Axis.ZP.rotation((float) Mth.atan2(dy, dx)));
            float zh = Math.min(0.5F, g.zoneHalf * 0.87F);
            regle(gr, w, g.vert[g.faites] - zh, g.vert[g.faites] + zh, g.lame(now), trait(g, now), BLANC);
        } else {
            float x = Mth.clamp(deB[0] + 12, 12, gr.guiWidth() - 12), y = Mth.clamp(deA[1], 12 + H / 2F, gr.guiHeight() - 60 - H / 2F);
            gr.pose().translate(x, y, 0);
            gr.pose().mulPose(Axis.ZP.rotationDegrees(-90));   // la gauche de la règle est en bas
            float z = g.zone(now);
            // Le repère : vert quand la plante vient, jaune s'il faut tirer, rouge juste avant de casser.
            regle(gr, H, z - g.zoneHalf, z + g.zoneHalf, g.tension, trait(g, now), g.inZone(now) ? VERT : g.tension > z ? ROUGE : JAUNE);
        }
        gr.pose().popPose();
    }

    /** Une ligne en pointillés, sa zone verte et son repère, de 0 à 1. */
    private static void regle(GuiGraphics gr, float w, float bas, float haut, float ici, int trait, int repere) {
        smooth(gr, -w / 2 - 1, -1, w + 2, 2, 0x50101410);
        for (float d = 0; d < w; d += 6) smooth(gr, d - w / 2, -0.5F, Math.min(3, w - d), 1, trait);
        float a = (Math.max(0, bas) - 0.5F) * w, b = (Math.min(1, haut) - 0.5F) * w, k = (ici - 0.5F) * w;
        smooth(gr, a, -4, b - a, 8, 0x6030A55E);
        smooth(gr, a, -4, 1, 8, 0xFF3DBA6F);
        smooth(gr, b - 1, -4, 1, 8, 0xFF3DBA6F);
        smooth(gr, k - 1, -7, 2, 14, 0xA0101410);
        smooth(gr, k - 0.5F, -7, 1, 14, repere);
    }

    /** Rectangle placé au pixel d'écran près (pas au pixel d'interface), pour un mouvement fluide. */
    private static void smooth(GuiGraphics gr, float x, float y, float w, float h, int color) {
        if (h <= 0 || w <= 0) return;
        gr.pose().pushPose();
        gr.pose().translate(x, y, 0);
        gr.pose().scale(w, h, 1);
        gr.fill(0, 0, 1, 1, color);
        gr.pose().popPose();
    }
}
