package fr.pandoramc.blessures;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEdits;
import fr.pandoramc.content.ItemEditsNetwork;
import fr.pandoramc.content.Medical;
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
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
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
 * soin. Clic droit dans le vide pour se soigner, clic droit sur un joueur pour le soigner. Le serveur décide de tout.
 */
public final class Soins {
    public static final int MARQUES_MAX = 24;
    private static final int OBJETS_MAX = 200;
    private static final String GANTS = "gants_medicaux";

    /**
     * Effet d'un objet de soin.
     *
     * @param types    types de blessures soignées (un bit par type de {@link Blessure})
     * @param marques  nombre de blessures soignées à chaque usage, les plus graves d'abord
     * @param taille   gravité la plus haute qu'il sait soigner (1 à 4)
     * @param sang     arrête le saignement de toutes les plaies
     * @param pv       points de vie rendus (2 = un cœur)
     * @param secondes délai avant de s'en resservir
     * @param consomme disparaît après usage
     */
    public record Soin(int types, int marques, int taille, boolean sang, int pv, int secondes, boolean consomme) {
        public static final Soin AUCUN = new Soin(0, 0, 4, false, 0, 3, true);

        public boolean type(int type) {
            return (types >> type & 1) != 0;
        }

        public boolean soigne(Blessure b) {
            return marques > 0 && type(b.type()) && b.taille() <= taille;
        }

        public boolean vide() {
            return (types == 0 || marques == 0) && !sang && pv == 0;
        }

        private JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("types", types);
            o.addProperty("marques", marques);
            o.addProperty("taille", taille);
            o.addProperty("sang", sang);
            o.addProperty("pv", pv);
            o.addProperty("secondes", secondes);
            o.addProperty("consomme", consomme);
            return o;
        }

