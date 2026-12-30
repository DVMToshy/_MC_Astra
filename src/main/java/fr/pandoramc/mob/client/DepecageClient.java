package fr.pandoramc.mob.client;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;


import fr.pandoramc.mob.Corps;
import fr.pandoramc.mob.Morts;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Mini-jeu de dépeçage joué directement sur le cadavre, sans écran (Ethan) : une ligne de coupe en
 * pointillés est dessinée sur le corps, face au joueur, avec sa zone verte ; le couteau monte et descend
 * le long de la ligne, tenu par le joueur à genoux ({@link DepeceurClient}). Clic gauche quand il passe dans le vert = une entaille. 3 ratés ou le temps écoulé :
 * le corps est abîmé. Après chaque coupe, il faut maintenir le clic : la peau se décolle jusqu'à l'entaille ({@link PeauClient}). Bouger ou lâcher le couteau = abandon (on peut recommencer).
 * Les coupes, ratés et le temps s'affichent dans la barre d'action.
 */
public final class DepecageClient {
    private static final int MAX_MISSES = 3;
    /** Couteau de chasse : zone verte ×1,5, lame 30 % plus lente, un raté de plus. */
    private static final float HUNT_ZONE = 1.5F, HUNT_SLOW = 1.3F;
    private static final long LIMIT_MS = 60_000;
    private static final float BASE_PERIOD = 1.5F;
    private static final float ZONE_HALF = 0.13F;
    /** Les premiers instants, on ignore les clics (celui qui a lancé le mini-jeu). */
    private static final long GRACE_MS = 300;

    /** Temps pour décoller la peau d'une coupe à la suivante. */
    private static final float TIRE_MS = 1100;

    /** Le vide qu'il laisse devant ses genoux. */
    private static final double RECUL = 0.3;

    private static Game game = null;

    private DepecageClient() {}

    private static final class Game {
        final int entity, cuts, maxMisses;
        final boolean hunting;
        final float zoneHalf;
        final long startAt = Util.getMillis();
        final float[] lineX, zone;
        int done = 0, misses = 0;
        long cutAt = startAt;
        /** -1 en cours, 1 réussi, 0 raté ; affiché un instant avant de disparaître. */
        int result = -1;
        long endAt = 0, flashAt = -10_000;
        boolean flashOk = false, sent = false;
        /** Les touches de déplacement ont été relâchées depuis le début, et depuis combien de ticks on appuie de nouveau. */
        boolean relache = false;
        int bouge = 0;
        /** La peau se dépèce ; {@code tire} : on est en train de la décoller, de {@code peau0} à {@code peau1}. */
        final boolean peau;
        boolean tire = false;
        /** Le clic qui tirait la peau n'est pas encore relâché : il ne coupe pas. */
        boolean garde = false;
        float peau0, peau1, avance;
        long image;

        Game(int entity, int cuts, boolean hunting, int faits, boolean peau, boolean versGauche) {
            this.entity = entity;
            this.cuts = Math.max(1, cuts);
            this.hunting = hunting;
            this.maxMisses = MAX_MISSES + (hunting ? 1 : 0);
            this.zoneHalf = ZONE_HALF * (hunting ? HUNT_ZONE : 1F);
            this.peau = peau;
            this.done = Math.min(faits, this.cuts - 1);
            lineX = new float[this.cuts];
            zone = new float[this.cuts];
            var random = new java.util.Random(entity * 31L + startAt);
            for (int i = 0; i < this.cuts; i++) {
                lineX[i] = (i + 1) / (this.cuts + (peau ? 0.4F : 1F));
                if (peau && versGauche) lineX[i] = 1 - lineX[i];
                zone[i] = 0.25F + random.nextFloat() * 0.5F;
            }
        }

        /** Position du couteau le long de la ligne (0 = haut, 1 = bas), va-et-vient régulier. */
        float blade(long now) {
            float period = BASE_PERIOD * (hunting ? HUNT_SLOW : 1F) * (float) Math.pow(0.88, done);
            float t = ((now - cutAt) / 1000F) / period;
            float f = t - (float) Math.floor(t);
            return 1F - Math.abs(2F * f - 1F);
        }
    }

