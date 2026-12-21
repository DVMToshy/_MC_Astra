package fr.pandoramc.mob.client;

import java.util.ArrayList;
import java.util.List;

import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import fr.pandoramc.carnet.Recipes;
import fr.pandoramc.mob.Corps;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Mini-jeu de dépeçage joué directement sur le cadavre, sans écran (Ethan) : une ligne de coupe en
 * pointillés est dessinée sur le corps, face au joueur, avec sa zone verte ; le couteau monte et descend
 * le long de la ligne. Clic gauche quand il passe dans le vert = une entaille. 3 ratés ou le temps écoulé :
 * le corps est abîmé. S'éloigner ou lâcher le couteau = abandon (on peut recommencer).
 * Les coupes, ratés et le temps s'affichent dans la barre d'action.
 */
public final class DepecageClient {
    private static final int MAX_MISSES = 3;
    /** Couteau de chasse : zone verte ×1,5, lame 30 % plus lente, un raté de plus. */
    private static final float HUNT_ZONE = 1.5F, HUNT_SLOW = 1.3F;
    private static final long LIMIT_MS = 40_000;
    private static final float BASE_PERIOD = 1.5F;
    private static final float ZONE_HALF = 0.13F;
    /** Les premiers instants, on ignore les clics (celui qui a lancé le mini-jeu). */
    private static final long GRACE_MS = 300;

    private static Game game = null;

    private DepecageClient() {}

    private static final class Game {
        final int entity, cuts, maxMisses;
        final boolean hunting;
        final float zoneHalf;
        final ItemStack knife;
        final long startAt = Util.getMillis();
        final float[] lineX, zone;
        final List<float[]> gashes = new ArrayList<>();
        int done = 0, misses = 0;
        long cutAt = startAt;
        /** -1 en cours, 1 réussi, 0 raté ; affiché un instant avant de disparaître. */
        int result = -1;
        long endAt = 0, flashAt = -10_000;
        boolean flashOk = false, sent = false;

        Game(int entity, int cuts, boolean hunting) {
            this.entity = entity;
            this.cuts = Math.max(1, cuts);
            this.hunting = hunting;
            this.maxMisses = MAX_MISSES + (hunting ? 1 : 0);
            this.zoneHalf = ZONE_HALF * (hunting ? HUNT_ZONE : 1F);
            ResourceLocation rl = ResourceLocation.tryParse(hunting ? Corps.HUNTING_KNIFE : Recipes.KNIFE);
            this.knife = rl == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(rl));
            lineX = new float[this.cuts];
            zone = new float[this.cuts];
            var random = new java.util.Random(entity * 31L + startAt);
            for (int i = 0; i < this.cuts; i++) {
                lineX[i] = (i + 1) / (float) (this.cuts + 1);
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
        game = new Game(open.entity(), open.cuts(), open.hunting() != 0);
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
        send(g, ok ? Corps.OK : Corps.FAIL);
        hud();
    }

    private static void cut(Game g) {
        long now = Util.getMillis();
        if (g.result >= 0 || now - g.startAt < GRACE_MS) return;
        boolean ok = Math.abs(g.blade(now) - g.zone[g.done]) <= g.zoneHalf;
        g.flashAt = now;
        g.flashOk = ok;
        if (ok) {
            g.gashes.add(new float[]{g.lineX[g.done], g.zone[g.done]});
            g.done++;
            g.cutAt = now;
            play(SoundEvents.SHEEP_SHEAR, 1.2F);
            if (g.done >= g.cuts) end(g, true);
        } else {
            g.misses++;
            play(SoundEvents.SLIME_SQUISH_SMALL, 0.7F);
            if (g.misses >= g.maxMisses) end(g, false);
        }
        hud();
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
            text = "Coupes " + g.done + "/" + g.cuts + "   Ratés " + dots + "   " + left + " s   ·   clic gauche dans le vert";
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
        long now = Util.getMillis();
        if (g.result >= 0) {
            if (now - g.endAt > 1200) game = null;
            return;
        }
        LivingEntity body = body(g);
        if (body == null) {
            // Le corps a disparu (temps écoulé, quelqu'un d'autre…) : rien à envoyer.
            g.sent = true;
            game = null;
            return;
        }
        if (player.distanceToSqr(body) > 5 * 5 || !holdsKnife(player)) {
            send(g, Corps.ABANDON);
            player.displayClientMessage(Component.literal("Dépeçage abandonné"), true);
            game = null;
            return;
        }
        if (now - g.startAt > LIMIT_MS) {
            end(g, false);
            return;
        }
        if (player.tickCount % 4 == 0) hud();
    }

    /** Pendant le mini-jeu, le clic gauche coupe (au lieu de frapper) et le clic droit ne fait rien. */
    @SubscribeEvent
    public static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        Game g = game;
        if (g == null || g.result >= 0) return;
        event.setCanceled(true);
        if (event.isAttack()) {
            event.setSwingHand(true);
            cut(g);
        } else {
            event.setSwingHand(false);
        }
    }

