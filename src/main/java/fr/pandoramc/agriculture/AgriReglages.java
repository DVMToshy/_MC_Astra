package fr.pandoramc.agriculture;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEditsNetwork;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Réglages de l'agriculture (F6 › Systèmes › Agriculture). Chaque page a des fiches (une plante, un bac…), chaque fiche des nombres.
 * Le menu se dessine tout seul à partir de cette liste : un réglage de plus = un {@link Param} de plus.
 */
public final class AgriReglages {
    /** Un nombre réglable. De 0 à 1 : un interrupteur. {@code choix} : des noms à la place des nombres. */
    public record Param(String id, String nom, int base, int min, int max, int pas, String unite, String... choix) {
        public boolean interrupteur() {
            return min == 0 && max == 1 && choix.length == 0;
        }

        /** Cette valeur comme on la lit : « 1,5 L/h », « Forte », « jamais ». */
        public String texte(int v) {
            if (choix.length > 0) return choix[Math.clamp(v, 0, choix.length - 1)];
            if (v == 0 && (id.startsWith("mort_") || id.equals("fuite") || id.equals("usure"))) return "jamais";
            if (unite.equals(DUREE)) return v < 60 ? v + " s" : v / 60 + " min" + (v % 60 == 0 ? "" : " " + v % 60);
            if (unite.equals(LH) || unite.equals(SEC) || unite.equals(LMIN)) return v == 0 ? "aucun" : v / 10 + "," + v % 10 + unite;
            return v + unite;
        }
    }

    /** Une plante, un bac… {@code icone} : id de l'item montré. */
    public record Fiche(String id, String nom, String icone, List<Param> params) {}

    public record Page(String id, String nom, String icone, List<Fiche> fiches) {}

    /** Unités comptées en dixièmes : « 4 » s'affiche « 0,4 L/h ». */
    public static final String LH = " L/h";
    public static final String SEC = " s";
    public static final String LMIN = " L/min";
    /** Compté en secondes, affiché en minutes : « 1 min 30 ». */
    public static final String DUREE = " secondes";
    public static final List<Page> PAGES = pages();
    private static final Map<String, Param> PARAMS = new LinkedHashMap<>();
    private static volatile Map<String, Integer> current;
    /** Côté client : appelé quand de nouveaux réglages arrivent (menu ouvert). */
    public static Runnable listener = () -> {};

    static {
        for (Page p : PAGES) for (Fiche f : p.fiches) for (Param x : f.params) PARAMS.put(cle(p.id, f.id, x.id), x);
        current = base();
    }

    private AgriReglages() {}

    private static Param oui(String id, String nom, boolean base) {
        return new Param(id, nom, base ? 1 : 0, 0, 1, 1, "");
    }

