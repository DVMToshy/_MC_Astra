package fr.pandoramc.labo.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.cuisine.client.GrillRenderer;
import fr.pandoramc.labo.Effet;
import fr.pandoramc.labo.Labo;
import fr.pandoramc.labo.LaboBlock;
import fr.pandoramc.labo.LaboBlockEntity;
import fr.pandoramc.labo.LaboReglages.Objet;
import fr.pandoramc.labo.Lot;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

/**
 * Pièces mobiles et contenu des machines du labo. Sert dans le monde et dans le mini-jeu ({@link LaboScreen}) : c'est la même animation.
 * Tout est en pixels du modèle tourné vers le nord.
 */
public class LaboRenderer implements BlockEntityRenderer<LaboBlockEntity> {
    private static final ResourceLocation EAU = ResourceLocation.withDefaultNamespace("block/water_still");
    private static final ResourceLocation BLANC = ResourceLocation.withDefaultNamespace("block/white_concrete");

    public LaboRenderer(BlockEntityRendererProvider.Context context) {}

    private static ModelResourceLocation cle(Block block, String piece) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID,
                "block/mobile/" + BuiltInRegistries.BLOCK.getKey(block).getPath() + "_" + piece));
    }

    public static void registerModels(ModelEvent.RegisterAdditional event) {
        for (Block b : BuiltInRegistries.BLOCK) if (b instanceof LaboBlock l) l.mobiles().keySet().forEach(n -> event.register(cle(b, n)));
    }

    @Override
    public AABB getRenderBoundingBox(LaboBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(1);
    }

    @Override
    public void render(LaboBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        float yRot = switch (be.getBlockState().getValue(LaboBlock.FACING)) {
            case EAST -> 90F;
            case SOUTH -> 180F;
            case WEST -> 270F;
            default -> 0F;
        };
        suivre(be.geste);
        pose.pushPose();
        pose.translate(0.5, 0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(-yRot));
        pose.translate(-0.5, 0, -0.5);
        dessiner(be, partialTick, pose, buffers, light, overlay);
        pose.popPose();
    }

    /** Geste d'un autre joueur : on glisse vers la dernière position reçue. */
    private static void suivre(LaboBlockEntity.Geste g) {
        long now = Util.getMillis();
        float dt = Math.min(0.1F, (now - g.image) / 1000F);
        g.image = now;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof LaboScreen s && s.montre(g)) return;
        float k = 1 - (float) Math.exp(-dt / 0.12F);
        g.angle += (g.butAngle - g.angle) * k;
        g.avance += (g.butAvance - g.avance) * k;
        g.force += (g.butForce - g.force) * k;
    }

    static void dessiner(LaboBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (!(be.getBlockState().getBlock() instanceof LaboBlock bloc)) return;
        Dessin d = new Dessin(be, bloc, pose, buffers, light, overlay, (Util.getMillis() % 3_600_000L) / 1000.0);
        switch (bloc.machine()) {
            case SECHOIR -> sechoir(d, partialTick);
            case BROYEUR -> broyeur(d);
            case CUVE -> cuve(d);
            case PRESSE -> presse(d);
            case ALAMBIC -> alambic(d);
            default -> { }
        }
    }

    private record Dessin(LaboBlockEntity be, LaboBlock bloc, PoseStack pose, MultiBufferSource buffers, int light, int overlay, double temps) {
        interface Mouvement {
            void applique(PoseStack pose);
        }

        /** Une pièce mobile ; le mouvement se fait autour de son axe. */
        void piece(String nom, Mouvement m) {
            float[] o = bloc.mobiles().get(nom);
            if (o == null) return;
            Minecraft mc = Minecraft.getInstance();
            BlockState state = be.getBlockState();
            BakedModel model = mc.getModelManager().getModel(cle(bloc, nom));
            pose.pushPose();
            pose.translate(o[0] / 16, o[1] / 16, o[2] / 16);
            m.applique(pose);
            pose.translate(-o[0] / 16, -o[1] / 16, -o[2] / 16);
            mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), buffers.getBuffer(Sheets.cutoutBlockSheet()), state, model, 1, 1, 1,
                    light, overlay, ModelData.EMPTY, null);
            pose.popPose();
        }

        /** Un item couché, centré en (x, z), posé à la hauteur y, large de {@code taille} pixels. */
        void item(ItemStack s, float x, float y, float z, float taille, float tour, float alpha, float[] teinte, int graine) {
            if (s.isEmpty() || taille < 0.05F) return;
            ItemRenderer items = Minecraft.getInstance().getItemRenderer();
            pose.pushPose();
            pose.translate(x / 16, y / 16, z / 16);
            pose.mulPose(Axis.YP.rotationDegrees(tour));
            GrillRenderer.draw(items, s, pose, buffers, light, overlay, taille / 16, taille / 16, 1, alpha, teinte, graine);
            pose.popPose();
        }

        private TextureAtlasSprite sprite(ResourceLocation id) {
            return Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(id);
        }

        /** Disque de liquide lumineux, qui tourne de {@code angle} degrés. */
        void disque(float x, float y, float z, float rayon, float angle, int rgb, int alpha) {
            TextureAtlasSprite s = sprite(EAU);
            VertexConsumer v = buffers.getBuffer(Sheets.translucentCullBlockSheet());
            pose.pushPose();
            pose.translate(x / 16, y / 16, z / 16);
            pose.mulPose(Axis.YP.rotationDegrees(angle));
            PoseStack.Pose p = pose.last();
            int n = 16;
            for (int i = 0; i < n; i += 2) {
                float r = rayon / 16;
                float[][] c = {{0, 0}, coin(i + 2, n, r), coin(i + 1, n, r), coin(i, n, r)};
                for (float[] q : c) {
                    v.addVertex(p, q[0], 0, q[1]).setColor(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, alpha)
                            .setUv(s.getU(0.5F + q[0] / r * 0.48F), s.getV(0.5F + q[1] / r * 0.48F))
                            .setOverlay(overlay).setLight(LightTexture.FULL_BRIGHT).setNormal(p, 0, 1, 0);
                }
            }
            pose.popPose();
        }

        private static float[] coin(int i, int n, float r) {
            float a = Mth.TWO_PI * i / n;
            return new float[] {Mth.cos(a) * r, Mth.sin(a) * r};
        }

        /** Petit cube lumineux (goutte, grain de poudre). */
        void grain(float x, float y, float z, float taille, int rgb, int alpha) {
            TextureAtlasSprite s = sprite(BLANC);
            VertexConsumer v = buffers.getBuffer(Sheets.translucentCullBlockSheet());
            float a = taille / 32;
            pose.pushPose();
            pose.translate(x / 16, y / 16, z / 16);
            PoseStack.Pose p = pose.last();
            float[][][] faces = {
                    {{-a, a, -a}, {-a, a, a}, {a, a, a}, {a, a, -a}}, {{-a, -a, a}, {-a, -a, -a}, {a, -a, -a}, {a, -a, a}},
                    {{a, a, -a}, {a, -a, -a}, {-a, -a, -a}, {-a, a, -a}}, {{-a, a, a}, {-a, -a, a}, {a, -a, a}, {a, a, a}},
                    {{-a, a, -a}, {-a, -a, -a}, {-a, -a, a}, {-a, a, a}}, {{a, a, a}, {a, -a, a}, {a, -a, -a}, {a, a, -a}}};
            for (float[][] f : faces) for (int i = 0; i < 4; i++) {
                v.addVertex(p, f[i][0], f[i][1], f[i][2]).setColor(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, alpha)
                        .setUv(s.getU(i < 2 ? 0.2F : 0.8F), s.getV(i == 0 || i == 3 ? 0.2F : 0.8F))
                        .setOverlay(overlay).setLight(LightTexture.FULL_BRIGHT).setNormal(p, 0, 1, 0);
            }
            pose.popPose();
        }
    }

    // ---- séchoir ----

    private static void sechoir(Dessin d, float partialTick) {
        LaboBlockEntity be = d.be;
        if (be.ventilateur()) {
            d.piece("ventilateur", p -> { });
            float a = be.souffle() ? (float) (d.temps * 1400 % 360) : 0;
            d.piece("helice", p -> p.mulPose(Axis.ZP.rotationDegrees(a)));
        }
        float t = be.sechage(partialTick), s = t * t * (3 - 2 * t);
        ItemStack sec = Objet.SECHOIR_SORTIE.pile();
        long now = Util.getMillis();
        for (int i = 0; i < LaboBlockEntity.CLAIES; i++) {
            ItemStack frais = be.contenu(i);
            if (frais.isEmpty()) continue;
            float[] c = LaboBlockEntity.place(i);
            float saut = Mth.clamp((now - be.sauts[i]) / 420F, 0, 1), haut = Mth.sin(saut * Mth.PI) * 3;
            boolean tourne = be.retourne(i);
            // À retourner : il se dandine pour appeler le joueur. Avec le ventilateur, il se soulève un peu.
            if (be.aRetourner() && !tourne) haut += Math.max(0, Mth.sin((float) (d.temps * 7 + i))) * 0.7F;
            else if (be.souffle()) haut += Math.max(0, Mth.sin((float) (d.temps * 11 + i * 1.9))) * 0.25F;
            float taille = 3.9F * (1 - 0.28F * s);
            d.pose.pushPose();
            d.pose.translate(c[0] / 16, (11.9F + haut) / 16, c[1] / 16);
            if (tourne) {
                float demi = taille * 0.27F / 16;
                d.pose.translate(0, demi, 0);
                d.pose.mulPose(Axis.XP.rotationDegrees(180 * saut));
                d.pose.translate(0, -demi, 0);
            }
            float[] fane = {1 - 0.25F * s, 1 - 0.5F * s, 1 - 0.12F * s};
            float tour = i * 137.5F;
            if (t < 1) d.item(frais, 0, 0, 0, taille, tour, 1, fane, i);
            if (s > 0.02F) d.item(sec, 0, 0, 0, taille * (t < 1 ? 1.03F : 1), tour, t < 1 ? s : 1, null, i);
            d.pose.popPose();
        }
    }

    // ---- broyeur ----

    private static void broyeur(Dessin d) {
        LaboBlockEntity.Geste g = d.be.geste;
        float a = g.angle, fait = Math.max(g.avance, d.be.tours());
        d.piece("manivelle", p -> p.mulPose(Axis.XP.rotationDegrees(a)));
        d.piece("engrenage_a", p -> p.mulPose(Axis.XP.rotationDegrees(a)));
        d.piece("engrenage_b", p -> p.mulPose(Axis.XP.rotationDegrees(-a * 1.8F)));
        d.piece("rouleaux", p -> p.mulPose(Axis.XP.rotationDegrees(-a)));
        boolean fini = g.etape == Labo.FINI && g.joueur >= 0;
        float ouvre = fini ? 4F : 0;
        d.piece("tiroir", p -> p.translate(0, 0, -ouvre / 16));
        int n = d.be.nombre();
        for (int i = 0; i < n; i++) {
            // Les chapeaux descendent l'un après l'autre entre les rouleaux.
            float t = Mth.clamp(fait * n - i, 0, 1), tremble = g.force * 0.25F * Mth.sin((float) d.temps * 40 + i * 2);
            float x = 8 + (i - 1) * 2.1F * (1 - t) + tremble, z = 8 + (i == 1 ? 1.4F : -0.9F) * (1 - t);
            d.item(d.be.contenu(i), x, 13.1F + i * 0.5F - t * 3, z, 4.6F * (1 - 0.75F * t), i * 80 + (float) d.temps * g.force * 60, 1, null, i);
        }
        if (n > 0 || fini) {
            ItemStack poudre = Objet.BROYEUR_SORTIE.pile();
            d.item(poudre, 8, 2.45F, 6.6F - ouvre, 1.2F + 3.8F * (fini ? 1 : fait), 0, fait > 0.03F || fini ? 1 : 0, null, 0);
            if (g.force > 0.15F && !fini) {
                for (int i = 0; i < 6; i++) {
                    float t = (float) Mth.frac(d.temps * 2.2 + i / 6.0);
                    d.grain(6.6F + (i * 37 % 10) * 0.3F, 8.6F - t * 5.6F, 7 + (i * 53 % 7) * 0.3F, 0.35F, 0xA48BFF, 220);
                }
            }
        }
    }

    // ---- cuve ----

    private static void cuve(Dessin d) {
        LaboBlockEntity be = d.be;
        LaboBlockEntity.Geste g = be.geste;
        boolean marche = g.etape == Labo.MARCHE;
        d.piece("pale", p -> p.mulPose(Axis.YP.rotationDegrees(-g.angle)));
        if (be.nombre() == 0) return;
        float t = marche || g.etape == Labo.FINI ? g.avance : 0;
        int rgb = Effet.tourbillon(t), clair = melange(rgb, 0xFFFFFF, 0.45F), avant = Effet.tourbillon(Math.max(0, t - 0.12F));
        float creux = marche ? 0.5F : 0, y = 10.2F + 0.05F * Mth.sin((float) d.temps * 3);
        d.disque(8, y - creux * 0.4F, 8, 6.05F, -g.angle * 0.55F, rgb, 235);
        // Traînées en spirale : la couleur d'avant, et des reflets.
        for (int i = 0; i < 26; i++) {
            float k = i / 26F, a = (float) Math.toRadians(-g.angle * (0.9F - 0.35F * k)) + k * 5.2F + (i % 2) * Mth.PI;
            float r = 0.9F + k * 4.7F;
            d.grain(8 + Mth.cos(a) * r, y + 0.02F, 8 + Mth.sin(a) * r, 0.8F - 0.4F * k, i % 3 == 0 ? clair : avant, marche ? 190 : 110);
        }
        for (int i = LaboBlockEntity.DOSES; i < LaboBlockEntity.DOSES + LaboBlockEntity.INGREDIENTS; i++) {
            ItemStack s = be.contenu(i);
            if (s.isEmpty()) continue;
            float fond = Mth.clamp(1 - t * 3.2F, 0, 1), a = (float) Math.toRadians(-g.angle * 0.7F) + i * 2.6F;
            d.item(s, 8 + Mth.cos(a) * 3.1F, y + 0.05F + 0.1F * Mth.sin((float) d.temps * 4 + i), 8 + Mth.sin(a) * 3.1F, 3.2F * fond, (float) Math.toDegrees(-a), 1, null, i);
        }
    }

    static int melange(int a, int b, float t) {
        int r = (int) Mth.lerp(t, a >> 16 & 255, b >> 16 & 255), g = (int) Mth.lerp(t, a >> 8 & 255, b >> 8 & 255), l = (int) Mth.lerp(t, a & 255, b & 255);
        return r << 16 | g << 8 | l;
    }

    // ---- presse ----

    static final float[][] MOULES = {{5.9F, 5.3F}, {10.1F, 5.3F}, {5.9F, 9.5F}, {10.1F, 9.5F}};
    /** Course du plateau jusqu'au moule. */
    private static final float COURSE = 5F;

    private static void presse(Dessin d) {
        LaboBlockEntity.Geste g = d.be.geste;
        float f = g.force;
        d.piece("levier", p -> p.mulPose(Axis.XP.rotationDegrees(-52 * f)));
        d.piece("plateau", p -> p.translate(0, -COURSE * Math.min(1, f * 1.05F) / 16, 0));
        boolean fini = g.etape == Labo.FINI && g.joueur >= 0;
        if (d.be.nombre() == 0 && !fini) return;
        ItemStack melange = d.be.contenu(0);
        int rgb = Effet.couleur(fini && melange.isEmpty() ? java.util.List.of() : Lot.de(melange).effets());
        if (fini) {
            // Les pastilles sautent une par une dans le bac.
            ItemStack p = Objet.PRESSE_SORTIE.pile();
            p.set(Lot.TYPE.get(), Lot.de(melange).avecMotif(g.motif));
            for (int i = 0; i < 4; i++) {
                float t = Mth.clamp((Util.getMillis() - g.recu) / 350F - i * 0.55F, 0, 1);
                float x = MOULES[i][0], z = Mth.lerp(t, MOULES[i][1], 0.8F), y = Mth.lerp(t, 4.45F, 1.05F) + Mth.sin(t * Mth.PI) * 3.4F;
                d.item(p, Mth.lerp(t, x, 5 + i * 2F), y, z, 2.5F, t * 360, 1, null, i);
            }
            return;
        }
        for (int i = 0; i < 4; i++) {
            float plein = d.be.geste.etape == Labo.PREPARE && d.be.geste.joueur >= 0 ? Mth.clamp(g.avance * 4 - i, 0, 1) : 1;
            if (plein <= 0) continue;
            float tasse = 1 - 0.65F * (g.etape == Labo.MARCHE ? g.avance : 0);
            for (int k = 0; k < 7; k++) {
                float a = k * 2.4F, r = k == 0 ? 0 : 0.8F * plein;
                d.grain(MOULES[i][0] + Mth.cos(a) * r, 4.4F + 0.35F * tasse, MOULES[i][1] + Mth.sin(a) * r, (k == 0 ? 1.3F : 0.9F) * plein, k % 2 == 0 ? rgb : melange(rgb, 0xFFFFFF, 0.4F), 255);
            }
        }
    }

    // ---- alambic ----

    private static void alambic(Dessin d) {
        LaboBlockEntity.Geste g = d.be.geste;
        boolean marche = g.etape == Labo.MARCHE;
        float tremble = marche ? Mth.sin((float) d.temps * 30) * (2 + 10 * Math.max(0, g.force - 0.7F)) : 0;
        d.piece("aiguille", p -> p.mulPose(Axis.ZP.rotationDegrees((g.force - 0.5F) * 180 + tremble)));
        d.piece("vanne", p -> p.mulPose(Axis.ZP.rotationDegrees(g.angle)));
        boolean fini = g.etape == Labo.FINI && g.joueur >= 0;
        if (d.be.nombre() == 0 && !fini) return;
        ItemStack fiole = Objet.ALAMBIC_SORTIE.pile();
        Lot l = Lot.de(d.be.contenu(0));
        fiole.set(Lot.TYPE.get(), l);
        int rgb = Effet.couleur(l.effets());
        d.item(fiole, 15.5F, 1.25F, 2.6F, 2F, 0, 1, null, 0);
        if (!marche) return;
        // Vapeur dans le serpentin, puis gouttes lumineuses dans la fiole.
        for (int i = 0; i < 14; i++) {
            float t = (float) Mth.frac(d.temps * 0.22 + i / 14.0), a = t * Mth.TWO_PI * 4;
            d.grain(15.5F + Mth.cos(a) * 1.85F, 12.3F - t * 5.6F, 8.2F + Mth.sin(a) * 1.85F, 0.55F, melange(rgb, 0xFFFFFF, 0.3F), 200);
        }
        float goutte = (float) Mth.frac(d.temps * (0.8 + g.force));
        d.grain(15.5F, 5.2F - goutte * goutte * 1.4F, 3, 0.45F, rgb, 255);
    }
}
