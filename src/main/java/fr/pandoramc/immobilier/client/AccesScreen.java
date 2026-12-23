package fr.pandoramc.immobilier.client;

import java.util.ArrayList;
import java.util.List;

import org.lwjgl.glfw.GLFW;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.catalogue.client.Champ;
import fr.pandoramc.catalogue.client.LivreScreen;
import fr.pandoramc.immobilier.Immobilier;
import fr.pandoramc.immobilier.Immobilier.Invite;
import fr.pandoramc.immobilier.Logement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Le carnet de l'habitant (Maj + clic droit sur sa sonnette) : à gauche ce que tout le monde peut faire chez lui et l'ajout d'une
 * personne, à droite ceux qu'il a ajoutés. Chaque case cochée part tout de suite au serveur.
 */
public class AccesScreen extends LivreScreen {
    private static final int PW = 185, PH = 205, M = 11, CW = PW - 2 * M, LIGNES = 7, KAKI = 0xFF4C4C32, ROUILLE = 0xFF80301C, VERT = 0xFF3D6B34;
    private static final int[] DROITS = {Logement.CONSTRUIRE, Logement.PORTES, Logement.COFFRES, Logement.UTILISER};
    private static final String[] NOMS = {"Casser et construire", "Ouvrir les portes", "Ouvrir les coffres et rangements", "Se servir du reste (lits, PC, cuisine…)"},
            COURTS = {"Casser", "Portes", "Coffres", "Reste"}, COCHE = {"......##", ".....##.", "#...##..", "##.##...", ".###....", "..#....."};

    private CompoundTag etat;
    private String message = "";
    private final List<Invite> invites = new ArrayList<>();
    private final List<String> connectes = new ArrayList<>();
    private final Champ pseudo = new Champ("", Immobilier.PSEUDO);
    private int haut;
    /** « Quitter le logement » cliqué une fois. */
    private boolean part;

    private AccesScreen(CompoundTag etat) {
        super(Component.literal("Mon logement"), KAKI, ROUILLE);
        lire(etat);
    }

    static void recu(Logement.AccesPayload p) {
        Minecraft mc = Minecraft.getInstance();
        if (p.ouvrir()) mc.setScreen(new AccesScreen(p.etat()));
        else if (mc.screen instanceof AccesScreen s && s.etat.getInt("Bien") == p.etat().getInt("Bien")) {
            s.lire(p.etat());
            s.message = p.message();
            if (p.message().isEmpty()) s.pseudo.set("");
        }
    }

    private void lire(CompoundTag t) {
        etat = t;
        invites.clear();
        connectes.clear();
        for (Tag x : t.getList("Invites", Tag.TAG_COMPOUND)) invites.add(Invite.load((CompoundTag) x));
        for (Tag x : t.getList("Connectes", Tag.TAG_STRING)) connectes.add(x.getAsString());
    }

