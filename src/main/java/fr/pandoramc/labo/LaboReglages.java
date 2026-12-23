package fr.pandoramc.labo;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEditsNetwork;
import fr.pandoramc.dependance.Dependance;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jetbrains.annotations.Nullable;

/**
 * Réglages des drogues (F6 › Systèmes › Drogue) : quels objets en sont, leurs effets, les qualités, et chaque machine du labo.
 * Les objets lus ici ne changent jamais : un nouveau réglage remplace tout d'un coup.
 */
public final class LaboReglages {
    /** Pages du menu. Les quatre premières ont aussi (ou seulement) leurs propres listes. */
    public static final String[] PAGES = {"Général", "Drogues", "Effets", "Qualités", "Séchoir", "Sachet", "Broyeur", "Cuve", "Presse", "Alambic"};
    public static final int MAX_DROGUES = 40;

    /** Un réglage : sa page, son nom, sa valeur de départ, ses limites, son pas et son unité. De 0 à 1 : un interrupteur. */
    public enum Cle {
        ACTIF(0, "Drogues et labo", 1),
        YEUX(0, "Yeux brillants pour les autres", 1),
        SAUT(0, "Flottement : vrai saut", 1),
        FORCE(0, "Force des hallucinations", 100, 0, 150, 10, " %"),
        FOND(0, "Lueur de fond", 45, 0, 100, 5, " %"),
        EFFETS_MAX(0, "Effets en même temps", 3, 1, 7, 1, ""),
        DUREE_MAX(0, "Durée maximum", 30, 1, 240, 1, " min"),
        CUMUL(0, "Temps gardé si on en reprend", 50, 0, 100, 10, " %"),
        DEGATS(0, "Mauvais trip : dégâts par min", 0, 0, 20, 1, " demi-cœur"),
        SECHOIR_ACTIF(4, "Séchoir utilisable", 1),
        VENTILATEUR_COURANT(4, "Ventilateur : courant requis", 1),
        SECHAGE(4, "Durée du séchage", 8, 1, 240, 1, " min"),
        VENTILATEUR(4, "Durée avec le ventilateur", 50, 10, 100, 5, " %"),
        RETOURNER(4, "Temps pour retourner", 60, 10, 600, 10, " s"),
        OUBLI(4, "Perte si oublié après", 10, 1, 600, 1, " min"),
        MOISI(4, "Un chapeau humide moisit en", 20, 1, 600, 1, " min"),
        REPRISES(4, "Retours possibles au séchoir", 2, 0, 9, 1, ""),
        CONSO_VENTILATEUR(4, "Ventilateur : consommation", 2, 0, 100, 1, " x 0,1 L/h"),
        SACHET_ACTIF(5, "Ensachage possible", 1),
        SACHET_CHAPEAUX(5, "Quantité par sachet", 3, 1, 3, 1, ""),
        SACHET_LARGE(5, "Ouverture du sachet", 100, 50, 200, 10, " %"),
        MAL_FERME(5, "Mal fermé : s'abîme en", 30, 1, 600, 1, " min"),
        BROYEUR_ACTIF(6, "Broyeur utilisable", 1),
        BROYEUR_CHAPEAUX(6, "Quantité à mettre", 3, 1, 3, 1, ""),
        POUDRE(6, "Quantité si c'est parfait", 3, 1, 16, 1, ""),
        TOURS(6, "Tours de manivelle", 10, 3, 40, 1, ""),
        BROYEUR_VITESSE(6, "Vitesse demandée", 100, 50, 200, 10, " %"),
        BROYEUR_ZONE(6, "Taille de la zone verte", 100, 40, 200, 10, " %"),
        REPOS(6, "Refroidissement si trop vite", 60, 0, 600, 10, " s"),
        CUVE_ACTIF(7, "Cuve utilisable", 1),
        CUVE_COURANT(7, "Courant requis", 1),
        CUVE_INGREDIENTS(7, "Ingrédients au maximum", 2, 1, 2, 1, ""),
        CUVE_DUREE(7, "Passage des couleurs", 14, 5, 60, 1, " s"),
        CUVE_ZONE(7, "Précision demandée", 100, 40, 300, 10, " %"),
        CUVE_MAUVAIS(7, "Trop tard : mauvais trip", 40, 0, 100, 5, " %"),
        FLAQUE(7, "Sol glissant si ça déborde", 30, 0, 300, 5, " s"),
        CONSO_CUVE(7, "Consommation en marche", 8, 0, 100, 1, " x 0,1 L/h"),
        PRESSE_ACTIF(8, "Presse utilisable", 1),
        PRESSE_DOSES(8, "Quantité à mettre", 3, 1, 3, 1, ""),
        PRESSE_EFFETS(8, "Effets par pastille au maximum", 1, 1, 2, 1, ""),
        PRESSE_VITESSE(8, "Vitesse du levier", 100, 40, 200, 10, " %"),
        PRESSE_ZONE(8, "Taille de la zone verte", 100, 40, 200, 10, " %"),
        PASTILLES(8, "Quantité si c'est parfait", 4, 1, 16, 1, ""),
        ALAMBIC_ACTIF(9, "Alambic utilisable", 1),
        ALAMBIC_COURANT(9, "Courant requis", 1),
        ALAMBIC_ECLATE(9, "Peut éclater", 1),
        ALAMBIC_DOSES(9, "Quantité à mettre", 3, 1, 3, 1, ""),
        ALAMBIC_DUREE(9, "Durée de la distillation", 45, 10, 300, 5, " s"),
        ALAMBIC_ZONE(9, "Taille de la zone verte", 100, 40, 200, 10, " %"),
        SECOURS(9, "Temps pour ouvrir la vanne", 3, 1, 15, 1, " s"),
        FUMEE(9, "Fumée si ça éclate", 30, 0, 300, 5, " s"),
        FIOLES(9, "Quantité si c'est parfait", 2, 1, 16, 1, ""),
        ODEUR(9, "Attire les monstres à", 24, 0, 64, 4, " blocs"),
        CONSO_ALAMBIC(9, "Consommation en marche", 15, 0, 100, 1, " x 0,1 L/h");

