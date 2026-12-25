package fr.pandoramc.plateau.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.plateau.PlateauBlock;
import fr.pandoramc.plateau.PlateauBlockEntity;
import fr.pandoramc.plateau.Plateaux.Action;
import fr.pandoramc.plateau.Plateaux.Geste;
import fr.pandoramc.plateau.Regles;
import fr.pandoramc.plateau.Regles.Coup;
import fr.pandoramc.plateau.Regles.Etat;
import fr.pandoramc.plateau.Regles.Jeu;
import fr.pandoramc.plateau.Regles.Position;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Partie d'échecs ou de dames : on clique sur les pièces du vrai plateau, vu de près. L'écran ne garde que la pièce choisie ;
 * la partie, elle, vient du bloc et continue sans lui.
 */
public class PlateauScreen extends Screen {
    private static final int FOND = 0xD0181A1D, VERT = 0xFF7BD88F, ROUGE = 0xFFE57373, OR = 0xFFF2D34B;

    private record Bouton(int x, int y, int w, int h, String texte, Runnable action) {
        boolean sur(double mx, double my) {
            return mx >= x && my >= y && mx < x + w && my < y + h;
        }
    }

    private final BlockPos pos;
    /** Coups permis dans la position affichée, et ce qui a servi à les calculer. */
    private List<Coup> permis = List.of();
    private @Nullable Position calculee;
    /** Cases déjà cliquées : la pièce choisie, puis les étapes d'une rafle aux dames. */
    private final List<Integer> chemin = new ArrayList<>();
    /** Promotions entre lesquelles choisir. */
    private List<Coup> promotions = List.of();
    private int survol = -1;
    /** Numéro du coup envoyé au serveur, pour ne pas le jouer deux fois. */
    private int envoye = -1;
    private long confirmer;
    private final List<Bouton> boutons = new ArrayList<>();

    PlateauScreen(BlockPos pos) {
        super(Component.empty());
        this.pos = pos;
    }

    private @Nullable PlateauBlockEntity plateau() {
        return minecraft != null && minecraft.level != null && minecraft.level.getBlockEntity(pos) instanceof PlateauBlockEntity be ? be : null;
    }

    private boolean ouvert;

    @Override
    protected void init() {
        PlateauBlockEntity be = plateau();
        if (be == null || ouvert) return;
        ouvert = true;
        // un spectateur garde le côté où il se tient
        Direction avant = be.getBlockState().getValue(PlateauBlock.FACING);
        double x = minecraft.player.getX() - pos.getX() - 0.5, z = minecraft.player.getZ() - pos.getZ() - 0.5;
        int c = be.cote(minecraft.player);
        PlateauVue.ouvrir(pos, c >= 0 ? c : x * avant.getStepX() + z * avant.getStepZ() >= 0 ? 0 : 1);
    }

    @Override
    public void removed() {
        super.removed();
        PlateauVue.fermer();
        if (minecraft.getConnection() != null) envoyer(new Geste(pos, Action.QUITTER));
    }

    private static void envoyer(Geste g) {
        PacketDistributor.sendToServer(g);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        if (plateau() == null || !minecraft.player.isAlive() || minecraft.player.distanceToSqr(pos.getCenter()) > 25) onClose();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        // le monde reste visible : c'est lui, l'écran de jeu
    }

    // ---- ce que montre le plateau ----

    /** Case de la pièce choisie, -1 si aucune. */
    int choisie() {
        return chemin.isEmpty() ? -1 : chemin.getFirst();
    }

    /** Où elle se trouve après les étapes déjà cliquées. */
    int arrivee() {
        return chemin.getLast();
    }

    int survol() {
        return survol;
    }

    /** Cases où la pièce choisie peut aller maintenant. */
    List<Integer> cibles() {
        if (chemin.isEmpty() || !promotions.isEmpty()) return List.of();
        return suites().stream().map(c -> c.chemin()[chemin.size()]).distinct().toList();
    }

    /** Aux dames, les pièces obligées de prendre, tant qu'aucune n'est choisie. */
    List<Integer> obligees() {
        return chemin.isEmpty() && !permis.isEmpty() && calculee != null && calculee.cases().length == 100 && permis.getFirst().pris().length > 0
                ? permis.stream().map(Coup::de).distinct().toList() : List.of();
    }

    private List<Coup> suites() {
        return permis.stream().filter(c -> c.chemin().length > chemin.size() && debut(c)).toList();
    }

    private boolean debut(Coup c) {
        for (int i = 0; i < chemin.size(); i++) if (c.chemin()[i] != chemin.get(i)) return false;
        return true;
    }

