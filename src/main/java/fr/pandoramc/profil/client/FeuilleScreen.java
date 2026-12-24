package fr.pandoramc.profil.client;

import java.util.ArrayList;
import java.util.List;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;

/**
 * Base des écrans du profil, d'après la maquette « Profil du joueur » : tout est dessiné dans une page de 900 de haut
 * (au moins 1440 de large), avec les tailles de la maquette, puis mis à l'échelle de la fenêtre.
 */
abstract class FeuilleScreen extends Screen {
    static final int CREME = 0xFFF1E8CF, ENCRE = 0xFF2A2217, ENCRE2 = 0xFF43361F, ROUGE = 0xFFA5261C;
    static final ResourceLocation TEXTE = id("profil_texte"), MAIN = id("profil_main"), MAIN_GRAND = id("profil_main_grand"),
            POCHOIR = id("profil_pochoir");
    /** Taille des polices dans leurs fichiers. */
    private static final float TAILLE = 9;

    private record Zone(float x, float y, float w, float h, Runnable action) {}

    private final List<Zone> zones = new ArrayList<>();
    private final String fond;
    /** Pixels d'interface pour 1 de maquette ; largeur de la page ; décalage si la fenêtre est très haute. */
    float k = 1, vw = 1440, oy;
    float mx, my;
    private String mot = "";
    private long motDepuis;

    FeuilleScreen(String titre, String fond) {
        super(Component.literal(titre));
        this.fond = fond;
    }