    private static List<Page> pages() {
        List<Page> l = new ArrayList<>();
        l.add(new Page("general", "Général", "arrosoir", List.of(new Fiche("tout", "Général", "arrosoir", List.of(
                oui("actif", "Agriculture active", true),
                oui("mini_jeux", "Récolte à réussir", true),
                oui("hors_ligne", "Pousse même loin du bac", true),
                oui("pluie", "La pluie arrose", true),
                new Param("pluie_duree", "La pluie remplit un bac en", 60, 10, 1800, 10, DUREE),
                new Param("mort_pluie", "Pluie : noie les plantes après", 12, 0, 240, 1, " min"),
                new Param("mort_gel", "Neige : gèle les plantes après", 6, 0, 240, 1, " min"),
                oui("eau_sale", "L’eau non filtrée rend malade", true),
                oui("bocal", "Mycélium : bocal vide demandé", true),
                oui("sachet", "Graines : sachet vide demandé", true),
                oui("sachet_jeu", "Graines : sachet à remplir", true),
                new Param("sachet_bonus", "Sachet parfait : graines en plus", 1, 0, 16, 1, ""),
                oui("auto_note", "Arrosage auto : jamais parfait", true),
                oui("infos", "Fiche du bac à l’écran", true),
                oui("mort_absent", "Mort possible joueur absent", false),
                new Param("vitesse", "Vitesse de pousse", 100, 10, 2000, 10, " %"),
                new Param("nuit", "Pousse la nuit sans lampe", 40, 0, 100, 5, " %"),
                new Param("tenue", "Un bac plein tient", 60, 5, 1440, 5, " min"),
                new Param("auto_niveau", "Arrosage auto : garde l’eau à", 60, 20, 90, 5, " %"),
                new Param("sans_courant", "Hydroponique en panne, sèche", 400, 100, 2000, 50, " %"),
                new Param("mort_sec", "Mort à sec après", 5, 0, 240, 1, " min"),
                new Param("mort_noye", "Mort noyée après", 10, 0, 240, 1, " min"),
                new Param("mort_brule", "Mort brûlée après", 10, 0, 240, 1, " min"),
                new Param("mort_pale", "Mort sans lumière après", 20, 0, 240, 1, " min"),
                new Param("mort_malade", "Mort de maladie après", 10, 0, 240, 1, " min"),
                new Param("graines", "Graines par légume mûr", 2, 1, 16, 1, ""),
                new Param("graine_rendue", "Graine rendue à la récolte", 35, 0, 100, 5, " %"),
                new Param("semer_cadence", "Semer : un plant toutes les", 5, 1, 50, 1, SEC),
                new Param("terreau", "Terreau épuisé après", 3, 0, 50, 1, " récoltes"),
                new Param("cueillir_geste", "Plants récoltés par geste", 4, 1, 32, 1, ""),
                new Param("bocal_plants", "Plants par bocal de mycélium", 8, 1, 32, 1, ""),
                new Param("arrosoir", "Un arrosoir remplit", 4, 1, 32, 1, " bacs"),
                new Param("zone", "Taille de la zone verte", 100, 40, 300, 10, " %"))))));
        l.add(new Page("plantes", "Plantes", "graines_tomate", Arrays.stream(Plante.values()).map(p -> new Fiche(p.id(), p.nom, p.recolte, List.of(
                oui("actif", "Peut être semée", true),
                new Param("lumiere", "Lumière", p.lumiere, 0, 2, 1, "", "Ombre", "Moyenne", "Forte"),
                new Param("minutes", "Durée de pousse", p.minutes, 1, 1440, 1, " min"),
                new Param("eau", "Eau bue", p.eau, 0, 400, 10, " %"),
                new Param("min", "Récolte minimum", p.min, 0, 64, 1, ""),
                new Param("max", "Récolte maximum", p.max, 1, 64, 1, ""),
                new Param("maladie", "Risque de maladie", p.maladie, 0, 100, 1, " %")))).toList()));
        l.add(new Page("bacs", "Bacs", "bac_en_bois", Arrays.stream(Bac.values()).map(b -> new Fiche(b.id(), b.nom, b.id(), List.of(
                oui("actif", "Utilisable", true),
                new Param("conso", "Courant", b.conso, 0, 200, 1, LH),
                new Param("vitesse", "Vitesse de pousse", b.vitesse, 10, 500, 5, " %"),
                new Param("seche", "Sèche à la vitesse", b.seche, 0, 500, 1, " %"),
                new Param("soleil", "Séchage en plein soleil", b.soleil, 0, 500, 10, " %"),
                new Param("maladie", "Risque de maladie", b.maladie, 0, 500, 10, " %")))).toList()));
        l.add(new Page("lampes", "Lampes", "lampe_au_sodium", materiels(Materiel.Genre.LAMPE).map(m -> new Fiche(m.id(), m.nom, m.id(), List.of(
                oui("actif", "Utilisable", true),
                new Param("lumiere", "Lumière", m.lumiere, 0, 2, 1, "", "Aucune", "Moyenne", "Forte"),
                new Param("bacs", "Blocs de bac éclairés", m.bacs, 1, 32, 1, ""),
                new Param("conso", "Courant", m.conso, 0, 200, 1, LH),
                new Param("vitesse", "Pousse plus vite de", m.vitesse, 0, 500, 5, " %"),
                new Param("seche", "Sèche plus vite de", m.seche, 0, 500, 5, " %"),
                new Param("grille", "Grille, risque par heure", m.grille, 0, 100, 1, " %")))).toList()));
        List<Fiche> arrosage = new ArrayList<>(materiels(Materiel.Genre.ARROSAGE).map(m -> {
            List<Param> p = new ArrayList<>(List.of(oui("actif", "Utilisable", true), new Param("conso", "Courant", m.conso, 0, 200, 1, LH)));
            if (m.bacs > 0) p.add(new Param("bacs", "Blocs de bac arrosés", m.bacs, 1, 64, 1, ""));
            if (m.reserve > 0) p.add(new Param("reserve", "Réserve pleine", m.reserve, 1, 500, 1, " bacs"));
            if (m.bacs > 0) p.add(new Param("perte", "Eau perdue", m.perte, 0, 500, 10, " %"));
            if (m == Materiel.CUVE_A_POMPE) p.add(new Param("longueur", "Tuyaux, longueur max", 64, 4, 512, 4, " blocs"));
            if (m == Materiel.ROBINET_D_ARROSAGE) {
                p.add(new Param("longueur", "Longueur du tuyau à eau", 12, 3, 28, 1, " blocs"));
                p.add(new Param("portee", "Le jet va jusqu’à", 8, 2, 16, 1, " blocs"));
                p.add(new Param("vitesse", "Débit, par rapport à l’arrosoir", 300, 50, 2000, 50, " %"));
                p.add(new Param("largeur", "Arrose autour du jet", 1, 0, 4, 1, " blocs"));
            }
            if (m == Materiel.BRUMISATEUR) {
                p.add(new Param("vitesse", "Champignons plus vite de", 20, 0, 500, 5, " %"));
                p.add(new Param("malade", "Légumes : maladie en plus", 200, 0, 1000, 25, " %"));
            }
            return new Fiche(m.id(), m.nom, m.id(), List.copyOf(p));
        }).toList());
        arrosage.add(new Fiche(TuyauBlock.FICHE, "Tuyaux", TuyauBlock.FICHE, List.of(
                new Param("fuite", "Une fuite toutes les", 45, 0, 1440, 5, " min"),
                new Param("max", "Fuites en même temps, au plus", 3, 1, 32, 1, ""),
                new Param("perte", "Eau perdue par fuite et par minute", 20, 0, 1000, 10, " % d’un bac"),
                new Param("flaque", "Flaque au plus large après", 10, 1, 240, 1, " min"),
                oui("serrage", "Vis à resserrer à la souris", true),
                new Param("tours", "Tours de clé pour la resserrer", 2, 1, 10, 1, ""))));
        l.add(new Page("arrosage", "Arrosage", "cuve_a_pompe", List.copyOf(arrosage)));
        l.add(new Page("engrais", "Engrais", "fumier", Arrays.stream(Engrais.values()).map(e -> {
            List<Param> p = new ArrayList<>(List.of(oui("actif", "Utilisable", true), new Param("doses", "Doses gardées", e.doses, 1, 64, 1, "")));
            if (e.dechets > 0) p.add(new Param("dechets", "Déchets pour une dose", e.dechets, 1, 64, 1, ""));
            if (e.minutes > 0) p.add(new Param("minutes", "Une dose se fait en", e.minutes, 0, 1440, 1, " min"));
            p.add(switch (e) {
                case COMPOSTEUR -> new Param("effet", "Terreau rendu", e.effet, 5, 100, 5, " %");
                case ENGRAIS_CHIMIQUE -> new Param("effet", "Pousse plus vite de", e.effet, 0, 1000, 10, " %");
                case PURIN_DE_FOUGERE -> new Param("effet", "Protège pendant", e.effet, 1, 1440, 5, " min");
                default -> new Param("effet", "Récolte en plus", e.effet, 0, 500, 5, " %");
            });
            if (e == Engrais.SEAU_DE_CENDRE) p.add(oui("tue", "Tue les champignons", true));
            if (e == Engrais.ENGRAIS_CHIMIQUE) {
                p.add(new Param("epuise", "Terreau usé par dose", 50, 0, 100, 5, " %"));
                p.add(new Param("note", "Meilleure note", 2, 1, 3, 1, ""));
            }
            if (e.auPlant()) p.add(oui("brule", "Deux doses brûlent", true));
            if (e.attire > 0) p.add(new Param("attire", e == Engrais.FUMIER ? "Attire les rats à" : "Attire les monstres à", e.attire, 0, 64, 2, " blocs"));
            if (e == Engrais.FUMIER) p.add(oui("grignote", "Les rats grignotent", true));
            return new Fiche(e.id(), e.nom, e.id(), List.copyOf(p));
        }).toList()));
        List<Fiche> ogm = new ArrayList<>(List.of(new Fiche("table", "Table de greffe", "table_de_greffe", List.of(
                oui("actif", "Utilisable", true),
                new Param("conso", "Courant", 15, 0, 200, 1, LH),
                new Param("minutes", "Durée d’une greffe", 3, 1, 240, 1, " min"),
                new Param("reussite", "Greffe réussie", 75, 0, 100, 5, " %"),
                new Param("mutation", "Ratée : trait au hasard", 50, 0, 100, 5, " %"),
                new Param("graines", "Graines par greffe", 4, 1, 64, 1, ""),
                new Param("traits", "Traits par plante", 2, 1, 7, 1, ""),
                new Param("stabilite", "Stabilité au départ", 20, 0, 100, 5, " %"),
                new Param("gain", "Stabilité par récolte", 5, 1, 100, 1, " %"),
                new Param("perte", "Traits perdus au semis, greffe neuve", 70, 0, 100, 5, " %")))));
        for (Trait t : Trait.values()) ogm.add(new Fiche(t.id(), t.nom, t.donneur, List.of(oui("actif", "Peut se greffer", true), new Param("effet", t.reglage, t.effet, t.min, t.max, t.pas, t.unite))));
        l.add(new Page("ogm", "OGM", "table_de_greffe", List.copyOf(ogm)));
        l.add(Chenilles.page());
        l.add(fr.pandoramc.eau.Machine.page());
        l.add(fr.pandoramc.armes.Impacts.page());
        l.add(fr.pandoramc.peche.Peche.page());
        return List.copyOf(l);
    }

