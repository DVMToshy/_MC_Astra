package fr.pandoramc.carte.client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.carte.Teleportation;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

/** Carte du monde en plein écran : glisser pour se déplacer, molette pour zoomer, clic droit pour se téléporter. */
final class MondeScreen extends Screen {
    private static final int FOND = 0xFF14181A, PANNEAU = 0xD0141618, SURVOL = 0xE03A3F42, ORANGE = 0xFFF2A03D;
    private static final int BOUTON = 20, MARGE = 8;

    /** Genres de lieux, du plus important au moins important : {@code zoom} = pixels d'écran par bloc à partir desquels on les voit. */
    private enum Genre {
        @SerializedName("ville") VILLE(0, 0xFFFFFFFF, 0xFFE8693A),
        @SerializedName("village") VILLAGE(0, 0xFFFFFFFF, 0xFFF2B24A),
        @SerializedName("hameau") HAMEAU(0.12, 0xFFF0EAD8, 0xFFE8D9A0),
        @SerializedName("site") SITE(0.12, 0xFFD5E9F2, 0xFF6FB7D6),
        @SerializedName("cabane") CABANE(0.3, 0xFFDDE8CC, 0xFF9CC07A);

        final double zoom;
        final int texte, point;

        Genre(double zoom, int texte, int point) {
            this.zoom = zoom;
            this.texte = texte;
            this.point = point;
        }
    }

    private record Lieu(String nom, Genre genre, int x, int z) {}

    /** Du plus important au moins important. */
    private final List<Lieu> lieux;
    /** Dernier zoom choisi, en pixels d'écran par bloc. */
    private static double dernierZoom = 0.5;

    private final Fond fond;
    /** Le fond quand on est à Harlan, sinon null. */
    private final FondHarlan harlan;
    private final JoueursCarte joueurs = new JoueursCarte();
    private double cx, cz;
    /** Zoom affiché et zoom voulu, en pixels d'écran par bloc. */
    private double zoom, zoomVoulu;
    /** Point de l'écran qui ne bouge pas pendant le zoom. */
    private double ancreX, ancreY;
    private boolean glisse;
    /** La touche se répète tant qu'on la tient : la carte se ferme quand on la relâche, après un nouvel appui. */
    private boolean relachee, fermeture;

    MondeScreen(Fond fond) {
        super(Component.translatable(fond instanceof FondHarlan ? "pandoramc.carte.titre" : "pandoramc.carte_monde.titre"));
        this.fond = fond;
        harlan = fond instanceof FondHarlan h ? h : null;
        LocalPlayer joueur = Minecraft.getInstance().player;
        cx = joueur.getX();
        cz = joueur.getZ();
        zoom = zoomVoulu = dernierZoom;
        InputConstants.Key touche = CarteTouche.CARTE.getKey();
        relachee = touche.getType() != InputConstants.Type.KEYSYM || !InputConstants.isKeyDown(Minecraft.getInstance().getWindow().getWindow(), touche.getValue());
        lieux = harlan == null ? List.of() : lireLieux(harlan.dossier);
    }

