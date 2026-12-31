package fr.pandoramc.casino.client;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.casino.Blackjack;
import fr.pandoramc.casino.Casino;
import fr.pandoramc.casino.CasinoBlock;
import fr.pandoramc.casino.CasinoBlockEntity;
import fr.pandoramc.casino.Jeu;
import fr.pandoramc.casino.Jeu.Case;
import fr.pandoramc.casino.Jetons;
import fr.pandoramc.casino.PartieMises;
import fr.pandoramc.casino.PartieMises.Baccara;
import fr.pandoramc.casino.PartieMises.Craps;
import fr.pandoramc.casino.Poker;
import fr.pandoramc.casino.client.CasinoVue.Vol;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Tout ce qui bouge sur une table : roue, bille, dés, cartes, jetons, et les cases qui brillent pour celui qui joue. */
public class CasinoRenderer implements BlockEntityRenderer<CasinoBlockEntity> {
    static final ResourceLocation JETONS = tex("jetons"), CARTES = tex("cartes"), DIVERS = tex("divers");
    private static final ModelResourceLocation ROTOR = modele("table_roulette_rotor"), ROUE = modele("table_grande_roue_roue");
    static final float CARTE_L = 2.6F, CARTE_H = 3.66F, JETON_R = 0.78F, JETON_H = 0.3F;
    private static final int PLEIN = OverlayTexture.NO_OVERLAY, OR = 0xE3BE63;

    public CasinoRenderer(BlockEntityRendererProvider.Context context) {}

