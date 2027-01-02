package fr.pandoramc.peche;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.agriculture.AgriReglages;
import fr.pandoramc.agriculture.AgriReglages.Fiche;
import fr.pandoramc.agriculture.AgriReglages.Page;
import fr.pandoramc.agriculture.AgriReglages.Param;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * La pêche : cannes ({@link CanneItem}), ligne et combat ({@link Ligne}), espèces ({@link Espece}), records ({@link Registre}).
 * Réglages : F6 › Systèmes › Pêche.
 */
public final class Peche {
    public static final String PAGE = "peche", GENERAL = "general";

    /** Une prise : son poids, sa longueur, et qui l'a sortie de l'eau. */
    public record Prise(int grammes, int mm, String pecheur) {
        static final Codec<Prise> CODEC = RecordCodecBuilder.create(i -> i.group(Codec.INT.fieldOf("g").forGetter(Prise::grammes), Codec.INT.fieldOf("mm").forGetter(Prise::mm),
                Codec.STRING.optionalFieldOf("pecheur", "").forGetter(Prise::pecheur)).apply(i, Prise::new));
        static final StreamCodec<RegistryFriendlyByteBuf, Prise> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Prise::grammes, ByteBufCodecs.VAR_INT, Prise::mm,
                ByteBufCodecs.STRING_UTF8, Prise::pecheur, Prise::new);
    }

    private static final DeferredRegister<DataComponentType<?>> COMPOSANTS = DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, PandoraMC.MODID);
    public static final Supplier<DataComponentType<Prise>> PRISE = COMPOSANTS.register("peche_prise",
            () -> DataComponentType.<Prise>builder().persistent(Prise.CODEC).networkSynchronized(Prise.STREAM_CODEC).build());
    public static final Supplier<DataComponentType<Boolean>> FIL_CASSE = COMPOSANTS.register("peche_fil_casse",
            () -> DataComponentType.<Boolean>builder().persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL).build());

    private static final DeferredRegister<EntityType<?>> ENTITES = DeferredRegister.create(Registries.ENTITY_TYPE, PandoraMC.MODID);
    public static final DeferredHolder<EntityType<?>, EntityType<Ligne>> LIGNE = ENTITES.register("ligne_de_peche", () -> EntityType.Builder.<Ligne>of(Ligne::new, MobCategory.MISC)
            .sized(0.2F, 0.2F).noSave().noSummon().clientTrackingRange(6).updateInterval(1).setShouldReceiveVelocityUpdates(false).build("ligne_de_peche"));

    public static final DeferredHolder<EntityType<?>, EntityType<Nasse>> NASSE = ENTITES.register("nasse", () -> EntityType.Builder.<Nasse>of(Nasse::new, MobCategory.MISC)
            .sized(0.7F, 0.5F).clientTrackingRange(5).updateInterval(20).setShouldReceiveVelocityUpdates(false).build("nasse"));

    private static final DeferredRegister<SoundEvent> SONS = DeferredRegister.create(Registries.SOUND_EVENT, PandoraMC.MODID);
    public static final Supplier<SoundEvent> SON_LANCER = son("lancer"), SON_PLOUF = son("plouf"), SON_CLIC = son("clic"), SON_TENSION = son("tension"), SON_CASSE = son("casse"),
            SON_TOUCHE = son("touche"), SON_MORD = son("mord"), SON_FERRER = son("ferrer"), SON_RECORD = son("record");

    /** Côté client : une prise vient d'être mise dans mon inventaire. */
    public static Consumer<Pris> pris = p -> {};
    /** Côté client : ouvrir le carnet. */
    public static Consumer<Pages> carnet = p -> {};

    private static final Set<UUID> ARMES_SERVEUR = ConcurrentHashMap.newKeySet(), ARMES_CLIENT = ConcurrentHashMap.newKeySet();

    private Peche() {}

    private static Supplier<SoundEvent> son(String nom) {
        return SONS.register("peche." + nom, () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "peche." + nom)));
    }

    public static void register(IEventBus bus) {
        COMPOSANTS.register(bus);
        ENTITES.register(bus);
        SONS.register(bus);
        bus.addListener(Peche::reseau);
    }

    // ---------------------------------------------------------------- réglages

    public static Page page() {
        List<Fiche> l = new ArrayList<>();
        l.add(new Fiche(GENERAL, "Général", "canne_a_moulinet", List.of(
                new Param("attente", "Attente moyenne avant une touche", 18, 2, 300, 2, fr.pandoramc.agriculture.AgriReglages.DUREE),
                new Param("ferrer", "Temps pour ferrer", 11, 4, 40, 1, fr.pandoramc.agriculture.AgriReglages.SEC),
                new Param("difficulte", "Force des poissons", 100, 20, 300, 10, " %"),
                new Param("dechets", "Objets perdus au bout du fil", 7, 0, 100, 1, " %"),
                new Param("fil", "Fil à remplacer quand il casse", 1, 0, 1, 1, ""),
                new Param("vider", "Un coin trop pêché se vide", 1, 0, 1, 1, ""),
                new Param("repos", "Un poisson revient toutes les", 6, 1, 240, 1, " min"),
                new Param("vers", "Un ver en creusant la terre", 10, 0, 100, 1, " %"))));
        l.add(new Fiche("nasse", "Nasses et casiers", "nasse_en_osier", List.of(
                new Param("minutes", "Une prise toutes les", 8, 1, 600, 1, " min"))));
        for (Canne c : Canne.values()) l.add(new Fiche(c.id, c.nom, c.id, List.of(
                new Param("portee", "Portée du lancer", c.portee, 4, 48, 1, " blocs"),
                new Param("kilos", "Poisson qu'elle tient", c.kilos, 1, 200, 1, " kg"),
                new Param("vitesse", "Vitesse du moulinet", c.vitesse, 10, 120, 2, " %"))));
        for (Espece e : Espece.values()) if (e.nombre > 0) l.add(new Fiche(e.id(), e.nom, e.id(), List.of(
                new Param("actif", "Se pêche", 1, 0, 1, 1, ""),
                new Param("nombre", "Fréquence", 100, 0, 1000, 10, " %"))));
        return new Page(PAGE, "Pêche", "canne_a_moulinet", List.copyOf(l));
    }

    public static int v(String fiche, String param) {
        return AgriReglages.v(PAGE, fiche, param);
    }

    // ---------------------------------------------------------------- petites choses

    /** Ce joueur arme un lancer (et non : il mouline). Sans cela, relâcher après une prise relancerait la ligne. */
    static boolean arme(Player p) {
        return (p.level().isClientSide ? ARMES_CLIENT : ARMES_SERVEUR).contains(p.getUUID());
    }

    static void arme(Player p, boolean oui) {
        Set<UUID> s = p.level().isClientSide ? ARMES_CLIENT : ARMES_SERVEUR;
        if (oui) s.add(p.getUUID());
        else s.remove(p.getUUID());
    }

    public static Item item(String id) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, id));
    }

    static boolean a(Player p, String id) {
        return p.getInventory().contains(s -> s.is(item(id)));
    }

    /** En enlève un : main gauche d'abord, puis l'inventaire. */
    static boolean enlever(Player p, String id) {
        Item i = item(id);
        if (p.getOffhandItem().is(i)) {
            p.getOffhandItem().shrink(1);
            return true;
        }
        Inventory inv = p.getInventory();
        for (ItemStack s : inv.items) if (s.is(i)) {
            s.shrink(1);
            return true;
        }
        return false;
    }

    public static void son(Player p, SoundEvent son, float volume, float ton) {
        p.level().playSound(null, p.getX(), p.getEyeY(), p.getZ(), son, SoundSource.PLAYERS, volume, ton);
    }

    static ItemStack poisson(Espece e, int grammes, int mm, Player p) {
        ItemStack s = new ItemStack(item(e.id()));
        s.set(PRISE.get(), new Prise(grammes, mm, p == null ? "" : p.getGameProfile().getName()));
        return s;
    }

    /** La découpe de ce poisson sur une planche ({@code null} si ce n'en est pas un). Les mutants ne donnent que de la viande mutante. */
    public static fr.pandoramc.carnet.Recipes.Recipe filets(ItemStack s) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(s.getItem());
        if (!id.getNamespace().equals(PandoraMC.MODID)) return null;
        for (Espece e : Espece.values()) if (e != Espece.ECREVISSE && e.id().equals(id.getPath())) {
            Prise p = s.get(PRISE.get());
            int g = p == null ? e.min * 3 : p.grammes(), n = Mth.clamp(Math.round(Mth.sqrt(g / 250F)), 1, 16);
            String r = PandoraMC.MODID + (e.mutant ? ":viande_mutante" : ":filet_de_poisson");
            return new fr.pandoramc.carnet.Recipes.Recipe("filets", "Filets", r, n, "planche", 0, "", java.util.List.of(
                    new fr.pandoramc.carnet.Recipes.Ing(id.toString(), 1)), "base", "commune", java.util.List.of());
        }
        return null;
    }

    private static final String[] DECHETS = {"bouteille_vide", "tissu_sale", "ferraille_rouillee", "pneu", "corde"};

    static ItemStack dechet(RandomSource r) {
        return new ItemStack(item(DECHETS[Math.min(r.nextInt(DECHETS.length), r.nextInt(DECHETS.length + 1))]));
    }

    public static String poids(int g) {
        return g < 1000 ? g + " g" : String.format(java.util.Locale.FRANCE, g < 10000 ? "%.2f kg" : "%.1f kg", g / 1000F);
    }

    public static String longueur(int mm) {
        return Math.round(mm / 10F) + " cm";
    }

    // ---------------------------------------------------------------- événements

    /** Des vers dans la terre qu'on creuse, surtout quand il pleut. */
    @SubscribeEvent
    public static void onCreuser(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel l) || event.getPlayer().isCreative() || !event.getState().is(BlockTags.DIRT)) return;
        float chance = v(GENERAL, "vers") / 100F * (l.isRainingAt(event.getPos().above()) ? 2.5F : 1);
        if (l.random.nextFloat() < chance) Block.popResource(l, event.getPos(), new ItemStack(item("ver_de_terre")));
    }

    @SubscribeEvent
    public static void onDepart(PlayerEvent.PlayerLoggedOutEvent event) {
        arme(event.getEntity(), false);
        Ligne l = Ligne.de(event.getEntity());
        if (l != null) l.discard();
    }

    @SubscribeEvent
    public static void onArret(ServerStoppedEvent event) {
        ARMES_SERVEUR.clear();
        Registre.oublier();
    }

    // ---------------------------------------------------------------- réseau

    /** Le poisson qu'on vient de prendre. {@code record} : 1 première fois, 2 mon record, 3 record du serveur. */
    public record Pris(int espece, int grammes, int mm, int record) implements CustomPacketPayload {
        public static final Type<Pris> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "peche_pris"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Pris> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Pris::espece, ByteBufCodecs.VAR_INT, Pris::grammes,
                ByteBufCodecs.VAR_INT, Pris::mm, ByteBufCodecs.VAR_INT, Pris::record, Pris::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Le carnet : pour chaque espèce, ce que j'ai pris et le record du serveur ({@code nombre} 0 : jamais pris). */
    public record Pages(List<Registre.Note> moi, List<Registre.Note> tous) implements CustomPacketPayload {
        public static final Type<Pages> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "peche_carnet"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Registre.Note> NOTE = StreamCodec.composite(ByteBufCodecs.VAR_INT, Registre.Note::grammes, ByteBufCodecs.VAR_INT, Registre.Note::mm,
                ByteBufCodecs.VAR_INT, Registre.Note::nombre, ByteBufCodecs.STRING_UTF8, Registre.Note::nom, Registre.Note::new);
        public static final StreamCodec<RegistryFriendlyByteBuf, Pages> STREAM_CODEC = StreamCodec.composite(NOTE.apply(ByteBufCodecs.list(64)), Pages::moi, NOTE.apply(ByteBufCodecs.list(64)), Pages::tous, Pages::new);

        static Pages de(net.minecraft.server.level.ServerPlayer p) {
            var m = Registre.de(p);
            var t = Registre.serveur(p.server);
            Registre.Note rien = new Registre.Note(0, 0, 0, "");
            List<Registre.Note> a = new ArrayList<>(), b = new ArrayList<>();
            for (Espece e : Espece.values()) {
                a.add(m.getOrDefault(e, rien));
                b.add(t.getOrDefault(e, rien));
            }
            return new Pages(a, b);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void reseau(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Pris.TYPE, Pris.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> pris.accept(p)))
                .playToClient(Pages.TYPE, Pages.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> carnet.accept(p)));
    }
}
