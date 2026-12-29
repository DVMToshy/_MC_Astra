package fr.pandoramc.generateur;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.agriculture.TuyauBlock;
import fr.pandoramc.carburant.Pompage;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Carburant et usure des générateurs.
 * - Réservoir (60 L par défaut, réglable par l'admin) rempli avec des jerricans (20 L chacun) posés dans l'interface.
 *   Allumé, le moteur consomme (6 L/h par défaut, réglable) ; réservoir vide = panne sèche, il s'éteint.
 * - Ces valeurs sont celles du petit générateur ; les deux plus gros ont les leurs (voir {@link Modele}).
 * - Usure : elle monte quand il tourne (100 % en 2 h avec des pannes « normales », 4 h « rares », 1 h « fréquentes »,
 *   jamais si les pannes sont coupées). Au-delà de 75 % il peut tomber en panne, à 100 % il casse à coup sûr.
 *   La maintenance (mini-jeu, avec le tournevis) la remet à zéro ; possible dès 25 %, conseillée à 50 %.
 * - Cuve de gazole reliée par des tuyaux de carburant : elle remplit le réservoir au fur et à mesure.
 * - Pièces d'amélioration (voir {@link Piece}) : moins d'usure, moins de pannes, plus résistant.
 * Clic droit sur le générateur : son interface (jerrican, jauges, démarrer / arrêter, maintenance).
 */
public final class Carburant {
    public static final int JERRICAN = 20, RESERVOIR = 60, CONSO = 6;
    public static final int MIN_RESERVOIR = 20, MAX_RESERVOIR = 1000, MIN_CONSO = 1, MAX_CONSO = 60;
    /** Seuils d'usure (%) : maintenance possible, conseillée, urgente (risque de panne). */
    public static final int MAINT_MIN = 25, MAINT_CONSEIL = 50, MAINT_URGENT = 75;

    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, PandoraMC.MODID);
    public static final DeferredHolder<MenuType<?>, MenuType<GeneratorMenu>> MENU =
            MENUS.register("generateur", () -> new MenuType<GeneratorMenu>(GeneratorMenu::client, FeatureFlags.DEFAULT_FLAGS));

    private Carburant() {}

    static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, path);
    }

    /** Jerricans pleins → leur version vide (le rouge et le militaire). */
    public static final java.util.Map<String, String> CANS = java.util.Map.of("jerrican", "jerrican_vide", "jerrican_olive", "jerrican_olive_vide");

    public static boolean isFuel(ItemStack stack) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return PandoraMC.MODID.equals(id.getNamespace()) && CANS.containsKey(id.getPath());
    }

    /** Jerrican vide de la même couleur que ce jerrican plein (vide si inconnu). */
    public static ItemStack emptied(ItemStack full) {
        String vide = CANS.get(BuiltInRegistries.ITEM.getKey(full.getItem()).getPath());
        net.minecraft.world.item.Item item = vide == null ? net.minecraft.world.item.Items.AIR : BuiltInRegistries.ITEM.get(rl(vide));
        return item == net.minecraft.world.item.Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    public static boolean isTool(ItemStack stack) {
        return rl("tournevis").equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    /** Heures pour passer de 0 à 100 % d'usure selon la fréquence des pannes (0 = jamais). */
    static double usureHours(int pannes) {
        return switch (pannes) {
            case 0 -> 0;
            case 1 -> 4;
            case 3 -> 1;
            default -> 2;
        };
    }

    // --- Données ------------------------------------------------------------------------------------

    /** Un générateur : carburant (litres), usure (%), case du jerrican puis une case par pièce d'amélioration. */
    static final class Tank extends SimpleContainer {
        final Data data;
        double fuel, usure;
        /** Les cuves reliées, et quand on les a cherchées. */
        private List<BlockPos> cuves = List.of();
        private int vuVersion = -1;
        private long vuHeure;

        Tank(Data data) {
            super(GeneratorMenu.SIZE);
            this.data = data;
        }

        /** Les pièces montées, un bit par pièce. */
        int pieces() {
            int bits = 0;
            for (Piece p : Piece.values()) if (p.est(getItem(p.slot()))) bits |= 1 << p.ordinal();
            return bits;
        }

        List<BlockPos> cuves(ServerLevel level, BlockPos pos) {
            long h = level.getGameTime();
            if (vuVersion != TuyauBlock.version() || Math.abs(h - vuHeure) >= 200) {
                cuves = TuyauBlock.cuvesDeGazole(level, pos);
                vuVersion = TuyauBlock.version();
                vuHeure = h;
            }
            return cuves;
        }

        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            return slot == 0 ? isFuel(stack) : Piece.values()[slot - 1].est(stack);
        }

        @Override
        public void setChanged() {
            super.setChanged();
            data.setDirty();
        }
    }

    static final class Data extends SavedData {
        final Map<String, Tank> tanks = new HashMap<>();

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(
                    new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_carburant");
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data d = new Data();
            ListTag list = tag.getList("Generateurs", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag t = list.getCompound(i);
                Tank tank = new Tank(d);
                tank.fuel = t.getDouble("Carburant");
                tank.usure = t.getDouble("Usure");
                NonNullList<ItemStack> items = NonNullList.withSize(GeneratorMenu.SIZE, ItemStack.EMPTY);
                ContainerHelper.loadAllItems(t, items, registries);
                for (int k = 0; k < items.size(); k++) tank.setItem(k, items.get(k));
                d.tanks.put(t.getString("Cle"), tank);
            }
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag list = new ListTag();
            for (Map.Entry<String, Tank> e : tanks.entrySet()) {
                CompoundTag t = new CompoundTag();
                t.putString("Cle", e.getKey());
                t.putDouble("Carburant", e.getValue().fuel);
                t.putDouble("Usure", e.getValue().usure);
                ContainerHelper.saveAllItems(t, e.getValue().getItems(), registries);
                list.add(t);
            }
            tag.put("Generateurs", list);
            return tag;
        }
    }

    /** Le réservoir d'un générateur ; un générateur jamais vu démarre le plein fait. */
    static Tank tank(MinecraftServer server, String key) {
        Data d = Data.get(server);
        Tank t = d.tanks.get(key);
        if (t == null) {
            t = new Tank(d);
            t.fuel = reservoir(server, key);
            d.tanks.put(key, t);
            d.setDirty();
        }
        return t;
    }

    static int reservoir(MinecraftServer server, String key) {
        Bases.Base b = Bases.get(server, key);
        return b == null ? Bases.modele(server, key).reservoir : b.reservoir;
    }

    static int conso(MinecraftServer server, String key) {
        Bases.Base b = Bases.get(server, key);
        return b == null ? Bases.modele(server, key).conso : b.conso;
    }

    /** Consommation réelle (L/h) : celle du moteur + les frigos et congélateurs qu'il fait marcher. */
    public static double totalConso(MinecraftServer server, String key) {
        return conso(server, key) + fr.pandoramc.food.Fridges.load(server, key)
                + fr.pandoramc.station.MerchantSettings.load(server, key)
                + fr.pandoramc.labo.Courant.load(server, key)
                + fr.pandoramc.agriculture.Courant.load(server, key);
    }

    static int pannes(MinecraftServer server, String key) {
        Bases.Base b = Bases.get(server, key);
        return b == null ? 2 : b.pannes;
    }

    /** Infos pour l'appli Générateur et le menu admin. */
    public static void describe(MinecraftServer server, String key, com.google.gson.JsonObject o) {
        Tank t = tank(server, key);
        o.addProperty("carburant", Math.round(t.fuel * 10) / 10.0);
        o.addProperty("reservoir", reservoir(server, key));
        o.addProperty("conso", conso(server, key));
        o.addProperty("consoTotale", Math.round(totalConso(server, key) * 10) / 10.0);
        o.addProperty("usure", (int) Math.floor(t.usure));
        int pieces = t.pieces();
        o.addProperty("usureH", usureHours(pannes(server, key)) * Bases.modele(server, key).endurance * Piece.endurance(pieces));
        o.addProperty("puissance", Bases.modele(server, key).puissance);
        o.addProperty("urgent", Piece.urgent(pieces));
        o.addProperty("pieces", Integer.bitCount(pieces));
        ServerLevel level = Bases.level(server, key);
        if (level != null && level.isLoaded(Bases.pos(key))) {
            List<BlockPos> cuves = t.cuves(level, Bases.pos(key));
            o.addProperty("cuves", cuves.size());
            o.addProperty("cuveL", Math.round(contenu(level, cuves) * 10) / 10.0);
            o.addProperty("cuveMax", capacite(level, cuves));
        }
        // Détail de la consommation : le moteur, puis chaque appareil branché (appli Générateur).
        com.google.gson.JsonArray list = new com.google.gson.JsonArray();
        com.google.gson.JsonObject engine = new com.google.gson.JsonObject();
        engine.addProperty("type", "moteur");
        engine.addProperty("lh", (double) conso(server, key));
        list.add(engine);
        BlockPos gp = Bases.pos(key);
        fr.pandoramc.food.Fridges.consumers(server, key, gp, list);
        fr.pandoramc.station.MerchantSettings.consumers(server, key, gp, list);
        fr.pandoramc.labo.Courant.consumers(server, key, gp, list);
        fr.pandoramc.agriculture.Courant.consumers(server, key, gp, list);
        o.add("consos", list);
    }

    private static double contenu(ServerLevel level, List<BlockPos> cuves) {
        return cuves.stream().mapToDouble(c -> Pompage.contenu(level, c)).sum();
    }

    private static int capacite(ServerLevel level, List<BlockPos> cuves) {
        return cuves.stream().mapToInt(c -> Pompage.capacite(level, c)).sum();
    }

    /** Litres par seconde qui passent de la cuve au réservoir. */
    private static final double DEBIT = 2;

    // --- Tour de jeu : consommation, usure, pannes -------------------------------------------------

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 20 != 0) return;
        Amelioration.tick(server);
        Data d = Data.get(server);
        for (String key : Bases.generators(server).toArray(String[]::new)) {
            ServerLevel level = Bases.level(server, key);
            if (level == null) continue;
            BlockPos pos = Bases.pos(key);
            if (!level.isLoaded(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (!(state.getBlock() instanceof GeneratorBlock gen)) continue;
            Tank t = tank(server, key);
            int pieces = t.pieces();
            state = gen.montrer(level, pos, state, pieces);
            List<BlockPos> cuves = t.cuves(level, pos);
            int cap = reservoir(server, key);
            // Jerrican posé : on le vide dans le réservoir dès qu'il y a au moins 10 L de place, sinon dans une cuve reliée.
            boolean place = cap - t.fuel >= 10;
            if (isFuel(t.getItem(0)) && (place || cuves.stream().anyMatch(c -> Pompage.verser(level, c, JERRICAN)))) {
                // Le jerrican vidé reste dans la case : on le reprend pour aller le remplir (draisine, cuve...).
                t.setItem(0, emptied(t.getItem(0)));
                if (place) t.fuel = Math.min(cap, t.fuel + JERRICAN);
                t.setChanged();
                level.playSound(null, pos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 0.6F, 0.7F);
            }
            if (t.fuel > cap) t.fuel = cap;
            double manque = Math.min(DEBIT, cap - t.fuel);
            for (BlockPos c : cuves) {
                if (manque <= 0) break;
                double pris = Pompage.puiser(level, c, manque);
                manque -= pris;
                t.fuel += pris;
                if (pris > 0) d.setDirty();
            }
            if (gen.etat() != GeneratorBlock.Etat.ALLUME) continue;
            t.fuel = Math.max(0, t.fuel - totalConso(server, key) / 3600.0);
            double hours = usureHours(pannes(server, key)) * gen.modele().endurance * Piece.endurance(pieces);
            if (hours > 0) t.usure = Math.min(100, t.usure + 100 / (hours * 3600));
            d.setDirty();
            if (t.fuel <= 0) {
                gen.switchTo(level, pos, state, GeneratorBlock.Etat.ETEINT);
                level.playSound(null, pos, SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 0.7F, 0.4F);
                notify(level, pos, "Panne sèche : le générateur n'a plus de carburant.");
                continue;
            }
            if (level.random.nextDouble() < Piece.risque(pieces, t.usure)) gen.breakDown(level, pos, state);
        }
    }

    private static void notify(ServerLevel level, BlockPos pos, String msg) {
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(Vec3.atCenterOf(pos)) < 24 * 24) p.displayClientMessage(Component.literal(msg), true);
        }
    }

    /** Réparé (mini-jeu de la panne) : comme neuf. */
    static void reset(MinecraftServer server, String key) {
        tank(server, key).usure = 0;
        Data.get(server).setDirty();
    }

    // --- Interface (clic droit) ---------------------------------------------------------------------

    static void open(ServerPlayer player, ServerLevel level, BlockPos pos) {
        Bases.placed(level, pos);
        String key = Bases.key(level, pos);
        MinecraftServer server = level.getServer();
        Tank t = tank(server, key);
        ContainerData data = new ContainerData() {
            private int gene;
            private long vu = Long.MIN_VALUE;

            /** Compté une fois par seconde. */
            private int gene() {
                long h = level.getGameTime();
                if (vu == Long.MIN_VALUE || h - vu >= 20) {
                    vu = h;
                    gene = Amelioration.gene(level, pos).size();
                }
                return gene;
            }

            @Override
            public int get(int i) {
                return switch (i) {
                    case GeneratorMenu.FUEL -> (int) Math.round(t.fuel * 10);
                    case GeneratorMenu.CAP -> reservoir(server, key);
                    case GeneratorMenu.CONSO -> (int) Math.round(totalConso(server, key) * 10);
                    case GeneratorMenu.USURE -> (int) Math.round(t.usure * 10);
                    case GeneratorMenu.ETAT -> {
                        GeneratorBlock.Etat e = Bases.etat(level, pos);
                        yield e == null ? 0 : e.ordinal();
                    }
                    case GeneratorMenu.CUVES -> t.cuves(level, pos).size();
                    case GeneratorMenu.CUVE -> (int) Math.min(Short.MAX_VALUE, contenu(level, t.cuves(level, pos)));
                    case GeneratorMenu.CUVE_MAX -> Math.min(Short.MAX_VALUE, capacite(level, t.cuves(level, pos)));
                    case GeneratorMenu.MODELE -> Bases.modele(server, key).ordinal();
                    case GeneratorMenu.VERROU -> Bases.locked(level, pos, player) ? 1 : 0;
                    case GeneratorMenu.GENE -> gene();
                    case GeneratorMenu.PORTEE -> Bases.portee(server, key);
                    case GeneratorMenu.MOTEUR -> conso(server, key);
                    default -> 0;
                };
            }

            @Override
            public void set(int i, int v) {
            }

            @Override
            public int getCount() {
                return GeneratorMenu.DATA;
            }
        };
        Component title = Component.literal(Bases.name(server, key));
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new GeneratorMenu(id, inv, t, data, level, pos), title));
    }

    /** Boutons de l'interface (côté serveur) : 0 = démarrer / arrêter, 1 = maintenance, puis l'amélioration (voir GeneratorMenu). */
    static void button(ServerPlayer player, ServerLevel level, BlockPos pos, int id) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof GeneratorBlock gen)) return;
        String key = Bases.key(level, pos);
        Tank t = tank(level.getServer(), key);
        if (id == 0) {
            if (gen.etat() == GeneratorBlock.Etat.PANNE) {
                player.displayClientMessage(Component.literal("En panne : clic droit avec un tournevis pour le réparer."), true);
                return;
            }
            if (Bases.locked(level, pos, player)) {
                player.displayClientMessage(Component.literal("Générateur verrouillé : réservé aux membres de " + Bases.name(level.getServer(), key) + "."), true);
                return;
            }
            if (gen.etat() == GeneratorBlock.Etat.ETEINT && t.fuel <= 0.05) {
                level.playSound(null, pos, SoundEvents.DISPENSER_FAIL, SoundSource.BLOCKS, 0.8F, 0.6F);
                player.displayClientMessage(Component.literal("Réservoir vide : mets un jerrican, ou relie une cuve pleine."), true);
                return;
            }
            gen.toggle(level, pos, state);
        } else if (id == 1) {
            if (gen.etat() == GeneratorBlock.Etat.PANNE) {
                player.displayClientMessage(Component.literal("Trop tard pour la maintenance : il est en panne, il faut le réparer."), true);
                return;
            }
            if (t.usure < MAINT_MIN) {
                player.displayClientMessage(Component.literal("Pas besoin de maintenance pour l'instant (usure sous " + MAINT_MIN + " %)."), true);
                return;
            }
            if (!hasTool(player)) {
                player.displayClientMessage(Component.literal("Il faut un tournevis dans ton inventaire pour la maintenance."), true);
                return;
            }
            startMaintenance(player, pos);
        } else if (id == GeneratorMenu.PLACE) {
            Amelioration.montrer(player, level, pos);
        } else if (id >= GeneratorMenu.AMELIORER) {
            Amelioration.ameliorer(player, level, pos, id - GeneratorMenu.AMELIORER);
        }
    }

    private static boolean hasTool(Player player) {
        for (ItemStack s : player.getInventory().items) if (isTool(s)) return true;
        return isTool(player.getOffhandItem());
    }

    /** Générateur cassé : le jerrican posé dedans et ses pièces tombent par terre. */
    static void dropAll(ServerLevel level, BlockPos pos) {
        Data d = Data.get(level.getServer());
        Tank t = d.tanks.remove(Bases.key(level, pos));
        if (t == null) return;
        Containers.dropContents(level, pos, t);
        d.setDirty();
    }

    // --- Maintenance (mini-jeu côté client) ---------------------------------------------------------

    public static Consumer<MaintStart> opener = p -> {};
    private record Pending(UUID player, long until) {}
    private static final Map<String, Pending> PENDING = new HashMap<>();

    public record MaintStart(BlockPos pos, int usure) implements CustomPacketPayload {
        public static final Type<MaintStart> TYPE = new Type<>(rl("generateur_maintenance"));
        public static final StreamCodec<ByteBuf, MaintStart> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, MaintStart::pos, ByteBufCodecs.VAR_INT, MaintStart::usure, MaintStart::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record MaintResult(BlockPos pos, boolean ok) implements CustomPacketPayload {
        public static final Type<MaintResult> TYPE = new Type<>(rl("generateur_maintenance_fin"));
        public static final StreamCodec<ByteBuf, MaintResult> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, MaintResult::pos, ByteBufCodecs.BOOL, MaintResult::ok, MaintResult::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void registerPayloads(PayloadRegistrar registrar) {
        registrar.playToClient(MaintStart.TYPE, MaintStart.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> opener.accept(p)));
        registrar.playToServer(MaintResult.TYPE, MaintResult.STREAM_CODEC, Carburant::handleResult);
    }

    private static void startMaintenance(ServerPlayer player, BlockPos pos) {
        String key = Bases.key(player.serverLevel(), pos);
        long now = player.level().getGameTime();
        Pending p = PENDING.get(key);
        if (p != null && now < p.until() && !p.player().equals(player.getUUID())) {
            player.displayClientMessage(Component.literal("Quelqu'un fait déjà la maintenance."), true);
            return;
        }
        PENDING.put(key, new Pending(player.getUUID(), now + 20 * 80));
        player.closeContainer();
        PacketDistributor.sendToPlayer(player, new MaintStart(pos.immutable(), (int) tank(player.server, key).usure));
    }

    private static void handleResult(MaintResult payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            ServerLevel level = player.serverLevel();
            BlockPos pos = payload.pos();
            String key = Bases.key(level, pos);
            Pending p = PENDING.remove(key);
            if (p == null || !p.player().equals(player.getUUID()) || level.getGameTime() > p.until()) return;
            if (player.distanceToSqr(Vec3.atCenterOf(pos)) > 100) return;
            if (!(level.getBlockState(pos).getBlock() instanceof GeneratorBlock)) return;
            Tank t = tank(level.getServer(), key);
            if (payload.ok()) {
                t.usure = 0;
                level.playSound(null, pos, SoundEvents.SMITHING_TABLE_USE, SoundSource.BLOCKS, 0.6F, 1.2F);
                player.displayClientMessage(Component.literal("Maintenance faite : le générateur est comme neuf."), true);
            } else {
                t.usure = Math.min(99, t.usure + 5);
                player.displayClientMessage(Component.literal("Maintenance ratée : l'usure augmente un peu."), true);
            }
            Data.get(level.getServer()).setDirty();
        });
    }

    // --- Réglages de l'admin (voir BaseAdmin) ------------------------------------------------------

    static void adminFill(MinecraftServer server, String key) {
        tank(server, key).fuel = reservoir(server, key);
        Data.get(server).setDirty();
    }
}
