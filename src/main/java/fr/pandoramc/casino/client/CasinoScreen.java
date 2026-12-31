package fr.pandoramc.casino.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;

import fr.pandoramc.casino.Blackjack;
import fr.pandoramc.casino.Cartes;
import fr.pandoramc.casino.Casino;
import fr.pandoramc.casino.Casino.Action;
import fr.pandoramc.casino.CasinoBlockEntity;
import fr.pandoramc.casino.Jeu;
import fr.pandoramc.casino.Jeu.Case;
import fr.pandoramc.casino.Jetons;
import fr.pandoramc.casino.Partie.Etape;
import fr.pandoramc.casino.PartieMises;
import fr.pandoramc.casino.PartieMises.Baccara;
import fr.pandoramc.casino.PartieMises.Craps;
import fr.pandoramc.casino.PartieMises.GrandeRoue;
import fr.pandoramc.casino.PartieMises.Roulette;
import fr.pandoramc.casino.Poker;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/** À la table : on clique sur le vrai tapis pour miser. L'écran n'ajoute qu'une barre en haut et une en bas, dessinées pour 640 × 360. */
public class CasinoScreen extends Screen {
    static final int FOND = 0xDC141518, OR = 0xFFE3BE63, VERT = 0xFF2E8B57, ROUGE = 0xFFA93A33, GRIS = 0x24FFFFFF, SOMBRE = 0xFF1A1712,
            GAGNE = 0xFF7BD88F, PERD = 0xFFE57373, DOUX = 0xFFB4B1A8;

    private record Bouton(int x, int y, int w, int h, boolean actif, Runnable action) {
        boolean sur(double mx, double my) {
            return mx >= x && my >= y && mx < x + w && my < y + h;
        }
    }

    private final BlockPos pos;
    private boolean ouvert;
    /** Rang du jeton choisi. */
    private int jeton = 2;
    /** Croupier : somme comptée. */
    private int compte;
    private int survol = -1, place = -1;
    /** Poker : place où s'asseoir, relance ou cave choisie, -1 = pas encore. */
    private int asseoir = -1, somme = -1;
    private String curseurDe = "";
    private String avis = "";
    private long avisAt;
    private final List<Bouton> boutons = new ArrayList<>();
    private int @Nullable [] glissiere;
    private int glisseMin, glisseMax;
    private boolean glisse;
    private float ech = 1;
    private int w, h;

    CasinoScreen(BlockPos pos) {
        super(Component.empty());
        this.pos = pos;
    }

    private @Nullable CasinoBlockEntity table() {
        return minecraft != null && minecraft.level != null && minecraft.level.getBlockEntity(pos) instanceof CasinoBlockEntity be ? be : null;
    }

    private UUID moi() {
        return minecraft.player.getUUID();
    }

    boolean croupier(CasinoBlockEntity be) {
        return moi().equals(be.croupier);
    }

    boolean sansPlace(Poker m) {
        return m.siege(moi()) < 0;
    }

    int placeVisee() {
        return place;
    }

    void avis(String t) {
        avis = t;
        avisAt = Util.getMillis();
    }

    @Override
    protected void init() {
        if (!ouvert && table() != null) CasinoVue.ouvrir(pos);
        ouvert = true;
    }

    @Override
    public void removed() {
        super.removed();
        CasinoVue.fermer();
        if (minecraft.getConnection() != null) envoyer(Action.QUITTER, "", 0);
    }

    private void envoyer(Action a, String cible, int montant) {
        PacketDistributor.sendToServer(new Casino.Geste(pos, a.ordinal(), cible, montant));
    }

    private void envoyer(Action a) {
        envoyer(a, "", 0);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        CasinoBlockEntity be = table();
        if (be == null || !minecraft.player.isAlive() || minecraft.player.position().distanceTo(be.centre()) > 6) onClose();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        // la vraie table reste visible
    }

    // ---- table visée ----

    @Nullable Case survol() {
        CasinoBlockEntity be = table();
        return be == null || survol < 0 ? null : be.jeu.fiche.cases.get(survol);
    }

    boolean gagnante(PartieMises m, Case c) {
        if (m.tirage.length == 0) return false;
        return switch (m) {
            case Roulette r -> c.a(r.tirage[0]);
            case GrandeRoue r -> r.segment(r.tirage[0]).equals(c.id());
            case Baccara b -> switch (c.id()) {
                case "joueur" -> Baccara.gagnant(b.tirage) == 0;
                case "banquier" -> Baccara.gagnant(b.tirage) == 1;
                case "egalite" -> Baccara.gagnant(b.tirage) == 2;
                case "paire_joueur" -> Cartes.rang(b.tirage[0]) == Cartes.rang(b.tirage[1]);
                default -> Cartes.rang(b.tirage[3]) == Cartes.rang(b.tirage[4]);
            };
            case Craps d -> c.a(d.tirage[0] + d.tirage[1]) && (!c.id().startsWith("dur") || d.tirage[0] == d.tirage[1]);
            default -> false;
        };
    }

