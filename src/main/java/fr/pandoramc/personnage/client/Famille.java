package fr.pandoramc.personnage.client;

import java.util.Arrays;
import java.util.List;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.personnage.Questions;
import fr.pandoramc.station.CharacterLook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;

/**
 * Personnages montrés pendant les questions : celui que le joueur vient de créer, à l'âge du chapitre en cours, et ses
 * parents, fabriqués à partir de ses propres traits (peau, yeux, nez, bouche, couleur de cheveux). Tous sont habillés.
 */
final class Famille {
    private static final int RES = CharacterLook.RES;
    /** Chapitres du fichier des questions. */
    private static final int ENFANCE = 0, ADOLESCENCE = 1, BASCULE = 2;

    private static final int JEAN = 0x3F4E6B, CHAUSSURES = 0x2B2623;
    private static final int[] HAUTS_ENFANT = {0xB5483A, 0x3F6FA0, 0xC79A3A, 0x5B8A5A};
    private static final int[] HAUTS_PERE = {0x5E6B4A, 0x7A3F34, 0x44586E}, HAUTS_MERE = {0xA86A6F, 0x6E7FA3, 0xC2A25C};

    /** Un personnage : son skin sans habits, puis sa texture habillée. */
    private static final class Figure {
        final ResourceLocation id;
        final NativeImage image = new NativeImage(RES, RES, true);
        final DynamicTexture texture = new DynamicTexture(image);
        int[] peau;
        boolean slim;

        Figure(String nom) {
            id = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "personnage_" + nom);
            Minecraft.getInstance().getTextureManager().register(id, texture);
        }

        void peindre(CharacterLook look) {
            peau = look.paint();
            slim = look.slim;
        }