    public static void open(Corps.Open open) {
        if (game != null && game.result < 0) send(game, Corps.ABANDON);
        if (open.hunting() == 2) {
            BoucherClient.open(open);
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !(mc.level.getEntity(open.entity()) instanceof LivingEntity body)) return;
        Silhouette.Place place = Silhouette.place(body, mc.player);
        if ((place == null ? Corps.ecart(mc.player, body) : place.ecart()) > Corps.PORTEE) {
            PacketDistributor.sendToServer(new Corps.Done(open.entity(), Corps.ABANDON));
            mc.player.displayClientMessage(Component.literal(Corps.TROP_LOIN), true);
            game = null;
            return;
        }
        boolean peau = PeauClient.prepare(body);
        Vec3 vers = body.position().subtract(mc.player.position());
        Vector3f gauche = new Vector3f((float) vers.z, 0, (float) -vers.x);
        if (peau) PeauClient.sens(open.entity(), gauche);
        game = new Game(open.entity(), open.cuts(), open.hunting() != 0, open.faits(), peau, peau && PeauClient.versGauche(open.entity(), gauche));
        game.misses = Math.clamp(open.rates(), 0, game.maxMisses - 1);
        DepeceurClient.commence(open.entity());
        hud();
    }

    private static void send(Game g, int what) {
        if (g.sent) return;
        g.sent = true;
        PacketDistributor.sendToServer(new Corps.Done(g.entity, what));
    }

    private static LivingEntity body(Game g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        Entity e = mc.level.getEntity(g.entity);
        return e instanceof LivingEntity l && !l.isRemoved() ? l : null;
    }

    private static void end(Game g, boolean ok) {
        g.result = ok ? 1 : 0;
        g.endAt = Util.getMillis();
        DepeceurClient.finit();
        send(g, ok ? Corps.OK : Corps.FAIL);
        hud();
    }

    private static void cut(Game g) {
        long now = Util.getMillis();
        if (g.result >= 0 || g.tire || g.garde || now - g.startAt < GRACE_MS) return;
        boolean ok = Math.abs(g.blade(now) - g.zone[g.done]) <= g.zoneHalf;
        g.flashAt = now;
        g.flashOk = ok;
        if (ok) {
            Vector3f milieu = entaille(g);
            g.cutAt = now;
            if (g.peau) {
                // La peau viendra jusqu'à l'entaille, et jusqu'au bout pour la dernière.
                g.tire = true;
                g.image = now;
                g.avance = 0;
                g.peau0 = PeauClient.part(g.entity);
                float reste = (1 - g.peau0) / (g.cuts - g.done);
                g.peau1 = g.done + 1 >= g.cuts ? 1 : Math.clamp(milieu == null ? 0 : PeauClient.part(g.entity, milieu), g.peau0 + reste * 0.6F, g.peau0 + reste * 1.4F);
            } else g.done++;
            play(SoundEvents.SHEEP_SHEAR, 1.2F);
            if (!g.peau && g.done >= g.cuts) end(g, true);
        } else {
            g.misses++;
            DepeceurClient.derape();
            play(SoundEvents.SLIME_SQUISH_SMALL, 0.7F);
            if (g.misses >= g.maxMisses) end(g, false);
        }
        hud();
    }

    /** Tant qu'on maintient le clic, la peau se décolle. */
    private static void tire(Game g) {
        long now = Util.getMillis();
        float dt = Math.min(100, now - g.image);
        g.image = now;
        if (now - g.cutAt < 300 || !Minecraft.getInstance().options.keyAttack.isDown()) return;
        g.avance = Math.min(1, g.avance + dt / TIRE_MS);
        PeauClient.tire(g.entity, Mth.lerp(g.avance, g.peau0, g.peau1));
        if (g.avance < 1) return;
        g.tire = false;
        g.garde = true;
        g.done++;
        g.cutAt = now;
        play(SoundEvents.ARMOR_EQUIP_LEATHER.value(), 0.8F);
        raconte(g);
        if (g.done >= g.cuts) end(g, true);
        hud();
    }

    private static void raconte(Game g) {
        DepeceurClient.tire(g.entity, PeauClient.part(g.entity), PeauClient.sens(g.entity, new Vector3f(1, 0, 0)), g.done);
    }

