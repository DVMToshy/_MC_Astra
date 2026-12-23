package fr.pandoramc.immobilier;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import fr.pandoramc.catalogue.Catalogues;
import fr.pandoramc.catalogue.Catalogues.Lot;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;

/**
 * Catalogue immobilier : les biens (appartements, stockages, maisons, abris...) que les agents présentent, avec de vraies photos
 * prises en jeu. C'est une vitrine : on y voit ce qui est libre, réservé ou occupé, rien ne se signe ni ne s'ouvre avec.
 * Tous les exemplaires du livre montrent la même liste, gardée par le serveur ({@link ImmobilierData}).
 */
public final class Immobilier {
    public static final int MAX_BIENS = 200, MAX_CATEGORIES = 6, MAX_PHOTOS = 8;
    public static final int NOM = 32, LIEU = 48, DESC = 220, NOTE = 60, LEGENDE = 40, INFO = 14, NOM_CAT = 14, AGENCE = 28, PSEUDO = 16;

    public static final int LIBRE = 0, RESERVE = 1, OCCUPE = 2;
    public static final String[] ETATS = {"Libre", "Réservé", "Occupé"};

    /** Droits d'un agent (bits). */
    public static final int PHOTOS = 1, AJOUTER = 2, DELIMITER = 4, PRIX = 8, ETAT = 16, SUPPRIMER = 32, TOUS = 63;
    public static final String[] DROITS = {"Prendre et retirer des photos", "Ajouter un bien", "Mesurer avec le mètre", "Changer le loyer et la cession",
            "Changer l'état", "Supprimer un bien"};

    /** Infos affichées sur une fiche ; la surface (la première) vient du terrain délimité. */
    public static final String[] INFOS = {"Surface", "Pièces", "Étage", "Rangements", "Courant", "Eau", "Chauffage", "Cuisine"};

    /** Tailles des photos : largeur et hauteur, en pixels. */
    public static final int[][] TAILLES = {{640, 360}, {1280, 720}, {1920, 1080}};

    private Immobilier() {}

    /** Terrain d'un bien : une boîte posée à y, haute de {@code haut} blocs ; 0 = toute la hauteur (terrains d'avant le mètre). */
    public record Terrain(String dim, int x1, int z1, int x2, int z2, int y, int haut) {
        public int largeur() {
            return x2 - x1 + 1;
        }

        public int longueur() {
            return z2 - z1 + 1;
        }

        public int surface() {
            return largeur() * longueur();
        }

        public boolean contient(Entity e, int marge) {
            return e.level().dimension().location().toString().equals(dim) && e.getX() >= x1 - marge && e.getX() <= x2 + 1 + marge
                    && e.getZ() >= z1 - marge && e.getZ() <= z2 + 1 + marge && (haut == 0 || e.getY() >= y - marge && e.getY() <= y + haut + marge);
        }

        /** Cette case est-elle dans le terrain, à {@code marge} blocs près ? */
        public boolean pres(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos p, int marge) {
            return level.dimension().location().toString().equals(dim) && p.getX() >= x1 - marge && p.getX() <= x2 + marge && p.getZ() >= z1 - marge
                    && p.getZ() <= z2 + marge && (haut == 0 || p.getY() >= y - marge && p.getY() < y + haut + marge);
        }

        /** Se marchent-ils dessus ? Un mur, un sol ou un plafond d'un bloc peut être mitoyen. */
        public boolean empiete(Terrain o) {
            return dim.equals(o.dim) && Math.min(x2, o.x2) - Math.max(x1, o.x1) >= 1 && Math.min(z2, o.z2) - Math.max(z1, o.z1) >= 1
                    && (haut == 0 || o.haut == 0 || Math.min(y + haut, o.y + o.haut) - Math.max(y, o.y) >= 2);
        }

        /** Distance au terrain, plus l'écart d'étage : pour choisir entre des biens voisins ou superposés. */
        double distance(Entity e) {
            double dx = Math.max(0, Math.max(x1 - e.getX(), e.getX() - x2 - 1)), dz = Math.max(0, Math.max(z1 - e.getZ(), e.getZ() - z2 - 1));
            return Math.sqrt(dx * dx + dz * dz) + Math.max(0, Math.abs(e.getY() - y) - 2);
        }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("Dim", dim);
            t.putIntArray("Bords", new int[]{x1, z1, x2, z2, y, haut});
            return t;
        }