    private void viser(CasinoBlockEntity be, double mx, double my) {
        survol = place = -1;
        if (my < 40 || my > h - 56) return;
        float[] p = CasinoVue.viser(be, mx / w * 2 - 1, 1 - my / h * 2);
        if (p == null) return;
        Case c = be.jeu.fiche.sous(p[0], p[1]);
        if (c != null && !croupier(be)) survol = be.jeu.fiche.cases.indexOf(c);
        if (be.jeu == Jeu.POKER) for (int i = 0; i < 6; i++) {
            float[] q = be.jeu.fiche.place(i, "cartes");
            if (Mth.square(q[0] - p[0]) + Mth.square(q[1] - p[1]) < 14) place = i;
        }
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        CasinoBlockEntity be = table();
        if (be == null || button > 1) return super.mouseClicked(x, y, button);
        double mx = x / ech, my = y / ech;
        for (Bouton b : List.copyOf(boutons)) {
            if (!b.sur(mx, my)) continue;
            if (b.actif && button == 0) {
                clic(1);
                b.action.run();
            }
            return true;
        }
        if (glissiere != null && mx >= glissiere[0] - 6 && mx <= glissiere[0] + glissiere[2] + 6 && Math.abs(my - glissiere[1]) < 9) {
            glisse = true;
            glisser(mx);
            return true;
        }
        viser(be, mx, my);
        if (croupier(be)) {
            Etape e = be.etape;
            if (e == null || !e.actif() || !e.bouton().isEmpty()) return true;
            float[] p = CasinoVue.viser(be, mx / w * 2 - 1, 1 - my / h * 2);
            if (p != null && Mth.square(p[0] - e.u()) + Mth.square(p[1] - e.v()) < 14) agir(be);
            return true;
        }
        if (survol >= 0) {
            Case c = be.jeu.fiche.cases.get(survol);
            if (button == 0) envoyer(Action.MISER, c.id(), Jetons.VALEURS[jeton]);
            else envoyer(Action.ANNULER, c.id(), 0);
        } else if (place >= 0 && be.partie instanceof Poker m && m.sieges[place].joueur == null && sansPlace(m)) {
            asseoir = place;
            somme = -1;
            clic(1.2F);
        }
        return true;
    }

