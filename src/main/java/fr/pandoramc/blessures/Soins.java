package fr.pandoramc.blessures;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEdits;
import fr.pandoramc.content.ItemEditsNetwork;
import fr.pandoramc.content.Medical;
import fr.pandoramc.dependance.Dependance;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jetbrains.annotations.Nullable;

/**
 * Système Médical (F6 › Systèmes › Médical) : réglages des blessures et du saignement, et effet de chaque objet de
 * soin. Clic droit dans le vide pour se soigner, clic droit sur un joueur pour le soigner. Une blessure se soigne par
 * étapes ({@link #etape}), chacune avec le bon objet ; les plus graves demandent un autre joueur. Le serveur décide de tout.
 */
public final class Soins {
    public static final int MARQUES_MAX = 24;
    private static final int OBJETS_MAX = 200;
    private static final String GANTS = "gants_medicaux";

    // --- Gestes -----------------------------------------------------------------------------------

    /** Gestes de soin. Les cinq premiers sont les étapes d'une blessure (voir {@link #etape}). */
    public static final int DESINFECTER = 0, EXTRAIRE = 1, RECOUDRE = 2, PANSER = 3, APAISER = 4, GARROT = 5, AVALER = 6,
            INJECTER = 7, RETIRER = 8, COMPLET = 9, IMMOBILISER = 10, SERUM = 11, ANTIBIOTIQUE = 12;
    /** Se fait avec un défibrillateur posé, pas avec un objet : à part de {@link #ACTES} (voir {@code Defibrillateur}). */
    public static final int DEFIBRILLER = 13;
    public static final int ACTES = 13;
    private static final String[] A_FAIRE = {"désinfecter la plaie", "extraire la balle", "recoudre la plaie", "poser un pansement",
            "apaiser le bleu (glace ou pommade)"};

    /**
     * Effet d'un objet de soin.
     *
     * @param acte     geste fait avec cet objet ({@link #DESINFECTER}…)
     * @param types    types de blessures concernés (un bit par type de {@link Blessure})
     * @param marques  nombre de blessures traitées à chaque usage, les plus graves d'abord
     * @param taille   gravité la plus haute qu'il sait traiter (1 à 4)
     * @param sang     arrête le saignement des plaies traitées
     * @param pv       points de vie rendus (2 = un cœur)
     * @param secondes délai avant de s'en resservir
     * @param consomme disparaît après usage
     * @param geste    durée du geste, en secondes
     * @param tiers    un autre joueur doit s'en servir : impossible sur soi
     * @param aspect   ce qu'on voit sur la blessure ensuite ({@link Blessure#PANSEMENT}…), 0 = rien
     */
    public record Soin(int acte, int types, int marques, int taille, boolean sang, int pv, int secondes, boolean consomme,
                       int geste, boolean tiers, int aspect) {
        public static final Soin AUCUN = new Soin(AVALER, 0, 0, 4, false, 0, 3, true, 2, false, 0);

        public boolean type(int type) {
            return (types >> type & 1) != 0;
        }

        /** Un médicament ne touche pas aux blessures : il rend seulement des cœurs. */
        public boolean medicament() {
            return acte == AVALER || acte == INJECTER || acte == SERUM || acte == ANTIBIOTIQUE;
        }

        public boolean vide() {
            return pv == 0 && acte != GARROT && acte != SERUM && acte != ANTIBIOTIQUE && (medicament() || types == 0 || marques == 0);
        }

        /** Le même soin avec une valeur changée (nom du champ), ramenée dans ses limites. */
        public Soin avec(String champ, int valeur) {
            JsonObject o = toJson();
            o.addProperty(champ, valeur);
            return fromJson(o, this);
        }

        public Soin avec(String champ, boolean valeur) {
            JsonObject o = toJson();
            o.addProperty(champ, valeur);
            return fromJson(o, this);
        }

        private JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("acte", acte);
            o.addProperty("types", types);
            o.addProperty("marques", marques);
            o.addProperty("taille", taille);
            o.addProperty("sang", sang);
            o.addProperty("pv", pv);
            o.addProperty("secondes", secondes);
            o.addProperty("consomme", consomme);
            o.addProperty("geste", geste);
            o.addProperty("tiers", tiers);
            o.addProperty("aspect", aspect);
            return o;
        }