    private static void play(SoundEvent sound, float pitch) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch));
    }

    /** Coupes, ratés et temps restant, dans la barre d'action. */
    private static void hud() {
        Game g = game;
        LocalPlayer player = Minecraft.getInstance().player;
        if (g == null || player == null) return;
        String text;
        if (g.result == 1) text = "Dépecé !";
        else if (g.result == 0) text = "Corps abîmé";
        else {
            StringBuilder dots = new StringBuilder();
            for (int i = 0; i < g.maxMisses; i++) dots.append(i < g.misses ? "●" : "○");
            long left = Math.max(0, (LIMIT_MS - (Util.getMillis() - g.startAt) + 999) / 1000);
            text = "Coupes " + g.done + "/" + g.cuts + "   Ratés " + dots + "   " + left + " s   ·   " + (g.tire ? "maintiens le clic : tire la peau" : "clic gauche dans le vert");
        }
        player.displayClientMessage(Component.literal(text).withColor(g.result == 0 ? 0xF0A0A4 : g.result == 1 ? 0x9FE3BF : 0xEDEDED), true);
    }

    private static boolean holdsKnife(LocalPlayer p) {
        return Corps.isKnife(p.getMainHandItem()) || Corps.isKnife(p.getOffhandItem());
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Game g = game;
        if (g == null) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            game = null;
            return;
        }
        g.garde &= mc.options.keyAttack.isDown();
        long now = Util.getMillis();
        if (g.result >= 0) {
            if (now - g.endAt > 1200) game = null;
            return;
        }
        LivingEntity body = body(g);
        if (body == null) {
            // Le corps a disparu (temps écoulé, quelqu'un d'autre…) : rien à envoyer.
            g.sent = true;
            DepeceurClient.finit();
            game = null;
            return;
        }
        if (Corps.ecart(player, body) > Corps.PORTEE + Corps.DEPASSE + Corps.MARGE || !holdsKnife(player) || g.bouge >= 5) {
            send(g, Corps.ABANDON);
            player.displayClientMessage(Component.literal("Dépeçage abandonné"), true);
            DepeceurClient.finit();
            game = null;
            return;
        }
        if (now - g.startAt > LIMIT_MS) {
            end(g, false);
            return;
        }
        // Il s'agenouille devant le corps, pas dedans, et son regard va dessus.
        Silhouette.Place place = now - g.startAt < 700 ? Silhouette.place(body, player) : null;
        approche(player, place, place == null ? null : place.milieu(), 0.3F);
        if (g.tire && g.avance > 0 && mc.options.keyAttack.isDown()) {
            if (player.tickCount % 2 == 0) raconte(g);
            if (player.tickCount % 8 == 0) play(SoundEvents.HONEY_BLOCK_SLIDE, 0.8F);
        }
        if (player.tickCount % 4 == 0) hud();
    }

    /** Il recule s'il est trop près du corps, et tourne son regard vers {@code cible}. */
    static void approche(LocalPlayer player, Silhouette.@Nullable Place place, @Nullable Vec3 cible, float vite) {
        if (place != null) {
            Vec3 loin = player.position().subtract(place.milieu()).multiply(1, 0, 1);
            if (place.ecart() < RECUL && loin.lengthSqr() > 1.0E-4) player.move(MoverType.SELF, loin.normalize().scale(0.14));
        }
        if (cible == null) return;
        Vec3 d = cible.subtract(player.position().add(0, DepeceurClient.OEIL, 0));
        float yaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90F, pitch = (float) (-Mth.atan2(d.y, d.horizontalDistance()) * Mth.RAD_TO_DEG);
        player.setYRot(player.getYRot() + Mth.wrapDegrees(yaw - player.getYRot()) * vite);
        player.setXRot(Mth.lerp(vite, player.getXRot(), pitch));
    }

    /** À genoux, on ne marche pas : appuyer de nouveau sur une touche de déplacement arrête le dépeçage. */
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

    /** L'entaille reste sur la peau, là où le couteau est passé. */
    private static @Nullable Vector3f entaille(Game g) {
        List<Vector3f> points = new ArrayList<>();
        if (forme != null) {
            int x = lineX(g.lineX[g.done]), h = height(x);
            for (int k = -2; k <= 2; k++) {
                Vector3f p = forme.touche(x + 0.5F, top(x) + (g.zone[g.done] + k * 0.08F) * h);
                if (p != null) points.add(p);
            }
            // Pas de pont dans le vide entre une patte et le ventre : on garde le côté du milieu.
            for (int k = points.size() / 2 + 1; k < points.size(); k++) if (Math.abs(points.get(k).length() - points.get(k - 1).length()) > 0.1F) points.subList(k, points.size()).clear();
            for (int k = Math.min(points.size() - 1, 2); k > 0; k--) if (Math.abs(points.get(k).length() - points.get(k - 1).length()) > 0.1F) {
                points.subList(0, k).clear();
                break;
            }
        }
        DepeceurClient.coupe(points);
        return points.isEmpty() ? null : DepeceurClient.versCorps(points.get(points.size() / 2));
    }

    /** La pointe du couteau est sur la peau, à la hauteur de la barre blanche. */
    private static void pointe(Game g, LivingEntity body) {
        if (g.result >= 0) return;
        if (g.tire) {
            Vector3f vers = Minecraft.getInstance().player.position().subtract(body.position()).toVector3f(), lame = PeauClient.lame(g.entity, vers);
            if (lame != null && Util.getMillis() - g.cutAt > 300) DepeceurClient.visePeau(lame, PeauClient.main(g.entity, vers));
            return;
        }
        if (forme == null) return;
        int x = lineX(g.lineX[g.done]);
        Vector3f p = forme.touche(x + 0.5F, top(x) + g.blade(Util.getMillis()) * height(x));
        // Assez loin de la lame pour ne pas cacher la ligne, même sur un petit animal.
        float gauche = Minecraft.getInstance().getWindow().getGuiScaledWidth() * 0.09F;
        Vector3f appui = forme.touche(x - Math.max(forme.largeur() * 0.24F, gauche), top(x) + 0.4F * height(x));
        if (p != null) DepeceurClient.vise(p, appui);
    }

    /** Pendant le mini-jeu, le clic gauche coupe (au lieu de frapper) et le clic droit ne fait rien. */
    @SubscribeEvent
    public static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        Game g = game;
        if (g == null || g.result >= 0) return;
        event.setCanceled(true);
        if (event.isAttack()) {
            event.setSwingHand(!g.tire && !g.garde);
            cut(g);
        } else {
            event.setSwingHand(false);
        }
    }

    // ---- dessin sur le cadavre ----

    /** Où le corps est à l'écran (centre et demi-tailles en pixels d'interface), calculé à chaque image. */
    private static boolean onScreen = false;
    private static float scrX, scrY, scrHalfW, scrHalfH;
    /** La vraie forme du corps à l'écran ; null si on n'a pas pu la calculer (on garde alors le rectangle ci-dessus). */
    private static Silhouette forme = null;

    /**
     * Pendant le rendu du monde : on projette le corps à l'écran (centre + largeur + hauteur, face à la caméra).
     * Le mini-jeu est ensuite dessiné par-dessus l'image, à cet endroit : il est toujours visible, collé au corps.
     */
    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        onScreen = false;
        forme = null;
        Game g = game;
        if (g == null) return;
        if (g.tire && g.result < 0) tire(g);
        Minecraft mc = Minecraft.getInstance();
        LivingEntity body = body(g);
        if (body == null || mc.level == null) return;
        float partial = mc.getTimer().getGameTimeDeltaPartialTick(false);
        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        Vec3 pos = body.getPosition(partial), place = pos.subtract(cam);
        float bw = body.getBbWidth(), bh = body.getBbHeight();
        float lying = Math.min(bw, bh);
        if (body instanceof Morts.Cadavre) {
            // PNJ humain : sa boîte est rétrécie, on vise le milieu du corps.
            pos = pos.add(MortsClient.centre(body));
            bh = 1.8F;
        }
        // Le corps est couché : sa longueur ~ la plus grande dimension, son épaisseur ~ la plus petite.
        float width = Math.max(0.3F, Math.max(bw, bh) * 0.9F);
        float height = Math.max(0.25F, Math.min(1.0F, lying * 0.9F));
        Vec3 c = pos.add(0, lying * 0.5, 0).subtract(cam);
        Vector3f left = camera.getLeftVector(), up = camera.getUpVector();
        Matrix4f m = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).mul(event.getPoseStack().last().pose());
        float[] p0 = project(m, c), pr = project(m, c.add(-left.x() * width / 2, -left.y() * width / 2, -left.z() * width / 2)),
                pu = project(m, c.add(up.x() * height / 2, up.y() * height / 2, up.z() * height / 2));
        if (p0 == null || pr == null || pu == null) return;
        float gw = mc.getWindow().getGuiScaledWidth(), gh = mc.getWindow().getGuiScaledHeight();
        scrX = (p0[0] + 1) / 2 * gw;
        scrY = (1 - p0[1]) / 2 * gh;
        scrHalfW = Math.max(12, Math.abs(pr[0] - p0[0]) / 2 * gw);
        scrHalfH = Math.max(10, Math.abs(pu[1] - p0[1]) / 2 * gh);
        onScreen = true;
        try {
            forme = Silhouette.de(body, place, m, partial, gw, gh);
        } catch (RuntimeException e) {
            // Un rendu particulier (autre mod) : le rectangle suffit.
            forme = null;
        }
        DepeceurClient.repere(cam, body, partial);
        pointe(g, body);
    }

    private static int lineX(float f) {
        return Math.round(forme != null ? forme.x(f) : scrX - scrHalfW + f * scrHalfW * 2);
    }

    /** Haut du corps sur cette ligne de coupe. */
    private static int top(int x) {
        return Math.round(forme != null ? forme.haut(x) : scrY - scrHalfH);
    }

    private static int height(int x) {
        return Math.max(4, Math.round(forme != null ? forme.bas(x) - forme.haut(x) : scrHalfH * 2));
    }

    /** Coordonnées écran normalisées (-1..1) d'un point relatif à la caméra, ou null s'il est derrière. */
    private static float[] project(Matrix4f m, Vec3 p) {
        Vector4f v = m.transform(new Vector4f((float) p.x, (float) p.y, (float) p.z, 1F));
        if (v.w <= 0.05F) return null;
        return new float[]{v.x / v.w, v.y / v.w};
    }

    /** Le mini-jeu, dessiné sur le corps (par-dessus le monde, sous le reste de l'interface). */
    @SubscribeEvent
    public static void onGui(RenderGuiEvent.Post event) {
        Game g = game;
        if (g == null || !onScreen) return;
        GuiGraphics gr = event.getGuiGraphics();
        long now = Util.getMillis();
        gr.pose().pushPose();
        if (g.result < 0 && !g.tire && g.done < g.cuts) {
            int lx = lineX(g.lineX[g.done]), y0 = top(lx), h = height(lx);
            for (int y = y0; y < y0 + h; y += 6) gr.fill(lx, y, lx + 1, Math.min(y + 3, y0 + h), 0xD0FFFFFF);
            int z0 = y0 + Math.round((g.zone[g.done] - g.zoneHalf) * h), z1 = y0 + Math.round((g.zone[g.done] + g.zoneHalf) * h);
            gr.fill(lx - 4, z0, lx + 5, z1, 0x6030A55E);
            gr.fill(lx - 4, z0, lx + 5, z0 + 1, 0xFF3DBA6F);
            gr.fill(lx - 4, z1 - 1, lx + 5, z1, 0xFF3DBA6F);
            int ky = y0 + Math.round(g.blade(now) * h);
            gr.fill(lx - 7, ky, lx + 8, ky + 1, 0xFFFFFFFF);
        }
        long since = now - g.flashAt;
        // Une coupe réussie se voit déjà sur la peau : pas de voile sur l'image.
        if (since < 250 && !(g.flashOk && g.peau)) {
            int a = (int) (0x50 * (1F - since / 250F));
            int color = (a << 24) | (g.flashOk ? 0x30A55E : 0xD0464B);
            if (forme != null) forme.bandes((x0, y0, x1, y1) -> gr.fill(x0, y0, x1, y1, color));
            else gr.fill(Math.round(scrX - scrHalfW), Math.round(scrY - scrHalfH), Math.round(scrX + scrHalfW), Math.round(scrY + scrHalfH), color);
        }
        gr.pose().popPose();
    }
}