    private void suivre(PlateauBlockEntity be) {
        int c = be.cote(minecraft.player);
        if (c >= 0) PlateauVue.asseoir(c);
        boolean moi = c >= 0 && !be.etat().fini() && be.occupee(1 - c) && be.position().noirs() == (c == 1) && be.numero() != envoye && !PlateauRenderer.joue(be);
        Position p = moi ? be.position() : null;
        if (p == calculee) return;
        calculee = p;
        permis = p == null ? List.of() : Regles.coups(be.jeu(), p);
        chemin.clear();
        promotions = List.of();
    }

    // ---- souris ----

    /** Case sous la souris. Une pièce haute cache les cases derrière elle : elle gagne si on peut cliquer dessus. */
    private int viser(PlateauBlockEntity be, double mx, double my) {
        Vector3f[] r = PlateauVue.rayon(be, mx / width * 2 - 1, 1 - my / height * 2);
        if (r == null) return -1;
        Jeu jeu = be.jeu();
        float t = (PlateauRenderer.SOL - r[0].y) / r[1].y, c = PlateauRenderer.cote(jeu);
        int k = (int) Math.floor((15 - r[0].x - t * r[1].x) / c), l = (int) Math.floor((r[0].z + t * r[1].z - 1) / c);
        int sol = t > 0 && k >= 0 && l >= 0 && k < jeu.taille && l < jeu.taille ? l * jeu.taille + k : -1;
        byte[] cases = be.position().cases();
        int piece = -1;
        float pres = Float.MAX_VALUE;
        for (int i = 0; i < cases.length; i++) {
            if (cases[i] == Regles.VIDE) continue;
            float x = PlateauRenderer.x(jeu, i), z = PlateauRenderer.z(jeu, i), d = c * 0.3F;
            float loin = boite(r, x - d, PlateauRenderer.SOL, z - d, x + d, PlateauRenderer.SOL + PlateauRenderer.hauteur(jeu, cases[i]), z + d);
            if (loin >= pres) continue;
            pres = loin;
            piece = i;
        }
        return piece >= 0 && utile(piece) ? piece : sol >= 0 && utile(sol) ? sol : -1;
    }

    private boolean utile(int c) {
        return cibles().contains(c) || permis.stream().anyMatch(k -> k.de() == c);
    }