    private static java.util.stream.Stream<Materiel> materiels(Materiel.Genre genre) {
        return Arrays.stream(Materiel.values()).filter(m -> m.genre == genre);
    }

    public static String cle(String page, String fiche, String param) {
        return page + "." + fiche + "." + param;
    }

    private static Map<String, Integer> base() {
        Map<String, Integer> m = new HashMap<>();
        PARAMS.forEach((k, p) -> m.put(k, p.base));
        return m;
    }

    /** Un interrupteur d'une fiche. */
    public static boolean oui(String page, String fiche, String param) {
        return v(page, fiche, param) > 0;
    }

    public static int v(String page, String fiche, String param) {
        Integer v = current.get(cle(page, fiche, param));
        return v == null ? 0 : v;
    }

    /** Un réglage de la page Général. */
    public static int g(String param) {
        return v("general", "tout", param);
    }

    public static boolean oui(String param) {
        return g(param) > 0;
    }

    /** Copie à modifier dans le menu. */
    public static Map<String, Integer> copie() {
        return new HashMap<>(current);
    }

    /** Seulement ce qui n'est plus à sa valeur de départ. */
    public static String toJson(Map<String, Integer> m) {
        JsonObject o = new JsonObject();
        PARAMS.forEach((k, p) -> {
            int v = m.getOrDefault(k, p.base);
            if (v != p.base) o.addProperty(k, v);
        });
        return o.toString();
    }