    private static List<Lieu> lireLieux(String dossier) {
        try (var in = Minecraft.getInstance().getResourceManager().openAsReader(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, dossier + "lieux.json"))) {
            return List.of(new Gson().fromJson(in, Lieu[].class));
        } catch (IOException | RuntimeException e) {
            LogUtils.getLogger().warn("Noms de lieux illisibles", e);
            return List.of();
        }
    }

    // --- Vue -----------------------------------------------------------------------------------

    @Override
    protected void init() {
        zoomVoulu = borner(zoomVoulu);
        zoom = borner(zoom);
        limiter();
    }

    private double borner(double z) {
        double pixels = Math.min(width, height) * minecraft.getWindow().getGuiScale();
        return Mth.clamp(z, harlan != null ? pixels / harlan.cote : 0.15, harlan != null ? 5 : 12);
    }

    private void limiter() {
        double demi = minecraft.getWindow().getGuiScale() / zoom / 2;
        cx = limiter(cx, width * demi);
        cz = limiter(cz, height * demi);
    }

    /** Pas de vide au-delà du bord de Harlan ; si toute la carte tient à l'écran, elle reste au milieu. */
    private double limiter(double centre, double demi) {
        double libre = harlan != null ? Math.max(0, harlan.bord - demi) : 30_000_000;
        return Mth.clamp(centre, -libre, libre);
    }

    private Fond.Vue vue() {
        return new Fond.Vue(cx, cz, zoom / minecraft.getWindow().getGuiScale(), width, height);
    }

    private void zoomer(double crans, double x, double y) {
        zoomVoulu = dernierZoom = borner(zoomVoulu * Math.pow(1.3, crans));
        ancreX = x;
        ancreY = y;
    }

    private void animer() {
        if (zoom == zoomVoulu) return;
        Fond.Vue avant = vue();
        double part = 1 - Math.exp(-minecraft.getTimer().getRealtimeDeltaTicks() * 0.9);
        zoom = Math.abs(zoomVoulu / zoom - 1) < 0.002 ? zoomVoulu : zoom * Math.pow(zoomVoulu / zoom, part);
        Fond.Vue apres = vue();
        cx += avant.blocX(ancreX) - apres.blocX(ancreX);
        cz += avant.blocZ(ancreY) - apres.blocZ(ancreY);
        limiter();
    }

    // --- Dessin --------------------------------------------------------------------------------

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {}

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        animer();
        Fond.Vue vue = vue();
        g.fill(0, 0, width, height, FOND);
        g.flush();
        RenderSystem.disableBlend();
        fond.dessiner(g, vue, zoom);
        if (harlan != null) dessinerLieux(g, vue, mouseX, mouseY);
        dessinerJoueurs(g, vue, partialTick);

        g.pose().pushPose();
        g.pose().translate(0, 0, 20);
        g.fillGradient(0, 0, width, 34, 0xB0000000, 0);
        g.drawString(font, Ui.modernTitle(title.getString()), MARGE + 2, MARGE, 0xFFFFFFFF);
        cartouche(g, Component.translatable("pandoramc.carte_monde.position", Mth.floor(vue.blocX(mouseX)), Mth.floor(vue.blocZ(mouseY))).getString(), MARGE, false);
        cartouche(g, Component.translatable("pandoramc.carte_monde.aide").getString(), width - MARGE, true);
        for (int i = 0; i < 3; i++) {
            Ui.smoothRound(g, boutonX(), boutonY(i), BOUTON, BOUTON, 5, bouton(mouseX, mouseY) == i ? SURVOL : PANNEAU);
            int x = boutonX() + BOUTON / 2, y = boutonY(i) + BOUTON / 2;
            if (i == 2) {
                fleche(g, x, y, 0.8F);
                continue;
            }
            g.fill(x - 4, y - 1, x + 4, y + 1, Ui.TEXT);
            if (i == 0) g.fill(x - 1, y - 4, x + 1, y + 4, Ui.TEXT);
        }
        g.pose().popPose();
        if (bouton(mouseX, mouseY) == 2) g.renderTooltip(font, Component.translatable("pandoramc.carte_monde.moi"), mouseX, mouseY);
    }

    private void cartouche(GuiGraphics g, String texte, int x, boolean droite) {
        Component c = Ui.modern(texte);
        int l = font.width(c) + 12;
        if (droite) x -= l;
        Ui.smoothRound(g, x, height - MARGE - 15, l, 15, 4, PANNEAU);
        g.drawString(font, c, x + 6, height - MARGE - 11, Ui.TEXT, false);
    }

    private void dessinerLieux(GuiGraphics g, Fond.Vue vue, int mouseX, int mouseY) {
        Lieu survole = null;
        double pres = 7 * 7;
        List<Lieu> visibles = new ArrayList<>();
        for (Lieu l : lieux) {
            float x = vue.x(l.x), y = vue.y(l.z);
            if (zoom < l.genre.zoom || x < -60 || y < -20 || x > width + 60 || y > height + 20) continue;
            visibles.add(l);
            double d = (x - mouseX) * (x - mouseX) + (y - mouseY) * (y - mouseY);
            if (d < pres) {
                pres = d;
                survole = l;
            }
        }
        // un nom ne cache ni un autre nom ni un point plus important ; celui sous la souris passe toujours
        if (survole != null) {
            visibles.remove(survole);
            visibles.addFirst(survole);
        }
        List<int[]> pris = new ArrayList<>();
        for (Lieu l : visibles) {
            float x = vue.x(l.x), y = vue.y(l.z);
            int r = l.genre == Genre.VILLE ? 4 : l.genre == Genre.VILLAGE ? 3 : 2;
            losange(g, x, y, r + 1, 0xFF101214);
            losange(g, x, y, r, l.genre.point);
            Component nom = l.genre == Genre.VILLE ? Ui.modernTitle(l.nom) : l == survole || l.genre == Genre.VILLAGE ? Ui.modernBold(l.nom) : Ui.modern(l.nom);
            int large = font.width(nom), haut = l.genre == Genre.VILLE ? 11 : 8;
            int[] place = {Mth.floor(x) - large / 2 - 1, Mth.floor(y) + r + 2, Mth.floor(x) + large / 2 + 1, Mth.floor(y) + r + 2 + haut};
            if (pris.stream().anyMatch(p -> place[0] < p[2] && p[0] < place[2] && place[1] < p[3] && p[1] < place[3])) continue;
            pris.add(place);
            pris.add(new int[] {Mth.floor(x) - r, Mth.floor(y) - r, Mth.ceil(x) + r, Mth.ceil(y) + r});
            contour(g, nom, x - large / 2F, y + r + 2, l == survole ? ORANGE : l.genre.texte, 0);
        }
        g.flush();
    }

    /** Texte bordé de sombre, lisible sur n'importe quel terrain. */
    private void contour(GuiGraphics g, Component texte, float x, float y, int couleur, int devant) {
        for (int i = 0; i < 9; i++) {
            if (i != 4) ecrire(g, texte, x + (i % 3 - 1) * 0.5F, y + (i / 3 - 1) * 0.5F, 0xFF14181A, devant);
        }
        ecrire(g, texte, x, y, couleur, devant + 1);
    }

    private void ecrire(GuiGraphics g, Component texte, float x, float y, int couleur, int devant) {
        g.pose().pushPose();
        g.pose().translate(0, 0, devant);
        font.drawInBatch(texte, x, y, couleur, false, g.pose().last().pose(), g.bufferSource(), Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
        g.pose().popPose();
    }

    private static void losange(GuiGraphics g, float x, float y, int r, int couleur) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(45));
        g.fill(-r, -r, r, r, couleur);
        g.pose().popPose();
    }

    private void dessinerJoueurs(GuiGraphics g, Fond.Vue vue, float partialTick) {
        for (JoueursCarte.Marque m : joueurs.avancer(partialTick)) {
            float x = vue.x(m.x), y = vue.y(m.z);
            if (x < -60 || y < -20 || x > width + 60 || y > height + 20) continue;
            JoueursCarte.carre(g, JoueursCarte.skin(m.cible.id()), x, y, m.cible.angle(), 0xFFFFFFFF);
            Component nom = Ui.modernBold(m.cible.nom());
            contour(g, nom, x - font.width(nom) / 2F, y + 17, 0xFFFFFFFF, 10);
        }
        // soi-même par-dessus, et toujours à l'écran
        LocalPlayer j = minecraft.player;
        float x = vue.x(Mth.lerp(partialTick, j.xo, j.getX())), y = vue.y(Mth.lerp(partialTick, j.zo, j.getZ()));
        g.pose().pushPose();
        g.pose().translate(0, 0, 2);
        JoueursCarte.carre(g, j.getSkin(), Mth.clamp(x, 16, boutonX() - 16), Mth.clamp(y, 16, height - 16), j.getViewYRot(partialTick), ORANGE);
        g.pose().popPose();
    }

    /** Flèche orange du bouton « Ma position ». */
    private static void fleche(GuiGraphics g, float x, float y, float taille) {
        g.pose().pushPose();
        g.pose().translate(x, y, 10);
        g.pose().scale(taille / 4, taille / 4, 1);
        pointe(g, -31, 24, 0xFF14181A);
        pointe(g, -24, 18, 0xFFFFFFFF);
        pointe(g, -17, 12, ORANGE);
        g.pose().popPose();
    }

    /** Triangle creusé à la base, pointe en haut, dessiné ligne par ligne. */
    private static void pointe(GuiGraphics g, int haut, int large, int couleur) {
        int longueur = large * 2 + 4, creux = large * 2 / 3;
        for (int i = 0; i < longueur; i++) {
            int demi = Math.max(1, i * large / longueur), vide = i - (longueur - creux);
            if (vide <= 0) {
                g.fill(-demi, haut + i, demi, haut + i + 1, couleur);
            } else {
                int trou = vide * large / creux;
                g.fill(-demi, haut + i, -trou, haut + i + 1, couleur);
                g.fill(trou, haut + i, demi, haut + i + 1, couleur);
            }
        }
    }

    // --- Souris et clavier ---------------------------------------------------------------------

    private int boutonX() {
        return width - MARGE - BOUTON;
    }

    private int boutonY(int i) {
        return MARGE + i * (BOUTON + 4);
    }

    private int bouton(double x, double y) {
        for (int i = 0; i < 3; i++) {
            if (x >= boutonX() && x < boutonX() + BOUTON && y >= boutonY(i) && y < boutonY(i) + BOUTON) return i;
        }
        return -1;
    }

    @Override
    public boolean mouseClicked(double x, double y, int touche) {
        int b = bouton(x, y);
        if (touche == 0 && b >= 0) {
            if (b == 2) {
                zoomVoulu = zoom;
                cx = minecraft.player.getX();
                cz = minecraft.player.getZ();
                limiter();
            } else {
                zoomer(b == 0 ? 2 : -2, width / 2.0, height / 2.0);
            }
            return true;
        }
        if (touche == 0) {
            glisse = true;
            return true;
        }
        if (touche == 1 && b < 0) {
            Fond.Vue vue = vue();
            PacketDistributor.sendToServer(new Teleportation.Aller(Mth.floor(vue.blocX(x)), Mth.floor(vue.blocZ(y))));
            onClose();
            return true;
        }
        return super.mouseClicked(x, y, touche);
    }

    @Override
    public boolean mouseReleased(double x, double y, int touche) {
        if (touche == 0) glisse = false;
        return super.mouseReleased(x, y, touche);
    }

    @Override
    public boolean mouseDragged(double x, double y, int touche, double dx, double dy) {
        if (!glisse || touche != 0) return false;
        double echelle = zoom / minecraft.getWindow().getGuiScale();
        cx -= dx / echelle;
        cz -= dy / echelle;
        limiter();
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        zoomer(dy, x, y);
        return true;
    }

    @Override
    public boolean keyPressed(int touche, int code, int modificateurs) {
        if (CarteTouche.CARTE.matches(touche, code)) {
            fermeture = relachee;
            return true;
        }
        return super.keyPressed(touche, code, modificateurs);
    }

    @Override
    public boolean keyReleased(int touche, int code, int modificateurs) {
        if (CarteTouche.CARTE.matches(touche, code)) {
            if (fermeture) onClose();
            relachee = true;
            return true;
        }
        return super.keyReleased(touche, code, modificateurs);
    }

    @Override
    public void tick() {
        // plus en créatif, ou passé dans une autre dimension
        if (!Teleportation.permise(minecraft.player) || harlan == null && !CarteTouche.estActuel(fond)) onClose();
        else joueurs.tick();
    }

    @Override
    public void removed() {
        fond.ranger();
        joueurs.fermer();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