    private static ResourceLocation tex(String nom) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/entity/casino/" + nom + ".png");
    }

    private static ModelResourceLocation modele(String nom) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "block/mobile/" + nom));
    }

    public static void registerModels(ModelEvent.RegisterAdditional event) {
        event.register(ROTOR);
        event.register(ROUE);
    }

    /** Un dessin en cours : repère de la table en pixels, x = droite du modèle. */
    private record Scene(PoseStack ps, MultiBufferSource b, CasinoBlockEntity be, int light, List<Vol> vols) {
        float x(float u) {
            return be.jeu.fiche.largeur - 16 - u;
        }

        float sol() {
            return be.jeu.fiche.dessus;
        }
    }

    @Override
    public int getViewDistance() {
        return 48;
    }

    @Override
    public AABB getRenderBoundingBox(CasinoBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(4.5);
    }

    @Override
    public void render(CasinoBlockEntity be, float partiel, PoseStack ps, MultiBufferSource buffers, int light, int overlay) {
        if (be.getLevel() == null) return;
        for (ResourceLocation t : new ResourceLocation[] {JETONS, CARTES, DIVERS}) Minecraft.getInstance().getTextureManager().getTexture(t).setFilter(true, false);
        ps.pushPose();
        ps.translate(0.5, 0, 0.5);
        ps.mulPose(Axis.YP.rotationDegrees(switch (be.getBlockState().getValue(CasinoBlock.FACING)) {
            case EAST -> -90;
            case SOUTH -> 180;
            case WEST -> 90;
            default -> 0;
        }));
        ps.translate(-0.5, 0, -0.5);
        ps.scale(1 / 16F, 1 / 16F, 1 / 16F);
        Scene s = new Scene(ps, buffers, be, light, CasinoVue.vols(be));
        // temps écoulé (0 à 1) du lancer en cours
        float t = be.partie instanceof PartieMises m && m.phase == PartieMises.LANCE
                ? Mth.clamp(1 - (m.fin - be.getLevel().getGameTime() - partiel) / m.duree(), 0, 1) : 1;
        switch (be.jeu) {
            case ROULETTE -> roulette(s, (PartieMises) be.partie, t);
            case GRANDE_ROUE -> grandeRoue(s, (PartieMises) be.partie, t);
            case BACCARA -> baccara(s, (Baccara) be.partie, partiel);
            case CRAPS -> craps(s, (Craps) be.partie, t);
            case BLACKJACK -> blackjack(s, (Blackjack) be.partie);
            case POKER -> poker(s, (Poker) be.partie);
        }
        if (be.partie instanceof PartieMises m) mises(s, m);
        for (Vol v : s.vols) vol(s, v);
        LocalPlayer moi = Minecraft.getInstance().player;
        if (CasinoVue.regarde(be) && Minecraft.getInstance().screen instanceof CasinoScreen ecran) {
            marques(s, ecran);
            float[] m = moi == null ? null : CasinoVue.main(moi.getUUID(), be);
            if (m != null) bras(s, moi, m);
        }
        ps.popPose();
    }

    // ---- roues, bille et dés ----

    private static void piece(Scene s, ModelResourceLocation cle) {
        // le modèle est deux fois plus petit que la table (« echelle »)
        s.ps.scale(16, 16, 16);
        s.ps.translate(0.5, 0, 0.5);
        s.ps.scale(2, 2, 2);
        s.ps.translate(-0.5, 0, -0.5);
        Minecraft mc = Minecraft.getInstance();
        mc.getBlockRenderer().getModelRenderer().renderModel(s.ps.last(), s.b.getBuffer(Sheets.cutoutBlockSheet()), null, mc.getModelManager().getModel(cle),
                1, 1, 1, s.light, PLEIN, ModelData.EMPTY, null);
    }

    /** Du dernier angle au nouveau, en {@code tours} tours qui ralentissent. */
    private static float tourne(PartieMises m, float t, int tours, int force) {
        float reste = (float) Math.pow(1 - t, force);
        return m.angle - (tours * 360 + Math.floorMod(m.angle - m.angleAvant, 360)) * reste;
    }

    private static void roulette(Scene s, PartieMises m, float t) {
        float[] r = s.be.jeu.fiche.point("roue");
        float a = tourne(m, t, 3, 2);
        s.ps.pushPose();
        s.ps.translate(s.x(r[0]), 0, r[1]);
        s.ps.mulPose(Axis.YP.rotationDegrees(-a));
        s.ps.translate(-s.x(r[0]), 0, -r[1]);
        piece(s, ROTOR);
        s.ps.popPose();
        if (m.tirage.length == 0) return;
        int poche = 0;
        while (PartieMises.Roulette.CYLINDRE[poche] != m.tirage[0]) poche++;
        // la bille tourne à l'envers du rotor, puis tombe dans sa case et part avec elle
        float k = Mth.clamp(t / 0.86F, 0, 1), chute = Mth.clamp((t - 0.6F) / 0.26F, 0, 1);
        double ang = Math.toRadians(a + poche * 360F / 37 - 9 * 360 * (1 - k) * (1 - k));
        float ray = Mth.lerp(chute * chute, 8.6F, 5.15F), y = Mth.lerp(chute * chute, 16.3F, 14.75F) + Math.abs(Mth.sin(chute * 9.42F)) * (1 - chute) * 1.3F;
        s.ps.pushPose();
        s.ps.translate(s.x(r[0] + ray * (float) Math.sin(ang)), y, r[1] + ray * (float) Math.cos(ang));
        s.ps.mulPose(Axis.YP.rotationDegrees((float) Math.toDegrees(ang) * 2));
        cube(s, 0.36F, new int[] {8, 8, 8, 8, 8, 8});
        s.ps.popPose();
    }

    private static void grandeRoue(Scene s, PartieMises m, float t) {
        float[] r = s.be.jeu.fiche.point("roue");
        s.ps.pushPose();
        s.ps.translate(s.x(r[0]), r[2], r[1]);
        s.ps.mulPose(Axis.ZP.rotationDegrees(tourne(m, t, 5, 3)));
        s.ps.translate(-s.x(r[0]), -r[2], -r[1]);
        piece(s, ROUE);
        s.ps.popPose();
    }

    /** Cube centré ; {@code f} : cases de la planche « divers » pour haut, bas, nord, sud, est, ouest. */
    private static void cube(Scene s, float d, int[] f) {
        VertexConsumer b = s.b.getBuffer(RenderType.entityCutoutNoCull(DIVERS));
        PoseStack.Pose p = s.ps.last();
        float[][][] q = {{{-1, 1, -1}, {-1, 1, 1}, {1, 1, 1}, {1, 1, -1}}, {{-1, -1, 1}, {-1, -1, -1}, {1, -1, -1}, {1, -1, 1}}, {{1, 1, -1}, {1, -1, -1}, {-1, -1, -1}, {-1, 1, -1}},
                {{-1, 1, 1}, {-1, -1, 1}, {1, -1, 1}, {1, 1, 1}}, {{1, 1, 1}, {1, -1, 1}, {1, -1, -1}, {1, 1, -1}}, {{-1, 1, -1}, {-1, -1, -1}, {-1, -1, 1}, {-1, 1, 1}}};
        float[][] n = {{0, 1, 0}, {0, -1, 0}, {0, 0, -1}, {0, 0, 1}, {1, 0, 0}, {-1, 0, 0}};
        for (int i = 0; i < 6; i++) {
            float u = f[i] % 8 / 8F, v = f[i] / 8 / 2F;
            for (int k = 0; k < 4; k++) {
                float[] c = q[i][k];
                b.addVertex(p, c[0] * d, c[1] * d, c[2] * d).setColor(-1).setUv(u + (k > 1 ? 1 / 8F : 0), v + (k == 1 || k == 2 ? 0.5F : 0))
                        .setOverlay(PLEIN).setLight(s.light).setNormal(p, n[i][0], n[i][1], n[i][2]);
            }
        }
    }

    private static void de(Scene s, float u, float v, float y, int face, float tour, int graine) {
        int cote = face == 1 || face == 6 ? 2 : 1, autre = face == 3 || face == 4 ? 2 : 3;
        s.ps.pushPose();
        s.ps.translate(s.x(u), y + 1, v);
        s.ps.mulPose(Axis.YP.rotationDegrees(graine * 37 - 20));
        s.ps.mulPose(Axis.XP.rotationDegrees(tour * 720));
        s.ps.mulPose(Axis.ZP.rotationDegrees(tour * 540));
        cube(s, 1, new int[] {face - 1, 6 - face, cote - 1, 6 - cote, autre - 1, 6 - autre});
        s.ps.popPose();
    }

    private static void craps(Scene s, Craps m, float t) {
        if (m.tirage.length == 2) {
            float[] de = s.be.jeu.fiche.point("lanceur");
            float k = 1 - (1 - t) * (1 - t), saut = Math.abs(Mth.cos(t * 7.85F)) * (1 - t) * 7;
            for (int i = 0; i < 2; i++) {
                float[] a = s.be.jeu.fiche.point("des", i);
                // ils rebondissent sur le bord du fond avant de revenir
                float loin = Mth.sin(Mth.clamp(k, 0, 1) * Mth.PI) * 15;
                de(s, Mth.lerp(k, de[0] + i * 2, a[0]) - loin * 0.6F, Mth.lerp(k, de[1], a[1]) + loin, s.sol() + saut, m.tirage[i], 1 - t, i);
            }
        }
        if (m.point == 0) carreau(s, 60, 23.6F, s.sol() + 0.12F, 1.3F, 10);
        else for (Case c : s.be.jeu.fiche.cases) if (c.id().equals("p" + m.point)) carreau(s, c.u() + 1.9F, 25.6F, s.sol() + 0.12F, 1.3F, 9);
    }

    /** Une case ronde de la planche « divers », posée à plat. */
    private static void carreau(Scene s, float u, float v, float y, float r, int f) {
        plat(s, DIVERS, u, v, y, r, r, 0, f % 8 / 8F, f / 8 / 2F, (f % 8 + 1) / 8F, (f / 8 + 1) / 2F, 1);
    }

    // ---- cartes et jetons ----

    /** Image posée à plat, le haut vers l'arrière de la table quand {@code angle} = 0. */
    private static void plat(Scene s, ResourceLocation tex, float u, float v, float y, float l, float h, float angle, float u0, float v0, float u1, float v1, float ombre) {
        VertexConsumer b = s.b.getBuffer(RenderType.entityCutoutNoCull(tex));
        PoseStack.Pose p = s.ps.last();
        float a = angle * Mth.DEG_TO_RAD, c = Mth.cos(a), d = Mth.sin(a);
        float[][] q = {{-l, h, u0, v0}, {-l, -h, u0, v1}, {l, -h, u1, v1}, {l, h, u1, v0}};
        for (float[] k : q) {
            // droite de la carte = (cos, sin), haut = (-sin, cos)
            float x = s.x(u + k[0] * c - k[1] * d), z = v + k[0] * d + k[1] * c;
            b.addVertex(p, x, y, z).setColor(ombre, ombre, ombre, 1).setUv(k[2], k[3]).setOverlay(PLEIN).setLight(s.light).setNormal(p, 0, 1, 0);
        }
    }

    static float[] uvCarte(int carte) {
        int c = carte < 0 ? 0 : carte % 13, l = carte < 0 ? 4 : carte / 13;
        return new float[] {c / 13F, l / 5F, (c + 1) / 13F, (l + 1) / 5F};
    }

    private static void carte(Scene s, int carte, float u, float v, float y, float angle, float taille) {
        float[] q = uvCarte(carte);
        plat(s, CARTES, u, v, y, CARTE_L / 2 * taille, CARTE_H / 2 * taille, angle, q[0], q[1], q[2], q[3], 1);
    }

    /** Une pile d'une seule sorte, {@code n} jetons. */
    private static void pile(Scene s, int sorte, float u, float v, float y, int n) {
        VertexConsumer b = s.b.getBuffer(RenderType.entityCutoutNoCull(JETONS));
        PoseStack.Pose p = s.ps.last();
        float x = s.x(u);
        for (int i = 0; i < n; i++) for (int k = 0; k < 8; k++) {
            float a = (k + i * 0.37F) * Mth.PI / 4, c = a + Mth.PI / 4, m = a + Mth.PI / 8, y0 = y + i * JETON_H, y1 = y0 + JETON_H;
            float[][] q = {{a, y1, 0}, {a, y0, 0}, {c, y0, 1}, {c, y1, 1}};
            for (float[] f : q) b.addVertex(p, x + JETON_R * Mth.cos(f[0]), f[1], v + JETON_R * Mth.sin(f[0])).setColor(-1)
                    .setUv((sorte + (k + f[2]) / 8F) / 6F, f[1] == y1 ? 64 / 80F : 1).setOverlay(PLEIN).setLight(s.light).setNormal(p, Mth.cos(m), 0, Mth.sin(m));
        }
        plat(s, JETONS, u, v, y + n * JETON_H + 0.005F, JETON_R, JETON_R, 0, sorte / 6F, 0, (sorte + 1) / 6F, 0.8F, 1);
    }

    /** Une mise : les gros jetons dessous, en une seule colonne tant qu'elle n'est pas trop haute. */
    private static void mise(Scene s, int montant, float u, float v, float y) {
        if (montant <= 0) return;
        int[] n = Jetons.decouper(montant);
        int haut = 0, colonne = 0;
        for (int i = 5; i >= 0; i--) for (int reste = n[i]; reste > 0 && colonne < 4; ) {
            int k = Math.min(reste, 12 - haut);
            pile(s, i, u + (colonne % 2) * 1.6F, v + (colonne / 2) * 1.6F, y + haut * JETON_H, k);
            haut += k;
            reste -= k;
            if (haut < 12) continue;
            haut = 0;
            colonne++;
        }
    }

    /** Le tapis d'un joueur de poker : une colonne par sorte de jeton. */
    private static void tapis(Scene s, int montant, float u, float v, float angle) {
        int[] n = Jetons.decouper(montant);
        // de la petite monnaie, pour que le tapis ait l'air d'un tapis
        for (int i = 5; i > 1; i--) if (n[i] > 1 && n[i - 1] == 0) {
            n[i]--;
            n[i - 1] = Jetons.VALEURS[i] / Jetons.VALEURS[i - 1];
        }
        int c = 0;
        float a = angle * Mth.DEG_TO_RAD;
        for (int i = 5; i >= 0; i--) {
            if (n[i] == 0) continue;
            float d = (c % 2 - 0.5F) * 1.65F, e = (c / 2 - 0.5F) * -1.65F;
            pile(s, i, u + d * Mth.cos(a) - e * Mth.sin(a), v + d * Mth.sin(a) + e * Mth.cos(a), s.sol(), Math.min(14, n[i]));
            c++;
        }
    }

    private static void mises(Scene s, PartieMises m) {
        java.util.HashMap<String, Integer> rangs = new java.util.HashMap<>();
        for (Map.Entry<UUID, Map<String, Integer>> j : m.mises.entrySet()) for (var e : j.getValue().entrySet()) {
            Case c = s.be.jeu.fiche.trouver(e.getKey());
            int k = rangs.merge(e.getKey(), 1, Integer::sum) - 1;
            // plusieurs joueurs sur la même case : piles côte à côte
            float d = c.pres() || c.r()[2] - c.r()[0] < 3 ? 0.55F : 1.7F;
            mise(s, e.getValue() - CasinoVue.enVol(s.vols, "m/" + e.getKey() + "/" + j.getKey()), c.u() + (k % 2 == 0 ? k / 2 : -(k + 1) / 2) * d, c.v(), s.sol());
        }
    }

    private static void vol(Scene s, Vol v) {
        float t = v.avance();
        if (t < 0) {
            // pas encore parti : il attend à sa place
            if (v.e().type() == CasinoBlockEntity.JETONS && v.e().cle().isEmpty()) mise(s, v.e().valeur(), v.e().u0(), v.e().v0(), s.sol());
            return;
        }
        float k = t * t * (3 - 2 * t), u = Mth.lerp(k, v.e().u0(), v.e().u1()), w = Mth.lerp(k, v.e().v0(), v.e().v1());
        if (v.e().type() == CasinoBlockEntity.CARTE) carte(s, v.e().valeur(), u, w, s.sol() + 0.5F + Mth.sin(k * Mth.PI) * 1.2F, k * 360, 1);
        else mise(s, v.e().valeur(), u, w, s.sol() + Mth.sin(k * Mth.PI) * 2.2F);
    }

    private static void baccara(Scene s, Baccara m, float partiel) {
        if (m.phase == PartieMises.MISES || m.tirage.length != 6) return;
        float passe = m.phase == PartieMises.LANCE ? m.duree() - (m.fin - s.be.getLevel().getGameTime() - partiel) : 9999;
        float[] sabot = s.be.jeu.fiche.point("sabot");
        for (int c = 0; c < 2; c++) {
            var l = s.be.jeu.fiche.json.getAsJsonObject("cartes").getAsJsonArray(c == 0 ? "joueur" : "banquier");
            boolean trois = m.tirage[c * 3 + 2] >= 0 && passe > Baccara.depart(m.tirage, c, 2);
            for (int i = 0; i < 3; i++) {
                int carte = m.tirage[c * 3 + i];
                float k = (passe - Baccara.depart(m.tirage, c, i)) / 9F;
                if (carte < 0 || k < 0) continue;
                float e = Mth.clamp(k, 0, 1);
                e = e * e * (3 - 2 * e);
                float u = l.get(0).getAsFloat() + (i - (trois ? 1 : 0.5F)) * 2.85F, v = l.get(1).getAsFloat();
                carte(s, k < 0.75F ? -1 : carte, Mth.lerp(e, sabot[0], u), Mth.lerp(e, sabot[1], v), s.sol() + 0.06F + Mth.sin(e * Mth.PI) * 1.3F, 0, 1);
            }
        }
    }

    private static void blackjack(Scene s, Blackjack m) {
        float[] banque = s.be.jeu.fiche.point("banque");
        for (int i = 0; i < 5; i++) {
            Blackjack.Siege g = m.sieges[i];
            float[] c = s.be.jeu.fiche.place(i, "cartes"), p = s.be.jeu.fiche.place(i, "mise");
            float angle = s.be.jeu.fiche.angle(i), a = angle * Mth.DEG_TO_RAD, co = Mth.cos(a), si = Mth.sin(a);
            mise(s, g.mise - CasinoVue.enVol(s.vols, "m/" + i), p[0], p[1], s.sol());
            int mains = g.mains.size();
            for (int k = 0; k < mains; k++) {
                Blackjack.Main h = g.mains.get(k);
                float d = (k - (mains - 1) / 2F) * (mains > 2 ? 3.4F : 4.2F), taille = mains > 1 ? 0.8F : 1;
                if (!h.payee) mise(s, h.mise, p[0] + (k - (mains - 1) / 2F) * 1.7F * co, p[1] + (k - (mains - 1) / 2F) * 1.7F * si, s.sol());
                for (int x = 0; x < h.cartes.size(); x++) {
                    if (CasinoVue.enVol(s.vols, "c/" + i + "/" + k + "/" + x) > 0) continue;
                    // cartes en escalier : l'indice de chacune reste visible
                    float r = d + (x - Math.min(h.cartes.size() - 1, 4) / 2F) * 1.1F * taille, t = -x * 0.35F;
                    carte(s, h.cartes.get(x), c[0] + r * co - t * si, c[1] + r * si + t * co, s.sol() + 0.06F + x * 0.04F, angle, taille);
                }
            }
        }
        int n = m.banque.size();
        float pas = n > 4 ? 1.7F : n > 3 ? 2.1F : 2.8F;
        // le croupier les lit à l'endroit, comme les joueurs
        int sens = CasinoVue.regarde(s.be) && CasinoVue.derriere() ? -1 : 1;
        for (int x = 0; x < n; x++) {
            if (CasinoVue.enVol(s.vols, "b/" + x) == 0) carte(s, m.banque.get(x), banque[0] + sens * (x - (n - 1) / 2F) * pas, banque[1], s.sol() + 0.06F + x * 0.04F, sens < 0 ? 180 : 0, 1);
        }
    }

    private static void poker(Scene s, Poker m) {
        UUID moi = Minecraft.getInstance().player == null ? null : Minecraft.getInstance().player.getUUID();
        Casino.Privee mien = CasinoVue.PRIVEES.get(s.be.getBlockPos());
        for (int i = 0; i < 6; i++) {
            Poker.Siege g = m.sieges[i];
            if (g.joueur == null) continue;
            float[] c = s.be.jeu.fiche.place(i, "cartes"), p = s.be.jeu.fiche.place(i, "mise"), q = s.be.jeu.fiche.place(i, "tapis");
            float angle = s.be.jeu.fiche.angle(i), a = angle * Mth.DEG_TO_RAD;
            tapis(s, g.tapis - CasinoVue.enVol(s.vols, "s/" + i), q[0], q[1], angle);
            mise(s, g.mise - CasinoVue.enVol(s.vols, "m/" + i), p[0], p[1], s.sol());
            if (g.couche) continue;
            for (int x = 0; x < g.cartes.size(); x++) {
                if (CasinoVue.enVol(s.vols, "p/" + i + "/" + x) > 0) continue;
                int carte = g.cartes.get(x);
                if (carte < 0 && g.joueur.equals(moi) && mien != null && mien.numero() == m.numero && m.phase > Poker.DONNE) carte = x == 0 ? mien.a() : mien.b();
                float d = (x - 0.5F) * (carte < 0 ? 1.5F : 2.3F);
                carte(s, carte, c[0] + d * Mth.cos(a), c[1] + d * Mth.sin(a), s.sol() + 0.06F + x * 0.05F, angle + (x - 0.5F) * 8, 1);
            }
        }
        for (int x = 0; x < m.tableau.size(); x++) {
            float[] p = s.be.jeu.fiche.point("tableau", x);
            if (CasinoVue.enVol(s.vols, "t/" + x) == 0) carte(s, m.tableau.get(x), p[0], p[1], s.sol() + 0.06F, 0, 1.12F);
        }
        float[] pot = s.be.jeu.fiche.point("pot");
        int n = m.pot - CasinoVue.enVol(s.vols, "pot");
        if (n > 0) tapis(s, n, pot[0], pot[1], 0);
        if (m.bouton >= 0 && m.phase != Poker.ATTENTE) {
            float[] q = s.be.jeu.fiche.place(m.bouton, "tapis");
            float a = s.be.jeu.fiche.angle(m.bouton) * Mth.DEG_TO_RAD;
            carreau(s, q[0] - 3 * Mth.sin(a), q[1] + 3 * Mth.cos(a), s.sol() + 0.12F, 0.85F, 11);
        }
    }

    // ---- cases qui brillent ----

    private static void rect(Scene s, float[] r, float y, int argb) {
        VertexConsumer b = s.b.getBuffer(RenderType.debugQuads());
        PoseStack.Pose p = s.ps.last();
        b.addVertex(p, s.x(r[0]), y, r[1]).setColor(argb);
        b.addVertex(p, s.x(r[0]), y, r[3]).setColor(argb);
        b.addVertex(p, s.x(r[2]), y, r[3]).setColor(argb);
        b.addVertex(p, s.x(r[2]), y, r[1]).setColor(argb);
    }

    private static void cadre(Scene s, float[] r, int argb) {
        float e = 0.22F, y = s.sol() + 0.05F;
        rect(s, new float[] {r[0], r[1], r[2], r[1] + e}, y, argb);
        rect(s, new float[] {r[0], r[3] - e, r[2], r[3]}, y, argb);
        rect(s, new float[] {r[0], r[1] + e, r[0] + e, r[3] - e}, y, argb);
        rect(s, new float[] {r[2] - e, r[1] + e, r[2], r[3] - e}, y, argb);
    }

    static void anneau(Scene s, float u, float v, float r, float e, int argb) {
        VertexConsumer b = s.b.getBuffer(RenderType.debugQuads());
        PoseStack.Pose p = s.ps.last();
        for (int i = 0; i < 32; i++) {
            float a = i * Mth.TWO_PI / 32, c = a + Mth.TWO_PI / 32, y = s.sol() + 0.05F;
            b.addVertex(p, s.x(u + r * Mth.cos(a)), y, v + r * Mth.sin(a)).setColor(argb);
            b.addVertex(p, s.x(u + r * Mth.cos(c)), y, v + r * Mth.sin(c)).setColor(argb);
            b.addVertex(p, s.x(u + (r - e) * Mth.cos(c)), y, v + (r - e) * Mth.sin(c)).setColor(argb);
            b.addVertex(p, s.x(u + (r - e) * Mth.cos(a)), y, v + (r - e) * Mth.sin(a)).setColor(argb);
        }
    }

    private static void marques(Scene s, CasinoScreen ecran) {
        CasinoBlockEntity be = s.be;
        Case vise = ecran.survol();
        float bat = 0.6F + 0.4F * Mth.sin(net.minecraft.Util.getMillis() / 180F);
        int or = (int) (bat * 255) << 24 | OR;
        if (be.partie instanceof PartieMises m) {
            if (vise != null) {
                // roulette : tous les numéros couverts s'éclairent
                if (be.jeu == Jeu.ROULETTE) for (Case c : be.jeu.fiche.cases) if (c.x() == 35 && vise.a(c.n()[0])) rect(s, c.r(), s.sol() + 0.03F, 0x55FFFFFF);
                if (!vise.pres()) cadre(s, vise.r(), 0xFFFFFFFF);
                else anneau(s, vise.u(), vise.v(), 0.95F, 0.25F, 0xFFFFFFFF);
            }
            if (m.phase != PartieMises.RESULTAT) return;
            for (Case c : be.jeu.fiche.cases) if (!c.pres() && ecran.gagnante(m, c)) cadre(s, c.r(), or);
            return;
        }
        boolean croupier = ecran.croupier(be);
        if (croupier) {
            var e = be.etape;
            if (e != null && e.actif() && e.bouton().isEmpty()) anneau(s, e.u(), e.v(), 2.9F, 0.35F, or);
        } else if (be.partie instanceof Blackjack m) {
            if (vise != null) anneau(s, vise.u(), vise.v(), 2.75F, 0.3F, 0xFFFFFFFF);
            if (m.phase == Blackjack.JOUEURS && m.place >= 0) {
                float[] c = be.jeu.fiche.place(m.place, "mise");
                anneau(s, c[0], c[1], 2.75F, 0.3F, or);
            }
        } else if (be.partie instanceof Poker m) {
            int place = ecran.placeVisee();
            for (int i = 0; i < 6; i++) {
                float[] c = be.jeu.fiche.place(i, "cartes");
                if (m.sieges[i].joueur == null && ecran.sansPlace(m)) anneau(s, c[0], c[1], 2.4F, 0.3F, i == place ? 0xFFFFFFFF : 0x80E3BE63);
                else if (i == m.tour) anneau(s, c[0], c[1], 3, 0.3F, or);
            }
        }
    }

    /** Le bras du joueur au-dessus de la table, comme il le verrait. */
    private static void bras(Scene s, LocalPlayer moi, float[] m) {
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(moi) instanceof PlayerRenderer r)) return;
        boolean droite = moi.getMainArm() == HumanoidArm.RIGHT;
        int sens = CasinoVue.derriere() ? 1 : -1;
        float recul = (1 - m[2]) * 16;
        PoseStack ps = s.ps;
        ps.pushPose();
        ps.translate(s.x(m[0]), s.sol() + 1 + recul * 0.3F, m[1] + sens * recul);
        ps.mulPose(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), new Vector3f(0, -0.45F, -sens).normalize()));
        ps.scale(14, 14, 14);
        ps.translate(droite ? 6 / 16F : -6 / 16F, -12 / 16F, 0);
        CasinoVue.mainPosee = true;
        try {
            if (droite) r.renderRightHand(ps, s.b, s.light, moi);
            else r.renderLeftHand(ps, s.b, s.light, moi);
        } finally {
            CasinoVue.mainPosee = false;
        }
        ps.popPose();
    }
}