        void habiller(int haut, int bas, boolean manchesCourtes, boolean tablier) {
            int[] px = Famille.habiller(peau, slim, haut, bas, manchesCourtes, tablier);
            for (int i = 0; i < px.length; i++) {
                int c = px[i];
                image.setPixelRGBA(i % RES, i / RES, (c & 0xFF00FF00) | ((c & 0xFF) << 16) | ((c >> 16) & 0xFF));
            }
            texture.upload();
        }
    }

    private Figure moi, pere, mere;
    private final PlayerModel<LivingEntity> large, fin;
    private CharacterLook look;
    private boolean femme;
    /** Ce qui est peint en ce moment sur le personnage : chapitre, puis voie dont il porte les habits (-1 = aucun). */
    private int chapitre = -1, voie = -1;

    Famille(PlayerModel<LivingEntity> large, PlayerModel<LivingEntity> fin) {
        this.large = large;
        this.fin = fin;
    }

    void fermer() {
        if (moi == null) return;
        for (Figure f : new Figure[] {moi, pere, mere}) Minecraft.getInstance().getTextureManager().release(f.id);
        moi = pere = mere = null;
    }

    /** À appeler quand on arrive sur les questions : le personnage a pu changer. */
    void prendre(CharacterLook look, boolean femme) {
        if (moi == null) {
            moi = new Figure("moi");
            pere = new Figure("pere");
            mere = new Figure("mere");
        }
        this.look = look.copy();
        this.femme = femme;
        chapitre = -1;
        pere.peindre(parent(false));
        mere.peindre(parent(true));
        int h = hasard();
        pere.habiller(HAUTS_PERE[h % 3], JEAN, false, false);
        mere.habiller(HAUTS_MERE[h / 3 % 3], 0x4A4550, false, false);
    }

    /** Met le personnage à l'âge du chapitre, dans les habits de la voie (-1 : pas encore choisie). */
    void montrer(int nouveauChapitre, int nouveauVoie) {
        boolean jeune = nouveauChapitre <= ADOLESCENCE;
        if (chapitre < 0 || jeune != (chapitre <= ADOLESCENCE)) moi.peindre(jeune ? jeune() : look);
        else if (chapitre == nouveauChapitre && voie == nouveauVoie) return;
        chapitre = nouveauChapitre;
        voie = nouveauVoie;
        if (chapitre == ENFANCE) moi.habiller(HAUTS_ENFANT[hasard() % 4], JEAN, true, false);
        else if (chapitre == ADOLESCENCE) moi.habiller(0x8A4038, 0x2F3440, false, false);
        else if (chapitre == BASCULE || voie < 0) moi.habiller(0x5D6B45, 0x3B3F4A, false, false);
        else {
            Questions.Voie m = Questions.voies().get(voie);
            moi.habiller(couleur(m.haut()), couleur(m.bas()), false, m.tablier());
        }
    }

    private static int couleur(String hex) {
        return Integer.parseInt(hex.substring(1), 16);
    }

    // --- Traits ---------------------------------------------------------------------------------

    /** Toujours le même nombre pour le même personnage : ses parents ne changent pas d'une fois à l'autre. */
    private int hasard() {
        return Arrays.hashCode(Arrays.copyOf(look.value, CharacterLook.TATTOO)) & 0xFFFF;
    }

    private static int option(int champ, String... noms) {
        for (String nom : noms) for (int i = 0; i < CharacterLook.count(champ); i++) if (CharacterLook.option(champ, i).equals(nom)) return i;
        return 0;
    }

    private boolean est(int champ, String... noms) {
        return List.of(noms).contains(look.name(champ));
    }

    /** Couleur de cheveux d'origine : une teinture ou des cheveux gris cachent du brun. */
    private int cheveux() {
        boolean naturelle = look.value[CharacterLook.HAIR_COLOR] < 26 && !est(CharacterLook.HAIR_COLOR, "Gris", "Blanc", "Bleu nuit", "Rose", "Poivre et sel", "Argent");
        return naturelle ? look.value[CharacterLook.HAIR_COLOR] : option(CharacterLook.HAIR_COLOR, "Brun");
    }

    /** Le personnage enfant ou adolescent : ni barbe, ni rides, ni maquillage, ni tatouages. */
    private CharacterLook jeune() {
        CharacterLook l = look.copy();
        Arrays.fill(l.value, CharacterLook.TATTOO, CharacterLook.FIELDS, 0);
        l.value[CharacterLook.BEARD] = 0;
        l.value[CharacterLook.MAKEUP] = 0;
        l.value[CharacterLook.LIP] = 0;
        l.value[CharacterLook.BODY_SHAPE] = 0;
        l.value[CharacterLook.HAIR_COLOR] = cheveux();
        if (!est(CharacterLook.MARK, "Rousseur", "Taches de son", "Grain de beauté", "Joues rosées", "Fossettes", "Tache de vin")) l.value[CharacterLook.MARK] = 0;
        if (est(CharacterLook.HAIR_STYLE, "Chauve", "Rasé", "Dégarni")) {
            l.value[CharacterLook.HAIR_STYLE] = option(CharacterLook.HAIR_STYLE, femme ? "Carré" : "Court");
        }
        return l;
    }

    private CharacterLook parent(boolean mere) {
        CharacterLook l = look.copy();
        l.base(null, 0);
        Arrays.fill(l.value, CharacterLook.TATTOO, CharacterLook.FIELDS, 0);
        int h = hasard();
        l.slim = mere;
        l.value[CharacterLook.BODY_SHAPE] = 0;
        l.value[CharacterLook.HAIR_COLOR] = cheveux();
        if (!est(CharacterLook.MARK, "Rousseur", "Taches de son")) l.value[CharacterLook.MARK] = mere ? 0 : option(CharacterLook.MARK, "Rides");
        if (est(CharacterLook.EYE, "Fermés", "Vairons", "Maquillés", "Clin d'œil", "Fardés", "Regard de côté", "Yeux de chat")) l.value[CharacterLook.EYE] = 0;
        l.value[CharacterLook.MOUTH] = option(CharacterLook.MOUTH, mere ? "Mince sourire" : "Sourire timide");
        if (mere) {
            String[] coiffures = {"Longs ondulés", "Carré", "Demi-queue", "Chignon bas"};
            l.value[CharacterLook.HAIR_STYLE] = option(CharacterLook.HAIR_STYLE, coiffures[h % 4]);
            if (l.value[CharacterLook.HAIR_COLOR] < 7) l.value[CharacterLook.HAIR_COLOR]++; // un peu plus claire
            l.value[CharacterLook.BEARD] = 0;
            l.value[CharacterLook.BROW] = option(CharacterLook.BROW, "Fins");
            l.value[CharacterLook.LIP] = option(CharacterLook.LIP, "Rosées");
            l.value[CharacterLook.MAKEUP] = option(CharacterLook.MAKEUP, "Naturel");
        } else {
            String[] coiffures = {"Raie de côté", "Dégradé", "Plaqués en arrière", "Court"}, barbes = {"Courte", "Moustache", "De 3 jours"};
            l.value[CharacterLook.HAIR_STYLE] = option(CharacterLook.HAIR_STYLE, coiffures[h / 4 % 4]);
            l.value[CharacterLook.BEARD] = option(CharacterLook.BEARD, barbes[h / 16 % 3]);
            l.value[CharacterLook.BROW] = option(CharacterLook.BROW, "Épais");
            l.value[CharacterLook.LIP] = 0;
            l.value[CharacterLook.MAKEUP] = 0;
        }
        return l;
    }

    // --- Habits ---------------------------------------------------------------------------------

    /** Peint un haut, un pantalon et des chaussures sur un skin. Coordonnées en pixels d'un skin 64 × 64. */
    private static int[] habiller(int[] peau, boolean slim, int haut, int bas, boolean manchesCourtes, boolean tablier) {
        int[] px = peau.clone();
        // rien par-dessus les habits
        for (int[] r : new int[][] {{16, 32, 24, 16}, {40, 32, 16, 16}, {48, 48, 16, 16}, {0, 32, 16, 16}, {0, 48, 16, 16}}) {
            for (int y = r[1] * 4; y < (r[1] + r[3]) * 4; y++) Arrays.fill(px, y * RES + r[0] * 4, y * RES + (r[0] + r[2]) * 4, 0);
        }
        int[] corps = {4, 8, 4, 8}, bras = {4, slim ? 3 : 4, 4, slim ? 3 : 4}, jambe = {4, 4, 4, 4};
        tissu(px, 20, 16, 16, 4, haut, null);
        tissu(px, 16, 20, 24, 11, haut, corps);
        tissu(px, 16, 30.75F, 24, 1.25F, 0x33261C, corps); // ceinture
        tissu(px, 23.25F, 30.75F, 1.5F, 1.25F, 0x9C8A5E, null);
        // encolure : la peau du cou reste visible
        for (int y = 0; y < 5; y++) for (int x = 88 + y; x < 104 - y; x++) px[(80 + y) * RES + x] = peau[(80 + y) * RES + x];
        for (int y = 0; y < 6; y++) for (int x = 88 + y - 1; x < 104 - y + 1; x++) {
            int i = (80 + y) * RES + x;
            if (px[i] != peau[i]) px[i] = nuance(haut, 0.72F);
        }
        for (int[] o : new int[][] {{40, 16}, {32, 48}}) {
            int tour = slim ? 14 : 16;
            tissu(px, o[0] + 4, o[1], slim ? 3 : 4, 4, haut, null);
            float longueur = manchesCourtes ? 4.5F : 9.25F;
            tissu(px, o[0], o[1] + 4, tour, longueur, haut, bras);
            tissu(px, o[0], o[1] + 4 + longueur - 0.75F, tour, 0.75F, nuance(haut, 0.78F), bras);
        }
        for (int[] o : new int[][] {{0, 16}, {16, 48}}) {
            tissu(px, o[0] + 4, o[1], 4, 4, bas, null);
            tissu(px, o[0], o[1] + 4, 16, 9.5F, bas, jambe);
            tissu(px, o[0], o[1] + 13, 16, 0.5F, nuance(bas, 0.75F), jambe);
            tissu(px, o[0], o[1] + 13.5F, 16, 2.5F, CHAUSSURES, jambe);
            tissu(px, o[0], o[1] + 15.5F, 16, 0.5F, 0x6E665C, jambe); // semelle
            tissu(px, o[0] + 8, o[1], 4, 4, 0x1E1B19, null);
        }
        if (tablier) {
            int cuir = (haut & 0xFF) > 0xA0 ? 0x3F4A54 : 0x7A5636;
            tissu(px, 21.25F, 22, 5.5F, 10, cuir, null);
            tissu(px, 16, 27.5F, 24, 0.75F, nuance(cuir, 0.7F), null);
            tissu(px, 22.5F, 24, 3, 0.25F, nuance(cuir, 0.65F), null); // poche
            for (int[] o : new int[][] {{4, 16}, {20, 48}}) tissu(px, o[0], o[1] + 4, 4, 5, cuir, null);
        }
        return px;
    }

    /** Un morceau de tissu avec son grain et ses plis ; {@code faces} : largeur des faces, plus sombres vers les bords. */
    private static void tissu(int[] px, float x, float y, float w, float h, int rgb, int[] faces) {
        int x0 = Math.round(x * 4), y0 = Math.round(y * 4), x1 = Math.round((x + w) * 4), y1 = Math.round((y + h) * 4);
        for (int py = y0; py < y1; py++) for (int pxx = x0; pxx < x1; pxx++) {
            float ombre = 1;
            if (faces != null) {
                int dans = (pxx - x0) / 4, bord = 0, large = 0;
                for (int f : faces) {
                    if (dans < bord + f) {
                        large = f;
                        break;
                    }
                    bord += f;
                }
                float u = ((pxx - x0) / 4F - bord) / Math.max(1, large);
                ombre = 0.80F + 0.24F * (float) Math.sin(Math.PI * Math.clamp(u, 0, 1));
                ombre += 0.045F * (float) Math.sin(py * 0.55F + 2.2F * Math.sin(pxx * 0.23F));
            }
            int grain = (pxx * 73428767 ^ py * 91278361) * 0x5bd1e995;
            ombre += ((grain >>> 24) / 255F - 0.5F) * 0.09F;
            px[py * RES + pxx] = nuance(rgb, ombre);
        }
    }

    private static int nuance(int rgb, float k) {
        int r = Math.clamp(Math.round((rgb >> 16 & 0xFF) * k), 0, 255), v = Math.clamp(Math.round((rgb >> 8 & 0xFF) * k), 0, 255);
        return 0xFF000000 | r << 16 | v << 8 | Math.clamp(Math.round((rgb & 0xFF) * k), 0, 255);
    }

    // --- Dessin ---------------------------------------------------------------------------------

    /** Toute la scène, les pieds sur {@code piedsY}. {@code s} : taille d'un pixel de skin 64 × 64. */
    void dessiner(GuiGraphics g, float cx, float piedsY, float s, float angle) {
        g.flush();
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(cx, piedsY, 400);
        pose.scale(s * 16, s * 16, -s * 16);
        pose.mulPose(Axis.YP.rotationDegrees(angle));
        pose.translate(0, -1.5F, 0);
        Lighting.setupForEntityInInventory();
        switch (chapitre) {
            case ENFANCE -> { // l'enfant donne la main à ses parents
                figure(g, pere, -14, 0, 8, 1, 1, 0.05F, 0.10F, -1);
                figure(g, mere, 14, 0, -8, 0.95F, 0.97F, 0.10F, 0.05F, -1);
                figure(g, moi, 0, -0.5F, 0, 0.56F, 0.76F, 1.2F, 1.2F, -1);
            }
            case ADOLESCENCE -> { // ses parents ont pris du recul
                figure(g, pere, -15.5F, 6, 12, 1, 1, 0.05F, 0.06F, 0xFFB4B4B8);
                figure(g, mere, 15.5F, 6, -12, 0.95F, 0.97F, 0.06F, 0.05F, 0xFFB4B4B8);
                figure(g, moi, 0, -3, 0, 0.84F, 0.9F, 0.07F, 0.07F, -1);
            }
            case BASCULE -> { // il ne reste d'eux que des ombres
                figure(g, pere, -14.5F, 9, 12, 1, 1, 0.05F, 0.06F, 0xFF1C1B20);
                figure(g, mere, 14.5F, 9, -12, 0.95F, 0.97F, 0.06F, 0.05F, 0xFF1C1B20);
                figure(g, moi, 0, -3, 0, 1, 1, 0.06F, 0.06F, 0xFFD2C6C2);
            }
            default -> figure(g, moi, 0, 0, 0, 1, 1, 0.06F, 0.06F, -1);
        }
        g.flush();
        Lighting.setupFor3DItems();
        pose.popPose();
    }

    /** Un personnage à (x, z) pixels du centre ; {@code corps}, {@code tete} : tailles ; bras écartés de tant de radians. */
    private void figure(GuiGraphics g, Figure f, float x, float z, float tourne, float corps, float tete, float brasDroit, float brasGauche, int teinte) {
        PlayerModel<LivingEntity> m = f.slim ? fin : large;
        m.rightArm.zRot = m.rightSleeve.zRot = brasDroit;
        m.leftArm.zRot = m.leftSleeve.zRot = -brasGauche;
        PoseStack pose = g.pose();
        VertexConsumer c = g.bufferSource().getBuffer(m.renderType(f.id));
        pose.pushPose();
        pose.translate(x / 16, 1.5F * (1 - corps), z / 16);
        pose.mulPose(Axis.YP.rotationDegrees(tourne));
        pose.pushPose();
        pose.scale(corps, corps, corps);
        for (ModelPart p : new ModelPart[] {m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg}) {
            p.render(pose, c, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, teinte);
        }
        pose.popPose();
        pose.scale(tete, tete, tete);
        m.head.render(pose, c, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, teinte);
        m.hat.render(pose, c, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, teinte);
        pose.popPose();
        g.flush();
    }
}