        public final int page, base, min, max, pas;
        public final String nom, unite;

        Cle(int page, String nom, int base, int min, int max, int pas, String unite) {
            this.page = page;
            this.nom = nom;
            this.base = base;
            this.min = min;
            this.max = max;
            this.pas = pas;
            this.unite = unite;
        }

        /** Un interrupteur. */
        Cle(int page, String nom, int base) {
            this(page, nom, base, 0, 1, 1, "");
        }

        String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** Valeur actuelle sur ce serveur. */
        public int val() {
            return current.cles.getOrDefault(this, base);
        }

        public boolean oui() {
            return val() > 0;
        }

        public boolean interrupteur() {
            return min == 0 && max == 1;
        }

        /** Valeur actuelle, en fraction de 100 %. */
        public float pct() {
            return val() / 100F;
        }
    }

    /**
     * Un objet demandé ou donné par une machine : sa page, son nom, combien de choix au maximum (1 : un seul, c'est ce qu'on obtient)
     * et les objets de départ. {@code vide} : la liste peut être vide.
     */
    public enum Objet {
        SECHOIR_ENTREE(4, "À faire sécher", 5, false, Labo.FRAIS),
        SECHOIR_SORTIE(4, "Une fois sec", 1, false, Labo.SECHE),
        SECHOIR_AIDE(4, "Pour sécher plus vite", 5, true, Labo.VENTILATEUR),
        SECHOIR_HUMIDE(4, "Repris trop tôt", 1, false, Labo.HUMIDE),
        SACHET_VIDE(5, "À tenir en main", 5, false, Labo.SACHET),
        SACHET_ENTREE(5, "À mettre dedans", 5, false, Labo.SECHE),
        SACHET_SORTIE(5, "Ce qu'on obtient", 1, false, Labo.SACHET_PLEIN),
        BROYEUR_ENTREE(6, "À broyer", 5, false, Labo.SECHE),
        BROYEUR_SORTIE(6, "Ce qu'on obtient", 1, false, Labo.POUDRE),
        CUVE_ENTREE(7, "À verser en premier", 5, false, Labo.POUDRE),
        CUVE_SORTIE(7, "Ce qu'on obtient", 1, false, Labo.MELANGE),
        PRESSE_ENTREE(8, "À presser", 5, false, Labo.MELANGE),
        PRESSE_SORTIE(8, "Ce qu'on obtient", 1, false, Labo.PASTILLE),
        ALAMBIC_ENTREE(9, "À distiller", 5, false, Labo.MELANGE),
        ALAMBIC_SORTIE(9, "Ce qu'on obtient", 1, false, Labo.FIOLE),
        ALAMBIC_REPARER(9, "Pour le réparer (il faut tout)", 5, true, Labo.TUYAU, Labo.RUBAN);

        /** Produits finis : ceux qui se prennent et se vendent. */
        public static final List<Objet> FINIS = List.of(SACHET_SORTIE, PRESSE_SORTIE, ALAMBIC_SORTIE);