    private void envoyer(int action, String qui, int droits) {
        message = "";
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1F, 0.4F));
        PacketDistributor.sendToServer(new Logement.ReglerPayload(etat.getInt("Bien"), action, qui, droits));
    }

    private void ajouter(String nom) {
        if (!nom.isBlank()) envoyer(Logement.AJOUTER, nom.strip(), 0);
    }

    private static ResourceLocation tex(String name) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/gui/immobilier/" + name + ".png");
    }

    @Override
    protected void init() {
        k = Math.min(2.8F, Math.min((height - 6) / (PH + 20F), (width - 12) / (2F * PW + 20)));
        bx = Math.round(width / 2F - PW * k);
        by = Math.round(height / 2F - PH * k / 2);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---------------------------------------------------------------- dessin

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0xA0000000);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        zones.clear();
        tip = null;
        mx = (mouseX - bx) / k;
        my = (mouseY - by) / k;
        g.pose().pushPose();
        g.pose().translate(bx, by, 0);
        g.pose().scale(k, k, 1);
        image(g, tex("couverture"), -10, -10, 2 * PW + 20, PH + 20, 0);
        image(g, tex("page_g"), 0, 0, PW, PH, 0);
        image(g, tex("page_d"), PW, 0, PW, PH, 0);
        gauche(g);
        droite(g);
        g.pose().popPose();
        if (tip != null) g.renderTooltip(font, Component.literal(tip), mouseX, mouseY);
    }

    private void bandeau(GuiGraphics g, int x0, String s, String fin) {
        image(g, tex("bandeau"), x0 + M, 9, CW, 15, 0);
        text(g, s, TITRE, 0.95F, x0 + M + 6, 19.8F, PALE);
        text(g, fin, TEXTE, 1.1F, x0 + M + CW - 6 - width(fin, TEXTE, 1.1F), 19.6F, PALE);
    }

    private void coche(GuiGraphics g, int x, int y, boolean on, String aide, Runnable action) {
        g.fill(x, y, x + 10, y + 10, in(x, y, 10, 10) ? 0x90FFF8E4 : 0x55FFF8E4);
        g.renderOutline(x, y, 10, 10, in(x, y, 10, 10) ? accent : 0xC0604E38);
        if (on) icon(g, COCHE, x + 5, y + 5, VERT);
        zone(x - 1, y - 1, 12, 12, action);
        if (aide != null && in(x - 1, y - 1, 12, 12)) tip = aide;
    }

    private void gauche(GuiGraphics g) {
        String chez = etat.getString("Habitant"), nom = etat.getString("Nom");
        bandeau(g, 0, chez.isEmpty() ? "CHEZ MOI" : "CHEZ " + chez.toUpperCase(java.util.Locale.ROOT), "N° " + etat.getInt("Bien"));
        centered(g, nom.isEmpty() ? "Logement sans nom" : nom, TEXTE, 1.7F, PW / 2F, 40, CW, INK);
        boolean mesure = etat.getBoolean("Mesure");
        String depart = etat.getString("Depart");
        if (!depart.isEmpty()) centered(g, "Avis d'expulsion : départ le " + depart + " au plus tard.", PETIT, 0.68F, PW / 2F, 50, CW, ROUILLE);
        else centered(g, mesure ? "Protégé : personne d'autre n'y touche sans ton accord." : "Pas encore protégé : l'agent doit le mesurer à nouveau.",
                PETIT, 0.68F, PW / 2F, 50, CW, mesure ? VERT : ROUILLE);

        text(g, "TOUT LE MONDE PEUT", TITRE, 0.9F, M, 67, ROUILLE);
        int tous = etat.getInt("Tous");
        for (int i = 0; i < DROITS.length; i++) {
            int y = 73 + i * 14, d = DROITS[i];
            Runnable r = () -> envoyer(Logement.TOUS, "", tous ^ d);
            coche(g, M + 1, y, (tous & d) != 0, null, r);
            text(g, NOMS[i], TEXTE, 1.15F, M + 16, y + 8F, INK);
            zone(M + 13, y - 1, CW - 13, 12, r);
        }

        if (chez.isEmpty()) button(g, M + CW - 74, 191, 74, 10, part ? "Oui, je pars" : "Quitter le logement", part ? ROUILLE : 0, true, this::quitter);

        text(g, "AJOUTER QUELQU'UN", TITRE, 0.9F, M, 143, ROUILLE);
        field(g, pseudo, TEXTE, 1.1F, INK, M, 148, 112, 12, 7, "Son pseudo…");
        button(g, M + 116, 148, CW - 116, 12, "Ajouter", ROUILLE, !pseudo.value().isBlank(), () -> ajouter(pseudo.value()));
        if (!message.isEmpty()) centered(g, message, PETIT, 0.7F, PW / 2F, 169, CW, ROUILLE);
        else {
            // Joueurs connectés qui correspondent à ce qu'il écrit.
            String q = plain(pseudo.value()).strip();
            float x = M;
            int y = 165;
            for (String s : connectes) {
                if (!plain(s).contains(q)) continue;
                float w = width(s, PETIT, 0.75F) + 10;
                if (x + w > M + CW) {
                    x = M;
                    y += 13;
                }
                if (y > 178) break;
                button(g, x, y, w, 11, s, 0, true, () -> ajouter(s));
                x += Math.round(w) + 3;
            }
        }
    }

    /** L'habitant rend son logement : il faut cliquer deux fois. */
    private void quitter() {
        if (!part) {
            part = true;
            message = "Tu n'y auras plus accès. Clique encore pour partir.";
            return;
        }
        envoyer(Logement.QUITTER, "", 0);
        onClose();
    }

    private void droite(GuiGraphics g) {
        int x0 = PW + M, n = invites.size();
        bandeau(g, PW, "ILS ONT UN ACCÈS", n == 0 ? "" : String.valueOf(n));
        haut = Math.clamp(haut, 0, Math.max(0, n - LIGNES));
        if (n == 0) {
            centered(g, "Personne pour l'instant.", TEXTE, 1.3F, PW + PW / 2F, 84, CW, FAINT);
            centered(g, "Ajoute tes proches : tu choisis ce qu'ils", TEXTE, 1.1F, PW + PW / 2F, 98, CW, FAINT);
            centered(g, "peuvent faire, un par un.", TEXTE, 1.1F, PW + PW / 2F, 107, CW, FAINT);
            return;
        }
        for (int i = 0; i < 4; i++) centered(g, COURTS[i], PETIT, 0.6F, x0 + 72 + i * 22, 33, 21, FAINT);
        for (int r = 0; r < LIGNES && haut + r < n; r++) {
            Invite v = invites.get(haut + r);
            int y = 37 + r * 23;
            String id = v.id().toString();
            image(g, tex("ligne_" + (haut + r) % 3), x0, y, CW, 21, 0);
            float s = Math.clamp(54 / Math.max(1, width(v.nom(), TEXTE, 1F)), 0.75F, 1.2F);
            text(g, fit(v.nom(), TEXTE, s, 55), TEXTE, s, x0 + 5, y + 13.5F, INK);
            for (int i = 0; i < 4; i++) {
                int d = DROITS[i];
                coche(g, x0 + 67 + i * 22, y + 5, (v.droits() & d) != 0, NOMS[i], () -> envoyer(Logement.REGLER, id, v.droits() ^ d));
            }
            boolean over = in(x0 + CW - 11, y + 4, 10, 12);
            icon(g, I_REMOVE, x0 + CW - 6, y + 10, over ? 0xFFB5402A : ROUILLE);
            if (over) tip = "Retirer son accès";
            zone(x0 + CW - 11, y + 4, 10, 12, () -> envoyer(Logement.RETIRER, id, 0));
        }
        if (n > LIGNES) {
            int bar = Math.max(12, 161 * LIGNES / n), top = 37 + (161 - bar) * haut / (n - LIGNES);
            g.fill(x0 + CW + 2, 37, x0 + CW + 4, 198, 0x33604E38);
            g.fill(x0 + CW + 2, top, x0 + CW + 4, top + bar, accent);
        }
    }

    // ---------------------------------------------------------------- souris et clavier

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        mx = (float) ((x - bx) / k);
        my = (float) ((y - by) / k);
        focus = null;
        for (int i = zones.size() - 1; i >= 0; i--) {
            Zone z = zones.get(i);
            if (!in(z.x(), z.y(), z.w(), z.h())) continue;
            z.action().run();
            return true;
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (dy != 0) haut += dy > 0 ? -1 : 1;
        return true;
    }

    @Override
    public boolean charTyped(char c, int mods) {
        message = "";
        return focus != null && focus.typed(c);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_ESCAPE) return super.keyPressed(key, scan, mods);
        if (focus != null) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) ajouter(pseudo.value());
            else focus.key(key);
            return true;
        }
        if (minecraft.options.keyInventory.matches(key, scan)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }
}