    /** Distance à laquelle le rayon entre dans la boîte, infinie s'il passe à côté. */
    private static float boite(Vector3f[] r, float x0, float y0, float z0, float x1, float y1, float z1) {
        float entre = 0, sort = Float.MAX_VALUE;
        float[] lo = {x0, y0, z0}, hi = {x1, y1, z1};
        for (int i = 0; i < 3; i++) {
            float o = r[0].get(i), d = r[1].get(i), a = (lo[i] - o) / d, b = (hi[i] - o) / d;
            entre = Math.max(entre, Math.min(a, b));
            sort = Math.min(sort, Math.max(a, b));
        }
        return entre <= sort ? entre : Float.MAX_VALUE;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        PlateauBlockEntity be = plateau();
        if (button != InputConstants.MOUSE_BUTTON_LEFT || be == null) return super.mouseClicked(mx, my, button);
        for (Bouton b : List.copyOf(boutons)) {
            if (!b.sur(mx, my)) continue;
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1));
            b.action.run();
            return true;
        }
        if (!promotions.isEmpty()) {
            promotions = List.of();
            chemin.clear();
            return true;
        }
        int c = viser(be, mx, my);
        if (c >= 0 && cibles().contains(c)) avancer(be, c);
        else {
            boolean pareil = c == choisie();
            chemin.clear();
            if (c >= 0 && !pareil) {
                chemin.add(c);
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.WOOD_HIT, 1.5F, 0.4F));
            }
        }
        return true;
    }

    private void avancer(PlateauBlockEntity be, int c) {
        chemin.add(c);
        List<Coup> l = permis.stream().filter(k -> k.chemin().length >= chemin.size() && debut(k)).toList();
        if (l.size() == 1) jouer(be, l.getFirst());
        else if (l.stream().allMatch(k -> k.promo() > 0)) promotions = l;
        // sinon la rafle a plusieurs suites : il faut cliquer la case d'après
    }

    private void jouer(PlateauBlockEntity be, Coup c) {
        envoye = be.numero();
        envoyer(new Geste(pos, Action.JOUER.ordinal(), java.util.Arrays.stream(c.chemin()).boxed().toList(), c.promo()));
        chemin.clear();
        promotions = List.of();
    }

    // ---- écran ----

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        super.render(g, mx, my, pt);
        PlateauBlockEntity be = plateau();
        if (be == null || minecraft.player == null) return;
        suivre(be);
        boutons.clear();
        int moi = be.cote(minecraft.player), bas = moi >= 0 ? moi : 0;
        carte(g, be, 1 - bas, 10, 10, moi);
        // à droite : la discussion du jeu reste lisible à gauche
        carte(g, be, bas, width - 152, height - 116, moi);
        etat(g, be, moi);
        if (moi >= 0 && be.numero() > 0) {
            boolean attend = be.demande() == moi && !be.etat().fini(), sur = Util.getMillis() - confirmer < 3000;
            boolean seul = !be.occupee(1 - moi);
            String t = be.etat().fini() ? "Rejouer" : attend ? "Demande envoyée…" : sur ? "Sûr ? Clique encore" : "Recommencer";
            boutons.add(new Bouton(width - 152, height - 58, 142, 20, t, () -> {
                if (attend) return;
                if (!be.etat().fini() && seul && !sur) {
                    confirmer = Util.getMillis();
                    return;
                }
                confirmer = 0;
                envoyer(new Geste(pos, Action.RECOMMENCER));
            }));
        }
        boutons.add(new Bouton(width - 152, height - 34, 142, 20, "Quitter la table", this::onClose));
        if (moi >= 0 && be.demande() == 1 - moi) demande(g, be, moi);
        if (!promotions.isEmpty()) promotion(g, be, mx, my);
        boolean sur = false;
        for (Bouton b : boutons) {
            boolean ici = b.sur(mx, my);
            sur |= ici;
            if (b.texte.isEmpty()) continue;
            Ui.smoothRound(g, b.x, b.y, b.w, b.h, 5, ici ? 0xE03A3E45 : FOND);
            centre(g, Ui.modern(b.texte), b.x + b.w / 2, b.y + b.h / 2 - 4, Ui.TEXT);
        }
        survol = sur || !promotions.isEmpty() ? -1 : viser(be, mx, my);
    }

    private void centre(GuiGraphics g, Component t, int x, int y, int couleur) {
        g.drawString(font, t, x - font.width(t) / 2, y, couleur, false);
    }

    /** Nom d'un joueur, sa couleur et les pièces qu'il a prises. */
    private void carte(GuiGraphics g, PlateauBlockEntity be, int c, int x, int y, int moi) {
        int w = 142, h = 52;
        boolean tour = !be.etat().fini() && be.position().noirs() == (c == 1);
        Ui.smoothRound(g, x, y, w, h, 6, FOND);
        if (tour) Ui.smoothRound(g, x + 4, y + 7, 3, h - 14, 1, VERT);
        String nom = be.occupee(c) ? be.nom(c) : "Place libre";
        Component t = Ui.modernBold(font.width(Ui.modernBold(nom)) > w - 24 ? font.plainSubstrByWidth(nom, w - 40) + "…" : nom);
        g.drawString(font, t, x + 13, y + 8, be.occupee(c) ? Ui.TEXT : Ui.MUTED, false);
        g.drawString(font, Ui.modern((c == 0 ? "Blancs" : "Noirs") + (c == moi ? " (toi)" : "")), x + 13, y + 20, Ui.MUTED, false);
        // pièces de l'adversaire sorties du plateau, les plus fortes d'abord
        Jeu jeu = be.jeu();
        int[] reste = new int[7];
        int camp = c == 0 ? Regles.NOIR : 0;
        for (byte b : Regles.depart(jeu).cases()) if (b != 0 && (b & Regles.NOIR) == camp) reste[Regles.sorte(b)]++;
        for (byte b : be.position().cases()) if (b != 0 && (b & Regles.NOIR) == camp) reste[jeu == Jeu.DAMES ? Regles.JETON : Regles.sorte(b)]--;
        List<Integer> prises = new ArrayList<>();
        for (int s = 6; s > 0; s--) for (int i = 0; i < reste[s]; i++) prises.add(s | camp);
        float pas = prises.isEmpty() ? 0 : Math.min(jeu == Jeu.DAMES ? 9 : 8, (w - 28F) / prises.size());
        // fond clair : les pièces noires y restent visibles
        if (!prises.isEmpty()) Ui.smoothRound(g, x + 11, y + 31, Math.round(prises.size() * pas) + 5, 18, 3, 0x70D8C09A);
        for (int i = 0; i < prises.size(); i++) piece(g, jeu, prises.get(i), x + 17 + i * pas, y + h - 6, jeu == Jeu.DAMES ? 22 : 17);
    }

    /** Une pièce en 3D dont le pied est en (x, y). */
    private static void piece(GuiGraphics g, Jeu jeu, int piece, float x, float y, float taille) {
        g.flush();
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(x, y, 150);
        ps.scale(taille, -taille, taille);
        ps.mulPose(Axis.XP.rotationDegrees(jeu == Jeu.DAMES ? 40 : 22));
        ps.mulPose(Axis.YP.rotationDegrees(215));
        ps.translate(-0.5F, 0, -0.5F);
        Lighting.setupFor3DItems();
        PlateauRenderer.modele(ps, g.bufferSource(), jeu, piece, LightTexture.FULL_BRIGHT);
        g.flush();
        ps.popPose();
    }

    private void etat(GuiGraphics g, PlateauBlockEntity be, int moi) {
        Position p = be.position();
        int tour = p.noirs() ? 1 : 0;
        String camp = tour == 0 ? "les blancs" : "les noirs", autre = tour == 0 ? "les noirs" : "les blancs", t, detail = "";
        int couleur = Ui.TEXT;
        if (be.etat().fini()) {
            if (be.etat().perdu()) {
                t = moi < 0 ? "Victoire pour " + autre : moi == tour ? "Tu as perdu" : "Tu as gagné !";
                couleur = moi < 0 ? OR : moi == tour ? ROUGE : VERT;
                detail = be.etat() == Etat.MAT ? "Échec et mat" : aucune(p) ? "Plus aucune pièce" : "Plus aucun coup possible";
            } else {
                t = "Partie nulle";
                couleur = OR;
                detail = switch (be.etat()) {
                    case PAT -> "Pat : plus aucun coup possible, sans échec";
                    case REPETITION -> "Trois fois la même position";
                    case SANS_PROGRES -> "Trop de coups sans prise ni avancée";
                    default -> "Il ne reste pas assez de pièces";
                };
            }
        } else if (moi < 0) {
            t = "Tu regardes la partie";
            detail = "Aux " + (tour == 0 ? "blancs" : "noirs") + " de jouer";
        } else if (!be.occupee(1 - moi)) {
            t = "Il manque un joueur en face";
            detail = be.numero() > 0 ? "La partie reste en cours" : "Il doit faire clic droit de l'autre côté";
        } else {
            t = moi == tour ? "À toi de jouer" : "Au tour de " + be.nom(tour);
            if (moi == tour) couleur = VERT;
            if (be.jeu() == Jeu.ECHECS && Regles.echec(p.cases(), p.noirs())) {
                detail = "Échec au roi !";
            } else if (!obligees().isEmpty() || chemin.size() > 0 && be.jeu() == Jeu.DAMES && permis.getFirst().pris().length > 0) detail = "Prise obligatoire";
        }
        Component a = Ui.modernBig(t), b = Ui.modern(detail);
        int w = Math.max(font.width(a), font.width(b)) + 28, h = detail.isEmpty() ? 24 : 36, x = width / 2;
        Ui.smoothRound(g, x - w / 2, 8, w, h, 7, FOND);
        centre(g, a, x, 15, couleur);
        if (!detail.isEmpty()) centre(g, b, x, 30, Ui.MUTED);
    }

    /** Le joueur dont c'est le tour n'a plus rien sur le plateau. */
    private static boolean aucune(Position p) {
        for (byte b : p.cases()) if (b != Regles.VIDE && Regles.noir(b) == p.noirs()) return false;
        return true;
    }

    private void demande(GuiGraphics g, PlateauBlockEntity be, int moi) {
        Component t = Ui.modernBold(be.nom(1 - moi) + " veut recommencer la partie");
        int w = Math.max(200, font.width(t) + 28), x = width / 2, y = height - 74;
        Ui.smoothRound(g, x - w / 2, y, w, 58, 7, 0xF0181A1D);
        centre(g, t, x, y + 11, Ui.TEXT);
        boutons.add(new Bouton(x - 90, y + 30, 86, 20, "Accepter", () -> envoyer(new Geste(pos, Action.RECOMMENCER))));
        boutons.add(new Bouton(x + 4, y + 30, 86, 20, "Refuser", () -> envoyer(new Geste(pos, Action.REFUSER))));
    }

    private void promotion(GuiGraphics g, PlateauBlockEntity be, int mx, int my) {
        int l = 46, w = promotions.size() * l + 12, x = (width - w) / 2, y = height / 2 - 44;
        Ui.smoothRound(g, x, y, w, 82, 7, 0xF0181A1D);
        centre(g, Ui.modernBold("Ton pion devient…"), width / 2, y + 9, Ui.TEXT);
        for (int i = 0; i < promotions.size(); i++) {
            Coup c = promotions.get(i);
            Bouton b = new Bouton(x + 7 + i * l, y + 24, l - 2, 50, "", () -> jouer(be, c));
            boutons.add(b);
            Ui.smoothRound(g, b.x, b.y, b.w, b.h, 5, b.sur(mx, my) ? 0x50FFFFFF : 0x18FFFFFF);
            piece(g, be.jeu(), c.promo() | (be.position().noirs() ? Regles.NOIR : 0), b.x + b.w / 2F, b.y + b.h - 8, 46);
        }
    }
}
