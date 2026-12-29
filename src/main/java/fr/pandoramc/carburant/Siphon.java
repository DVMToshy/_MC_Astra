package fr.pandoramc.carburant;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ContentBlock;
import fr.pandoramc.content.GiantPartBlock;
import fr.pandoramc.epave.EpaveBlock;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Siphon à carburant : on pose un jerrican vide à {@link #PORTEE} blocs au plus d'une épave abîmée, on clique dessus avec le siphon, puis
 * sur l'épave (ou l'inverse). Le siphon quitte la main et reste branché ; l'essence coule litre par litre jusqu'à ce que le réservoir soit
 * vide ou le jerrican plein. Clic droit sur le jerrican : on récupère le siphon. Tout est décidé par le serveur.
 */
public final class Siphon {
    public static final String ID = "siphon_a_carburant";
    /** Du jerrican au point le plus proche de l'épave, en blocs. */
    public static final int PORTEE = 4;
    /** Un litre toutes les 20 ticks. */
    private static final int CADENCE = 20;
    /** Au-delà, celui qui tient le bout du tuyau le lâche. */
    private static final double LONGUEUR = 9;

    private static final DeferredRegister.DataComponents COMPOSANTS = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, PandoraMC.MODID);
    /** Litres dans un jerrican pas encore plein. */
    public static final Supplier<DataComponentType<Integer>> LITRES = COMPOSANTS.registerComponentType("jerrican_litres",
            b -> b.persistent(Codec.intRange(0, Pompage.JERRICAN)).networkSynchronized(ByteBufCodecs.VAR_INT));

    /** Un siphon branché. actif = l'essence coule. */
    public record Lien(BlockPos bidon, BlockPos epave, boolean actif) {
        static final StreamCodec<ByteBuf, Lien> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Lien::bidon, BlockPos.STREAM_CODEC, Lien::epave,
                ByteBufCodecs.BOOL, Lien::actif, Lien::new);
    }

    /** Un joueur tient le bout d'un siphon déjà accroché à un jerrican ou à une épave. */
    public record Prise(int joueur, BlockPos pos) {
        static final StreamCodec<ByteBuf, Prise> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Prise::joueur, BlockPos.STREAM_CODEC, Prise::pos, Prise::new);
    }

    /** Tous les siphons d'un monde, envoyés à ses joueurs à chaque changement. */
    public record Etat(List<Lien> liens, List<Prise> prises) implements CustomPacketPayload {
        public static final Type<Etat> TYPE = new Type<>(FuelSourceBlock.rl("siphons"));
        static final StreamCodec<ByteBuf, Etat> CODEC = StreamCodec.composite(Lien.CODEC.apply(ByteBufCodecs.list()), Etat::liens,
                Prise.CODEC.apply(ByteBufCodecs.list()), Etat::prises, Etat::new);
        public static final Etat VIDE = new Etat(List.of(), List.of());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Côté client : reçoit l'état (branché par le client), et ce qu'il en sait. */
    public static Consumer<Etat> recevoir = e -> {};
    public static volatile Etat vu = Etat.VIDE;

    /** Le réservoir d'une épave : la goulotte (pixels de son modèle, l'avant à l'ouest), sur le dessus ou sur le flanc nord, et ses litres. */
    public record Reservoir(double x, double y, double z, boolean dessus, int min, int max) {}

    private static final Map<String, Reservoir> RESERVOIRS = new HashMap<>();
    private static final Map<UUID, Tenu> TENUS = new HashMap<>();

    private record Tenu(ServerLevel level, BlockPos pos) {}

    private Siphon() {}

    public static void register(IEventBus bus) {
        COMPOSANTS.register(bus);
        bus.addListener((RegisterPayloadHandlersEvent e) -> e.registrar("1").playToClient(Etat.TYPE, Etat.CODEC, (p, c) -> c.enqueueWork(() -> recevoir.accept(p))));
        try (InputStream in = Siphon.class.getResourceAsStream("reservoirs.json")) {
            for (Map.Entry<String, JsonElement> e : JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject().entrySet()) {
                JsonObject o = e.getValue().getAsJsonObject();
                JsonArray p = o.getAsJsonArray("goulotte"), l = o.getAsJsonArray("litres");
                RESERVOIRS.put(e.getKey(), new Reservoir(p.get(0).getAsDouble(), p.get(1).getAsDouble(), p.get(2).getAsDouble(), o.has("dessus"),
                        l.get(0).getAsInt(), l.get(1).getAsInt()));
            }
        } catch (Exception e) {
            PandoraMC.LOGGER.warn("PandoraMC : réservoirs des épaves illisibles", e);
        }
    }

    // ---- les blocs ----

    public static boolean est(ItemStack s) {
        return FuelSourceBlock.rl(ID).equals(BuiltInRegistries.ITEM.getKey(s.getItem()));
    }

    @Nullable
    public static Reservoir reservoir(BlockState s) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(s.getBlock());
        return id.getNamespace().equals(PandoraMC.MODID) ? RESERVOIRS.get(id.getPath()) : null;
    }

    private static boolean detruite(BlockState s) {
        String id = BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
        return id.startsWith("epave_") && id.endsWith("_morte");
    }

    private static boolean assezPres(BlockPos bidon, BlockState epave, BlockPos pos) {
        if (!(epave.getBlock() instanceof ContentBlock b)) return false;
        for (BlockPos c : b.cases(epave, pos)) if (c.distSqr(bidon) <= (PORTEE + 0.5) * (PORTEE + 0.5)) return true;
        return false;
    }

    private static @Nullable Lien lien(List<Lien> l, BlockPos p) {
        for (Lien x : l) if (x.bidon.equals(p) || x.epave.equals(p)) return x;
        return null;
    }

    // ---- les clics ----

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onClic(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        Level level = event.getLevel();
        BlockPos pos = event.getPos();
        BlockState s = level.getBlockState(pos);
        if (s.getBlock() instanceof GiantPartBlock) {
            pos = GiantPartBlock.main(s, pos);
            s = level.getBlockState(pos);
        }
        pos = pos.immutable();
        boolean bidon = s.getBlock() instanceof FuelSourceBlock f && f.pickup(), epave = reservoir(s) != null || detruite(s);
        if (!bidon && !epave) return;
        ServerPlayer p = event.getEntity() instanceof ServerPlayer sp ? sp : null;
        if (est(event.getItemStack())) {
            if (p != null) brancher(p, p.serverLevel(), pos, s, bidon);
        } else {
            // Sans siphon en main : clic sur le jerrican branché = on récupère le siphon. L'épave garde son clic normal.
            Lien l = bidon ? lien(p == null ? vu.liens : Donnees.get(p.server).liens(p.serverLevel()), pos) : null;
            if (l == null) return;
            if (p != null) reprendre(p, l);
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    private static void dire(ServerPlayer p, String texte) {
        p.displayClientMessage(Component.literal(texte), true);
    }

    private static void brancher(ServerPlayer p, ServerLevel level, BlockPos pos, BlockState s, boolean bidon) {
        Donnees d = Donnees.get(p.server);
        if (lien(d.liens(level), pos) != null) {
            dire(p, "Un siphon est déjà branché ici");
            return;
        }
        if (bidon && (!(s.getBlock() instanceof BidonBlock) || s.getValue(BidonBlock.LITRES) >= Pompage.JERRICAN)) {
            dire(p, "Ce jerrican est déjà plein");
            return;
        }
        if (!bidon && reservoir(s) == null) {
            dire(p, "Épave détruite : son réservoir est percé");
            return;
        }
        if (!bidon && d.reste(level, pos, s) <= 0) {
            dire(p, "Le réservoir de cette épave est vide");
            return;
        }
        Tenu t = TENUS.get(p.getUUID());
        if (t != null && t.level == level && t.pos.equals(pos)) {
            TENUS.remove(p.getUUID());
            dire(p, "Tuyau débranché");
            envoyer(level);
            return;
        }
        BlockState autre = t == null || t.level != level ? null : level.getBlockState(t.pos);
        boolean paire = autre != null && (bidon ? reservoir(autre) != null : autre.getBlock() instanceof BidonBlock);
        level.playSound(null, pos, SoundEvents.COPPER_PLACE, SoundSource.BLOCKS, 0.7F, 1.4F);
        if (!paire) {
            TENUS.put(p.getUUID(), new Tenu(level, pos));
            dire(p, bidon ? "Branche maintenant l’autre bout sur l’épave" : "Branche maintenant l’autre bout sur un jerrican vide posé à côté");
            envoyer(level);
            return;
        }
        BlockPos b = bidon ? pos : t.pos, e = bidon ? t.pos : pos;
        if (!assezPres(b, bidon ? autre : s, e)) {
            dire(p, "Trop loin : pose le jerrican à " + PORTEE + " blocs au plus de l’épave");
            return;
        }
        if (d.reste(level, e, level.getBlockState(e)) <= 0) {
            dire(p, "Le réservoir de cette épave est vide");
            return;
        }
        // Le dernier contrôle est fait : le siphon passe de la main au monde.
        p.getMainHandItem().shrink(1);
        TENUS.remove(p.getUUID());
        d.liens(level).add(new Lien(b, e, true));
        d.setDirty();
        dire(p, "L’essence coule… écoute : le bruit change quand c’est fini");
        envoyer(level);
    }

    private static void reprendre(ServerPlayer p, Lien l) {
        ServerLevel level = p.serverLevel();
        Donnees d = Donnees.get(p.server);
        d.liens(level).remove(l);
        d.setDirty();
        ItemStack s = new ItemStack(BuiltInRegistries.ITEM.get(FuelSourceBlock.rl(ID)));
        if (!p.getInventory().add(s)) p.drop(s, false);
        level.playSound(null, l.bidon, SoundEvents.COPPER_BREAK, SoundSource.BLOCKS, 0.7F, 1.3F);
        if (level.getBlockState(l.bidon).getBlock() instanceof BidonBlock)
            dire(p, "Siphon récupéré · jerrican " + level.getBlockState(l.bidon).getValue(BidonBlock.LITRES) + "/" + Pompage.JERRICAN + " L");
        envoyer(level);
    }

    // ---- l'essence coule ----

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        for (UUID id : new ArrayList<>(TENUS.keySet())) {
            Tenu t = TENUS.get(id);
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            boolean la = p != null && p.isAlive() && p.serverLevel() == t.level && est(p.getMainHandItem()) && t.level.isLoaded(t.pos);
            BlockState s = la ? t.level.getBlockState(t.pos) : null;
            if (la && (s.getBlock() instanceof BidonBlock || reservoir(s) != null) && p.position().distanceTo(Vec3.atCenterOf(t.pos)) <= LONGUEUR) continue;
            TENUS.remove(id);
            if (p != null) dire(p, "Le tuyau du siphon s’est décroché");
            envoyer(t.level);
        }
        if (server.getTickCount() % CADENCE != 0) return;
        Donnees d = Donnees.get(server);
        for (ServerLevel level : server.getAllLevels()) {
            trappes(level);
            List<Lien> liens = d.liens(level);
            boolean change = false;
            for (int i = liens.size() - 1; i >= 0; i--) {
                Lien l = liens.get(i);
                if (!level.isLoaded(l.bidon) || !level.isLoaded(l.epave)) continue;
                BlockState b = level.getBlockState(l.bidon), e = level.getBlockState(l.epave);
                if (!(b.getBlock() instanceof BidonBlock) || reservoir(e) == null) {
                    // Jerrican ou épave enlevé : le siphon tombe par terre.
                    liens.remove(i);
                    Block.popResource(level, l.bidon, new ItemStack(BuiltInRegistries.ITEM.get(FuelSourceBlock.rl(ID))));
                    change = true;
                    continue;
                }
                if (!l.actif) continue;
                int dedans = b.getValue(BidonBlock.LITRES), reste = d.reste(level, l.epave, e);
                if (dedans < Pompage.JERRICAN && reste > 0) {
                    level.setBlock(l.bidon, b.setValue(BidonBlock.LITRES, ++dedans), Block.UPDATE_CLIENTS);
                    d.reste(level, l.epave, --reste);
                }
                if (dedans < Pompage.JERRICAN && reste > 0) continue;
                liens.set(i, new Lien(l.bidon, l.epave, false));
                level.playSound(null, l.bidon, (dedans >= Pompage.JERRICAN ? fr.pandoramc.mob.Mobs.SIPHON_PLEIN : fr.pandoramc.mob.Mobs.SIPHON_VIDE).get(), SoundSource.BLOCKS, 1.2F, 1);
                change = true;
            }
            if (change) {
                d.setDirty();
                envoyer(level);
            }
        }
    }

    /** La trappe à essence d'une épave est ouverte tant qu'un siphon y est accroché, puis se referme. */
    private static void trappes(ServerLevel level) {
        Donnees d = Donnees.get(level.getServer());
        Set<BlockPos> voulues = new HashSet<>(), ouvertes = d.trappes(level);
        for (Lien l : d.liens(level)) voulues.add(l.epave);
        for (Tenu t : TENUS.values()) if (t.level == level && level.isLoaded(t.pos) && reservoir(level.getBlockState(t.pos)) != null) voulues.add(t.pos);
        for (BlockPos p : voulues) {
            if (ouvertes.contains(p) || !level.isLoaded(p)) continue;
            EpaveBlock.ouvrir(level, p, "trappe", true);
            ouvertes.add(p);
            d.setDirty();
        }
        // Une épave pas chargée sera refermée quand quelqu'un reviendra.
        if (ouvertes.removeIf(p -> {
            if (voulues.contains(p) || !level.isLoaded(p)) return false;
            EpaveBlock.ouvrir(level, p, "trappe", false);
            return true;
        })) d.setDirty();
    }

    // ---- ce qu'on garde ----

    static final class Donnees extends SavedData {
        /** Litres restants des épaves déjà siphonnées : monde|position. */
        private final Map<String, Integer> restes = new HashMap<>();
        private final Map<String, List<Lien>> liens = new HashMap<>();
        /** Trappes ouvertes par un siphon, à refermer ensuite. */
        private final Map<String, Set<BlockPos>> trappes = new HashMap<>();

        static Donnees get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Donnees::new, Donnees::lire, null), "pandoramc_siphons");
        }

        List<Lien> liens(ServerLevel level) {
            return liens.computeIfAbsent(level.dimension().location().toString(), k -> new ArrayList<>());
        }

        Set<BlockPos> trappes(ServerLevel level) {
            return trappes.computeIfAbsent(level.dimension().location().toString(), k -> new HashSet<>());
        }

        private static String cle(ServerLevel level, BlockPos pos) {
            return level.dimension().location() + "|" + pos.asLong();
        }

        /** Une épave jamais touchée a une quantité au hasard, toujours la même à cet endroit. */
        int reste(ServerLevel level, BlockPos pos, BlockState s) {
            Integer l = restes.get(cle(level, pos));
            if (l != null) return l;
            Reservoir r = reservoir(s);
            return r == null ? 0 : r.min + RandomSource.create(Mth.getSeed(pos) ^ level.getSeed()).nextInt(r.max - r.min + 1);
        }

        void reste(ServerLevel level, BlockPos pos, int litres) {
            restes.put(cle(level, pos), litres);
            setDirty();
        }

        private static Donnees lire(CompoundTag tag, HolderLookup.Provider registries) {
            Donnees d = new Donnees();
            CompoundTag r = tag.getCompound("restes"), l = tag.getCompound("liens"), o = tag.getCompound("trappes");
            for (String k : o.getAllKeys()) {
                Set<BlockPos> x = new HashSet<>();
                for (long p : o.getLongArray(k)) x.add(BlockPos.of(p));
                d.trappes.put(k, x);
            }
            for (String k : r.getAllKeys()) d.restes.put(k, r.getInt(k));
            for (String k : l.getAllKeys()) {
                List<Lien> x = new ArrayList<>();
                for (Tag t : l.getList(k, Tag.TAG_COMPOUND)) {
                    CompoundTag c = (CompoundTag) t;
                    x.add(new Lien(BlockPos.of(c.getLong("bidon")), BlockPos.of(c.getLong("epave")), c.getBoolean("actif")));
                }
                d.liens.put(k, x);
            }
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            CompoundTag r = new CompoundTag(), l = new CompoundTag(), o = new CompoundTag();
            trappes.forEach((k, v) -> {
                if (!v.isEmpty()) o.putLongArray(k, v.stream().mapToLong(BlockPos::asLong).toArray());
            });
            restes.forEach(r::putInt);
            liens.forEach((k, v) -> {
                ListTag x = new ListTag();
                for (Lien i : v) {
                    CompoundTag c = new CompoundTag();
                    c.putLong("bidon", i.bidon.asLong());
                    c.putLong("epave", i.epave.asLong());
                    c.putBoolean("actif", i.actif);
                    x.add(c);
                }
                if (!x.isEmpty()) l.put(k, x);
            });
            tag.put("restes", r);
            tag.put("liens", l);
            tag.put("trappes", o);
            return tag;
        }
    }

    /** Une épave posée à la main est neuve : on oublie celle qui était là avant. */
    @SubscribeEvent
    public static void onPose(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || reservoir(event.getPlacedBlock()) == null) return;
        Donnees d = Donnees.get(level.getServer());
        if (d.restes.remove(Donnees.cle(level, event.getPos())) != null) d.setDirty();
    }

    // ---- les joueurs ----

    private static Etat etat(ServerLevel level) {
        List<Prise> prises = new ArrayList<>();
        TENUS.forEach((id, t) -> {
            if (t.level == level && level.getPlayerByUUID(id) != null) prises.add(new Prise(level.getPlayerByUUID(id).getId(), t.pos));
        });
        return new Etat(List.copyOf(Donnees.get(level.getServer()).liens(level)), prises);
    }

    private static void envoyer(ServerLevel level) {
        trappes(level);
        PacketDistributor.sendToPlayersInDimension(level, etat(level));
    }

    private static void envoyer(PlayerEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) PacketDistributor.sendToPlayer(p, etat(p.serverLevel()));
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        envoyer(event);
    }

    @SubscribeEvent
    public static void onMonde(PlayerEvent.PlayerChangedDimensionEvent event) {
        envoyer(event);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        envoyer(event);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        TENUS.clear();
    }
}
