package fr.pandoramc.guide.client;

import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.lwjgl.glfw.GLFW;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.catalogue.client.LivreScreen;
import fr.pandoramc.guide.Guides;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Un livre tutoriel ouvert : première page et sommaire, puis les chapitres. Les pages se remplissent toutes seules à partir du
 * fichier {@code guides/<nom>.json} ; voir {@link #element} pour ce qu'on peut y mettre.
 */
public class GuideScreen extends LivreScreen {
    private static final int PW = 160, PH = 224, M = 12, CW = PW - 2 * M, HAUT = 29, BAS = 205;
    private static final int VERT = 0xFF3F7A3A, ORANGE = 0xFFB5701C, ROUGE = 0xFF8A3420;
    private static final float CORPS = 0.72F;
    private static final int LIGNE = 8;
    private static final long TURN_MS = 280;
    private static final ResourceLocation T_LEFT = tex("catalogue/page_g"), T_RIGHT = tex("catalogue/page_d"), T_COVER = tex("catalogue/couverture"),
            T_HEAD = tex("catalogue/bandeau"), T_CASE = tex("catalogue/case"), T_PHOTO = tex("catalogue/photo_0"), T_TAPE = tex("catalogue/ruban_0"),
            T_PLAQUE = tex("guide/plaque"), T_CARTON = tex("guide/carton"), T_FEUILLE = tex("guide/feuille"), T_NOTE = tex("guide/note"),
            T_ADMIN = tex("guide/note_admin"), T_RUBAN = tex("guide/ruban");
    private static final String[] OUI = {".....##", "....##.", "#..##..", "####...", ".##...."}, MOYEN = {".......", ".##..##", "##.##..", "......."},
            NON = {"##.##", ".###.", "..#..", ".###.", "##.##"}, FLECHE = {"..#..", "..##.", "#####", "..##.", "..#.."}, PLUS = {"..#..", "..#..", "#####", "..#..", "..#.."};

    /** Dessin fait par le code ({@code {"dessin": "nom"}}) : sa hauteur et comment le tracer. */
    public interface Dessin {
        void dessine(GuideScreen s, GuiGraphics g, int x, int y, int w);
    }

    private record Fait(int hauteur, Dessin dessin) {}

    private static final Map<String, Fait> DESSINS = new HashMap<>();
    /** Dernière double page lue de chaque livre. */
    private static final Map<String, Integer> SIGNETS = new HashMap<>();

    public static void dessin(String nom, int hauteur, Dessin d) {
        DESSINS.put(nom, new Fait(hauteur, d));
    }

    /** Un morceau de page. {@code colle} : ne pas le séparer du suivant. */
    private record Bloc(int h, boolean colle, Trace trace) {}

    private interface Trace {
        void trace(GuiGraphics g, int x, int y);
    }

    private record Page(String chapitre, List<Bloc> blocs) {}

    private record Chapitre(String titre, ItemStack icone, int page) {}

    private record Bout(String texte, int couleur) {}

    private final String nom;
    private JsonObject livre = new JsonObject();
    private final List<Page> pages = new ArrayList<>();
    private final List<Chapitre> chapitres = new ArrayList<>();
    private int spread, turnDir;
    private long turnAt;

    private static ResourceLocation tex(String name) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/gui/" + name + ".png");
    }

    public GuideScreen(String nom) {
        super(Component.literal("Guide"), 0xFF4C4C32, ROUGE);
        this.nom = nom;
        try (Reader r = Minecraft.getInstance().getResourceManager().openAsReader(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "guides/" + nom + ".json"))) {
            livre = JsonParser.parseReader(r).getAsJsonObject();
        } catch (Exception e) {
            PandoraMC.LOGGER.error("PandoraMC : guide « {} » illisible", nom, e);
        }
    }

    private Screen retour;

    /** Revient à ce menu quand on ferme le livre. */
    public GuideScreen depuis(Screen menu) {
        retour = menu;
        return this;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(retour);
    }

    @Override
    protected void init() {
        k = Math.min(2.5F, Math.min((height - 6) / (PH + 20F), (width - 8) / (2F * PW + 20)));
        bx = Math.round(width / 2F - PW * k);
        by = Math.round(height / 2F - PH * k / 2);
        composer();
        spread = Math.min(SIGNETS.getOrDefault(nom, 0), dernier());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int dernier() {
        return (pages.size() + 1) / 2;
    }

    // ---------------------------------------------------------------- mise en page

    private void composer() {
        pages.clear();
        chapitres.clear();
        if (!livre.has("chapitres")) return;
        for (JsonElement c : livre.getAsJsonArray("chapitres")) {
            JsonObject o = c.getAsJsonObject();
            if (!montre(o)) continue;
            String titre = o.get("titre").getAsString();
            chapitres.add(new Chapitre(titre, pile(o.get("icone").getAsString()), pages.size()));
            List<Bloc> blocs = new ArrayList<>();
            for (JsonElement e : o.getAsJsonArray("pages")) element(blocs, e);
            repartir(titre, blocs);
        }
    }

    /** Remplit les pages dans l'ordre ; ce qui est collé reste ensemble. Un bloc de hauteur négative force une nouvelle page. */
    private void repartir(String titre, List<Bloc> blocs) {
        List<Bloc> page = new ArrayList<>();
        int y = 0;
        for (int i = 0; i < blocs.size(); ) {
            int j = i, h = 0;
            do h += Math.max(0, blocs.get(j).h); while (blocs.get(j++).colle && j < blocs.size() && h + Math.max(0, blocs.get(j).h) <= BAS - HAUT);
            boolean saut = blocs.get(i).h < 0;
            if ((saut || y + h > BAS - HAUT) && !page.isEmpty()) {
                pages.add(new Page(titre, page));
                page = new ArrayList<>();
                y = 0;
            }
            for (; i < j; i++) if (blocs.get(i).h >= 0 && !(page.isEmpty() && blocs.get(i).trace == null)) {
                page.add(blocs.get(i));
                y += blocs.get(i).h;
            }
        }
        if (!page.isEmpty()) pages.add(new Page(titre, page));
    }

    private static boolean montre(JsonObject o) {
        return (!o.has("si") || Guides.vrai(o.get("si").getAsString())) && (!o.has("sauf") || !Guides.vrai(o.get("sauf").getAsString()));
    }

    private static ItemStack pile(String id) {
        if (id.startsWith("@")) {
            List<String> l = Guides.objets(id.substring(1));
            return l.isEmpty() ? ItemStack.EMPTY : pile(l.get(0));
        }
        ResourceLocation rl = ResourceLocation.tryParse(id.contains(":") ? id : PandoraMC.MODID + ":" + id);
        return rl == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(rl));
    }

    /**
     * Un élément de chapitre :
     * <ul><li>{@code "texte"} : un paragraphe ({@code *mot important*}, {@code {réglage du serveur}}) ;
     * <li>{@code {"sous": "Titre"}}, {@code {"etapes": [...]}}, {@code {"points": [...]}} ;
     * <li>{@code {"chaine": "a + b > c"}} : des objets avec des flèches ({@code @nom} : un objet réglable, voir {@link Guides#objets}) ;
     * <li>{@code {"fiche": "objet", "titre": "...", "texte": "..."}} : photo d'un objet et explication ;
     * <li>{@code {"arbre": "Départ", "branches": [["oui|moyen|non", "Titre", "Explication"], ...]}} ;
     * <li>{@code {"note": "..."}} ou {@code {"admin": "..."}} : un papier scotché ;
     * <li>{@code {"liste": "nom"}} et {@code {"dessin": "nom"}} : fournis par le code (voir {@link Guides}) ;
     * <li>{@code {"page": true}} : page suivante.</ul>
     * Tous acceptent {@code "si"} et {@code "sauf"}.
     */
    private void element(List<Bloc> out, JsonElement e) {
        if (e.isJsonPrimitive()) {
            paragraphe(out, e.getAsString());
            return;
        }
        JsonObject o = e.getAsJsonObject();
        if (!montre(o)) return;
        if (o.has("texte") && !o.has("fiche")) paragraphe(out, o.get("texte").getAsString());
        else if (o.has("sous")) {
            String t = titre(o.get("sous").getAsString());
            vide(out, 2);
            out.add(new Bloc(12, true, (g, x, y) -> {
                String s = fit(t, TITRE, 0.95F, CW);
                text(g, s, TITRE, 0.95F, x, y + 7.5F, ROUGE);
                g.fill(x, y + 10, x + Math.round(width(s, TITRE, 0.95F)), y + 11, 0x558A3420);
            }));
        } else if (o.has("etapes")) {
            int n = 1;
            for (JsonElement s : o.getAsJsonArray("etapes")) {
                String numero = String.valueOf(n++);
                puce(out, s.getAsString(), 11, (g, x, y) -> centered(g, numero, TITRE, 0.95F, x + 4, y + 6.6F, 10, ROUGE));
            }
            vide(out, 2);
        } else if (o.has("points")) {
            for (JsonElement s : o.getAsJsonArray("points")) puce(out, s.getAsString(), 7, (g, x, y) -> g.fill(x + 1, y + 3, x + 3, y + 5, ROUGE));
            vide(out, 2);
        } else if (o.has("chaine")) chaine(out, o.get("chaine").getAsString());
        else if (o.has("fiche")) fiche(out, o);
        else if (o.has("arbre")) arbre(out, o);
        else if (o.has("note")) note(out, o.get("note").getAsString(), false);
        else if (o.has("admin")) note(out, o.get("admin").getAsString(), true);
        else if (o.has("liste")) for (Guides.Ligne l : Guides.liste(o.get("liste").getAsString())) ligne(out, l);
        else if (o.has("dessin")) {
            Fait f = DESSINS.get(o.get("dessin").getAsString());
            if (f != null) out.add(new Bloc(f.hauteur, false, (g, x, y) -> f.dessin.dessine(this, g, x, y, CW)));
        } else if (o.has("page")) out.add(new Bloc(-1, false, null));
    }

    private static void vide(List<Bloc> out, int h) {
        out.add(new Bloc(h, false, null));
    }

    private void paragraphe(List<Bloc> out, String t) {
        List<List<Bout>> l = lignes(t, CW, PETIT, CORPS);
        for (int i = 0; i < l.size(); i++) {
            List<Bout> ligne = l.get(i);
            out.add(new Bloc(LIGNE, i < l.size() - 1, (g, x, y) -> ecrire(g, ligne, PETIT, CORPS, x, y + 6)));
        }
        vide(out, 3);
    }

    /** Un texte en retrait, avec sa puce ou son numéro devant. */
    private void puce(List<Bloc> out, String t, int retrait, Trace puce) {
        List<List<Bout>> l = lignes(t, CW - retrait, PETIT, CORPS);
        for (int i = 0; i < l.size(); i++) {
            List<Bout> ligne = l.get(i);
            boolean premier = i == 0;
            out.add(new Bloc(LIGNE + (i == l.size() - 1 ? 1 : 0), i < l.size() - 1, (g, x, y) -> {
                if (premier) puce.trace(g, x, y);
                ecrire(g, ligne, PETIT, CORPS, x + retrait, y + 6);
            }));
        }
    }

    private void chaine(List<Bloc> out, String t) {
        t = java.util.regex.Pattern.compile("@\\+(\\S+)").matcher(t).replaceAll(m -> String.join(" + ", Guides.objets(m.group(1))));
        if (t.isBlank()) return;
        String[] mots = t.strip().split("\\s+");
        out.add(new Bloc(24, false, (g, x, y) -> {
            int large = 0;
            for (String m : mots) large += signe(m) ? 11 : 18;
            float cx = x + (CW - large) / 2F;
            for (String m : mots) {
                if (signe(m)) {
                    icon(g, m.equals("+") ? PLUS : FLECHE, cx + 5.5F, y + 10, FAINT);
                    cx += 11;
                } else {
                    objet(g, pile(m), Math.round(cx), y + 1);
                    cx += 18;
                }
            }
        }));
    }

    private static boolean signe(String m) {
        return m.equals("+") || m.equals(">");
    }

    /** Un objet dans sa case de tôle ; son nom s'affiche au passage de la souris. */
    private void objet(GuiGraphics g, ItemStack s, int x, int y) {
        image(g, T_CASE, x, y, 18, 18, 0);
        item(g, s, x + 1, y + 1, 16);
        if (in(x, y, 18, 18)) hovered = s;
    }

    private void fiche(List<Bloc> out, JsonObject o) {
        ItemStack s = pile(o.get("fiche").getAsString());
        String titre = o.has("titre") ? o.get("titre").getAsString() : "";
        List<List<Bout>> l = lignes(o.get("texte").getAsString(), CW - 52, PETIT, CORPS);
        int haut = titre.isEmpty() ? 2 : 12;
        out.add(new Bloc(Math.max(52, haut + l.size() * LIGNE + 4), false, (g, x, y) -> {
            image(g, T_PHOTO, x, y + 1, 46, 46, -1.5F);
            item(g, s, x + 7, y + 8, 32);
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            image(g, T_TAPE, x + 11, y - 2, 24, 8, -3);
            g.pose().popPose();
            if (in(x, y, 46, 46)) hovered = s;
            text(g, fit(titre, TITRE, 0.9F, CW - 52), TITRE, 0.9F, x + 52, y + 8, ROUGE);
            for (int i = 0; i < l.size(); i++) ecrire(g, l.get(i), PETIT, CORPS, x + 52, y + haut + i * LIGNE + 6);
        }));
    }

    /** Un départ, puis une branche par résultat possible. */
    private void arbre(List<Bloc> out, JsonObject o) {
        String depart = titre(o.get("arbre").getAsString());
        out.add(new Bloc(15, true, (g, x, y) -> {
            int w = Math.round(width(depart, PETIT, CORPS)) + 10;
            g.fill(x, y + 1, x + w, y + 12, 0x33604E38);
            g.renderOutline(x, y + 1, w, 11, FAINT);
            text(g, depart, PETIT, CORPS, x + 5, y + 8.8F, INK);
            g.fill(x + 5, y + 12, x + 6, y + 15, FAINT);
        }));
        JsonArray branches = o.getAsJsonArray("branches");
        for (int b = 0; b < branches.size(); b++) {
            JsonArray a = branches.get(b).getAsJsonArray();
            String sorte = a.get(0).getAsString(), titre = titre(a.get(1).getAsString());
            int c = sorte.equals("oui") ? VERT : sorte.equals("moyen") ? ORANGE : ROUGE;
            String[] ic = sorte.equals("oui") ? OUI : sorte.equals("moyen") ? MOYEN : NON;
            boolean fin = b == branches.size() - 1;
            List<List<Bout>> l = lignes(a.get(2).getAsString(), CW - 23, PETIT, CORPS);
            out.add(new Bloc(10, true, (g, x, y) -> {
                g.fill(x + 5, y, x + 6, y + (fin ? 6 : 10), FAINT);
                g.fill(x + 5, y + 5, x + 11, y + 6, FAINT);
                g.fill(x + 11, y + 1, x + 20, y + 10, c);
                icon(g, ic, x + 15.5F, y + 5.5F, PALE);
                text(g, fit(titre, TITRE, 0.85F, CW - 23), TITRE, 0.85F, x + 23, y + 8.2F, c);
            }));
            for (int i = 0; i < l.size(); i++) {
                List<Bout> ligne = l.get(i);
                boolean bout = i == l.size() - 1;
                int h = LIGNE + (bout ? 2 : 0);
                out.add(new Bloc(h, !(bout && fin), (g, x, y) -> {   // un arbre ne se coupe pas
                    if (!fin) g.fill(x + 5, y, x + 6, y + h, FAINT);
                    ecrire(g, ligne, PETIT, CORPS, x + 23, y + 6);
                }));
            }
        }
        vide(out, 3);
    }

    private void note(List<Bloc> out, String t, boolean admin) {
        List<List<Bout>> l = lignes(t, CW - 12, TEXTE, 1F);
        int haut = admin ? 15 : 8, h = haut + l.size() * LIGNE + 5;
        out.add(new Bloc(h + 5, false, (g, x, y) -> {
            image(g, admin ? T_ADMIN : T_NOTE, x - 2, y + 2, 140, h, 0);
            image(g, T_RUBAN, x + 55, y - 1, 26, 7, 2);
            if (admin) text(g, "POUR LES ADMINS", TITRE, 0.8F, x + 6, y + 13, ROUGE);
            for (int i = 0; i < l.size(); i++) ecrire(g, l.get(i), TEXTE, 1F, x + 6, y + haut + i * LIGNE + 7);
        }));
    }

    private void ligne(List<Bloc> out, Guides.Ligne li) {
        List<ItemStack> piles = li.items().stream().limit(2).map(GuideScreen::pile).toList();
        int retrait = piles.isEmpty() ? 9 : 22 + (piles.size() - 1) * 19;
        List<List<Bout>> l = lignes(li.texte(), CW - retrait, PETIT, CORPS);
        out.add(new Bloc(Math.max(piles.isEmpty() ? 0 : 20, 11 + l.size() * LIGNE + 1), false, (g, x, y) -> {
            for (int i = 0; i < piles.size(); i++) objet(g, piles.get(i), x + i * 19, y);
            g.fill(x + retrait - (piles.isEmpty() ? 9 : 0), y + 2, x + retrait - (piles.isEmpty() ? 9 : 0) + 6, y + 8, 0xFF000000 | li.couleur());
            text(g, li.titre(), TITRE, 0.85F, x + (piles.isEmpty() ? 9 : retrait + 9), y + 8, INK);
            for (int i = 0; i < l.size(); i++) ecrire(g, l.get(i), PETIT, CORPS, x + retrait, y + 10 + i * LIGNE + 6);
        }));
    }

    // ---------------------------------------------------------------- texte

    /** Un titre : ses {@code {valeurs}} remplacées, sans couleur. */
    private static String titre(String t) {
        return java.util.regex.Pattern.compile("\\{([^}]+)\\}").matcher(t).replaceAll(m -> {
            String v = Guides.valeur(m.group(1));
            return java.util.regex.Matcher.quoteReplacement(v == null ? "?" : v);
        });
    }

    /** Coupe un texte en lignes. {@code *…*} : important ; {@code {…}} : valeur réglée sur ce serveur, au stylo bleu. */
    private List<List<Bout>> lignes(String t, float large, ResourceLocation police, float taille) {
        t = t.replaceAll(" (?=[:;?!»%])|(?<=«) |(?<=\\b[Nn]ote) (?=\\d)", "~");
        List<List<Bout>> out = new ArrayList<>();
        List<Bout> ligne = new ArrayList<>(), mot = new ArrayList<>();
        StringBuilder b = new StringBuilder();
        float espace = width("a a", police, taille) - width("aa", police, taille), w = 0;
        boolean fort = false;
        for (int i = 0; i <= t.length(); i++) {
            char c = i < t.length() ? t.charAt(i) : ' ';
            if (c != ' ' && c != '*' && c != '{') {
                b.append(c == '~' ? ' ' : c);   // ~ : espace qui ne se coupe pas
                continue;
            }
            if (!b.isEmpty()) mot.add(new Bout(b.toString(), fort ? ROUGE : INK));
            b.setLength(0);
            if (c == '*') fort = !fort;
            else if (c == '{') {
                int f = t.indexOf('}', i);
                String cle = t.substring(i + 1, f), v = Guides.valeur(cle);
                if (v == null) PandoraMC.LOGGER.warn("PandoraMC : guide « {} », valeur inconnue « {} »", nom, cle);
                mot.add(new Bout(v == null ? "?" : v, PENCIL));
                i = f;
            } else if (!mot.isEmpty()) {
                float mw = 0;
                for (Bout x : mot) mw += width(x.texte, police, taille);
                if (!ligne.isEmpty() && w + espace + mw > large) {
                    out.add(ligne);
                    ligne = new ArrayList<>();
                    w = 0;
                }
                if (!ligne.isEmpty()) {
                    ligne.add(new Bout(" ", INK));
                    w += espace;
                }
                ligne.addAll(mot);
                w += mw;
                mot.clear();
            }
        }
        if (!ligne.isEmpty()) out.add(ligne);
        return out;
    }

    private void ecrire(GuiGraphics g, List<Bout> ligne, ResourceLocation police, float taille, float x, float base) {
        float espace = width("a a", police, taille) - width("aa", police, taille);
        for (Bout b : ligne) {
            if (b.texte.equals(" ")) x += espace;
            else {
                text(g, b.texte, police, taille, x, base, b.couleur);
                x += width(b.texte, police, taille);
            }
        }
    }

    /** Petit texte centré, pour les dessins faits par le code. */
    public void legende(GuiGraphics g, String s, float cx, float base, float large, int couleur) {
        centered(g, s, PETIT, 0.62F, cx, base, large, couleur);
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
        hovered = ItemStack.EMPTY;
        tip = null;
        mx = (mouseX - bx) / k;
        my = (mouseY - by) / k;
        g.pose().pushPose();
        g.pose().translate(bx, by, 0);
        g.pose().scale(k, k, 1);
        image(g, T_COVER, -10, -10, 2 * PW + 20, PH + 20, 0);
        image(g, T_LEFT, 0, 0, PW, PH, 0);
        image(g, T_RIGHT, PW, 0, PW, PH, 0);
        if (spread == 0) {
            garde(g);
            sommaire(g);
        } else for (int c = 0; c < 2; c++) page(g, (spread - 1) * 2 + c, c * PW);
        turning(g);
        if (spread > 0) {
            fleche(g, M, I_LEFT, () -> tourner(spread - 1));
            zone(-7, 24, 17, PH - 24, () -> tourner(spread - 1));
            button(g, M + 15, 209, 42, 11, "Sommaire", 0, true, () -> tourner(0));
        }
        if (spread < dernier()) {
            fleche(g, 2 * PW - M - 11, I_RIGHT, () -> tourner(spread + 1));
            zone(2 * PW - 10, 24, 17, PH - 24, () -> tourner(spread + 1));
        }
        g.pose().popPose();
        if (!hovered.isEmpty()) g.renderTooltip(font, hovered, mouseX, mouseY);
    }

    private void garde(GuiGraphics g) {
        image(g, T_PLAQUE, 10, 11, 140, 35, 0);
        centered(g, texte("titre").toUpperCase(java.util.Locale.ROOT), TITRE, 2F, PW / 2F, 34.5F, 122, PALE);
        centered(g, texte("sous_titre"), TEXTE, 1.5F, PW / 2F, 61, CW, INK);
        centered(g, texte("public"), PETIT, 0.7F, PW / 2F, 71, CW, FAINT);
        image(g, T_CARTON, 13, 78, 134, 47, 0);
        image(g, T_RUBAN, 20, 75, 26, 7, 8);
        image(g, T_RUBAN, 114, 76, 26, 7, -10);
        if (livre.has("vitrine")) {
            JsonArray v = livre.getAsJsonArray("vitrine");
            for (int i = 0; i < v.size(); i++) {
                float cote = 27, x = 80 + (i - (v.size() - 1) / 2F) * (120F / v.size()) - cote / 2;
                ItemStack s = pile(v.get(i).getAsString());
                item(g, s, x, 88, cote);
                if (in(x, 88, cote, cote)) hovered = s;
            }
        }
        image(g, T_FEUILLE, 15, 127, 130, 75, 0);
        image(g, T_RUBAN, 67, 124, 26, 7, 1);
        List<List<Bout>> l = lignes(texte("accueil"), 114, TEXTE, 1.05F);
        for (int i = 0; i < l.size(); i++) ecrire(g, l.get(i), TEXTE, 1.05F, 23, 141 + i * 8.6F);
    }

    private String texte(String cle) {
        return livre.has(cle) ? livre.get(cle).getAsString() : "";
    }

    private void sommaire(GuiGraphics g) {
        image(g, T_HEAD, PW + 10, 7, 140, 15, 0);
        text(g, "SOMMAIRE", TITRE, 0.95F, PW + M + 3, 17.8F, PALE);
        int n = chapitres.size(), x = PW + M;
        float pas = Math.min(14, 176F / Math.max(1, n));
        for (int i = 0; i < n; i++) {
            Chapitre c = chapitres.get(i);
            float y = 28 + i * pas;
            if (in(x, y, CW, pas)) g.fill(x, Math.round(y), x + CW, Math.round(y + pas), 0x55D9A441);
            item(g, c.icone, x + 1, y + (pas - 10) / 2, 10);
            String num = String.valueOf(c.page + 3);
            float nw = width(num, TITRE, 0.75F), base = y + pas / 2 + 2.8F;
            String s = fit(c.titre, TEXTE, 1.15F, CW - 16 - nw - 6);
            text(g, s, TEXTE, 1.15F, x + 14, base, INK);
            for (float d = x + CW - nw - 4; d > x + 17 + width(s, TEXTE, 1.15F); d -= 3) {
                g.pose().pushPose();
                g.pose().translate(d, base - 0.6F, 0);
                g.pose().scale(0.6F, 0.6F, 1);
                g.fill(0, 0, 1, 1, 0x90604E38);
                g.pose().popPose();
            }
            text(g, num, TITRE, 0.75F, x + CW - nw - 1, base, ROUGE);
            zone(x, y, CW, pas, () -> tourner(1 + c.page / 2));
        }
        folio(g, 2, PW);
    }

    private void page(GuiGraphics g, int i, int x0) {
        if (i >= pages.size()) return;
        Page p = pages.get(i);
        image(g, T_HEAD, x0 + 10, 7, 140, 15, 0);
        text(g, fit(p.chapitre.toUpperCase(java.util.Locale.ROOT), TITRE, 0.95F, CW - 6), TITRE, 0.95F, x0 + M + 3, 17.8F, PALE);
        int y = HAUT;
        for (Bloc b : p.blocs) {
            if (b.trace != null) b.trace.trace(g, x0 + M, y);
            y += b.h;
        }
        folio(g, i + 3, x0);
    }

    private void folio(GuiGraphics g, int n, int x0) {
        centered(g, String.valueOf(n), TITRE, 0.75F, x0 + PW / 2F, 217, 30, FAINT);
    }

    private void fleche(GuiGraphics g, int x, String[] ic, Runnable action) {
        boolean over = in(x, 209, 11, 11);
        button(g, x, 209, 11, 11, "", ROUGE, true, action);
        icon(g, ic, x + 5.5F, 214.5F, over ? 0xFFFFFFFF : PALE);
    }

    private void turning(GuiGraphics g) {
        float t = (Util.getMillis() - turnAt) / (float) TURN_MS;
        if (turnDir == 0 || t >= 1) return;
        boolean right = (turnDir > 0) == (t < 0.5F);
        int w = Math.round(PW * Math.abs(1 - 2 * t)), x = right ? PW : PW - w;
        if (w < 1) return;
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        image(g, right ? T_RIGHT : T_LEFT, x, 0, w, PH, 0);
        g.fill(x, 3, x + w, PH - 3, (int) (0x50 * (1 - Math.abs(1 - 2 * t))) << 24);
        g.pose().popPose();
    }

    private void tourner(int vers) {
        vers = Math.clamp(vers, 0, dernier());
        if (vers == spread) return;
        turnDir = vers > spread ? 1 : -1;
        turnAt = Util.getMillis();
        spread = vers;
        SIGNETS.put(nom, spread);
        pageSound();
    }

    // ---------------------------------------------------------------- souris et clavier

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button == 0) for (int i = zones.size() - 1; i >= 0; i--) {
            Zone z = zones.get(i);
            if (!in(z.x(), z.y(), z.w(), z.h())) continue;
            z.action().run();
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        tourner(spread + (dy < 0 ? 1 : -1));
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_RIGHT || key == GLFW.GLFW_KEY_PAGE_DOWN) tourner(spread + 1);
        else if (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_PAGE_UP) tourner(spread - 1);
        else if (key == GLFW.GLFW_KEY_HOME) tourner(0);
        else if (minecraft.options.keyInventory.matches(key, scan)) onClose();
        else return super.keyPressed(key, scan, modifiers);
        return true;
    }
}