        /** {@code b} : valeurs des champs absents (réglages enregistrés par une ancienne version). */
        private static Soin fromJson(JsonObject o, Soin b) {
            return new Soin(num(o, "acte", b.acte, 0, ACTES - 1), num(o, "types", b.types, 0, (1 << Blessure.TYPES) - 1), num(o, "marques", b.marques, 0, MARQUES_MAX),
                    num(o, "taille", b.taille, 1, 4), flag(o, "sang", b.sang), num(o, "pv", b.pv, 0, 100), num(o, "secondes", b.secondes, 0, 600),
                    flag(o, "consomme", b.consomme), num(o, "geste", b.geste, 1, 60), flag(o, "tiers", b.tiers), num(o, "aspect", b.aspect, 0, 7));
        }
    }

    /** Un geste où l'objet va à la bouche. */
    public static boolean avale(int acte) {
        return acte == AVALER || acte == ANTIBIOTIQUE;
    }

    /** Faut-il refermer cette blessure avec des points ? Toujours pour une fracture ouverte. */
    private static boolean aRecoudre(Blessure b) {
        return b.type() == Blessure.FRACTURE ? b.ouverte() : b.taille() >= current.recoudre().get(b.type());
    }

    /**
     * Prochaine étape d'une blessure, ou -1 si elle est soignée. L'ordre : extraire, désinfecter, recoudre, panser ; une
     * fracture finit par l'attelle, et une fracture simple ne demande qu'elle. Désinfecter ne compte que si c'est obligatoire.
     */
    public static int etape(Blessure b) {
        Settings r = current;
        if (b.type() == Blessure.BLEU) return b.pansement() == 0 ? APAISER : -1;
        if (b.type() == Blessure.FRACTURE && !b.ouverte()) return b.pansement() == 0 ? IMMOBILISER : -1;
        if ((b.type() == Blessure.BALLE || b.ouverte()) && r.extraire() && !b.a(Blessure.EXTRAITE)) return EXTRAIRE;
        if (r.desinfecter() && !b.a(Blessure.DESINFECTEE)) return DESINFECTER;
        if (aRecoudre(b) && !b.a(Blessure.RECOUSUE)) return RECOUDRE;
        return b.pansement() != 0 ? -1 : b.type() == Blessure.FRACTURE ? IMMOBILISER : PANSER;
    }

    /** Une plaie encore à l'air se désinfecte à tout moment ; une fois infectée, il est trop tard. */
    private static boolean desinfectable(Blessure b) {
        return b.plaie() && !b.a(Blessure.DESINFECTEE) && b.pansement() == 0 && b.infection() == 0 && b.stade() < 3;
    }

    /** Ce soin est-il celui qu'attend cette blessure ? */
    public static boolean peut(Soin soin, Blessure b) {
        if (soin.medicament()) return false;
        if (soin.acte() == GARROT) return b.saigne() && b.partie() >= Impact.BRAS_DROIT;
        if (soin.marques() == 0 || !soin.type(b.type()) || b.taille() > soin.taille()) return false;
        int etape = etape(b);
        return switch (soin.acte()) {
            case RETIRER -> etape < 0 && b.stade() >= 2 && b.aCouper();
            case COMPLET -> etape >= 0;
            case DESINFECTER -> desinfectable(b) && (etape == DESINFECTER || !current.desinfecter());
            default -> etape == soin.acte();
        };
    }

    /** Trop grave pour se soigner seul ? Un garrot, un médicament ou des ciseaux s'utilisent toujours sur soi. */
    public static boolean tropGrave(Soin soin, Blessure b) {
        return current.tiers() && (soin.acte() <= APAISER || soin.acte() == COMPLET || soin.acte() == IMMOBILISER) && b.taille() > current.seul().get(b.type());
    }

    /** Soins de la blessure une fois le geste fait. */
    static int apres(Soin soin, Blessure b) {
        int s = b.soins();
        return switch (soin.acte()) {
            case DESINFECTER -> s | Blessure.DESINFECTEE;
            case EXTRAIRE -> s | Blessure.EXTRAITE;
            case RECOUDRE -> s | Blessure.RECOUSUE;
            case PANSER -> Blessure.poser(s, soin.aspect() == 0 ? Blessure.PANSEMENT : soin.aspect());
            case IMMOBILISER -> Blessure.poser(s, Blessure.ATTELLE);
            case APAISER -> Blessure.poser(s, soin.aspect() == 0 ? Blessure.POMMADE : soin.aspect());
            case COMPLET -> {
                if (b.type() == Blessure.BLEU) yield Blessure.poser(s, Blessure.POMMADE);
                if (b.type() == Blessure.FRACTURE && !b.ouverte()) yield Blessure.poser(s, Blessure.ATTELLE);
                s |= Blessure.DESINFECTEE;
                if (b.type() == Blessure.BALLE || b.ouverte()) s |= Blessure.EXTRAITE;
                if (aRecoudre(b)) s |= Blessure.RECOUSUE;
                if (b.ouverte()) yield Blessure.poser(s, Blessure.ATTELLE);
                yield Blessure.poser(s, soin.aspect() == 0 ? Blessure.BANDAGE : soin.aspect());
            }
            default -> s;
        };
    }

    /** « Il faut recoudre la plaie. », ou null si la blessure est soignée. */
    @Nullable
    public static String suite(Blessure b) {
        int etape = etape(b);
        if (etape == DESINFECTER && b.infection() > 0) return "soigner l'infection avec des antibiotiques";
        if (etape == IMMOBILISER) return "poser une attelle";
        if (etape == EXTRAIRE && b.type() == Blessure.FRACTURE) return "retirer les éclats d'os";
        return etape < 0 ? null : A_FAIRE[etape];
    }

    /** Ce qui menace encore une plaie refermée, à dire au soignant, ou une phrase vide. */
    static String danger(Blessure b) {
        if (b.infection() > 0) return " Mais elle est infectée : il faut des antibiotiques.";
        return current.infection().risque(b) > 0 ? " Sans désinfectant, elle peut s'infecter." : "";
    }

    /** La suite d'un soin, avec ce qu'il vaut mieux faire contre l'infection. */
    static String conseille(Blessure b, String suite) {
        if (b.infection() > 0 && etape(b) != DESINFECTER) return "Il faut maintenant " + suite + ", et des antibiotiques.";
        if (!current.desinfecter() && desinfectable(b) && current.infection().risque(b) > 0) return "Tu peux désinfecter, puis il faut " + suite + ".";
        return "Il faut maintenant " + suite + ".";
    }

    // --- Effets de base ---------------------------------------------------------------------------

    private static final int BLEU = 1 << Blessure.BLEU, COUPURE = 1 << Blessure.COUPURE, BALLE = 1 << Blessure.BALLE,
            MORSURE = 1 << Blessure.MORSURE, FRACTURE = 1 << Blessure.FRACTURE, PLAIE = COUPURE | BALLE | MORSURE,
            OUVERTE = PLAIE | FRACTURE, TOUT = BLEU | OUVERTE;

    private static final Map<String, Soin> BASE = base();

    private static Map<String, Soin> base() {
        Map<String, Soin> m = new LinkedHashMap<>();
        m.put("desinfectant", new Soin(DESINFECTER, OUVERTE, 2, 4, false, 0, 2, true, 3, false, 0));
        m.put("antibiotiques", new Soin(ANTIBIOTIQUE, 0, 0, 4, false, 2, 5, true, 3, false, 0));
        m.put("vaccin", new Soin(DESINFECTER, MORSURE, MARQUES_MAX, 4, false, 0, 10, true, 3, false, 0));
        m.put("pince_medicale", new Soin(EXTRAIRE, BALLE | FRACTURE, 1, 3, false, 0, 3, false, 6, false, 0));
        m.put("scalpel", new Soin(EXTRAIRE, BALLE | FRACTURE, 1, 4, false, 0, 3, false, 8, true, 0));
        m.put("kit_de_suture", new Soin(RECOUDRE, OUVERTE, 1, 4, true, 2, 3, true, 8, true, 0));
        m.put("pansement", new Soin(PANSER, PLAIE, 1, 2, true, 1, 2, true, 2, false, Blessure.PANSEMENT));
        m.put("compresses", new Soin(PANSER, PLAIE, 1, 3, true, 0, 2, true, 3, false, Blessure.COMPRESSE));
        m.put("bandage", new Soin(PANSER, PLAIE, 1, 4, true, 2, 2, true, 5, false, Blessure.BANDAGE));
        m.put("pansement_compressif", new Soin(PANSER, PLAIE, 1, 4, true, 2, 2, true, 4, false, Blessure.COMPRESSIF));
        m.put("poche_de_glace", new Soin(APAISER, BLEU, 2, 4, false, 1, 3, true, 4, false, Blessure.GLACE));
        m.put("pommade", new Soin(APAISER, BLEU, 2, 3, false, 0, 3, true, 3, false, Blessure.POMMADE));
        m.put("attelle", new Soin(IMMOBILISER, FRACTURE, 1, 4, true, 2, 3, true, 6, false, Blessure.ATTELLE));
        m.put("garrot", new Soin(GARROT, PLAIE, 1, 4, true, 0, 5, true, 3, false, 0));
        m.put("doliprane", new Soin(AVALER, 0, 0, 4, false, 4, 15, true, 2, false, 0));
        m.put("vitamines", new Soin(AVALER, 0, 0, 4, false, 2, 15, true, 2, false, 0));
        m.put("boite_de_medicaments", new Soin(AVALER, 0, 0, 4, false, 6, 15, true, 2, false, 0));
        m.put("seringue_rouge", new Soin(INJECTER, 0, 0, 4, false, 8, 20, true, 3, false, 0));
        m.put("morphine", new Soin(INJECTER, 0, 0, 4, false, 10, 30, true, 3, false, 0));
        m.put("poche_de_sang", new Soin(INJECTER, 0, 0, 4, false, 16, 30, true, 10, true, 0));
        m.put("serum_anti_necrose", new Soin(SERUM, 0, 0, 4, false, 0, 5, true, 5, true, 0));
        m.put("ciseaux_medicaux", new Soin(RETIRER, TOUT, 2, 4, false, 0, 2, false, 3, false, 0));
        m.put("trousse_de_soins", new Soin(COMPLET, TOUT, MARQUES_MAX, 4, true, 20, 30, true, 12, false, Blessure.BANDAGE));
        return Collections.unmodifiableMap(m);
    }

    // --- Réglages ---------------------------------------------------------------------------------

    /**
     * @param marques    les coups laissent une marque sur le skin
     * @param guerison   durée de guérison naturelle, en % de la durée de base
     * @param saignement les plaies fraîches saignent (animation, et perte de vie si {@code perte} > 0)
     * @param intensite  1 = léger, 2 = moyen, 3 = fort
     * @param duree      minutes de saignement d'une plaie non soignée
     * @param perte      points de vie perdus par minute tant qu'on saigne (jamais mortel)
     * @param autrui     on peut soigner un autre joueur
     * @param gants      des gants médicaux dans l'autre main soignent une blessure de plus
     * @param tiers      les blessures trop graves doivent être soignées par un autre joueur
     * @param seul       gravité la plus haute qu'on soigne seul, par type de blessure (0 = jamais)
     * @param desinfecter une plaie doit être désinfectée avant la suite (sinon, c'est un choix : elle peut s'infecter)
     * @param extraire   une balle doit être retirée d'abord
     * @param recoudre   gravité à partir de laquelle il faut recoudre, par type (5 = jamais)
     * @param bouger     bouger interrompt le soin
     * @param gestes     durée des gestes, en % de celle de chaque objet
     * @param soignee    minutes pour qu'une blessure soignée disparaisse (0 = guérison normale)
     * @param balle      le soignant récupère la balle qu'il retire
     * @param etats      niveaux de gravité, fractures et pansements à retirer
     * @param garrot     ce qui arrive à un garrot oublié
     * @param infection  plaies non désinfectées
     * @param qte        mini-jeux joués par le soignant
     * @param soins      objets dont l'effet a été changé en jeu
     */
    public record Settings(boolean marques, int guerison, boolean saignement, int intensite, int duree, int perte,
                           boolean autrui, boolean gants, boolean tiers, List<Integer> seul, boolean desinfecter, boolean extraire,
                           List<Integer> recoudre, boolean bouger, int gestes, int soignee, boolean balle, Etats etats, Garrot garrot, Infection infection, Qte qte, Map<String, Soin> soins) {
        public static final int JAMAIS = 5;
        public static final Settings DEFAULT = new Settings(true, 100, true, 1, 5, 0, true, true, true, List.of(4, 2, 0, 2, 2), false, true,
                List.of(JAMAIS, 3, 1, 4), true, 100, 5, true, Etats.DEFAULT, Garrot.DEFAULT, Infection.DEFAULT, Qte.NORMAL, Map.of());

        public String toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("marques", marques);
            o.addProperty("guerison", guerison);
            o.addProperty("saignement", saignement);
            o.addProperty("intensite", intensite);
            o.addProperty("duree", duree);
            o.addProperty("perte", perte);
            o.addProperty("autrui", autrui);
            o.addProperty("gants", gants);
            o.addProperty("tiers", tiers);
            o.addProperty("desinfectionObligatoire", desinfecter);
            o.addProperty("extraire", extraire);
            o.addProperty("bouger", bouger);
            o.addProperty("gestes", gestes);
            o.addProperty("soignee", soignee);
            o.addProperty("balle", balle);
            for (int t = 0; t < 4; t++) {
                o.addProperty("recoudre" + t, recoudre.get(t));
            }
            for (int t = 0; t < Blessure.TYPES; t++) o.addProperty("seul" + t, seul.get(t));
            o.add("etats", etats.toJson());
            o.add("garrot", garrot.toJson());
            o.add("infection", infection.toJson());
            o.add("qte", qte.toJson());
            JsonObject liste = new JsonObject();
            soins.forEach((id, s) -> liste.add(id, s.toJson()));
            o.add("soins", liste);
            return o.toString();
        }

        public static Settings fromJson(String json) {
            if (json == null || json.isBlank()) return DEFAULT;
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                Settings d = DEFAULT;
                Map<String, Soin> soins = new LinkedHashMap<>();
                if (o.has("soins")) {
                    for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("soins").entrySet()) {
                        if (soins.size() < OBJETS_MAX && ItemEdits.isContent(e.getKey())) {
                            soins.put(e.getKey(), Soin.fromJson(e.getValue().getAsJsonObject(), base(e.getKey())));
                        }
                    }
                }
                // Avant les infections, les antibiotiques désinfectaient les morsures.
                if (!o.has("infection")) soins.computeIfPresent("antibiotiques", (id, s) -> s.acte() == DESINFECTER ? s.avec("acte", ANTIBIOTIQUE) : s);
                List<Integer> seul = new ArrayList<>(), recoudre = new ArrayList<>();
                for (int t = 0; t < 4; t++) {
                    recoudre.add(num(o, "recoudre" + t, d.recoudre.get(t), 1, JAMAIS));
                }
                for (int t = 0; t < Blessure.TYPES; t++) seul.add(num(o, "seul" + t, d.seul.get(t), 0, 4));
                return new Settings(flag(o, "marques", d.marques), num(o, "guerison", d.guerison, 10, 500),
                        flag(o, "saignement", d.saignement), num(o, "intensite", d.intensite, 1, 3), num(o, "duree", d.duree, 1, 60),
                        num(o, "perte", d.perte, 0, 20), flag(o, "autrui", d.autrui), flag(o, "gants", d.gants),
                        flag(o, "tiers", d.tiers), List.copyOf(seul), flag(o, "desinfectionObligatoire", d.desinfecter), flag(o, "extraire", d.extraire),
                        List.copyOf(recoudre), flag(o, "bouger", d.bouger), num(o, "gestes", d.gestes, 20, 300), num(o, "soignee", d.soignee, 0, 60), flag(o, "balle", d.balle),
                        o.has("etats") ? Etats.fromJson(o.getAsJsonObject("etats")) : d.etats,
                        o.has("garrot") ? Garrot.fromJson(o.getAsJsonObject("garrot")) : d.garrot,
                        o.has("infection") ? Infection.fromJson(o.getAsJsonObject("infection")) : d.infection,
                        o.has("qte") ? Qte.fromJson(o.getAsJsonObject("qte")) : d.qte,
                        Collections.unmodifiableMap(soins));
            } catch (RuntimeException e) {
                PandoraMC.LOGGER.warn("PandoraMC : réglages médicaux illisibles", e);
                return DEFAULT;
            }
        }
    }

    /**
     * Gravité des blessures, fractures et pansements à retirer.
     *
     * @param seuils   quarts de cœur perdus à partir desquels un coup est moyen, grave, très grave ; puis les mêmes pour une balle
     * @param gouttes  les blessures graves gouttent par terre, d'autant plus vite qu'elles sont graves
     * @param ciseaux  une fois la blessure guérie, le pansement reste jusqu'à ce qu'on le coupe
     * @param fracture hauteur de chute, en blocs, qui casse une jambe (0 = jamais)
     * @param ouverte  hauteur de chute d'une fracture ouverte
     * @param boite    ralentissement d'une jambe cassée sans attelle, en %
     */
    public record Etats(List<Integer> seuils, boolean gouttes, boolean ciseaux, int fracture, int ouverte, int boite) {
        public static final Etats DEFAULT = new Etats(List.of(5, 10, 18, 8, 16, 28), true, true, 8, 14, 40);

        /** Gravité de 1 à 4 d'un coup, selon les points de vie perdus. */
        int taille(boolean balle, float degats) {
            int t = 1;
            for (int i = 0; i < 3; i++) if (degats * 2 >= seuils.get(i + (balle ? 3 : 0))) t = i + 2;
            return t;
        }

        /** Gravité de la fracture après cette chute, 0 = rien de cassé. */
        int casse(float hauteur) {
            if (fracture == 0 || hauteur < fracture) return 0;
            if (hauteur < ouverte) return hauteur < (fracture + ouverte) / 2F ? 1 : 2;
            return hauteur < ouverte + 4 ? Blessure.OUVERTE : 4;
        }

        private JsonObject toJson() {
            JsonObject o = new JsonObject();
            for (int i = 0; i < 6; i++) o.addProperty("seuil" + i, seuils.get(i));
            o.addProperty("gouttes", gouttes);
            o.addProperty("ciseaux", ciseaux);
            o.addProperty("fracture", fracture);
            o.addProperty("ouverte", ouverte);
            o.addProperty("boite", boite);
            return o;
        }

        private static Etats fromJson(JsonObject o) {
            Etats d = DEFAULT;
            List<Integer> seuils = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                // Toujours croissants : chaque niveau demande plus que le précédent.
                int min = i % 3 == 0 ? 1 : seuils.get(i - 1) + 1;
                seuils.add(num(o, "seuil" + i, Math.max(min, d.seuils.get(i)), min, 80 + i));
            }
            int fracture = num(o, "fracture", d.fracture, 0, 60);
            return new Etats(List.copyOf(seuils), flag(o, "gouttes", d.gouttes), flag(o, "ciseaux", d.ciseaux),
                    fracture, num(o, "ouverte", Math.max(d.ouverte, fracture + 1), fracture + 1, 80), num(o, "boite", d.boite, 0, 80));
        }
    }

    /**
     * Garrot oublié sur un membre (voir {@link Garrots}).
     *
     * @param actif   le membre noircit
     * @param attente minutes avec le garrot avant que le membre commence à noircir
     * @param noir    minutes pour qu'il soit tout noir, puis empoisonne le joueur
     * @param poison  points de vie perdus par minute une fois le membre tout noir (0 = aucun)
     * @param mortel  ce poison peut tuer
     * @param saigne  les plaies non soignées saignent à nouveau quand on retire le garrot
     */
    public record Garrot(boolean actif, int attente, int noir, int poison, boolean mortel, boolean saigne) {
        public static final Garrot DEFAULT = new Garrot(true, 5, 10, 10, false, true);

        private JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("actif", actif);
            o.addProperty("attente", attente);
            o.addProperty("noir", noir);
            o.addProperty("poison", poison);
            o.addProperty("mortel", mortel);
            o.addProperty("saigne", saigne);
            return o;
        }

        private static Garrot fromJson(JsonObject o) {
            Garrot d = DEFAULT;
            return new Garrot(flag(o, "actif", d.actif), num(o, "attente", d.attente, 1, 120), num(o, "noir", d.noir, 1, 120),
                    num(o, "poison", d.poison, 0, 60), flag(o, "mortel", d.mortel), flag(o, "saigne", d.saigne));
        }
    }

    /**
     * Plaie non désinfectée : elle peut s'infecter, puis rendre malade. Seuls les antibiotiques la soignent alors.
     *
     * @param actif    les plaies peuvent s'infecter
     * @param risques  risque d'une plaie légère, en %, par type de {@link Blessure}
     * @param gravite  risque en plus par niveau de gravité, en %
     * @param attente  minutes sans désinfectant avant que l'infection se déclare
     * @param maladie  minutes d'infection avant que le joueur tombe malade
     * @param perte    points de vie perdus par minute une fois malade (0 = aucun)
     * @param ralentit ralentissement du malade, en %
     * @param mortel   la maladie peut tuer
     */
    public record Infection(boolean actif, List<Integer> risques, int gravite, int attente, int maladie, int perte, int ralentit, boolean mortel) {
        public static final Infection DEFAULT = new Infection(true, List.of(0, 10, 30, 40, 30), 15, 3, 5, 4, 15, false);

        /** Risque de cette plaie, de 0 à 100. */
        public int risque(Blessure b) {
            if (!actif || !b.plaie() || b.a(Blessure.DESINFECTEE)) return 0;
            int base = risques.get(b.type());
            return base == 0 ? 0 : Math.min(100, base + gravite * (b.taille() - 1));
        }

        /** Les mêmes réglages avec une valeur changée (nom du champ), ramenée dans ses limites. */
        public Infection avec(String champ, int valeur) {
            JsonObject o = toJson();
            o.addProperty(champ, valeur);
            return fromJson(o);
        }

        public Infection avec(String champ, boolean valeur) {
            JsonObject o = toJson();
            o.addProperty(champ, valeur);
            return fromJson(o);
        }

        private JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("actif", actif);
            for (int t = 1; t < Blessure.TYPES; t++) o.addProperty("risque" + t, risques.get(t));
            o.addProperty("gravite", gravite);
            o.addProperty("attente", attente);
            o.addProperty("maladie", maladie);
            o.addProperty("perte", perte);
            o.addProperty("ralentit", ralentit);
            o.addProperty("mortel", mortel);
            return o;
        }

        private static Infection fromJson(JsonObject o) {
            Infection d = DEFAULT;
            List<Integer> risques = new ArrayList<>(List.of(0));
            for (int t = 1; t < Blessure.TYPES; t++) risques.add(num(o, "risque" + t, d.risques.get(t), 0, 100));
            return new Infection(flag(o, "actif", d.actif), List.copyOf(risques), num(o, "gravite", d.gravite, 0, 50), num(o, "attente", d.attente, 1, 120),
                    num(o, "maladie", d.maladie, 1, 120), num(o, "perte", d.perte, 0, 60), num(o, "ralentit", d.ralentit, 0, 80), flag(o, "mortel", d.mortel));
        }
    }

    /**
     * Mini-jeux de soin : le soignant réussit le geste à la souris, sur la blessure de l'autre joueur.
     *
     * @param actif   les mini-jeux remplacent l'attente
     * @param seul    aussi pour se soigner soi-même
     * @param actes   gestes concernés, un bit par geste ({@link #DESINFECTER}…)
     * @param zone    largeur des zones à viser, en %
     * @param vitesse vitesse des mouvements, en %
     * @param erreurs nombre d'erreurs qui font rater le soin (0 = jamais)
     * @param temps   secondes pour finir
     * @param douleur points de vie perdus par le blessé à chaque erreur (jamais mortel)
     * @param perdu   l'objet est perdu si le soin est raté
     */
    public record Qte(boolean actif, boolean seul, int actes, int zone, int vitesse, int erreurs, int temps, int douleur, boolean perdu) {
        public static final Qte NORMAL = new Qte(true, false, (1 << ACTES) - 1, 100, 100, 3, 45, 1, false);

        /** Ce geste se joue-t-il en mini-jeu ? */
        public boolean pour(int acte, boolean moi) {
            return actif && (seul || !moi) && (actes >> acte & 1) != 0;
        }

        private JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("actif", actif);
            o.addProperty("seul", seul);
            o.addProperty("actes", actes);
            o.addProperty("nombre", ACTES);
            o.addProperty("zone", zone);
            o.addProperty("vitesse", vitesse);
            o.addProperty("erreurs", erreurs);
            o.addProperty("temps", temps);
            o.addProperty("douleur", douleur);
            o.addProperty("perdu", perdu);
            return o;
        }

        private static Qte fromJson(JsonObject o) {
            Qte d = NORMAL;
            // Les gestes ajoutés depuis cet enregistrement se jouent aussi.
            int connus = (1 << num(o, "nombre", 10, 0, ACTES)) - 1, actes = num(o, "actes", d.actes, 0, d.actes) | d.actes & ~connus;
            return new Qte(flag(o, "actif", d.actif), flag(o, "seul", d.seul), actes,
                    num(o, "zone", d.zone, 50, 200), num(o, "vitesse", d.vitesse, 50, 200), num(o, "erreurs", d.erreurs, 0, 10),
                    num(o, "temps", d.temps, 15, 120), num(o, "douleur", d.douleur, 0, 6), flag(o, "perdu", d.perdu));
        }
    }

    private static boolean flag(JsonObject o, String cle, boolean base) {
        return o.has(cle) ? o.get(cle).getAsBoolean() : base;
    }

    private static int num(JsonObject o, String cle, int base, int min, int max) {
        return o.has(cle) ? Math.clamp(o.get(cle).getAsInt(), min, max) : base;
    }

    private static volatile Settings current = Settings.DEFAULT;
    /** Côté client : appelé quand de nouveaux réglages arrivent (menu ouvert). */
    public static Runnable listener = () -> {};

    private Soins() {}

    public static Settings get() {
        return current;
    }

    /** Effet de base d'un objet, sans les changements du menu Médical. */
    public static Soin base(String id) {
        String type = ItemEdits.typeOf(id);
        if (type.equals("medical")) {
            // Réglé dans Systèmes › Items : ses cœurs et son délai viennent de là ; un objet inconnu soigne tout.
            JsonObject m = ItemEdits.current(id);
            double coeurs = Medical.heal(m);
            return BASE.getOrDefault(id, new Soin(COMPLET, TOUT, Math.clamp(Math.round(coeurs), 1, MARQUES_MAX), 4, true, 0, 3, true, 4, false, Blessure.BANDAGE))
                    .avec("pv", (int) Math.round(coeurs * 2)).avec("secondes", (int) Math.round(Medical.seconds(m)));
        }
        return type.equals("simple") ? BASE.getOrDefault(id, Soin.AUCUN) : Soin.AUCUN;
    }

    /** Effet actuel d'un objet. */
    public static Soin de(String id) {
        Soin change = current.soins().get(id);
        return change != null ? change : base(id);
    }

    /** Effet de cet item, ou null s'il ne soigne rien. */
    @Nullable
    public static Soin de(ItemStack stack) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (stack.isEmpty() || !PandoraMC.MODID.equals(id.getNamespace()) || !ItemEdits.isContent(id.getPath())) return null;
        Soin soin = de(id.getPath());
        return soin.vide() ? null : soin;
    }

    /** Objets montrés dans le menu : ceux du dossier Médical, et tous ceux qui soignent. */
    public static List<String> objets() {
        List<String> liste = new ArrayList<>();
        for (String id : ItemEdits.ids()) {
            if (id.equals(GANTS) || ItemEdits.typeOf(id).equals("block")) continue;
            if ("medical".equals(ItemEdits.tabOf(id)) || current.soins().containsKey(id) || !base(id).vide()) liste.add(id);
        }
        return liste;
    }

    // --- En jeu -----------------------------------------------------------------------------------

    @SubscribeEvent
    public static void onRightClick(PlayerInteractEvent.RightClickItem event) {
        Player soignant = event.getEntity();
        Soin soin = de(event.getItemStack());
        // Le clic est passé juste à côté du blessé : c'est quand même lui qu'on soigne, si on n'a rien à soigner sur soi.
        Player cible = soin != null && current.autrui() && (soin.tiers() && current.tiers()
                || Blessures.marques(soignant).isEmpty() && soignant.getHealth() >= soignant.getMaxHealth()) ? blesseProche(soignant) : null;
        InteractionResult r = commencer(soignant, cible == null ? soignant : cible, event.getItemStack(), event.getHand());
        if (r == null) return;
        event.setCanceled(true);
        event.setCancellationResult(r);
    }

    /** Le joueur blessé, à portée, le plus proche du viseur du soignant ; null s'il n'y en a pas devant lui. */
    @Nullable
    private static Player blesseProche(Player soignant) {
        Player proche = null;
        double mieux = Math.cos(Math.toRadians(35));
        Vec3 oeil = soignant.getEyePosition(), regard = soignant.getLookAngle();
        for (Player p : soignant.level().players()) {
            if (p == soignant || !p.isAlive() || p.isSpectator() || Blessures.marques(p).isEmpty() && Garrots.membres(p).isEmpty()
                    || p.distanceToSqr(soignant) > Actes.PORTEE * Actes.PORTEE || !soignant.hasLineOfSight(p)) continue;
            // Le point du corps le plus proche de la ligne de visée, à la hauteur regardée.
            double h = p.getBbHeight(), loin = Math.max(0.5, p.position().subtract(oeil).horizontalDistance());
            double plat = Math.max(0.1, regard.horizontalDistance());
            Vec3 point = p.position().add(0, Math.clamp(oeil.y + regard.y / plat * loin - p.getY(), 0, h), 0);
            double c = point.subtract(oeil).normalize().dot(regard);
            if (c > mieux) {
                mieux = c;
                proche = p;
            }
        }
        return proche;
    }

    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getTarget() instanceof Player cible) || !current.autrui()) return;
        InteractionResult r = commencer(event.getEntity(), cible, event.getItemStack(), event.getHand());
        if (r == null) return;
        event.setCanceled(true);
        // Un refus est « consommé » aussi : sinon le clic continuerait, et on se soignerait soi-même.
        event.setCancellationResult(InteractionResult.CONSUME);
    }

    /** Des deux côtés ; null si l'item n'est pas un soin. Seul le serveur lance le geste (voir {@link Actes}). */
    @Nullable
    private static InteractionResult commencer(Player soignant, Player cible, ItemStack stack, InteractionHand main) {
        Soin soin = de(stack);
        if (soin == null || soignant.isSpectator()) return null;
        if (soignant.getCooldowns().isOnCooldown(stack.getItem()) || !cible.isAlive() || cible.isSpectator()) return InteractionResult.FAIL;
        if (soignant instanceof ServerPlayer s && Actes.occupe(s)) return InteractionResult.CONSUME;
        boolean moi = soignant == cible;
        List<Blessure> marques = Blessures.marques(cible);
        List<Blessure> possibles = marques.stream().filter(b -> peut(soin, b) && !(moi && tropGrave(soin, b))).toList();
        boolean trop = marques.stream().anyMatch(b -> peut(soin, b));
        Blessure visee = moi ? pire(possibles) : regardee(soignant, cible, possibles);
        // Un garrot serre tout le membre : il se pose sur sa plaie la plus grave.
        if (visee != null && soin.acte() == GARROT) {
            int partie = visee.partie();
            visee = pire(possibles.stream().filter(b -> b.partie() == partie).toList());
        }
        String refus = null;
        // Rendre des cœurs suffit pour un médicament, ou pour un pansement si aucune blessure n'est visible.
        boolean coeurs = soin.pv() > 0 && soin.acte() != ANTIBIOTIQUE && cible.getHealth() < cible.getMaxHealth()
                && (soin.medicament() || soin.acte() == COMPLET || marques.isEmpty());
        // Médicament d'une cure, ou produit d'une dépendance : utile même en pleine santé.
        boolean cure = visee == null && !coeurs && Dependance.listed(stack.getItem());
        String pasCure = cure && cible instanceof ServerPlayer c ? Dependance.refusal(c, stack.getItem()) : null;
        int membre = soin.acte() == SERUM ? Garrots.aPiquer(soignant, cible) : -1;
        if (moi && soin.tiers() && current.tiers()) refus = "Vise un blessé, tout près : cet objet sert à soigner un autre joueur.";
        else if (soin.acte() == SERUM) refus = membre < 0 ? "Ce sérum sert sur un bras ou une jambe noircis par un garrot." : null;
        else if (soin.acte() == ANTIBIOTIQUE && marques.stream().anyMatch(b -> b.infection() > 0)) refus = null;
        else if (visee == null && trop) refus = "C'est trop grave pour te soigner seul : demande à un autre joueur.";
        else if (cure) refus = pasCure;
        else if (visee == null && !coeurs) refus = conseil(soin, marques, moi);
        if (refus != null) {
            dire(soignant, refus);
            return InteractionResult.FAIL;
        }
        if (soignant instanceof ServerPlayer s && cible instanceof ServerPlayer c) Actes.commencer(s, c, main, stack.getItem(), soin, visee, membre);
        return InteractionResult.CONSUME;
    }

    @Nullable
    private static Blessure pire(List<Blessure> marques) {
        return marques.stream().max(Comparator.comparingInt(Blessures::gravite)).orElse(null);
    }

    /** La blessure que le soignant regarde sur l'autre joueur : la plus proche de son viseur. */
    @Nullable
    private static Blessure regardee(Player soignant, Player cible, List<Blessure> marques) {
        Vec3 oeil = soignant.getEyePosition().subtract(cible.position()), regard = soignant.getLookAngle();
        Impact.Pose pose = Blessures.pose(cible, cible.yBodyRot);
        return marques.stream().min(Comparator.comparingDouble(b -> {
            Vector3f p = Impact.placer(pose, b.partie()).transformPosition(Impact.local(new Impact.Point(b.partie(), b.face(), b.u(), b.v())));
            return -new Vec3(p.x, p.y, p.z).subtract(oeil).normalize().dot(regard);
        })).orElse(null);
    }

    /** Pourquoi cet objet ne sert à rien maintenant, et quoi faire. */
    private static String conseil(Soin soin, List<Blessure> marques, boolean moi) {
        if (soin.acte() == ANTIBIOTIQUE) return "Les antibiotiques servent quand une plaie est infectée.";
        if (soin.acte() == DESINFECTER && marques.stream().anyMatch(b -> b.infection() > 0)) return "Trop tard pour désinfecter : il faut des antibiotiques.";
        if (soin.medicament() || marques.isEmpty()) return moi ? "Tu es déjà en pleine santé." : "Ce joueur est déjà en pleine santé.";
        if (soin.acte() == GARROT) return "Un garrot sert sur un bras ou une jambe qui saigne.";
        Blessure pire = null;
        for (Blessure b : marques) {
            if (etape(b) < 0) continue;
            if (pire == null || (soin.type(b.type()) ? 100 : 0) + Blessures.gravite(b) > (soin.type(pire.type()) ? 100 : 0) + Blessures.gravite(pire)) pire = b;
        }
        if (soin.acte() == RETIRER) return pire == null ? "Attends que la blessure cicatrise." : "Aucun pansement n'est prêt à être retiré.";
        if (pire == null) return "Les blessures sont déjà soignées.";
        if (etape(pire) == soin.acte() && soin.type(pire.type())) return "Cette blessure est trop grave pour cet objet.";
        return "Il faut d'abord " + suite(pire) + ".";
    }

    /** Blessures traitées en plus grâce aux gants. */
    static int bonus(Player soignant) {
        Item gants = ItemEdits.item(GANTS);
        return current.gants() && gants != null && soignant.isHolding(gants) ? 1 : 0;
    }

    static void dire(Player player, String texte) {
        if (player instanceof ServerPlayer) player.displayClientMessage(Component.literal(texte), true);
    }

    // --- Sauvegarde -------------------------------------------------------------------------------

    private static final class Data extends SavedData {
        private String json = "";

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(
                    new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_medical");
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data data = new Data();
            data.json = tag.getString("Reglages");
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putString("Reglages", json);
            return tag;
        }
    }

    // --- Réseau -----------------------------------------------------------------------------------

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String path) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, path));
    }

    /** Serveur → client : les réglages. */
    public record AllPayload(String json) implements CustomPacketPayload {
        public static final Type<AllPayload> TYPE = Soins.type("medical_reglages");
        public static final StreamCodec<ByteBuf, AllPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 15), AllPayload::json, AllPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un administrateur actualise les réglages. */
    public record SavePayload(String json) implements CustomPacketPayload {
        public static final Type<SavePayload> TYPE = Soins.type("medical_actualiser");
        public static final StreamCodec<ByteBuf, SavePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 15), SavePayload::json, SavePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Client → serveur : un administrateur se pose une blessure d'essai.
     *
     * @param marque type de blessure, plus 8 fois la gravité (0 = au hasard) ; -1 les enlève toutes
     */
    public record EssaiPayload(int marque) implements CustomPacketPayload {
        public static final Type<EssaiPayload> TYPE = Soins.type("medical_essai");
        public static final StreamCodec<ByteBuf, EssaiPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, EssaiPayload::marque, EssaiPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(Actes.Payload.TYPE, Actes.Payload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> Actes.receveur.accept(p)));
        registrar.playToClient(Actes.Suivi.TYPE, Actes.Suivi.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> Actes.suiveur.accept(p)));
        registrar.playToServer(Actes.Jeu.TYPE, Actes.Jeu.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) Actes.jouer(player, p);
        }));
        registrar.playToClient(AllPayload.TYPE, AllPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            current = Settings.fromJson(p.json());
            listener.run();
        }));
        registrar.playToServer(SavePayload.TYPE, SavePayload.STREAM_CODEC, Soins::enregistrer);
        registrar.playToServer(EssaiPayload.TYPE, EssaiPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player && admin(player)) Blessures.essayer(player, p.marque());
        }));
    }

    private static boolean admin(ServerPlayer player) {
        if (ItemEditsNetwork.canEdit(player)) return true;
        dire(player, "Seuls les administrateurs peuvent modifier le système médical.");
        return false;
    }

    private static void enregistrer(SavePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || !admin(player)) return;
            current = Settings.fromJson(payload.json());
            Data data = Data.get(player.server);
            data.json = current.toJson();
            data.setDirty();
            PandoraMC.LOGGER.info("PandoraMC : {} a actualisé le système médical", player.getGameProfile().getName());
            PacketDistributor.sendToAllPlayers(new AllPayload(data.json));
            Blessures.actualiser(player.server);
        });
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        current = Settings.fromJson(Data.get(event.getServer()).json);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        current = Settings.DEFAULT;
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, new AllPayload(current.toJson()));
    }
}