        static Terrain load(CompoundTag t) {
            int[] b = t.getIntArray("Bords");
            return b.length >= 5 ? new Terrain(t.getString("Dim"), b[0], b[1], b[2], b[3], b[4], b.length > 5 ? b[5] : 0) : null;
        }
    }

    public record Photo(int id, String legende) {}

    /** Expulsion décidée : {@code numero} de l'avis imprimé, délai en jours réels, et sa fin (ms), 0 tant que l'avis n'est pas affiché. */
    public record Expulsion(int numero, int jours, String message, long fin) {
        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putInt("Numero", numero);
            t.putInt("Jours", jours);
            t.putString("Message", message);
            t.putLong("Fin", fin);
            return t;
        }

        static Expulsion load(CompoundTag t) {
            return new Expulsion(t.getInt("Numero"), t.getInt("Jours"), t.getString("Message"), t.getLong("Fin"));
        }
    }

    public static final class Bien {
        public int id;
        public String nom = "", lieu = "", desc = "", note = "";
        public int categorie, etat;
        public UUID agent;
        public String agentNom = "";
        /** Joueur qui y habite (null = personne) et son pseudo. Seuls les agents du bien et le staff le savent. */
        public UUID habitant;
        public String habitantNom = "";
        /** L'habitant l'a acquis (cession) ; sinon il le loue. */
        public boolean acquis;
        public boolean montre;
        /** Quand il a été supprimé (ms), 0 = toujours là. Il reste restaurable quelques jours. */
        public long supprime;
        public final String[] infos = new String[INFOS.length];
        public final List<Lot> loyer = new ArrayList<>(), cession = new ArrayList<>();
        public Terrain terrain;
        /** Expulsion de l'habitant en cours, ou null (voir {@link Expulsions}). */
        public Expulsion expulsion;
        /** Où est posée sa sonnette (« dimension|position »), vide s'il n'en a pas. */
        public String sonnette = "";
        /** Accès réglés par l'habitant (voir {@link Logement}) : droits de tout le monde, et personnes ajoutées. Jamais envoyés avec le catalogue. */
        public int tous;
        public final List<Invite> invites = new ArrayList<>();
        public final List<Photo> photos = new ArrayList<>();
        /** Côté client : le joueur a le droit de modifier cette fiche. */
        public boolean modifiable;

        public Bien() {
            java.util.Arrays.fill(infos, "");
        }

        public Invite invite(UUID qui) {
            for (Invite i : invites) if (i.id().equals(qui)) return i;
            return null;
        }

        static String lieu(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos) {
            return level.dimension().location() + "|" + pos.asLong();
        }

        /** Texte d'une info ; la surface vient du terrain. */
        public String info(int i) {
            return i == 0 ? terrain == null ? "" : terrain.surface() + " m²" : infos[i];
        }

        public CompoundTag save(HolderLookup.Provider registries) {
            CompoundTag t = new CompoundTag();
            t.putInt("Id", id);
            t.putString("Nom", nom);
            t.putString("Lieu", lieu);
            t.putString("Desc", desc);
            t.putString("Note", note);
            t.putInt("Cat", categorie);
            t.putInt("Etat", etat);
            if (agent != null) t.putUUID("Agent", agent);
            t.putString("AgentNom", agentNom);
            if (habitant != null) t.putUUID("Habitant", habitant);
            if (!habitantNom.isEmpty()) t.putString("HabitantNom", habitantNom);
            if (acquis) t.putBoolean("Acquis", true);
            t.putBoolean("Montre", montre);
            if (supprime > 0) t.putLong("Supprime", supprime);
            for (int i = 1; i < infos.length; i++) if (!infos[i].isEmpty()) t.putString("Info" + i, infos[i]);
            t.put("Loyer", liste(loyer, l -> l.save(registries)));
            t.put("Cession", liste(cession, l -> l.save(registries)));
            if (terrain != null) t.put("Terrain", terrain.save());
            if (!sonnette.isEmpty()) t.putString("Sonnette", sonnette);
            if (expulsion != null) t.put("Expulsion", expulsion.save());
            if (tous != 0) t.putInt("Tous", tous);
            if (!invites.isEmpty()) t.put("Invites", liste(invites, Invite::save));
            t.put("Photos", liste(photos, p -> {
                CompoundTag c = new CompoundTag();
                c.putInt("Id", p.id());
                c.putString("Legende", p.legende());
                return c;
            }));
            if (modifiable) t.putBoolean("Modifiable", true);
            return t;
        }

        /** Lit et nettoie : tout ce qui vient d'un joueur passe par ici. */
        public static Bien load(CompoundTag t, HolderLookup.Provider registries) {
            Bien b = new Bien();
            b.id = t.getInt("Id");
            b.nom = Catalogues.clean(t.getString("Nom"), NOM);
            b.lieu = Catalogues.clean(t.getString("Lieu"), LIEU);
            b.desc = Catalogues.clean(t.getString("Desc"), DESC);
            b.note = Catalogues.clean(t.getString("Note"), NOTE);
            b.categorie = t.getInt("Cat");
            b.etat = Math.clamp(t.getInt("Etat"), LIBRE, OCCUPE);
            b.agent = t.hasUUID("Agent") ? t.getUUID("Agent") : null;
            b.agentNom = t.getString("AgentNom");
            b.habitant = t.hasUUID("Habitant") ? t.getUUID("Habitant") : null;
            b.habitantNom = Catalogues.clean(t.getString("HabitantNom"), PSEUDO);
            b.acquis = t.getBoolean("Acquis");
            b.montre = t.getBoolean("Montre");
            b.supprime = t.getLong("Supprime");
            for (int i = 1; i < b.infos.length; i++) b.infos[i] = Catalogues.clean(t.getString("Info" + i), INFO);
            lots(t, "Loyer", b.loyer, registries);
            lots(t, "Cession", b.cession, registries);
            if (t.contains("Terrain", Tag.TAG_COMPOUND)) b.terrain = Terrain.load(t.getCompound("Terrain"));
            b.sonnette = t.getString("Sonnette");
            if (t.contains("Expulsion", Tag.TAG_COMPOUND)) b.expulsion = Expulsion.load(t.getCompound("Expulsion"));
            b.tous = t.getInt("Tous") & Logement.TOUT;
            for (Tag x : t.getList("Invites", Tag.TAG_COMPOUND)) {
                Invite i = Invite.load((CompoundTag) x);
                if (i != null && b.invites.size() < Logement.MAX_INVITES) b.invites.add(i);
            }
            ListTag l = t.getList("Photos", Tag.TAG_COMPOUND);
            for (int i = 0; i < l.size() && i < MAX_PHOTOS; i++) {
                b.photos.add(new Photo(l.getCompound(i).getInt("Id"), Catalogues.clean(l.getCompound(i).getString("Legende"), LEGENDE)));
            }
            b.modifiable = t.getBoolean("Modifiable");
            return b;
        }

        /** Son habitant en est-il propriétaire ? Un bien qui ne se loue pas ne peut être qu'acquis. */
        public boolean proprietaire(Categorie c) {
            return acquis || c != null && c.ceder() && !c.louer();
        }

        private static void lots(CompoundTag t, String key, List<Lot> out, HolderLookup.Provider registries) {
            ListTag l = t.getList(key, Tag.TAG_COMPOUND);
            for (int i = 0; i < l.size() && out.size() < Catalogues.MAX_PRIX; i++) {
                Lot lot = Lot.load(l.getCompound(i), registries);
                if (!lot.item().isEmpty()) out.add(lot);
            }
        }
    }

    /** Rayon du catalogue. {@code infos} : bits des {@link #INFOS} montrées ; {@code periode} : un loyer tous les n jours. */
    public record Categorie(int id, String nom, int couleur, boolean louer, boolean ceder, int periode, int photos, int infos) {
        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putInt("Id", id);
            t.putString("Nom", nom);
            t.putInt("Couleur", couleur);
            t.putBoolean("Louer", louer);
            t.putBoolean("Ceder", ceder);
            t.putInt("Periode", periode);
            t.putInt("Photos", photos);
            t.putInt("Infos", infos);
            return t;
        }

        public static Categorie load(CompoundTag t) {
            String nom = Catalogues.clean(t.getString("Nom"), NOM_CAT);
            return new Categorie(t.getInt("Id"), nom.isEmpty() ? "Sans nom" : nom, t.getInt("Couleur") & 0xFFFFFF, t.getBoolean("Louer"),
                    t.getBoolean("Ceder"), Math.clamp(t.getInt("Periode"), 1, 90), Math.clamp(t.getInt("Photos"), 1, MAX_PHOTOS), t.getInt("Infos") & 0xFF);
        }

        /** « par semaine », « tous les 3 jours »... */
        public String rythme() {
            return periode == 1 ? "par jour" : periode == 7 ? "par semaine" : periode == 30 ? "par mois" : "tous les " + periode + " jours";
        }
    }

    /** Une personne à qui l'habitant ouvre son logement ; droits : voir {@link Logement}. */
    public record Invite(UUID id, String nom, int droits) {
        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Id", id);
            t.putString("Nom", nom);
            t.putInt("Droits", droits);
            return t;
        }

        public static Invite load(CompoundTag t) {
            return t.hasUUID("Id") ? new Invite(t.getUUID("Id"), t.getString("Nom"), t.getInt("Droits") & Logement.TOUT) : null;
        }
    }

    /** Agent immobilier. {@code categories} vide = toutes ; {@code max} : biens qu'il peut tenir. */
    public record Agent(UUID id, String nom, int droits, List<Integer> categories, int max) {
        public boolean gere(int categorie) {
            return categories.isEmpty() || categories.contains(categorie);
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Id", id);
            t.putString("Nom", nom);
            t.putInt("Droits", droits);
            t.putIntArray("Categories", categories);
            t.putInt("Max", max);
            return t;
        }

        public static Agent load(CompoundTag t) {
            if (!t.hasUUID("Id")) return null;
            int[] c = t.getIntArray("Categories");
            return new Agent(t.getUUID("Id"), t.getString("Nom"), t.getInt("Droits") & TOUS,
                    java.util.Arrays.stream(c).limit(MAX_CATEGORIES).distinct().boxed().toList(), Math.clamp(t.getInt("Max"), 1, MAX_BIENS));
        }
    }

    /**
     * agence : nom écrit sur la page de titre ; appareil : item qui sert d'appareil photo ; taille : indice de {@link #TAILLES} ;
     * surTerrain / marge : photos seulement sur le terrain du bien, à n blocs près ; cacher : ni joueurs ni monstres sur les photos ;
     * main : sans la main ; garde : jours pendant lesquels un bien supprimé peut revenir ; sale : photos propres, un peu ou très sales.
     */
    public record Reglages(String agence, String appareil, int taille, boolean surTerrain, int marge, boolean cacher, boolean main, int garde, int sale) {
        public static final Reglages DEFAULT = new Reglages("Agence immobilière", "pandoramc:camera", 1, true, 24, true, true, 7, 2);

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("Agence", agence);
            t.putString("Appareil", appareil);
            t.putInt("Taille", taille);
            t.putBoolean("SurTerrain", surTerrain);
            t.putInt("Marge", marge);
            t.putBoolean("Cacher", cacher);
            t.putBoolean("Main", main);
            t.putInt("Garde", garde);
            t.putInt("Sale", sale);
            return t;
        }

        public static Reglages load(CompoundTag t) {
            if (t.isEmpty()) return DEFAULT;
            String appareil = t.getString("Appareil");
            return new Reglages(Catalogues.clean(t.getString("Agence"), AGENCE),
                    net.minecraft.resources.ResourceLocation.tryParse(appareil) == null || appareil.isEmpty() ? DEFAULT.appareil : appareil,
                    Math.clamp(t.getInt("Taille"), 0, TAILLES.length - 1), t.getBoolean("SurTerrain"), Math.clamp(t.getInt("Marge"), 0, 64),
                    t.getBoolean("Cacher"), t.getBoolean("Main"), Math.clamp(t.getInt("Garde"), 0, 60), Math.clamp(t.getInt("Sale"), 0, 2));
        }
    }

    /** Une agence dans la liste du staff ({@code faction} : tenue par une faction qui existe), ou un joueur qu'on peut nommer agent. */
    public record Choix(String cle, String nom, int nombre, boolean faction) {
        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("Cle", cle);
            t.putString("Nom", nom);
            t.putInt("Nombre", nombre);
            t.putBoolean("Faction", faction);
            return t;
        }

        static List<Choix> load(ListTag l) {
            List<Choix> out = new ArrayList<>();
            for (Tag x : l) {
                CompoundTag t = (CompoundTag) x;
                out.add(new Choix(t.getString("Cle"), t.getString("Nom"), t.getInt("Nombre"), t.getBoolean("Faction")));
            }
            return out;
        }
    }

    /** Une agence : gardée par le serveur, ou la copie reçue par un joueur (seulement ce qu'il a le droit de voir). */
    public static final class Etat {
        public Reglages reglages = Reglages.DEFAULT;
        public final List<Categorie> categories = new ArrayList<>();
        public final List<Bien> biens = new ArrayList<>();
        public final List<Agent> agents = new ArrayList<>();
        /** Nom gardé quand la faction qui la tenait n'existe plus. */
        public String ancienne = "";
        // Côté client : de quelle agence il s'agit, et ce que peut y faire le joueur (admin = la gérer, serveur = membre du staff).
        public String cle = "", faction = "";
        public boolean admin, serveur, fermee;
        public List<Choix> agences = List.of(), candidats = List.of();
        public Agent moi;

        public Categorie categorie(int id) {
            for (Categorie c : categories) if (c.id() == id) return c;
            return null;
        }

        public Bien bien(int id) {
            for (Bien b : biens) if (b.id == id) return b;
            return null;
        }

        public Agent agent(UUID id) {
            for (Agent a : agents) if (a.id().equals(id)) return a;
            return null;
        }

        /** Les biens dans l'ordre du livre : rayon par rayon, sans les supprimés. */
        public List<Bien> ordre() {
            List<Integer> rangs = categories.stream().map(Categorie::id).toList();
            return biens.stream().filter(b -> b.supprime == 0)
                    .sorted(Comparator.<Bien>comparingInt(b -> rangs.indexOf(b.categorie)).thenComparingInt(b -> b.id)).toList();
        }

        /** Ce joueur a-t-il ce droit (0 = modifier la fiche) sur ce bien ? */
        public static boolean peut(boolean admin, Agent a, Bien b, int droit) {
            if (admin) return true;
            return a != null && b.supprime == 0 && a.gere(b.categorie) && (b.agent == null || b.agent.equals(a.id())) && (a.droits() & droit) == droit;
        }

        /** Côté client. */
        public boolean peut(Bien b, int droit) {
            return peut(admin, moi, b, droit);
        }

        public CompoundTag save(HolderLookup.Provider registries) {
            CompoundTag t = new CompoundTag();
            t.put("Reglages", reglages.save());
            t.put("Categories", liste(categories, Categorie::save));
            t.put("Biens", liste(biens, b -> b.save(registries)));
            t.put("Agents", liste(agents, Agent::save));
            if (!ancienne.isEmpty()) t.putString("Ancienne", ancienne);
            if (!cle.isEmpty()) t.putString("Cle", cle);
            if (!faction.isEmpty()) t.putString("Faction", faction);
            if (admin) t.putBoolean("Admin", true);
            if (serveur) t.putBoolean("Serveur", true);
            if (fermee) t.putBoolean("Fermee", true);
            if (!agences.isEmpty()) t.put("Agences", liste(agences, Choix::save));
            if (!candidats.isEmpty()) t.put("Candidats", liste(candidats, Choix::save));
            if (moi != null) t.put("Moi", moi.save());
            return t;
        }

        public static Etat load(CompoundTag t, HolderLookup.Provider registries) {
            Etat e = new Etat();
            e.reglages = Reglages.load(t.getCompound("Reglages"));
            for (Tag c : t.getList("Categories", Tag.TAG_COMPOUND)) e.categories.add(Categorie.load((CompoundTag) c));
            for (Tag b : t.getList("Biens", Tag.TAG_COMPOUND)) e.biens.add(Bien.load((CompoundTag) b, registries));
            for (Tag a : t.getList("Agents", Tag.TAG_COMPOUND)) {
                Agent agent = Agent.load((CompoundTag) a);
                if (agent != null) e.agents.add(agent);
            }
            e.ancienne = t.getString("Ancienne");
            e.cle = t.getString("Cle");
            e.faction = t.getString("Faction");
            e.admin = t.getBoolean("Admin");
            e.serveur = t.getBoolean("Serveur");
            e.fermee = t.getBoolean("Fermee");
            e.agences = Choix.load(t.getList("Agences", Tag.TAG_COMPOUND));
            e.candidats = Choix.load(t.getList("Candidats", Tag.TAG_COMPOUND));
            e.moi = t.contains("Moi", Tag.TAG_COMPOUND) ? Agent.load(t.getCompound("Moi")) : null;
            return e;
        }
    }

    static <T> ListTag liste(List<T> list, Function<T, CompoundTag> save) {
        ListTag out = new ListTag();
        for (T v : list) out.add(save.apply(v));
        return out;
    }
}