    // ---- dessin sur le cadavre ----

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        // Tout à la fin du monde, profondeur effacée : le mini-jeu passe toujours devant le cadavre.
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        Game g = game;
        if (g == null) return;
        Minecraft mc = Minecraft.getInstance();
        LivingEntity body = body(g);
        if (body == null || mc.level == null) return;
        com.mojang.blaze3d.systems.RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        float partial = mc.getTimer().getGameTimeDeltaPartialTick(false);
        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        Vec3 pos = body.getPosition(partial);
        float bw = body.getBbWidth(), bh = body.getBbHeight();
        float lying = Math.min(bw, bh);
        // Le corps est couché : sa longueur ~ la plus grande dimension, son épaisseur ~ la plus petite.
        float width = Math.max(0.3F, Math.max(bw, bh) * 0.9F);
        float height = Math.max(0.25F, Math.min(1.0F, lying * 0.9F));
        Vec3 center = pos.add(0, lying * 0.5, 0);
        Vector3f left = camera.getLeftVector(), up = camera.getUpVector();
        // Repère du plan face à la caméra : u de gauche à droite, v de haut en bas.
        Plane plane = new Plane(center.subtract(cam), new Vector3f(left).negate(), new Vector3f(up), width, height);

        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer vc = buffers.getBuffer(RenderType.guiOverlay());
        PoseStack.Pose last = pose.last();
        float t = 0.02F;   // épaisseur d'un trait, en blocs
        float du = t / width, dv = t / height;
        long now = Util.getMillis();

        // Entailles déjà faites : rouge sombre, cœur plus vif.
        for (float[] gash : g.gashes) {
            plane.quad(vc, last, gash[0] - du * 1.5F, gash[1] - 0.16F, gash[0] + du * 1.5F, gash[1] + 0.16F, 0xE07A1010);
            plane.quad(vc, last, gash[0] - du * 0.5F, gash[1] - 0.14F, gash[0] + du * 0.5F, gash[1] + 0.14F, 0xFFC03030);
        }
        ItemStack knife = ItemStack.EMPTY;
        float bladeU = 0, bladeV = 0;
        if (g.result < 0 && g.done < g.cuts) {
            float lu = g.lineX[g.done];
            // Pointillés.
            for (float v = 0.02F; v < 0.98F; v += 0.08F) plane.quad(vc, last, lu - du / 2, v, lu + du / 2, Math.min(v + 0.04F, 0.98F), 0xD0FFFFFF);
            // Zone verte.
            float z0 = g.zone[g.done] - g.zoneHalf, z1 = g.zone[g.done] + g.zoneHalf;
            plane.quad(vc, last, lu - du * 3, z0, lu + du * 3, z1, 0x6030A55E);
            plane.quad(vc, last, lu - du * 3, z0, lu + du * 3, z0 + dv, 0xFF3DBA6F);
            plane.quad(vc, last, lu - du * 3, z1 - dv, lu + du * 3, z1, 0xFF3DBA6F);
            // Repère de la lame.
            bladeU = lu;
            bladeV = g.blade(now);
            plane.quad(vc, last, lu - du * 5, bladeV - dv / 2, lu + du * 5, bladeV + dv / 2, 0xFFFFFFFF);
            knife = g.knife;
        }
        // Éclair vert ou rouge sur tout le corps juste après un coup.
        long since = now - g.flashAt;
        if (since < 250) {
            int a = (int) (0x50 * (1F - since / 250F));
            plane.quad(vc, last, 0F, 0F, 1F, 1F, (a << 24) | (g.flashOk ? 0x30A55E : 0xD0464B));
        }
        buffers.endBatch(RenderType.guiOverlay());

        // Le couteau, à côté du repère, tourné vers la caméra.
        if (!knife.isEmpty()) {
            Vec3 p = plane.at(bladeU + 0.1F / width * 2F, bladeV);
            pose.translate(p.x, p.y, p.z);
            pose.mulPose(camera.rotation());
            pose.scale(0.35F, 0.35F, 0.35F);
            mc.getItemRenderer().renderStatic(knife, ItemDisplayContext.FIXED, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY,
                    pose, buffers, mc.level, 0);
            buffers.endBatch();
        }
        pose.popPose();
    }

    /** Un rectangle face à la caméra, centré sur le corps (coordonnées relatives à la caméra). */
    private record Plane(Vec3 center, Vector3f right, Vector3f up, float width, float height) {
        Vec3 at(float u, float v) {
            float x = (u - 0.5F) * width, y = (0.5F - v) * height;
            return center.add(right.x * x + up.x * y, right.y * x + up.y * y, right.z * x + up.z * y);
        }

        void quad(VertexConsumer vc, PoseStack.Pose pose, float u0, float v0, float u1, float v1, int argb) {
            vertex(vc, pose, at(u0, v0), argb);
            vertex(vc, pose, at(u0, v1), argb);
            vertex(vc, pose, at(u1, v1), argb);
            vertex(vc, pose, at(u1, v0), argb);
        }

        private static void vertex(VertexConsumer vc, PoseStack.Pose pose, Vec3 p, int argb) {
            vc.addVertex(pose, (float) p.x, (float) p.y, (float) p.z).setColor(argb);
        }
    }
}
