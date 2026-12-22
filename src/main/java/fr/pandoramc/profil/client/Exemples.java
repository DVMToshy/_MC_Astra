package fr.pandoramc.profil.client;

import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import fr.pandoramc.PandoraMC;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Contenu des écrans Compétences et Quêtes, lu dans assets/pandoramc/profil/*.json.
 * Ce sont des exemples pour montrer les écrans : rien n'est gardé ni envoyé au serveur.
 */
final class Exemples {
    /** Une compétence. {@code x}, {@code y} : place du rond par rapport au joueur, au centre de la carte. */
    static final class Competence {
        Branche branche;
        String nom, effet, icone;
        int cout;
        float x, y;
        /** Compétence à avoir avant celle-ci (null = part du joueur). */
        Competence apres;
        boolean acquise;
        /** Sur la colonne verticale au-dessus ou au-dessous du joueur : le nom s'écrit sur le côté. */
        boolean colonne;

        boolean ouverte() {
            return !acquise && (apres == null || apres.acquise);
        }
    }

    static final class Branche {
        String nom;
        int couleur, sx, sy;
        final List<Competence> competences = new ArrayList<>();

        int acquises() {
            int n = 0;
            for (Competence c : competences) if (c.acquise) n++;
            return n;
        }
    }

    record Etape(String nom, int fait, int total) {
        boolean finie() {
            return fait >= total;
        }
    }

    record Recompense(ItemStack objet, String nom, int nombre) {}

    record Quete(String titre, int couleur, String qui, String role, String lieu, String tete, String texte, boolean nouvelle,
            boolean terminee, List<Etape> etapes, List<Recompense> recompenses) {
        int finies() {
            int n = 0;
            for (Etape e : etapes) if (e.finie()) n++;
            return n;
        }
    }

    /** Écart entre deux compétences sur la carte. */
    static final float PAS_X = 150, PAS_Y = 130;

    static final List<Branche> BRANCHES = new ArrayList<>();
    static final List<Quete> EN_COURS = new ArrayList<>();
    static final List<Quete> TERMINEES = new ArrayList<>();
    static int points;
    static String suivie = "";

    private Exemples() {}

    /** Relit les fichiers (à chaque ouverture du profil : F3 + T suffit donc pour voir un changement). */
    static void charger() {
        BRANCHES.clear();
        EN_COURS.clear();
        TERMINEES.clear();
        points = 0;
        suivie = "";
        try {
            competences(lire("competences"));
            quetes(lire("quetes"));
        } catch (Exception e) {
            PandoraMC.LOGGER.error("PandoraMC : profil illisible", e);
        }
    }

    private static JsonObject lire(String nom) throws Exception {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "profil/" + nom + ".json");
        try (Reader r = Minecraft.getInstance().getResourceManager().openAsReader(id)) {
            return new Gson().fromJson(r, JsonObject.class);
        }
    }

    private static int couleur(JsonObject o) {
        return 0xFF000000 | Integer.parseInt(o.get("couleur").getAsString().substring(1), 16);
    }

    private static void competences(JsonObject racine) {
        Set<String> acquises = new HashSet<>();
        if (racine.has("exemple")) {
            JsonObject ex = racine.getAsJsonObject("exemple");
            points = ex.get("points").getAsInt();
            for (JsonElement e : ex.getAsJsonArray("acquises")) acquises.add(e.getAsString());
        }
        for (JsonElement be : racine.getAsJsonArray("branches")) {
            JsonObject bo = be.getAsJsonObject();
            Branche b = new Branche();
            b.nom = bo.get("nom").getAsString();
            b.couleur = couleur(bo);
            b.sx = bo.get("sx").getAsInt();
            b.sy = bo.get("sy").getAsInt();
            Map<String, Competence> parNom = new HashMap<>();
            for (JsonElement ce : bo.getAsJsonArray("competences")) {
                JsonObject o = ce.getAsJsonObject();
                Competence c = new Competence();
                c.branche = b;
                c.nom = o.get("nom").getAsString();
                c.effet = o.get("effet").getAsString();
                c.icone = o.get("icone").getAsString();
                c.cout = o.get("cout").getAsInt();
                float col = o.get("colonne").getAsFloat();
                c.colonne = b.sy != 0 && col < 1.5F;
                c.x = b.sx * col * PAS_X;
                c.y = (b.sy == 0 ? 1 : b.sy) * o.get("rangee").getAsFloat() * PAS_Y;
                c.apres = o.has("apres") ? parNom.get(o.get("apres").getAsString()) : null;
                c.acquise = acquises.contains(c.nom);
                parNom.put(c.nom, c);
                b.competences.add(c);
            }
            BRANCHES.add(b);
        }
    }

    private static void quetes(JsonObject racine) {
        suivie = racine.get("suivie").getAsString();
        for (JsonElement e : racine.getAsJsonArray("en_cours")) EN_COURS.add(quete(e.getAsJsonObject(), false));
        for (JsonElement e : racine.getAsJsonArray("terminees")) TERMINEES.add(quete(e.getAsJsonObject(), true));
    }

    private static Quete quete(JsonObject o, boolean terminee) {
        List<Etape> etapes = new ArrayList<>();
        for (JsonElement e : o.getAsJsonArray("etapes")) {
            JsonObject s = e.getAsJsonObject();
            etapes.add(new Etape(s.get("nom").getAsString(), s.get("fait").getAsInt(), s.get("total").getAsInt()));
        }
        List<Recompense> recompenses = new ArrayList<>();
        JsonArray rs = o.getAsJsonArray("recompenses");
        for (JsonElement e : rs) {
            JsonObject r = e.getAsJsonObject();
            ItemStack objet = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(r.get("objet").getAsString()))
                    .map(ItemStack::new).orElse(ItemStack.EMPTY);
            recompenses.add(new Recompense(objet, r.get("nom").getAsString(), r.get("nombre").getAsInt()));
        }
        return new Quete(o.get("titre").getAsString(), couleur(o), o.get("qui").getAsString(), o.get("role").getAsString(),
                o.get("lieu").getAsString(), o.get("tete").getAsString(), o.get("texte").getAsString(),
                o.get("nouvelle").getAsBoolean(), terminee, etapes, recompenses);
    }
}