    private void clic(float ton) {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), ton, 0.3F));
    }

    private void glisser(double mx) {
        double k = Mth.clamp((mx - glissiere[0]) / glissiere[2], 0, 1);
        // fin au début, large à la fin
        int v = (int) Math.round(glisseMin + (glisseMax - glisseMin) * k * k), pas = v >= 5000 ? 100 : v >= 1000 ? 25 : v >= 100 ? 5 : 1;
        somme = k >= 0.995 ? glisseMax : Mth.clamp(Math.round(v / (float) pas) * pas, glisseMin, glisseMax);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (!glisse || glissiere == null) return super.mouseDragged(x, y, button, dx, dy);
        glisser(x / ech);
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        glisse = false;
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (glissiere != null) somme = Mth.clamp(somme + (dy > 0 ? 1 : -1) * Math.max(1, (glisseMax - glisseMin) / 50), glisseMin, glisseMax);
        else jeton = Mth.clamp(jeton + (dy > 0 ? 1 : -1), 0, 5);
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        CasinoBlockEntity be = table();
        if (key >= InputConstants.KEY_1 && key <= InputConstants.KEY_6) {
            jeton = key - InputConstants.KEY_1;
            return true;
        }
        if (key == InputConstants.KEY_SPACE && be != null && croupier(be) && be.etape != null && be.etape.actif()) {
            agir(be);
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    /** Le croupier fait l'étape attendue. */
    private void agir(CasinoBlockEntity be) {
        envoyer(Action.CROUPIER, "", compte);
        if (be.etape != null && be.etape.montant() == compte) compte = 0;
    }

    // ---- outils de dessin ----

    private void texte(GuiGraphics g, Component t, int x, int y, int c) {
        g.drawString(font, t, x, y, c, false);
    }

    private void centre(GuiGraphics g, Component t, int x, int y, int c) {
        texte(g, t, x - font.width(t) / 2, y, c);
    }

    private int bouton(GuiGraphics g, int x, int y, String t, int couleur, boolean actif, double mx, double my, Runnable action) {
        Component c = Ui.modernBold(t);
        int l = font.width(c) + 18;
        Bouton b = new Bouton(x, y, l, 24, actif, action);
        boutons.add(b);
        Ui.smoothRound(g, x, y, l, 24, 4, !actif ? 0x10FFFFFF : couleur);
        if (actif && b.sur(mx, my)) Ui.smoothRound(g, x, y, l, 24, 4, 0x28FFFFFF);
        texte(g, c, x + 9, y + 7, !actif ? 0xFF85827B : couleur == OR ? SOMBRE : Ui.TEXT);
        return x + l + 4;
    }

    private int largeur(String... t) {
        int n = -4;
        for (String s : t) n += font.width(Ui.modernBold(s)) + 22;
        return n;
    }

    static void image(GuiGraphics g, net.minecraft.resources.ResourceLocation tex, float x, float y, float l, float haut, float[] uv, float alpha) {
        net.minecraft.client.Minecraft.getInstance().getTextureManager().getTexture(tex).setFilter(true, false);
        RenderSystem.enableBlend();
        g.setColor(1, 1, 1, alpha);
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(l / 256F, haut / 256F, 1);
        // blit ne prend que des entiers : on dessine en grand, puis on réduit
        int k = 4096;
        g.blit(tex, 0, 0, 256, 256, uv[0] * k, uv[1] * k, Math.round((uv[2] - uv[0]) * k), Math.round((uv[3] - uv[1]) * k), k, k);
        g.pose().popPose();
        g.setColor(1, 1, 1, 1);
        RenderSystem.disableBlend();
    }

    private static void jeton(GuiGraphics g, int rang, float x, float y, float d, float alpha) {
        image(g, CasinoRenderer.JETONS, x, y, d, d, new float[] {rang / 6F, 0, (rang + 1) / 6F, 0.8F}, alpha);
    }

    static void carte(GuiGraphics g, int carte, float x, float y, float l) {
        image(g, CasinoRenderer.CARTES, x, y, l, l * 1.408F, CasinoRenderer.uvCarte(carte), 1);
    }

    private void jetons(GuiGraphics g, int cx, int y, int total, double mx, double my, boolean compter) {
        int x = cx - 6 * 33 / 2;
        for (int i = 0; i < 6; i++) {
            int r = i, bx = x + i * 33, by = y - (!compter && i == jeton ? 4 : 0);
            Bouton b = new Bouton(bx, by, 29, 29, true, () -> {
                if (compter) compte = Math.min(compte + Jetons.VALEURS[r], 100000);
                else jeton = r;
            });
            boutons.add(b);
            if (!compter && i == jeton) Ui.smoothRound(g, bx - 2, by - 2, 33, 33, 17, OR);
            jeton(g, i, bx, by, 29, !compter && total < Jetons.VALEURS[i] ? 0.4F : b.sur(mx, my) ? 1 : 0.94F);
        }
    }

    private void curseur(GuiGraphics g, int x, int y, int l, String quoi, int min, int max, int defaut) {
        if (!curseurDe.equals(quoi + min + "/" + max) || somme < 0) {
            curseurDe = quoi + min + "/" + max;
            somme = Mth.clamp(defaut, min, max);
        }
        glissiere = new int[] {x, y + 20, l};
        glisseMin = min;
        glisseMax = Math.max(min, max);
        texte(g, Ui.modern(quoi), x, y, DOUX);
        Component v = Ui.modernBold(Jetons.texte(somme) + (somme == max && quoi.startsWith("Relancer") ? " (tapis)" : ""));
        texte(g, v, x + l - font.width(v), y, Ui.TEXT);
        double k = max <= min ? 1 : Math.sqrt((somme - min) / (double) (max - min));
        Ui.smoothRound(g, x, y + 18, l, 4, 2, 0x40FFFFFF);
        Ui.smoothRound(g, x, y + 18, Math.max(4, (int) (l * k)), 4, 2, OR);
        Ui.smoothRound(g, x + (int) (l * k) - 5, y + 15, 10, 10, 5, 0xFFF3EDDD);
    }

    /** Étiquette posée près d'un point de la table. */
    private void bulle(GuiGraphics g, CasinoBlockEntity be, float u, float v, int dy, String haut, String bas, int couleur) {
        float[] p = CasinoVue.ecran(be, u, v);
        if (p == null) return;
        Component a = Ui.modernBold(haut), b = Ui.modern(bas);
        int l = Math.max(font.width(a), font.width(b)) + 12, haute = bas.isEmpty() ? 14 : 24;
        int x = Mth.clamp((int) (p[0] * w) - l / 2, 4, w - l - 4), y = Mth.clamp((int) (p[1] * h) + dy, 40, h - 58 - haute);
        Ui.smoothRound(g, x, y, l, haute, 4, FOND);
        centre(g, a, x + l / 2, y + 3, couleur);
        if (!bas.isEmpty()) centre(g, b, x + l / 2, y + 13, DOUX);
    }

    // ---- écran ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float pt) {
        super.render(g, mouseX, mouseY, pt);
        CasinoBlockEntity be = table();
        if (be == null || minecraft.player == null) return;
        ech = Math.min(width / 640F, height / 360F);
        w = Math.round(width / ech);
        h = Math.round(height / ech);
        double mx = mouseX / ech, my = mouseY / ech;
        boutons.clear();
        glissiere = null;
        boolean croupier = croupier(be);
        CasinoVue.poste(croupier);
        if (!croupier) compte = 0;
        g.pose().pushPose();
        g.pose().scale(ech, ech, 1);
        haut(g, be, pt);
        etiquettes(g, be);
        Ui.smoothRound(g, 8, h - 49, w - 16, 42, 5, FOND);
        if (croupier) basCroupier(g, be, mx, my);
        else if (be.partie instanceof PartieMises m) basMises(g, be, m, mx, my);
        else if (be.partie instanceof Blackjack m) basBlackjack(g, be, m, mx, my);
        else if (be.partie instanceof Poker m) basPoker(g, be, m, mx, my);
        if (!glisse) viser(be, mx, my);
        if (boutons.stream().anyMatch(b -> b.sur(mx, my))) survol = place = -1;
        bulleCase(g, be, mx, my);
        long age = Util.getMillis() - avisAt;
        if (!avis.isEmpty() && age < 3200) {
            float a = Mth.clamp((3200 - age) / 400F, 0.05F, 1);
            Component t = Ui.modernBold(avis);
            int l = font.width(t) + 20;
            Ui.smoothRound(g, w / 2 - l / 2, h - 72, l, 18, 5, (int) (a * 240) << 24 | 0x141518);
            centre(g, t, w / 2, h - 67, (int) (a * 255) << 24 | 0xE3BE63);
        }
        g.pose().popPose();
    }

    private int secondes(CasinoBlockEntity be) {
        return be.partie.fin == 0 ? 0 : (int) Math.max(0, (be.partie.fin - minecraft.level.getGameTime() + 19) / 20);
    }

    private void haut(GuiGraphics g, CasinoBlockEntity be, float pt) {
        boolean croupier = croupier(be);
        String sous = be.jeu.croupier ? croupier ? "Tu es le croupier" : be.croupier == null ? "Sans croupier" : "Croupier : " + be.nomCroupier
                : "Mises de " + Jetons.texte(be.regles.get("mise_min")) + " à " + Jetons.texte(be.regles.get("mise_max"));
        if (be.partie instanceof Craps c) sous = c.lanceur == null ? sous : "Lanceur : " + (moi().equals(c.lanceur) ? "toi" : be.presents.getOrDefault(c.lanceur, ""));
        Component a = Ui.modernBold(be.nom()), b = Ui.modern(sous);
        Ui.smoothRound(g, 8, 7, Math.max(font.width(a), font.width(b)) + 16, 28, 5, FOND);
        texte(g, a, 16, 11, Ui.TEXT);
        texte(g, b, 16, 22, DOUX);

        // phase et temps qui reste
        String t = phase(be, croupier);
        int duree = be.partie instanceof PartieMises m && m.phase == PartieMises.MISES ? 20 * be.regles.get("temps_mise")
                : be.partie instanceof Blackjack k && k.phase == Blackjack.ASSURANCE ? 300 : be.jeu.croupier ? 20 * be.regles.get("temps") : 0;
        boolean temps = be.partie.fin > 0 && duree > 0 && !(be.partie instanceof PartieMises m && m.phase != PartieMises.MISES)
                && !(be.partie instanceof Blackjack k && k.phase == Blackjack.FIN) && !(be.partie instanceof Poker p && p.phase == Poker.FIN);
        if (temps) t += " · " + secondes(be) + " s";
        Component c = Ui.modernTitle(t);
        int l = Math.max(190, font.width(c) + 24), x = w / 2 - l / 2;
        Ui.smoothRound(g, x, 7, l, 28, 5, FOND);
        centre(g, c, w / 2, 14, Ui.TEXT);
        if (temps) {
            float k = Mth.clamp((be.partie.fin - minecraft.level.getGameTime() - pt) / duree, 0, 1);
            Ui.smoothRound(g, x + 5, 31, Math.max(2, (int) ((l - 10) * k)), 2, 1, k < 0.25F ? PERD : OR);
        }

        // à droite : derniers résultats, ou les limites
        if (be.partie instanceof PartieMises m && !m.historique.isEmpty()) {
            int n = Math.min(m.historique.size(), 8), y = 13;
            Ui.smoothRound(g, w - 14 - n * 19, 7, n * 19 + 6, 28, 5, FOND);
            for (int i = 0; i < n; i++) resultat(g, m, m.historique.get(i), w - 11 - (n - i) * 19, y);
        } else if (be.jeu.croupier) {
            String q = croupier && be.jeu == Jeu.BLACKJACK ? "Caisse" : be.jeu == Jeu.POKER ? "Blindes" : "Mises";
            String r = croupier && be.jeu == Jeu.BLACKJACK ? Jetons.texte(be.caisse) : be.jeu == Jeu.POKER ? Jetons.texte(be.regles.get("blinde") / 2) + " / " + Jetons.texte(be.regles.get("blinde"))
                    : Jetons.texte(be.regles.get("mise_min")) + " à " + Jetons.texte(be.regles.get("mise_max"));
            Component d = Ui.modern(q), e = Ui.modernBold(r);
            int k = font.width(d) + font.width(e) + 20;
            Ui.smoothRound(g, w - 8 - k, 7, k, 28, 5, FOND);
            texte(g, d, w - k, 17, DOUX);
            texte(g, e, w - 16 - font.width(e), 17, Ui.TEXT);
        }
    }

    private void resultat(GuiGraphics g, PartieMises m, int r, int x, int y) {
        String t;
        int c;
        switch (m) {
            case Roulette q -> {
                t = "" + r;
                c = r == 0 ? 0xFF1E7A46 : Roulette.rouge(r) ? 0xFFA8231F : 0xFF33363D;
            }
            case GrandeRoue q -> {
                String s = q.segment(r);
                t = s.equals("joker") ? "J" : s.equals("soleil") ? "S" : s;
                c = 0xFF000000 | Integer.parseInt(table().jeu.fiche.json.getAsJsonObject("couleurs").get(s).getAsString().substring(1), 16);
                if (s.equals("1")) c = 0xFF6F6650;
            }
            case Baccara q -> {
                t = r == 0 ? "J" : r == 1 ? "B" : "É";
                c = r == 0 ? 0xFF2F6FA8 : r == 1 ? 0xFFB3453A : 0xFF2E8B57;
            }
            default -> {
                int s = r / 10 + r % 10;
                t = "" + s;
                c = s == 7 ? 0xFFA8231F : 0xFF33363D;
            }
        }
        Ui.smoothRound(g, x, y, 16, 16, 4, c);
        centre(g, Ui.modernBold(t), x + 8, y + 4, 0xFFFFFFFF);
    }

    private String phase(CasinoBlockEntity be, boolean croupier) {
        if (!be.regles.oui("ouverte") && be.partie.phase == 0) return "Table fermée";
        if (be.partie instanceof PartieMises m) {
            if (m.phase == PartieMises.RESULTAT) return m.annonce;
            if (m.phase == PartieMises.LANCE) return m instanceof Craps ? "Les dés roulent" : m instanceof Baccara ? "Les cartes tombent" : "Rien ne va plus";
            return m instanceof Craps c && c.point > 0 ? "Point " + c.point : m instanceof Craps ? "Premier lancer" : "Faites vos jeux";
        }
        if (croupier) return be.etape != null ? be.etape.texte() : be.partie.annonce;
        if (be.partie instanceof Blackjack m) return switch (m.phase) {
            case Blackjack.ATTENTE -> be.croupier == null ? "Il manque un croupier" : "Le croupier va ouvrir les mises";
            case Blackjack.MISES -> "Faites vos jeux";
            case Blackjack.DONNE -> "Le croupier donne";
            case Blackjack.ASSURANCE -> "Assurance ?";
            case Blackjack.JOUEURS -> m.place < 0 ? "" : moi().equals(m.sieges[m.place].joueur) ? m.demande != 0 ? "Le croupier te sert" : "À toi de jouer" : "Au tour de " + m.sieges[m.place].nom;
            case Blackjack.CROUPIER -> "Le croupier joue";
            default -> m.annonce;
        };
        Poker m = (Poker) be.partie;
        return switch (m.phase) {
            case Poker.ATTENTE -> be.croupier == null ? "Il manque un croupier" : "Le coup va commencer";
            case Poker.DONNE -> "Le croupier donne";
            case Poker.ENCHERES -> m.tour < 0 ? "" : moi().equals(m.sieges[m.tour].joueur) ? "À toi de parler" : "Au tour de " + m.sieges[m.tour].nom;
            case Poker.RAMASSER, Poker.POSER -> new String[] {"Avant le flop", "Le flop", "Le tournant", "La rivière"}[Mth.clamp(m.rue, 0, 3)];
            default -> m.annonce;
        };
    }

    /** Noms et sommes posés près des places. */
    private void etiquettes(GuiGraphics g, CasinoBlockEntity be) {
        boolean dos = CasinoVue.derriere();
        if (be.partie instanceof Blackjack m) {
            for (int i = 0; i < 5; i++) {
                Blackjack.Siege s = m.sieges[i];
                if (s.joueur == null) continue;
                float[] p = be.jeu.fiche.place(i, "mise");
                StringBuilder b = new StringBuilder();
                int couleur = moi().equals(s.joueur) ? OR : Ui.TEXT;
                for (Blackjack.Main k : s.mains) {
                    if (k.cartes.isEmpty()) continue;
                    if (!b.isEmpty()) b.append("  |  ");
                    String n = k.naturel() ? "blackjack" : k.total() + (k.cartes.size() > 1 && Cartes.souple(k.cartes) && k.total() < 21 ? " souple" : "");
                    b.append(m.phase < Blackjack.PAIEMENT ? k.total() > 21 ? n + ", sauté" : n
                            : k.issue == Blackjack.PERDU ? n + ", perdu" : k.issue == Blackjack.EGALITE ? n + ", égalité" : n + ", gagné");
                }
                int mise = s.mise;
                for (Blackjack.Main k : s.mains) if (!k.payee) mise += k.mise;
                String bas = b.isEmpty() ? "" : mise > 0 ? b + "  ·  " + Jetons.texte(mise) : b.toString();
                bulle(g, be, p[0], p[1], dos ? -44 : 20, (moi().equals(s.joueur) ? "Toi" : s.nom) + (b.isEmpty() && mise > 0 ? " · " + Jetons.texte(mise) : ""), bas, couleur);
            }
            if (!m.banque.isEmpty() && m.phase != Blackjack.ATTENTE) {
                float[] p = be.jeu.fiche.point("banque");
                bulle(g, be, p[0], p[1] - 3.6F, -7, "Croupier : " + Cartes.total(m.banque) + (m.cachee ? " + ?" : ""), "", Ui.TEXT);
            }
        } else if (be.partie instanceof Poker m) {
            for (int i = 0; i < 6; i++) {
                Poker.Siege s = m.sieges[i];
                float[] p = be.jeu.fiche.place(i, "cartes");
                if (s.joueur == null) {
                    if (!dos && sansPlace(m)) bulle(g, be, p[0], p[1], -7, "Place libre", "", DOUX);
                    continue;
                }
                boolean tour = i == m.tour;
                String bas = s.mot;
                if (s.montre && s.cartes.size() == 2 && s.cartes.get(0) >= 0 && m.tableau.size() > 2) bas = m.mainDe(s.cartes.get(0), s.cartes.get(1)) + (s.mot.startsWith("+") ? "  " + s.mot : "");
                bulle(g, be, p[0], p[1], dos ? p[1] < 10 ? -46 : -40 : p[1] < 10 ? 20 : 24, (moi().equals(s.joueur) ? "Toi" : s.nom) + " · " + Jetons.texte(s.tapis), bas, tour ? OR : s.couche ? DOUX : Ui.TEXT);
            }
            if (m.pot > 0) {
                float[] p = be.jeu.fiche.point("pot");
                bulle(g, be, p[0] + (dos ? -5.5F : 5.5F), p[1], -7, "Pot " + Jetons.texte(m.pot), "", OR);
            }
        } else if (be.partie instanceof PartieMises m) {
            // les autres joueurs : ce qu'ils ont misé, ce qu'ils ont gagné
            int y = 42;
            for (Map.Entry<UUID, String> j : be.presents.entrySet()) {
                boolean fini = m.phase == PartieMises.RESULTAT && m.gains.containsKey(j.getKey());
                int n = fini ? m.gains.get(j.getKey()) : m.total(j.getKey());
                if (be.presents.size() < 2 && !fini) break;
                Component a = Ui.modern(moi().equals(j.getKey()) ? "Toi" : j.getValue()), b = Ui.modernBold(fini ? (n > 0 ? "+" : "") + Jetons.texte(n) : n == 0 ? "-" : Jetons.texte(n) + (m.prets.contains(j.getKey()) ? ", prêt" : ""));
                int l = font.width(a) + font.width(b) + 22;
                Ui.smoothRound(g, 8, y, l, 15, 4, FOND);
                texte(g, a, 15, y + 4, DOUX);
                texte(g, b, 8 + l - 7 - font.width(b), y + 4, fini ? n > 0 ? GAGNE : n < 0 ? PERD : Ui.TEXT : Ui.TEXT);
                y += 18;
                if (y > 200) break;
            }
        }
    }

    private void bulleCase(GuiGraphics g, CasinoBlockEntity be, double mx, double my) {
        Case c = survol();
        if (c == null || !(be.partie instanceof PartieMises m)) return;
        int mise = m.mises.getOrDefault(moi(), Map.of()).getOrDefault(c.id(), 0), base = mise > 0 ? mise : Math.max(Jetons.VALEURS[jeton], be.regles.get("mise_min"));
        Component a = Ui.modernBold(c.nom()), b = Ui.modern((mise > 0 ? Jetons.texte(mise) + " misés, gain " : Jetons.texte(base) + " peuvent rapporter ") + Jetons.texte(m.gain(c, base)));
        int l = Math.max(font.width(a), font.width(b)) + 14, x = Mth.clamp((int) mx + 10, 4, w - l - 4), y = Mth.clamp((int) my - 34, 40, h - 86);
        Ui.smoothRound(g, x, y, l, 27, 5, 0xF0141518);
        texte(g, a, x + 7, y + 4, Ui.TEXT);
        texte(g, b, x + 7, y + 15, DOUX);
    }

    private void solde(GuiGraphics g, String titre, String valeur, String detail, int couleur) {
        texte(g, Ui.modern(titre), 18, h - 46, DOUX);
        texte(g, Ui.modernTitle(valeur), 18, h - 35, Ui.TEXT);
        texte(g, Ui.modern(detail), 18, h - 19, couleur);
    }

    private void basMises(GuiGraphics g, CasinoBlockEntity be, PartieMises m, double mx, double my) {
        int total = Jetons.total(minecraft.player), mis = m.total(moi());
        solde(g, "Tes jetons", Jetons.texte(total), mis > 0 ? Jetons.texte(mis) + " sur la table" : total == 0 ? "Il te faut des jetons" : "Clique sur la table", OR);
        jetons(g, w / 2 - 20, h - 43, total, mx, my, false);
        boolean mises = m.phase == PartieMises.MISES, des = m instanceof Craps;
        String dernier = des ? "Lancer les dés" : m.prets.contains(moi()) ? "Attendre" : "Prêt";
        int x = w - 18 - largeur("Annuler", "Rejouer", dernier);
        x = bouton(g, x, h - 40, "Annuler", GRIS, mises && mis > 0, mx, my, () -> envoyer(Action.ANNULER));
        x = bouton(g, x, h - 40, "Rejouer", GRIS, mises, mx, my, () -> envoyer(Action.REJOUER));
        if (des) bouton(g, x, h - 40, dernier, OR, mises && mis > 0 && moi().equals(((Craps) m).lanceur), mx, my, () -> envoyer(Action.LANCER));
        else bouton(g, x, h - 40, dernier, VERT, mises && mis > 0, mx, my, () -> envoyer(Action.PRET));
    }

    private void basBlackjack(GuiGraphics g, CasinoBlockEntity be, Blackjack m, double mx, double my) {
        int total = Jetons.total(minecraft.player), i = m.siege(moi());
        Blackjack.Main main = i >= 0 && i == m.place ? m.enCours() : null;
        int mis = 0;
        if (i >= 0) {
            mis = m.sieges[i].mise;
            for (Blackjack.Main k : m.sieges[i].mains) if (!k.payee) mis += k.mise;
        }
        solde(g, "Tes jetons", Jetons.texte(total), mis > 0 ? Jetons.texte(mis) + " misés" : i < 0 ? "Clique sur un rond pour t'asseoir" : "", OR);
        if (m.phase == Blackjack.ASSURANCE && i >= 0 && m.sieges[i].assurance < 0) {
            String a = "Assurance, " + Jetons.texte(m.sieges[i].mains.getFirst().mise / 2);
            int x = w / 2 - largeur(a, "Non merci") / 2;
            x = bouton(g, x, h - 40, a, OR, true, mx, my, () -> envoyer(Action.ASSURANCE, "", 1));
            bouton(g, x, h - 40, "Non merci", GRIS, true, mx, my, () -> envoyer(Action.ASSURANCE));
            return;
        }
        if (main != null) {
            boolean libre = m.demande == 0;
            String d = "Doubler, +" + Jetons.texte(main.mise);
            int x = w / 2 - largeur("Carte", "Rester", d, "Séparer") / 2 + 20;
            x = bouton(g, x, h - 40, "Carte", VERT, libre, mx, my, () -> envoyer(Action.CARTE));
            x = bouton(g, x, h - 40, "Rester", ROUGE, libre, mx, my, () -> envoyer(Action.RESTER));
            x = bouton(g, x, h - 40, d, GRIS, libre && m.peutDoubler(main) && total >= main.mise, mx, my, () -> envoyer(Action.DOUBLER));
            bouton(g, x, h - 40, "Séparer", GRIS, libre && m.peutSeparer(m.sieges[i], main) && total >= main.mise, mx, my, () -> envoyer(Action.SEPARER));
            return;
        }
        jetons(g, w / 2 - 20, h - 43, total, mx, my, false);
        String pb = "Pourboire de " + Jetons.VALEURS[jeton];
        int x = w - 18 - largeur("Annuler", pb);
        x = bouton(g, x, h - 40, "Annuler", GRIS, m.phase == Blackjack.MISES && mis > 0, mx, my, () -> envoyer(Action.ANNULER));
        bouton(g, x, h - 40, pb, GRIS, be.croupier != null && total >= Jetons.VALEURS[jeton], mx, my, () -> envoyer(Action.POURBOIRE, "", Jetons.VALEURS[jeton]));
    }

    private void basPoker(GuiGraphics g, CasinoBlockEntity be, Poker m, double mx, double my) {
        int total = Jetons.total(minecraft.player), i = m.siege(moi()), blinde = be.regles.get("blinde");
        int min = be.regles.get("cave_min") * blinde, max = Math.max(min, be.regles.get("cave_max") * blinde);
        if (i < 0 && asseoir >= 0 && m.sieges[asseoir].joueur != null) asseoir = -1;
        if (i < 0) {
            solde(g, "Tes jetons", Jetons.texte(total), asseoir < 0 ? "Clique sur une place libre" : "Combien poser devant toi ?", OR);
            if (asseoir < 0) return;
            if (total < min) {
                centre(g, Ui.modernBold("Il faut au moins " + Jetons.texte(min) + " en jetons pour s'asseoir"), w / 2 + 40, h - 32, PERD);
                return;
            }
            curseur(g, w / 2 - 80, h - 42, 200, "Jetons à poser", min, Math.min(total, max), min * 2);
            int x = w - 18 - largeur("Annuler", "S'asseoir");
            x = bouton(g, x, h - 40, "Annuler", GRIS, true, mx, my, () -> asseoir = -1);
            bouton(g, x, h - 40, "S'asseoir", OR, true, mx, my, () -> {
                envoyer(Action.CAVE, "" + asseoir, somme);
                asseoir = -1;
                somme = -1;
            });
            return;
        }
        Poker.Siege s = m.sieges[i];
        Casino.Privee mien = CasinoVue.PRIVEES.get(pos);
        boolean cartes = s.dedans() && mien != null && mien.numero() == m.numero && m.phase > Poker.DONNE;
        if (cartes) {
            carte(g, mien.a(), 16, h - 46, 25);
            carte(g, mien.b(), 43, h - 46, 25);
            String n = m.mainDe(mien.a(), mien.b());
            texte(g, Ui.modern("Ta main"), 74, h - 40, DOUX);
            texte(g, Ui.modernBold(n.substring(0, 1).toUpperCase() + n.substring(1)), 74, h - 28, Ui.TEXT);
        } else solde(g, "Devant toi", Jetons.texte(s.tapis), s.couche ? "Tu es couché" : Jetons.texte(total) + " en poche", OR);
        if (m.phase == Poker.ENCHERES && m.tour == i) {
            int suivre = Math.min(m.haute - s.mise, s.tapis), relance = m.relanceMin(s), tout = s.mise + s.tapis;
            String b = suivre <= 0 ? "Parole" : s.tapis <= suivre ? "Tapis, " + Jetons.texte(s.tapis) : "Suivre " + Jetons.texte(suivre);
            boolean peut = tout > m.haute;
            String r = somme == tout && peut ? "Tapis" : m.haute == 0 ? "Miser" : "Relancer";
            int x = w - 18 - largeur("Se coucher", b, r);
            if (peut) curseur(g, 190, h - 42, Math.max(90, x - 206), m.haute == 0 ? "Miser" : "Relancer à", relance, tout, relance);
            x = bouton(g, x, h - 40, "Se coucher", ROUGE, true, mx, my, () -> envoyer(Action.SE_COUCHER));
            x = bouton(g, x, h - 40, b, VERT, true, mx, my, () -> envoyer(Action.SUIVRE));
            bouton(g, x, h - 40, r, OR, peut, mx, my, () -> {
                envoyer(Action.RELANCER, "", somme);
                somme = -1;
            });
            return;
        }
        boolean ajoute = !s.dedans() && s.tapis < max && total > 0 && s.tapis + total >= min;
        String pb = "Pourboire de " + Jetons.VALEURS[jeton];
        if (!s.dedans()) {
            int x = w - 18 - largeur("Ajouter", "Se lever");
            if (ajoute) curseur(g, w / 2 - 80, h - 42, 170, "Ajouter des jetons", Math.max(1, min - s.tapis), Math.min(total, max - s.tapis), Math.max(1, min - s.tapis));
            x = bouton(g, x, h - 40, "Ajouter", GRIS, ajoute, mx, my, () -> {
                envoyer(Action.CAVE, "" + i, somme);
                somme = -1;
            });
            bouton(g, x, h - 40, "Se lever", GRIS, m.phase != Poker.DONNE, mx, my, () -> envoyer(Action.LEVER));
        } else {
            jetons(g, w / 2, h - 43, total, mx, my, false);
            bouton(g, w - 18 - largeur(pb), h - 40, pb, GRIS, be.croupier != null && total >= Jetons.VALEURS[jeton], mx, my, () -> envoyer(Action.POURBOIRE, "", Jetons.VALEURS[jeton]));
        }
    }

    private void basCroupier(GuiGraphics g, CasinoBlockEntity be, double mx, double my) {
        Etape e = be.etape;
        String quitter = "Quitter le poste";
        if (e != null && e.montant() > 0 && be.regles.oui("paiement_main")) {
            int reste = e.montant() - compte;
            solde(g, "Tu comptes", Jetons.texte(compte) + " sur " + Jetons.texte(e.montant()), reste > 0 ? "Il manque " + Jetons.texte(reste) : reste == 0 ? "Le compte est bon" : "Trop de " + Jetons.texte(-reste), reste == 0 ? GAGNE : reste < 0 ? PERD : OR);
            jetons(g, w / 2 - 30, h - 43, Integer.MAX_VALUE, mx, my, true);
            int x = w - 18 - largeur("Effacer", "Payer", quitter);
            x = bouton(g, x, h - 40, "Effacer", GRIS, compte > 0, mx, my, () -> compte = 0);
            x = bouton(g, x, h - 40, "Payer", OR, reste == 0, mx, my, () -> agir(be));
            bouton(g, x, h - 40, quitter, GRIS, true, mx, my, this::onClose);
            return;
        }
        compte = 0;
        if (be.partie instanceof Poker m) {
            solde(g, "Pot", Jetons.texte(m.pot), "Maison : " + be.regles.get("commission_pot") + " %", DOUX);
            String[] etapes = {"Donner", "Flop", "Tournant", "Rivière", "Pot"};
            int ici = m.phase <= Poker.DONNE ? 0 : m.phase >= Poker.ABATTAGE ? 4 : m.phase == Poker.POSER ? m.rue + 1 : m.rue;
            int x = 120;
            for (int i = 0; i < 5; i++) {
                Component t = Ui.modernBold(etapes[i]);
                int l = font.width(t) + 12;
                Ui.smoothRound(g, x, h - 37, l, 18, 4, i == ici ? OR : 0x14FFFFFF);
                texte(g, t, x + 6, h - 32, i == ici ? SOMBRE : DOUX);
                x += l + 3;
            }
        } else solde(g, "Caisse", Jetons.texte(be.caisse), "Ta part : " + be.regles.get("part_croupier") + " %", DOUX);
        boolean actif = e != null && e.actif();
        String principal = actif && !e.bouton().isEmpty() ? e.bouton() : null;
        int x = w - 18 - (principal == null ? largeur(quitter) : largeur(principal, quitter));
        if (principal != null) x = bouton(g, x, h - 40, principal, OR, true, mx, my, () -> agir(be));
        else if (actif) {
            Component t = Ui.modern("Clique sur le rond doré (ou Espace)");
            texte(g, t, x - font.width(t) - 10, h - 32, OR);
        }
        bouton(g, x, h - 40, quitter, GRIS, true, mx, my, this::onClose);
    }
}