        private static Soin fromJson(JsonObject o) {
            return new Soin(num(o, "types", 0, 0, 15), num(o, "marques", 0, 0, MARQUES_MAX), num(o, "taille", 4, 1, 4),
                    flag(o, "sang", false), num(o, "pv", 0, 0, 100), num(o, "secondes", 3, 0, 600), flag(o, "consomme", true));
        }
    }

    // --- Effets de base ---------------------------------------------------------------------------

    private static final int BLEU = 1 << Blessure.BLEU, COUPURE = 1 << Blessure.COUPURE, BALLE = 1 << Blessure.BALLE,
            MORSURE = 1 << Blessure.MORSURE, TOUT = BLEU | COUPURE | BALLE | MORSURE;

    private static final Map<String, Soin> BASE = base();

    private static Map<String, Soin> base() {
        Map<String, Soin> m = new LinkedHashMap<>();
        m.put("pansement", new Soin(COUPURE | MORSURE, 1, 1, false, 1, 3, true));
        m.put("compresses", new Soin(COUPURE, 1, 2, true, 0, 3, true));
        m.put("bandage", new Soin(COUPURE | MORSURE, 1, 3, true, 2, 5, true));
        m.put("desinfectant", new Soin(COUPURE | MORSURE, 2, 2, false, 0, 5, true));
        m.put("pansement_compressif", new Soin(BALLE | COUPURE, 1, 2, true, 2, 5, true));
        m.put("garrot", new Soin(0, 0, 4, true, 0, 5, true));
        m.put("kit_de_suture", new Soin(COUPURE | BALLE, 2, 4, true, 4, 10, true));
        m.put("pince_medicale", new Soin(BALLE, 1, 3, false, 0, 15, false));
        m.put("scalpel", new Soin(BALLE, 1, 4, false, 0, 20, false));
        m.put("ciseaux_medicaux", new Soin(COUPURE | MORSURE, 1, 2, false, 0, 15, false));
        m.put("poche_de_glace", new Soin(BLEU, 3, 4, false, 1, 5, true));
        m.put("pommade", new Soin(BLEU, 2, 3, false, 0, 5, true));
        m.put("attelle", new Soin(BLEU, 2, 4, false, 2, 5, true));
        m.put("antibiotiques", new Soin(MORSURE, 3, 4, false, 2, 10, true));
        m.put("vaccin", new Soin(MORSURE, MARQUES_MAX, 4, false, 0, 10, true));
        m.put("doliprane", new Soin(BLEU, 1, 2, false, 4, 15, true));
        m.put("vitamines", new Soin(0, 0, 4, false, 2, 15, true));
        m.put("boite_de_medicaments", new Soin(MORSURE, 1, 2, false, 6, 15, true));
        m.put("seringue_rouge", new Soin(0, 0, 4, false, 8, 20, true));
        m.put("morphine", new Soin(0, 0, 4, false, 10, 30, true));
        m.put("poche_de_sang", new Soin(0, 0, 4, false, 16, 30, true));
        m.put("trousse_de_soins", new Soin(TOUT, MARQUES_MAX, 4, true, 20, 30, true));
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
     * @param soins      objets dont l'effet a été changé en jeu
     */
    public record Settings(boolean marques, int guerison, boolean saignement, int intensite, int duree, int perte,
                           boolean autrui, boolean gants, Map<String, Soin> soins) {
        public static final Settings DEFAULT = new Settings(true, 100, true, 1, 5, 0, true, true, Map.of());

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
                            soins.put(e.getKey(), Soin.fromJson(e.getValue().getAsJsonObject()));
                        }
                    }
                }
                return new Settings(flag(o, "marques", d.marques), num(o, "guerison", d.guerison, 10, 500),
                        flag(o, "saignement", d.saignement), num(o, "intensite", d.intensite, 1, 3), num(o, "duree", d.duree, 1, 60),
                        num(o, "perte", d.perte, 0, 20), flag(o, "autrui", d.autrui), flag(o, "gants", d.gants),
                        Collections.unmodifiableMap(soins));
            } catch (RuntimeException e) {
                PandoraMC.LOGGER.warn("PandoraMC : réglages médicaux illisibles", e);
                return DEFAULT;
            }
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
            // Réglé dans Systèmes › Items : il soigne tout, une blessure par cœur rendu.
            JsonObject m = ItemEdits.current(id);
            double coeurs = Medical.heal(m);
            return new Soin(TOUT, Math.clamp(Math.round(coeurs), 1, MARQUES_MAX), 4, true,
                    (int) Math.round(coeurs * 2), (int) Math.round(Medical.seconds(m)), true);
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
        InteractionResult r = appliquer(event.getEntity(), event.getEntity(), event.getItemStack());
        if (r == null) return;
        event.setCanceled(true);
        event.setCancellationResult(r);
    }

    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getTarget() instanceof Player cible) || !current.autrui()) return;
        InteractionResult r = appliquer(event.getEntity(), cible, event.getItemStack());
        if (r == null) return;
        event.setCanceled(true);
        // Un refus est « consommé » aussi : sinon le clic continuerait, et on se soignerait soi-même.
        event.setCancellationResult(r == InteractionResult.FAIL ? InteractionResult.CONSUME : r);
    }

    /** Des deux côtés ; null si l'item n'est pas un soin. Seul le serveur change quelque chose. */
    @Nullable
    private static InteractionResult appliquer(Player soignant, Player cible, ItemStack stack) {
        Soin soin = de(stack);
        if (soin == null || soignant.isSpectator()) return null;
        Item item = stack.getItem();
        if (soignant.getCooldowns().isOnCooldown(item) || !cible.isAlive() || cible.isSpectator()) return InteractionResult.FAIL;
        boolean moi = soignant == cible;
        List<Blessure> marques = Blessures.marques(cible);
        boolean utile = soin.pv() > 0 && cible.getHealth() < cible.getMaxHealth();
        for (Blessure b : marques) utile |= soin.soigne(b) || soin.sang() && b.saigne();
        if (!utile) {
            dire(soignant, !marques.isEmpty() ? "Cet objet ne soigne pas ces blessures."
                    : moi ? "Tu es déjà en pleine santé." : "Ce joueur est déjà en pleine santé.");
            return InteractionResult.FAIL;
        }
        if (cible instanceof ServerPlayer blesse) {
            if (soin.pv() > 0) blesse.heal(soin.pv());
            Item gants = ItemEdits.item(GANTS);
            int bonus = current.gants() && gants != null && soignant.isHolding(gants) ? 1 : 0;
            Blessures.soigner(blesse, soin, bonus);
            if (soin.consomme() && !soignant.getAbilities().instabuild) stack.shrink(1);
            soignant.level().playSound(null, cible.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 1F, 1.2F);
            if (!moi) {
                dire(soignant, "Tu soignes ce joueur.");
                dire(cible, "On te soigne.");
            }
        }
        if (soin.secondes() > 0) soignant.getCooldowns().addCooldown(item, soin.secondes() * 20);
        return InteractionResult.sidedSuccess(soignant.level().isClientSide);
    }

    private static void dire(Player player, String texte) {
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

    /** Client → serveur : un administrateur se pose une blessure d'essai ({@code marque} = -1 : les enlève toutes). */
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