        public final int page, max;
        public final String nom;
        public final boolean vide;
        public final List<String> base;

        Objet(int page, String nom, int max, boolean vide, String... base) {
            this.page = page;
            this.nom = nom;
            this.max = max;
            this.vide = vide;
            this.base = java.util.Arrays.stream(base).map(b -> PandoraMC.MODID + ":" + b).toList();
        }

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** Ce que cette étape donne ensuite à d'autres machines. */
        public List<Objet> suivants() {
            return switch (this) {
                case SECHOIR_SORTIE -> List.of(SACHET_ENTREE, BROYEUR_ENTREE);
                case BROYEUR_SORTIE -> List.of(CUVE_ENTREE);
                case CUVE_SORTIE -> List.of(PRESSE_ENTREE, ALAMBIC_ENTREE);
                default -> List.of();
            };
        }

        /** Les objets choisis sur ce serveur. */
        public List<String> ids() {
            return current.objets.getOrDefault(this, base);
        }

        public boolean est(ItemStack s) {
            return !s.isEmpty() && ids().contains(BuiltInRegistries.ITEM.getKey(s.getItem()).toString());
        }

        /** Le premier objet choisi (celui de départ s'il n'existe plus). */
        public ItemStack pile(int n) {
            for (String id : ids()) {
                Item i = BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
                if (i != net.minecraft.world.item.Items.AIR) return new ItemStack(i, n);
            }
            return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(base.get(0))), n);
        }

        public ItemStack pile() {
            return pile(1);
        }

        /** « Chapeau séché ou Pomme », dans la langue du joueur. */
        public MutableComponent noms(String lien) {
            MutableComponent c = Component.empty();
            int n = 0;
            for (String id : ids()) {
                if (n++ > 0) c.append(lien);
                c.append(new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id))).getHoverName());
            }
            return c;
        }

        /** Ce produit sort d'une machine en ce moment. */
        public static boolean fini(String id) {
            return FINIS.stream().anyMatch(o -> o.ids().contains(id));
        }
    }

    /** Une hallucination : son nom, ce qui la donne dans la cuve, sa couleur, où s'arrêter (0 à 100) et sa force. */
    public static final class PourEffet {
        public String nom;
        public boolean actif = true;
        public List<String> ingredients = new ArrayList<>();
        public int couleur, place, force = 100;

        public PourEffet(Effet e) {
            nom = e.baseNom;
            if (!e.baseIngredient.isEmpty()) ingredients.add(PandoraMC.MODID + ":" + e.baseIngredient);
            couleur = e.baseCouleur;
            place = Math.round(e.basePlace * 100);
        }
    }

    /** Une qualité : son nom, sa couleur, la note moyenne qu'il faut (en centièmes) et la durée des effets. */
    public static final class PourQualite {
        public String nom;
        public int couleur, seuil, duree;

        public PourQualite(Qualite q) {
            nom = q.baseNom;
            couleur = q.baseCouleur;
            seuil = q.baseSeuil;
            duree = q.baseDuree;
        }
    }

    /** Un objet qui fait halluciner : {@code effets} vide = ceux du mélange. Les points de dépendance sont gardés par {@link Dependance}. */
    public static final class Drogue {
        public final String item;
        public boolean actif = true;
        public int minutes, force = 100, points;
        public List<String> effets = new ArrayList<>();
        public String message = "";

        public Drogue(String item, int minutes) {
            this.item = item;
            this.minutes = minutes;
        }
    }

    /** Tous les réglages. Le menu en modifie une copie. */
    public static final class Regles {
        public final Map<Cle, Integer> cles = new EnumMap<>(Cle.class);
        public final Map<Objet, List<String>> objets = new EnumMap<>(Objet.class);
        public final Map<Effet, PourEffet> effets = new EnumMap<>(Effet.class);
        public final Map<Qualite, PourQualite> qualites = new EnumMap<>(Qualite.class);
        public final Map<String, Drogue> drogues = new LinkedHashMap<>();

        public Regles() {
            for (Cle c : Cle.values()) cles.put(c, c.base);
            for (Objet x : Objet.values()) objets.put(x, new ArrayList<>(x.base));
            for (Effet e : Effet.values()) effets.put(e, new PourEffet(e));
            for (Qualite q : Qualite.values()) qualites.put(q, new PourQualite(q));
            drogue(Labo.SACHET_PLEIN, 2);
            drogue(Labo.PASTILLE, 4);
            drogue(Labo.FIOLE, 6);
        }

        private void drogue(String id, int minutes) {
            Drogue d = new Drogue(PandoraMC.MODID + ":" + id, minutes);
            d.points = Dependance.POINTS_LABO.getOrDefault(d.item, 0);
            drogues.put(d.item, d);
        }
    }

    private static volatile Regles current = new Regles();
    /** Côté client : appelé quand de nouveaux réglages arrivent (menu ouvert). */
    public static Runnable listener = () -> {};

    private LaboReglages() {}

    static PourEffet effet(Effet e) {
        return current.effets.get(e);
    }

    static PourQualite qualite(Qualite q) {
        return current.qualites.get(q);
    }

    /** Les réglages de cet objet s'il fait halluciner en ce moment, sinon null. */
    @Nullable
    public static Drogue drogue(Item item) {
        Drogue d = Cle.ACTIF.oui() ? current.drogues.get(BuiltInRegistries.ITEM.getKey(item).toString()) : null;
        return d != null && d.actif ? d : null;
    }

    /** Copie à modifier dans le menu, avec les points de dépendance. */
    public static Regles copie() {
        Regles r = fromJson(toJson(current, false));
        for (Drogue d : r.drogues.values()) d.points = Dependance.get().pointsDrogue(d.item);
        return r;
    }

    /** {@code points} : avec les points de dépendance (pour l'envoi au serveur). */
    public static String toJson(Regles r, boolean points) {
        JsonObject o = new JsonObject();
        r.cles.forEach((c, v) -> o.addProperty(c.id(), v));
        JsonObject objets = new JsonObject();
        r.objets.forEach((x, l) -> objets.add(x.id(), liste(l)));
        o.add("objets", objets);
        JsonObject effets = new JsonObject();
        r.effets.forEach((e, x) -> {
            JsonObject j = new JsonObject();
            j.addProperty("nom", x.nom);
            j.addProperty("actif", x.actif);
            j.add("ingredients", liste(x.ingredients));
            j.addProperty("couleur", x.couleur);
            j.addProperty("place", x.place);
            j.addProperty("force", x.force);
            effets.add(e.id(), j);
        });
        o.add("effets", effets);
        JsonObject qualites = new JsonObject();
        r.qualites.forEach((q, x) -> {
            JsonObject j = new JsonObject();
            j.addProperty("nom", x.nom);
            j.addProperty("couleur", x.couleur);
            j.addProperty("seuil", x.seuil);
            j.addProperty("duree", x.duree);
            qualites.add(q.id(), j);
        });
        o.add("qualites", qualites);
        JsonObject drogues = new JsonObject();
        r.drogues.forEach((id, d) -> {
            JsonObject j = new JsonObject();
            j.addProperty("actif", d.actif);
            j.addProperty("minutes", d.minutes);
            j.addProperty("force", d.force);
            j.add("effets", liste(d.effets));
            j.addProperty("message", d.message);
            if (points) j.addProperty("points", d.points);
            drogues.add(id, j);
        });
        o.add("drogues", drogues);
        return o.toString();
    }

    private static JsonArray liste(List<String> l) {
        JsonArray a = new JsonArray();
        l.forEach(a::add);
        return a;
    }

    /** Lit les réglages ; ce qui manque ou dépasse est ramené aux valeurs de base ou aux limites. */
    public static Regles fromJson(String json) {
        Regles r = new Regles();
        try {
            JsonObject o = json == null || json.isBlank() ? new JsonObject() : JsonParser.parseString(json).getAsJsonObject();
            for (Cle c : Cle.values()) r.cles.put(c, nombre(o, c.id(), c.base, c.min, c.max));
            JsonObject objets = objet(o, "objets");
            for (Objet x : Objet.values()) {
                if (!objets.has(x.id())) continue;
                List<String> l = textes(objets, x.id(), x.max).stream().filter(i -> ResourceLocation.tryParse(i) != null).toList();
                if (!l.isEmpty() || x.vide) r.objets.put(x, new ArrayList<>(l));
            }
            JsonObject effets = objet(o, "effets");
            for (Effet e : Effet.values()) {
                PourEffet x = r.effets.get(e);
                JsonObject j = objet(effets, e.id());
                x.nom = texte(j, "nom", x.nom, 20);
                x.actif = nombre(j, "actif", 1, 0, 1) > 0;
                if (j.has("ingredients")) x.ingredients = new ArrayList<>(textes(j, "ingredients", 8).stream().filter(i -> ResourceLocation.tryParse(i) != null).toList());
                x.couleur = nombre(j, "couleur", x.couleur, 0, 0xFFFFFF);
                x.place = nombre(j, "place", x.place, 10, 97);
                x.force = nombre(j, "force", x.force, 0, 200);
            }
            JsonObject qualites = objet(o, "qualites");
            int avant = 0;
            for (Qualite q : Qualite.values()) {
                PourQualite x = r.qualites.get(q);
                JsonObject j = objet(qualites, q.id());
                x.nom = texte(j, "nom", x.nom, 20);
                x.couleur = nombre(j, "couleur", x.couleur, 0, 0xFFFFFF);
                x.seuil = q.ordinal() == 0 ? 0 : Math.max(avant, nombre(j, "seuil", x.seuil, 100, 300));   // toujours dans l'ordre
                x.duree = nombre(j, "duree", x.duree, 10, 500);
                avant = x.seuil;
            }
            if (o.has("drogues")) {
                r.drogues.clear();
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("drogues").entrySet()) {
                    if (ResourceLocation.tryParse(e.getKey()) == null || r.drogues.size() >= MAX_DROGUES) continue;
                    JsonObject j = e.getValue().getAsJsonObject();
                    Drogue d = new Drogue(e.getKey(), nombre(j, "minutes", 2, 1, 240));
                    d.actif = nombre(j, "actif", 1, 0, 1) > 0;
                    d.force = nombre(j, "force", 100, 10, 200);
                    d.points = nombre(j, "points", 0, 0, Dependance.MAX);
                    d.message = texte(j, "message", "", 60);
                    for (String id : textes(j, "effets", 7)) if (Effet.parId(id) != null && !d.effets.contains(id)) d.effets.add(id);
                    r.drogues.put(d.item, d);
                }
            } else {
                // Réglages d'avant : une durée par produit du labo.
                String[] cles = {"sachet_effet", "pastille_effet", "fiole_effet"};
                int i = 0;
                for (Drogue d : r.drogues.values()) d.minutes = nombre(o, cles[i++], d.minutes, 1, 240);
            }
        } catch (RuntimeException e) {
            PandoraMC.LOGGER.warn("PandoraMC : réglages des drogues illisibles", e);
        }
        return r;
    }

    private static JsonObject objet(JsonObject o, String k) {
        return o.has(k) ? o.getAsJsonObject(k) : new JsonObject();
    }

    /** Un nombre dans ses limites ; vrai et faux valent 1 et 0. */
    private static int nombre(JsonObject o, String k, int base, int min, int max) {
        if (!o.has(k)) return base;
        JsonPrimitive v = o.getAsJsonPrimitive(k);
        return Math.clamp(v.isBoolean() ? v.getAsBoolean() ? 1 : 0 : v.getAsInt(), min, max);
    }

    private static String texte(JsonObject o, String k, String base, int max) {
        String t = o.has(k) ? o.get(k).getAsString().strip() : base;
        return t.isEmpty() ? base : t.length() > max ? t.substring(0, max) : t;
    }

    private static List<String> textes(JsonObject o, String k, int max) {
        List<String> out = new ArrayList<>();
        if (o.has(k)) for (JsonElement e : o.getAsJsonArray(k)) if (out.size() < max && !out.contains(e.getAsString())) out.add(e.getAsString());
        return out;
    }

    static class Data extends SavedData {
        private String json = "";

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_labo");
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

    /** Dans les deux sens : le serveur envoie les réglages, un administrateur les actualise. */
    public record Tout(String json) implements CustomPacketPayload {
        public static final Type<Tout> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "labo_reglages"));
        public static final StreamCodec<ByteBuf, Tout> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.stringUtf8(1 << 16), Tout::json, Tout::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1");
        r.playBidirectional(Tout.TYPE, Tout.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) {
                current = fromJson(p.json());
                listener.run();
                return;
            }
            if (!ItemEditsNetwork.canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier les drogues."), true);
                return;
            }
            Regles neuf = fromJson(p.json());
            // Un objet retiré de la liste ne rend plus dépendant non plus.
            Map<String, Integer> points = new LinkedHashMap<>();
            for (String id : current.drogues.keySet()) points.put(id, 0);
            for (Drogue d : neuf.drogues.values()) points.put(d.item, d.points);
            Dependance.pointsDrogues(player.server, points);
            current = neuf;
            Data data = Data.get(player.server);
            data.json = toJson(current, false);
            data.setDirty();
            PandoraMC.LOGGER.info("PandoraMC : {} a actualisé les réglages des drogues", player.getGameProfile().getName());
            PacketDistributor.sendToAllPlayers(new Tout(data.json));
        }));
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        current = fromJson(Data.get(event.getServer()).json);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        current = new Regles();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, new Tout(toJson(current, false)));
    }
}