    static ResourceLocation id(String chemin) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, chemin);
    }

    static ResourceLocation tex(String nom) {
        return id("textures/gui/profil/" + nom + ".png");
    }

    abstract void page(GuiGraphics g);

    // --- Cadre ---------------------------------------------------------------------------------

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Tout est dessiné dans render().
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        mesurer(mouseX, mouseY);
        zones.clear();
        g.fill(0, 0, width, height, 0xFF1C1B19);
        g.pose().pushPose();
        g.pose().scale(k, k, 1);
        image(g, fond, 0, 0, vw, height / k, false);
        g.pose().translate(0, oy, 0);
        page(g);
        dessinerMot(g);
        g.pose().popPose();
    }

    private void mesurer(double mouseX, double mouseY) {
        k = Math.min(width / 1440F, height / 900F);
        vw = width / k;
        oy = (height / k - 900) / 2;
        mx = (float) mouseX / k;
        my = (float) mouseY / k - oy;
    }

    /** Petit mot en haut de l'écran, qui s'efface tout seul. */
    void dire(String texte) {
        mot = texte;
        motDepuis = Util.getMillis();
    }

    private void dessinerMot(GuiGraphics g) {
        if (mot.isEmpty() || Util.getMillis() - motDepuis > 2600) return;
        float w = largeur(mot, MAIN, 28) + 80;
        g.pose().pushPose();
        g.pose().translate(0, 0, 900);
        image(g, "ruban", (vw - w) / 2, 12, w, 52, false);
        texteCentre(g, mot, MAIN, 28, vw / 2, 38, ENCRE, false);
        g.pose().popPose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // --- Souris et clavier ---------------------------------------------------------------------

    boolean dessus(float x, float y, float w, float h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    void zone(float x, float y, float w, float h, Runnable action) {
        zones.add(new Zone(x, y, w, h, action));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        mesurer(mouseX, mouseY);
        if (button == 0) {
            for (int i = zones.size() - 1; i >= 0; i--) {
                Zone z = zones.get(i);
                if (dessus(z.x, z.y, z.w, z.h)) {
                    z.action.run();
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (ProfilKeys.PROFIL.matches(keyCode, scanCode)) {
            minecraft.setScreen(null);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    void clic() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    void papier() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.0F));
    }

    // --- Images --------------------------------------------------------------------------------

    /** Une image étirée dans un rectangle. {@code douce} : lissée (icônes) ; sinon gros pixels nets. */
    static void image(GuiGraphics g, String nom, float x, float y, float w, float h, boolean douce) {
        ResourceLocation t = tex(nom);
        Minecraft.getInstance().getTextureManager().getTexture(t).setFilter(douce, false);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(w, h, 1);
        g.blit(t, 0, 0, 0, 0, 1, 1, 1, 1);
        g.pose().popPose();
    }

    static void teinte(GuiGraphics g, String nom, float x, float y, float w, float h, boolean douce, int argb) {
        RenderSystem.setShaderColor((argb >> 16 & 255) / 255F, (argb >> 8 & 255) / 255F, (argb & 255) / 255F, (argb >>> 24) / 255F);
        image(g, nom, x, y, w, h, douce);
        RenderSystem.setShaderColor(1, 1, 1, 1);
    }

    /** Papier ou plaque posé sur le fond, avec son ombre. */
    static void pose(GuiGraphics g, String nom, float x, float y, float w, float h) {
        teinte(g, nom, x - 4, y + 9, w + 8, h, false, 0x70000000);
        image(g, nom, x, y, w, h, false);
    }

    static void disque(GuiGraphics g, float cx, float cy, float r, int argb) {
        teinte(g, "disque", cx - r, cy - r, 2 * r, 2 * r, true, argb);
    }

    static void rect(GuiGraphics g, float x, float y, float w, float h, int argb) {
        g.fill(Math.round(x), Math.round(y), Math.round(x + w), Math.round(y + h), argb);
    }

    static void icone(GuiGraphics g, String nom, float cx, float cy, float taille, int argb) {
        teinte(g, "icones/" + nom, cx - taille / 2, cy - taille / 2, taille, taille, true, argb);
    }

    static void cachet(GuiGraphics g, float cx, float cy, float taille, int couleur) {
        teinte(g, "disque", cx - taille / 2, cy - taille / 2 + 3, taille, taille, true, 0x60000000);
        teinte(g, "cachet", cx - taille / 2, cy - taille / 2, taille, taille, true, couleur);
    }

    /** Dessine {@code dessin} tourné autour du point (cx, cy). */
    static void tourner(GuiGraphics g, float cx, float cy, float degres, Runnable dessin) {
        g.pose().pushPose();
        g.pose().translate(cx, cy, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(degres));
        g.pose().translate(-cx, -cy, 0);
        dessin.run();
        g.pose().popPose();
    }

    static int melange(int a, int b, float t) {
        int out = 0;
        for (int s = 0; s < 32; s += 8) out |= Math.round((a >>> s & 255) * (1 - t) + (b >>> s & 255) * t) << s;
        return out;
    }

    /** Bouton de métal : rouille (action) ou gris. */
    void bouton(GuiGraphics g, String texte, String icone, float x, float y, float w, float h, float taille, boolean rouille, Runnable action) {
        boolean d = dessus(x, y, w, h);
        String t = !rouille ? "bouton_gris" : w < 160 ? "bouton_petit" : "bouton";
        teinte(g, t, x, y, w, h, false, d ? 0xFFFFFFFF : 0xFFE0E0E0);
        if (d) rect(g, x + 4, y + 4, w - 8, h - 8, 0x18FFFFFF);
        float tw = texte.isEmpty() ? 0 : largeur(texte, TEXTE, taille), iw = icone == null ? 0 : 22;
        float x0 = x + (w - tw - iw) / 2;
        if (icone != null) icone(g, icone, x0 + 11 - (tw > 0 ? 3 : 0), y + h / 2, 22, CREME);
        if (tw > 0) texte(g, texte, TEXTE, taille, x0 + iw, y + h / 2, CREME, true);
        zone(x, y, w, h, () -> {
            clic();
            action.run();
        });
    }

    /** Bandeau d'un sous-écran : retour au profil et titre. */
    void bandeau(GuiGraphics g, String titre) {
        bandeau(g, "Profil", titre);
    }

    void bandeau(GuiGraphics g, String retour, String titre) {
        bouton(g, retour, "ui_gauche", 24, 14, 112, 44, 15, true, this::onClose);
        texte(g, titre, POCHOIR, 34, 160, 36, CREME, true);
    }

    /** Ruban à droite du bandeau : ce que montre l'écran n'est pas encore vrai. */
    void exemple(GuiGraphics g, String s) {
        float w = largeur(s, MAIN, 26) + 110;
        image(g, "ruban", vw - 24 - w, 12, w, 48, false);
        texteCentre(g, s, MAIN, 26, vw - 24 - w / 2, 36, ENCRE, false);
    }

    // --- Textes --------------------------------------------------------------------------------

    static Component ecrit(String s, ResourceLocation police) {
        return Component.literal(s).withStyle(Style.EMPTY.withFont(police));
    }

    float largeur(String s, ResourceLocation police, float taille) {
        return font.width(ecrit(s, police)) * taille / TAILLE;
    }

    /** Écrit une ligne dont le milieu des majuscules tombe sur {@code cy}. */
    void texte(GuiGraphics g, String s, ResourceLocation police, float taille, float x, float cy, int couleur, boolean ombre) {
        float e = taille / TAILLE;
        float base = cy + taille * (police == TEXTE || police == POCHOIR ? 0.36F : 0.29F);
        g.pose().pushPose();
        g.pose().translate(x, base - 7 * e, 0);
        g.pose().scale(e, e, 1);
        Component c = ecrit(s, police);
        if (ombre) {
            g.pose().pushPose();
            g.pose().translate(0, 2 / e, 0);
            g.drawString(font, c, 0, 0, 0x90000000, false);
            g.pose().popPose();
        }
        g.drawString(font, c, 0, 0, couleur, false);
        g.pose().popPose();
    }

    void texteCentre(GuiGraphics g, String s, ResourceLocation police, float taille, float cx, float cy, int couleur, boolean ombre) {
        texte(g, s, police, taille, cx - largeur(s, police, taille) / 2, cy, couleur, ombre);
    }

    void texteDroite(GuiGraphics g, String s, ResourceLocation police, float taille, float droite, float cy, int couleur, boolean ombre) {
        texte(g, s, police, taille, droite - largeur(s, police, taille), cy, couleur, ombre);
    }

    List<String> couper(String s, ResourceLocation police, float taille, float w) {
        List<String> out = new ArrayList<>();
        for (FormattedText t : font.getSplitter().splitLines(ecrit(s, police), (int) (w * TAILLE / taille), Style.EMPTY)) out.add(t.getString());
        return out;
    }

    /** Écrit un paragraphe et renvoie le bas du texte. {@code y} : haut de la première ligne. */
    float paragraphe(GuiGraphics g, String s, ResourceLocation police, float taille, float interligne, float x, float y, float w, int couleur) {
        for (String l : couper(s, police, taille, w)) {
            texte(g, l, police, taille, x, y + interligne / 2, couleur, false);
            y += interligne;
        }
        return y;
    }

    // --- Fiche d'identité ----------------------------------------------------------------------

    /** Feuille d'identité d'un personnage (344 × 600). {@code vide} : phrase écrite si le personnage n'est pas créé. */
    void fiche(GuiGraphics g, CompoundTag f, String pseudo, float x0, float y0, String vide) {
        tourner(g, x0 + 172, y0 + 300, -1.2F, () -> {
            pose(g, "fiche", x0, y0, 344, 600);
            image(g, "ruban", x0 + 124, y0 - 8, 96, 24, false);
            ecrireFiche(g, f, pseudo, x0 + 34, y0, vide);
        });
    }

    private void ecrireFiche(GuiGraphics g, CompoundTag f, String pseudo, float x, float y0, String vide) {
        float w = 276, y = y0 + 40;
        boolean cree = !f.getString("prenom").isEmpty();
        String prenom = cree ? f.getString("prenom") : pseudo, nom = f.getString("nom");
        // le nom sur une ligne s'il tient, sinon prénom puis nom
        String entier = (prenom + " " + nom).strip();
        float taille = Math.min(54, 54 * w / Math.max(1, largeur(entier, MAIN_GRAND, 54)));
        if (taille >= 40 || nom.isEmpty()) {
            texte(g, entier, MAIN_GRAND, taille, x, y + 24, ENCRE, false);
            y += 62;
        } else {
            for (String s : new String[]{prenom, nom}) {
                texte(g, s, MAIN_GRAND, Math.min(48, 48 * w / Math.max(1, largeur(s, MAIN_GRAND, 48))), x, y + 20, ENCRE, false);
                y += 42;
            }
            y += 8;
        }
        if (cree) {
            y = ligne(g, "Âge", f.getInt("age") + " ans", x, y, w);
            y = ligne(g, "Sexe", "femme".equals(f.getString("sexe")) ? "Femme" : "Homme", x, y, w);
            y = ligne(g, "Origine", f.getString("ville").isEmpty() ? "Inconnue" : f.getString("ville"), x, y, w);
        }
        if (!f.getString("voie").isEmpty()) y = ligne(g, "Voie", f.getString("voie"), x, y, w);
        y = ligne(g, "Faction", f.getString("faction").isEmpty() ? "Aucune" : f.getString("faction"), x, y, w);
        trait(g, x, y, w);
        if (!cree) {
            paragraphe(g, vide, MAIN, 28, 33, x, y + 14, w, ENCRE);
            return;
        }
        texte(g, "Son histoire", TEXTE, 15, x, y + 28, ENCRE2, false);
        y += 42;
        String histoire = f.getString("histoire").isBlank() ? ("femme".equals(f.getString("sexe")) ? "Elle" : "Il") + " ne parle pas de son passé." : f.getString("histoire");
        // une longue histoire s'écrit plus petit pour tenir sur la feuille
        float bas = y0 + 568, t = 28;
        List<String> lignes = couper(histoire, MAIN, t, w);
        while (t > 14 && lignes.size() * t * 1.18F > bas - y) lignes = couper(histoire, MAIN, --t, w);
        for (String l : lignes) {
            if (y + t > bas + 8) break;
            texte(g, l, MAIN, t, x, y + t * 0.59F, ENCRE, false);
            y += t * 1.18F;
        }
    }

    static void trait(GuiGraphics g, float x, float y, float w) {
        rect(g, x, y, w, 2, 0x4D3C2C14);
    }

    float ligne(GuiGraphics g, String nom, String valeur, float x, float y, float w) {
        trait(g, x, y, w);
        texte(g, nom, TEXTE, 15, x, y + 20, ENCRE2, false);
        float max = w - largeur(nom, TEXTE, 15) - 20;
        texteDroite(g, valeur, MAIN, Math.min(27, 27 * max / Math.max(1, largeur(valeur, MAIN, 27))), x + w, y + 19, ENCRE, false);
        return y + 38;
    }

    // --- Personnage ----------------------------------------------------------------------------

    /** Le vrai joueur en 3D, avec son skin et sa tenue. {@code pieds} : hauteur du sol ; {@code bloc} : taille d'un bloc. */
    static void joueur(GuiGraphics g, float cx, float pieds, float bloc, float angle, float profondeur) {
        personnage(g, Minecraft.getInstance().player, cx, pieds, bloc, angle, profondeur);
    }

    static void personnage(GuiGraphics g, LivingEntity e, float cx, float pieds, float bloc, float angle, float profondeur) {
        if (e == null) return;
        float corps = e.yBodyRot, corpsO = e.yBodyRotO, y = e.getYRot(), x = e.getXRot(), teteO = e.yHeadRotO, tete = e.yHeadRot, xo = e.xRotO;
        e.yBodyRot = e.yBodyRotO = 180 - angle;
        e.setYRot(180 - angle);
        e.setXRot(0);
        e.xRotO = 0;
        e.yHeadRot = e.yHeadRotO = 180 - angle;
        g.pose().pushPose();
        g.pose().translate(0, 0, profondeur);
        InventoryScreen.renderEntityInInventory(g, cx, pieds, bloc / e.getScale(), new Vector3f(), new Quaternionf().rotateZ((float) Math.PI), null, e);
        g.pose().popPose();
        e.yBodyRot = corps;
        e.yBodyRotO = corpsO;
        e.setYRot(y);
        e.setXRot(x);
        e.xRotO = xo;
        e.yHeadRot = tete;
        e.yHeadRotO = teteO;
    }
}
