package fr.pandoramc.labo.client;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.labo.Effet;
import fr.pandoramc.labo.LaboReglages.Cle;
import fr.pandoramc.labo.Trip;
import fr.pandoramc.mob.Mobs;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.util.TriState;

/**
 * Ce que voit celui qui a consommé : couleurs, halo, ondulations (un shader), silhouettes, faux monstres, bruits. Rien n'existe
 * dans le monde. Les autres joueurs voient seulement ses yeux briller et sa démarche tanguer.
 * L'option « Effets de distorsion » de Minecraft réduit (ou coupe) les mouvements et les flashs.
 */
public final class Hallucinations {
    private static final ResourceLocation SHADER = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "shaders/post/hallucination.json");
    private static final ResourceLocation BLANC = ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private static final long MONTEE = 5000, DESCENTE = 6000;

    /** Une apparition : silhouette d'un joueur, ou monstre qui n'existe pas. */
    private static final class Apparition {
        final LivingEntity corps;
        final boolean monstre;
        final int vie;
        Vec3 avant, ici;
        final Vec3 pas;
        int age;

        Apparition(LivingEntity corps, boolean monstre, Vec3 ici, Vec3 pas, int vie) {
            this.corps = corps;
            this.monstre = monstre;
            this.avant = this.ici = ici;
            this.pas = pas;
            this.vie = vie;
        }

        float alpha(float pt) {
            float t = age + pt;
            return Mth.clamp(Math.min(t / 25F, (vie - t) / 25F), 0, 1);
        }
    }

    private static final List<Apparition> APPARITIONS = new ArrayList<>();
    private static PostChain chaine;
    private static boolean casse;
    private static int w, h, attente, coeur;
    /** Au-delà, l'image deviendrait illisible. */
    private static final float MAX = 1.5F;
    private static final Map<Effet, Float> FORCES = new EnumMap<>(Effet.class);

    private Hallucinations() {}

    /** Force d'un effet pour un joueur : monte en 5 s, redescend sur les 6 dernières. */
    private static float force(int joueur) {
        Trip.Vu v = Trip.VUS.get(joueur);
        if (v == null) return 0;
        long now = Util.getMillis();
        if (now >= v.fin()) return 0;
        return Mth.clamp(Math.min((now - v.debut()) / (float) MONTEE, (v.fin() - now) / (float) DESCENTE), 0, 1);
    }

    private static float force(Effet e) {
        return FORCES.getOrDefault(e, 0F);
    }

    private static void forces() {
        FORCES.clear();
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || p.isSpectator()) return;
        float f = force(p.getId()) * Cle.FORCE.pct();
        if (f <= 0) return;
        Trip.Vu vu = Trip.VUS.get(p.getId());
        f *= vu.force();
        for (Effet e : vu.effets()) if (e.actif()) FORCES.put(e, Math.min(MAX, f * e.force()));
        if (Effet.LUEUR.actif()) FORCES.merge(Effet.LUEUR, Math.min(MAX, f * Cle.FOND.pct()), Math::max);   // la base vient toujours des lampions bleus
    }

    /** Réglage de confort de Minecraft : « Effets de distorsion ». */
    private static float confort() {
        return Minecraft.getInstance().options.screenEffectScale().get().floatValue();
    }

    // ---- chaque tick : bruits, particules, apparitions ----

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        if (mc.isPaused()) return;
        Trip.VUS.values().removeIf(v -> v.fin() < Util.getMillis());
        forces();
        for (Iterator<Apparition> it = APPARITIONS.iterator(); it.hasNext(); ) {
            Apparition a = it.next();
            // Elle s'efface quand on s'approche, ou quand l'effet est fini.
            if (++a.age >= a.vie || a.ici.distanceToSqr(p.position()) < 7 || FORCES.isEmpty()) {
                it.remove();
                continue;
            }
            a.avant = a.ici;
            a.ici = a.ici.add(a.pas);
            a.corps.tickCount++;
            a.corps.walkAnimation.update((float) a.pas.length() * 6, 0.4F);
            if (!a.monstre && a.age % 9 == 0) bruit(p, a.ici, SoundEvents.STONE_STEP, 0.35F, 0.7F);
        }
        if (FORCES.isEmpty()) {
            APPARITIONS.clear();
            return;
        }
        RandomSource r = p.getRandom();
        float fantomes = force(Effet.FANTOMES), mauvais = force(Effet.MAUVAIS), braise = force(Effet.BRAISE);
        if (--attente <= 0 && Math.max(fantomes, mauvais) > 0.3F) {
            attente = 90 + r.nextInt(160);
            boolean monstre = mauvais > 0.3F && (fantomes < 0.3F || r.nextBoolean());
            apparaitre(mc, p, r, monstre);
        }
        if (fantomes > 0.3F && r.nextInt(220) == 0) {
            // Des pas derrière soi, sans personne.
            Vec3 dos = p.position().subtract(p.getLookAngle().multiply(1, 0, 1).normalize().scale(3 + r.nextInt(4)));
            bruit(p, dos, SoundEvents.GRAVEL_STEP, 0.8F, 0.8F);
        }
        if (mauvais > 0.2F && ++coeur >= 17) {
            coeur = 0;
            mc.level.playLocalSound(p.getX(), p.getY(), p.getZ(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.AMBIENT, 0.55F * mauvais, 1.1F, false);
        }
        if (mauvais > 0.3F && r.nextInt(300) == 0) bruit(p, p.position().add(r.nextInt(17) - 8, 1, r.nextInt(17) - 8), SoundEvents.AMBIENT_CAVE.value(), 0.6F, 0.7F + r.nextFloat() * 0.4F);
        if (braise > 0.2F) {
            // Traînées de feu derrière tout ce qui bouge.
            for (Entity e : mc.level.entitiesForRendering()) {
                if (e.distanceToSqr(p) > 900 || r.nextFloat() > braise * 0.9F) continue;
                double dx = e.getX() - e.xOld, dy = e.getY() - e.yOld, dz = e.getZ() - e.zOld;
                if (dx * dx + dy * dy + dz * dz < 0.0009) continue;
                for (int i = 0; i < 2; i++) {
                    mc.level.addParticle(i == 0 ? ParticleTypes.FLAME : ParticleTypes.SMALL_FLAME, e.xOld + (r.nextDouble() - 0.5) * e.getBbWidth(), e.getY() + r.nextDouble() * e.getBbHeight() * (e == p ? 0.4 : 0.9),
                            e.zOld + (r.nextDouble() - 0.5) * e.getBbWidth(), 0, 0.015, 0);
                }
            }
        }
        if (r.nextFloat() < 0.35F * force(Effet.LUEUR)) {
            Vec3 c = p.getEyePosition().add((r.nextDouble() - 0.5) * 12, (r.nextDouble() - 0.4) * 5, (r.nextDouble() - 0.5) * 12);
            mc.level.addParticle(LaboClient.poussiere(force(Effet.ARC) > 0.2F ? Effet.tourbillon(r.nextFloat()) : 0x8FA8FF, 0.7F), c.x, c.y, c.z, 0, 0.01, 0);
        }
    }

    private static void bruit(LocalPlayer p, Vec3 ici, net.minecraft.sounds.SoundEvent s, float volume, float pitch) {
        p.level().playLocalSound(ici.x, ici.y, ici.z, s, SoundSource.AMBIENT, volume, pitch, false);
    }

    private static void apparaitre(Minecraft mc, LocalPlayer p, RandomSource r, boolean monstre) {
        double angle = Math.toRadians(p.getYRot() + 90 + (r.nextInt(90) - 45)), d = 9 + r.nextInt(8);
        Vec3 ou = p.position().add(Math.cos(angle) * d, 0, Math.sin(angle) * d);
        BlockPos b = BlockPos.containing(ou);
        for (int dy = 3; dy >= -4; dy--) {   // sur le sol, avec la place de tenir debout
            BlockPos q = b.above(dy);
            if (!mc.level.getBlockState(q.below()).isSolid() || !mc.level.getBlockState(q).getCollisionShape(mc.level, q).isEmpty()
                    || !mc.level.getBlockState(q.above()).getCollisionShape(mc.level, q.above()).isEmpty()) continue;
            Vec3 ici = new Vec3(ou.x, q.getY(), ou.z), vers = p.position().subtract(ici).multiply(1, 0, 1).normalize();
            LivingEntity corps;
            Vec3 pas;
            if (monstre) {
                corps = Mobs.FOSSOYEUR.get().create(mc.level);
                if (corps == null) return;
                pas = vers.scale(0.06);
            } else {
                corps = new RemotePlayer(mc.level, new GameProfile(UUID.randomUUID(), "?"));
                pas = new Vec3(-vers.z, 0, vers.x).scale(r.nextBoolean() ? 0.07 : -0.07);
            }
            Vec3 regard = monstre || r.nextInt(3) == 0 ? vers : pas;
            float yaw = (float) Math.toDegrees(Math.atan2(-regard.x, regard.z));
            corps.setPos(ici);
            corps.setYRot(yaw);
            corps.yRotO = corps.yBodyRot = corps.yBodyRotO = corps.yHeadRot = corps.yHeadRotO = yaw;
            APPARITIONS.add(new Apparition(corps, monstre, ici, pas, monstre ? 70 : 110));
            if (monstre) bruit(p, ici, SoundEvents.WARDEN_NEARBY_CLOSER, 0.7F, 0.9F);
            return;
        }
    }

    // ---- dessin ----

    @SubscribeEvent
    public static void onNiveau(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) apparitions(event);
        else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) shader();
    }

    private static void apparitions(RenderLevelStageEvent event) {
        if (APPARITIONS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        Vec3 cam = event.getCamera().getPosition();
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        PoseStack ps = event.getPoseStack();
        for (Apparition a : APPARITIONS) {
            float alpha = a.alpha(pt) * (a.monstre ? 0.9F : 0.62F);
            if (alpha < 0.02F) continue;
            Vec3 v = a.avant.lerp(a.ici, pt);
            ps.pushPose();
            ps.translate(v.x - cam.x, v.y - cam.y, v.z - cam.z);
            dessiner(mc, a, ps, buffers, alpha, pt);
            ps.popPose();
        }
        buffers.endBatch();
    }

    /** Tout en noir bleuté et transparent : une silhouette, sans texture ni objets. */
    @SuppressWarnings("unchecked")
    private static void dessiner(Minecraft mc, Apparition a, PoseStack ps, MultiBufferSource.BufferSource buffers, float alpha, float pt) {
        EntityRenderer<LivingEntity> rendu = (EntityRenderer<LivingEntity>) mc.getEntityRenderDispatcher().getRenderer(a.corps);
        RenderType type = RenderType.entityTranslucent(rendu.getTextureLocation(a.corps));
        int rgb = a.monstre ? 0x2A0F14 : 0x33475C;
        MultiBufferSource sombre = t -> new Silhouette(buffers.getBuffer(type), rgb, (int) (alpha * 255));
        rendu.render(a.corps, a.corps.getYRot(), pt, ps, sombre, LightTexture.pack(10, 10));
    }

    private record Silhouette(VertexConsumer dans, int rgb, int alpha) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            dans.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            dans.setColor(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, a * alpha / 255);
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            dans.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            dans.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            dans.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            dans.setNormal(x, y, z);
            return this;
        }
    }

    private static void shader() {
        Minecraft mc = Minecraft.getInstance();
        if (FORCES.isEmpty() || casse) return;
        var cible = mc.getMainRenderTarget();
        try {
            if (chaine == null) {
                chaine = new PostChain(mc.getTextureManager(), mc.getResourceManager(), cible, SHADER);
                w = h = 0;
            }
            if (w != cible.width || h != cible.height) {
                w = cible.width;
                h = cible.height;
                chaine.resize(w, h);
            }
        } catch (Exception e) {
            PandoraMC.LOGGER.warn("PandoraMC : shader des hallucinations illisible", e);
            casse = true;
            return;
        }
        float c = confort();
        chaine.setUniform("Temps", (Util.getMillis() % 3_600_000L) / 1000F);
        chaine.setUniform("Lueur", force(Effet.LUEUR) * (0.5F + 0.5F * c));
        chaine.setUniform("Arc", force(Effet.ARC) * (0.4F + 0.6F * c));
        chaine.setUniform("Onde", force(Effet.FLOTTEMENT) * c);
        chaine.setUniform("Braise", force(Effet.BRAISE) * (0.5F + 0.5F * c));
        chaine.setUniform("Geant", force(Effet.GEANT) * c);
        chaine.setUniform("Sombre", force(Effet.MAUVAIS) * (0.6F + 0.4F * c));
        chaine.setUniform("Fantome", force(Effet.FANTOMES) * (0.5F + 0.5F * c));
        RenderSystem.disableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.resetTextureMatrix();
        chaine.process(mc.getTimer().getGameTimeDeltaTicks());
        cible.bindWrite(true);
        RenderSystem.enableDepthTest();
    }

    /** Rechargement des ressources : le shader est relu. */
    public static void recharger() {
        if (chaine != null) chaine.close();
        chaine = null;
        casse = false;
    }

    // ---- caméra ----

    @SubscribeEvent
    public static void onFov(ViewportEvent.ComputeFov event) {
        float f = force(Effet.GEANT) * confort();
        if (f > 0.01F && event.usedConfiguredFov()) event.setFOV(event.getFOV() * (1 + 0.16 * f * Math.sin(Util.getMillis() % 3_600_000L / 2300.0)));
    }

    @SubscribeEvent
    public static void onCamera(ViewportEvent.ComputeCameraAngles event) {
        float f = Math.max(force(Effet.FLOTTEMENT), 0.6F * force(Effet.MAUVAIS)) * confort();
        if (f > 0.01F) event.setRoll(event.getRoll() + f * 3.2F * (float) Math.sin(Util.getMillis() % 3_600_000L / 1500.0));
    }

    // ---- les autres : tailles changées (Géant), démarche et yeux du consommateur ----

    /** En tout dernier : si un autre abonné annule le dessin, Post n'arrive jamais, il ne faut donc pas avoir ouvert la pose. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onAvant(RenderLivingEvent.Pre<?, ?> event) {
        LivingEntity e = event.getEntity();
        PoseStack ps = event.getPoseStack();
        ps.pushPose();   // refermé dans onApres
        LocalPlayer moi = Minecraft.getInstance().player;
        if (e == moi || moi == null) {
            if (moi != null && force(moi.getId()) > 0) tangue(ps, e, force(moi.getId()));
            return;
        }
        float g = force(Effet.GEANT);
        if (g > 0.01F) {
            // Chacun a sa taille : minuscule ou immense, et elle change lentement.
            float s = Mth.sin(e.getId() * 2.4F + (Util.getMillis() % 3_600_000L) / 4000F);
            float k = Mth.lerp(g, 1, s < 0 ? 1 + 0.65F * s : 1 + 1.1F * s);
            ps.scale(k, k, k);
        }
        if (e instanceof AbstractClientPlayer && Cle.YEUX.oui()) tangue(ps, e, force(e.getId()));
    }

    private static void tangue(PoseStack ps, LivingEntity e, float f) {
        if (f <= 0.01F) return;
        float t = (Util.getMillis() % 3_600_000L) / 1000F + e.getId();
        float k = f * (e.walkAnimation.speed() > 0.05F ? 1 : 0.45F);
        ps.mulPose(Axis.ZP.rotationDegrees(7 * k * Mth.sin(t * 1.9F)));
        ps.mulPose(Axis.XP.rotationDegrees(4 * k * Mth.sin(t * 1.3F)));
    }

    @SubscribeEvent
    public static void onApres(RenderLivingEvent.Post<?, ?> event) {
        event.getPoseStack().popPose();
    }

    @SubscribeEvent
    public static void onNom(RenderNameTagEvent event) {
        for (Apparition a : APPARITIONS) if (a.corps == event.getEntity()) event.setCanRender(TriState.FALSE);
    }

    @SubscribeEvent
    public static void onQuitte(ClientPlayerNetworkEvent.LoggingOut event) {
        APPARITIONS.clear();
        FORCES.clear();
    }

    public static void couches(EntityRenderersEvent.AddLayers event) {
        for (var skin : event.getSkins()) if (event.getSkin(skin) instanceof PlayerRenderer r) r.addLayer(new Yeux(r));
    }

    /** Yeux qui brillent, de la couleur du produit, vus par les autres même dans le noir. */
    private static final class Yeux extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        Yeux(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack ps, MultiBufferSource buffers, int light, AbstractClientPlayer p, float limb, float limbAmount, float pt, float age, float yaw, float pitch) {
            float f = force(p.getId());
            if (f <= 0.02F || p.isInvisible() || !Cle.YEUX.oui()) return;
            int rgb = Effet.couleur(Trip.VUS.get(p.getId()).effets().stream().map(Effet::id).toList());
            int alpha = (int) (255 * f * (0.8F + 0.2F * Mth.sin(age * 0.15F)));
            ps.pushPose();
            getParentModel().head.translateAndRotate(ps);
            VertexConsumer v = buffers.getBuffer(RenderType.entityTranslucentEmissive(BLANC));
            for (int s = -1; s <= 1; s += 2) {
                oeil(ps.last(), v, s * 2F, -3.5F, 0.55F, 0xFFFFFF, alpha);
                oeil(ps.last(), v, s * 2F, -3.5F, 0.95F, rgb, alpha * 2 / 3);
                oeil(ps.last(), v, s * 2F, -3.5F, 1.7F, rgb, alpha / 5);
            }
            ps.popPose();
        }

        private static void oeil(PoseStack.Pose p, VertexConsumer v, float x, float y, float r, int rgb, int alpha) {
            float z = -(4.58F + (2 - r) * 0.03F) / 16;
            float[][] c = {{x - r, y - r * 0.8F}, {x - r, y + r * 0.8F}, {x + r, y + r * 0.8F}, {x + r, y - r * 0.8F}};
            for (float[] q : c) {
                v.addVertex(p, q[0] / 16, q[1] / 16, z).setColor(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, alpha).setUv(0.5F, 0.5F)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(p, 0, 0, -1);
            }
        }
    }
}