    static Map<String, Integer> fromJson(String json) {
        Map<String, Integer> m = base();
        try {
            JsonObject o = json == null || json.isBlank() ? new JsonObject() : JsonParser.parseString(json).getAsJsonObject();
            PARAMS.forEach((k, p) -> {
                if (o.has(k)) m.put(k, Math.clamp(o.get(k).getAsInt(), p.min, p.max));
            });
        } catch (RuntimeException e) {
            PandoraMC.LOGGER.warn("PandoraMC : réglages de l'agriculture illisibles", e);
        }
        return m;
    }

    static class Data extends SavedData {
        private String json = "";

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_agriculture");
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data d = new Data();
            d.json = tag.getString("Reglages");
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putString("Reglages", json);
            return tag;
        }
    }

    /** Dans les deux sens : le serveur envoie les réglages, un administrateur les actualise. */
    public record Tout(String json) implements CustomPacketPayload {
        public static final Type<Tout> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "agriculture_reglages"));
        public static final StreamCodec<ByteBuf, Tout> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.stringUtf8(1 << 16), Tout::json, Tout::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playBidirectional(Tout.TYPE, Tout.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) {
                current = fromJson(p.json());
                listener.run();
                return;
            }
            if (!ItemEditsNetwork.canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier ces réglages."), true);
                return;
            }
            current = fromJson(p.json());
            Data data = Data.get(player.server);
            data.json = toJson(current);
            data.setDirty();
            PandoraMC.LOGGER.info("PandoraMC : {} a actualisé les réglages de l'agriculture", player.getGameProfile().getName());
            PacketDistributor.sendToAllPlayers(new Tout(data.json));
        }));
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        current = fromJson(Data.get(event.getServer()).json);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        current = base();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, new Tout(toJson(current)));
    }
}
