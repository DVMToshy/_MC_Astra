package fr.pandoramc.mob;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEditsNetwork;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.OwnableEntity;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.RandomSource;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Système Mob : les réglages des monstres voyagent du serveur vers les clients (menu Systèmes › Mob),
 * et un administrateur peut les actualiser ou faire apparaître un monstre devant lui.
 */
public final class MobNetwork {
    private MobNetwork() {}

    /** Serveur → client : tous les réglages. */
    public record AllPayload(String json) implements CustomPacketPayload {
        public static final Type<AllPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "mob_reglages"));
        public static final StreamCodec<ByteBuf, AllPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 18), AllPayload::json, AllPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un administrateur actualise les réglages. */
    public record SavePayload(String json) implements CustomPacketPayload {
        public static final Type<SavePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "mob_actualiser"));
        public static final StreamCodec<ByteBuf, SavePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 18), SavePayload::json, SavePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un administrateur fait apparaître un monstre devant lui, dans la couleur choisie. */
    public record SpawnPayload(String mob, int variant) implements CustomPacketPayload {
        public static final Type<SpawnPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "mob_apparition"));
        public static final StreamCodec<ByteBuf, SpawnPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), SpawnPayload::mob, ByteBufCodecs.VAR_INT, SpawnPayload::variant, SpawnPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : catégories et zones anti-spawn. */
    public record ZonesPayload(String json) implements CustomPacketPayload {
        public static final Type<ZonesPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "mob_zones"));
        public static final StreamCodec<ByteBuf, ZonesPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 20), ZonesPayload::json, ZonesPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Client → serveur : un administrateur agit sur les zones. {@code action} : « categories » (arg = JSON des
     * catégories), « vanilla » (arg = « 1,0 » : monstres, autres créatures de Minecraft bloqués partout), « supprimer » (arg = id de la zone), « delimiteur » (arg = id de la catégorie : donne l'item).
     */
    public record ZoneActionPayload(String action, String arg) implements CustomPacketPayload {
        public static final Type<ZoneActionPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "mob_zone_action"));
        public static final StreamCodec<ByteBuf, ZoneActionPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(32), ZoneActionPayload::action, ByteBufCodecs.stringUtf8(1 << 18), ZoneActionPayload::arg,
                ZoneActionPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : réglages de la migration et hardes en ce moment (pour le menu d'un administrateur). */
    public record MigrationPayload(String reglages, String hardes) implements CustomPacketPayload {
        public static final Type<MigrationPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "mob_migration"));
        public static final StreamCodec<ByteBuf, MigrationPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 14), MigrationPayload::reglages, ByteBufCodecs.stringUtf8(1 << 16), MigrationPayload::hardes, MigrationPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Client → serveur : page Migration du menu Mob. {@code action} : « voir », « reglages » (arg = JSON),
     * « partir » et « aller » (arg = numéro de la harde), « appeler » (arg = nom du groupe).
     */
    public record MigrationActionPayload(String action, String arg) implements CustomPacketPayload {
        public static final Type<MigrationActionPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "mob_migration_action"));
        public static final StreamCodec<ByteBuf, MigrationActionPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(32), MigrationActionPayload::action, ByteBufCodecs.stringUtf8(1 << 14), MigrationActionPayload::arg, MigrationActionPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Côté client : la page Migration reçoit l'état des hardes (branché par le menu). */
    public static java.util.function.Consumer<MigrationPayload> migration = p -> {};

    private static void handleMigration(MigrationActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || !ItemEditsNetwork.canEdit(player)) return;
            boolean fait = true;
            try {
                switch (payload.action()) {
                    case "reglages" -> Migration.regler(player.server, payload.arg());
                    case "partir" -> fait = Migration.partir(player, Integer.parseInt(payload.arg()));
                    case "aller" -> fait = Migration.rejoindre(player, Integer.parseInt(payload.arg()));
                    case "appeler" -> fait = Migration.appeler(player, payload.arg());
                    default -> { }
                }
            } catch (NumberFormatException e) {
                return;
            }
            if (!fait) player.displayClientMessage(Component.literal("Impossible ici : pas de forêt ou de passage assez près."), true);
            PacketDistributor.sendToPlayer(player, new MigrationPayload(Migration.json(Migration.tout()), Migration.vues(player.server)));
        });
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(AllPayload.TYPE, AllPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            Mobs.load(p.json());
            Mobs.listener.run();
        }));
        registrar.playToServer(SavePayload.TYPE, SavePayload.STREAM_CODEC, MobNetwork::handleSave);
        registrar.playToServer(SpawnPayload.TYPE, SpawnPayload.STREAM_CODEC, MobNetwork::handleSpawn);
        registrar.playToClient(ZonesPayload.TYPE, ZonesPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            Zones.load(p.json());
            Zones.listener.run();
        }));
        registrar.playToClient(MigrationPayload.TYPE, MigrationPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> migration.accept(p)));
        registrar.playToServer(MigrationActionPayload.TYPE, MigrationActionPayload.STREAM_CODEC, MobNetwork::handleMigration);
        registrar.playToServer(ZoneActionPayload.TYPE, ZoneActionPayload.STREAM_CODEC, MobNetwork::handleZoneAction);
    }

    private static void handleSave(SavePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!ItemEditsNetwork.canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier les monstres."), true);
                return;
            }
            Mobs.load(payload.json());
            MobData.get(player.server).store(Mobs.json());
            Mobs.applyAll(player.server);
            PandoraMC.LOGGER.info("PandoraMC : {} a actualisé les réglages des monstres", player.getGameProfile().getName());
            PacketDistributor.sendToAllPlayers(new AllPayload(Mobs.json()));
        });
    }

    private static void handleSpawn(SpawnPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!ItemEditsNetwork.canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent faire apparaître un monstre."), true);
                return;
            }
            Mobs.Def def = Mobs.def(payload.mob());
            if (def == null) return;
            ServerLevel level = player.serverLevel();
            LivingEntity entity = def.type().get().create(level);
            if (entity == null) return;
            // À quelques blocs devant le joueur, tourné vers lui.
            Vec3 forward = Vec3.directionFromRotation(0F, player.getYRot());
            Vec3 pos = player.position().add(forward.x * 4.0, 0.1, forward.z * 4.0);
            entity.moveTo(pos.x, pos.y, pos.z, player.getYRot() + 180F, 0F);
            if (entity instanceof Mob mob) {
                mob.finalizeSpawn(level, level.getCurrentDifficultyAt(mob.blockPosition()), MobSpawnType.COMMAND, null);
            }
            if (entity instanceof Mobs.Custom custom && payload.variant() >= 0) custom.setVariant(payload.variant());
            level.addFreshEntity(entity);
            if (level.getDifficulty() == Difficulty.PEACEFUL && entity instanceof net.minecraft.world.entity.monster.Enemy) {
                player.displayClientMessage(Component.literal("Difficulté Paisible : les monstres hostiles disparaissent aussitôt."), false);
            }
        });
    }

    private static void handleZoneAction(ZoneActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!ItemEditsNetwork.canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier les zones."), true);
                return;
            }
            switch (payload.action()) {
                case "categories" -> {
                    Zones.setCategories(payload.arg());
                    saveZones(player.server);
                }
                case "vanilla" -> {
                    String[] parts = payload.arg().split(",");
                    if (parts.length != 2) return;
                    Zones.setVanilla(parts[0].equals("1"), parts[1].equals("1"));
                    saveZones(player.server);
                }
                case "supprimer" -> {
                    try {
                        Zones.removeZone(Integer.parseInt(payload.arg()));
                    } catch (NumberFormatException ignored) {
                        return;
                    }
                    saveZones(player.server);
                }
                case "delimiteur" -> {
                    int id;
                    try {
                        id = Integer.parseInt(payload.arg());
                    } catch (NumberFormatException ignored) {
                        return;
                    }
                    if (Zones.category(id) == null) return;
                    ItemStack held = player.getMainHandItem();
                    if (held.is(Mobs.ZONE_WAND.get())) {
                        held.set(Zones.WAND_CATEGORY.get(), id);
                    } else {
                        ItemStack stack = new ItemStack(Mobs.ZONE_WAND.get());
                        stack.set(Zones.WAND_CATEGORY.get(), id);
                        if (!player.getInventory().add(stack)) player.drop(stack, false);
                    }
                }
                default -> {}
            }
        });
    }

    /** Crée une zone (délimiteur) et prévient tout le monde. */
    static Zones.Zone createZone(ServerPlayer player, int category, BlockPos a, BlockPos b) {
        Zones.Zone zone = Zones.addZone(category, player.level().dimension().location().toString(), a, b);
        PandoraMC.LOGGER.info("PandoraMC : {} a créé une zone anti-spawn {} → {}", player.getGameProfile().getName(), a, b);
        saveZones(player.server);
        return zone;
    }

    private static void saveZones(MinecraftServer server) {
        MobData.get(server).storeZones(Zones.json());
        PacketDistributor.sendToAllPlayers(new ZonesPayload(Zones.json()));
        cullLoaded(server);
    }

    /** Marque d'un mob voulu par quelqu'un (œuf, commande, menu Mob, reproduction…) : les zones ne le retirent jamais. */
    private static final String WANTED = "pandoramc_voulu";

    /**
     * Un mob interdit là où il se trouve doit-il être retiré ? Jamais s'il a été voulu par quelqu'un
     * ou si un joueur y tient (nommé, apprivoisé, en laisse, monté…).
     */
    private static boolean shouldRemove(Mob mob) {
        if (mob.getPersistentData().getBoolean(WANTED)) return false;
        if (mob.hasCustomName() || mob.isLeashed() || mob.isPersistenceRequired()) return false;
        if (mob.isPassenger() || mob.isVehicle()) return false;
        if (mob instanceof OwnableEntity owned && owned.getOwnerUUID() != null) return false;
        return Zones.blocked(mob);
    }

    /** Retire tout de suite les mobs déjà présents qui sont maintenant interdits (après un changement dans le menu). */
    static void cullLoaded(MinecraftServer server) {
        if (Zones.zones().isEmpty() && !Zones.vanillaMonsters() && !Zones.vanillaOthers()) return;
        int removed = 0;
        for (ServerLevel level : server.getAllLevels()) {
            List<Mob> doomed = new ArrayList<>();
            for (Entity e : level.getAllEntities()) {
                if (e instanceof Mob mob && mob.isAlive() && shouldRemove(mob)) doomed.add(mob);
            }
            for (Mob mob : doomed) mob.discard();
            removed += doomed.size();
        }
        if (removed > 0) PandoraMC.LOGGER.info("PandoraMC : {} mob(s) interdit(s) retiré(s) du monde", removed);
    }

    /** Zones anti-spawn : un monstre interdit dans la zone n'apparaît pas (sauf œuf, commande, menu Mob…). */
    @SubscribeEvent
    public static void onFinalizeSpawn(FinalizeSpawnEvent event) {
        if (!Zones.blockable(event.getSpawnType())) {
            event.getEntity().getPersistentData().putBoolean(WANTED, true);
            return;
        }
        if (extraSpawn) return;
        if (Zones.zones().isEmpty() && !Zones.vanillaMonsters() && !Zones.vanillaOthers()) return;
        Mob mob = event.getEntity();
        ServerLevel level = event.getLevel().getLevel();
        String dim = level.dimension().location().toString();
        if (Zones.blocked(mob.getType(), dim, event.getX(), event.getZ())
                || Zones.noVariantLeft(mob.getType(), dim, event.getX(), event.getZ())) {
            event.setSpawnCancelled(true);
            return;
        }
        // Taux d'apparition de la zone : en dessous de 100 %, une partie des apparitions est annulée ;
        // au-dessus, des mobs en plus apparaissent à côté (apparitions naturelles seulement).
        int rate = Zones.rate(dim, event.getX(), event.getZ());
        if (rate == 100) return;
        RandomSource random = level.getRandom();
        if (rate < 100) {
            if (random.nextInt(100) >= rate) event.setSpawnCancelled(true);
            return;
        }
        MobSpawnType type = event.getSpawnType();
        if (type != MobSpawnType.NATURAL && type != MobSpawnType.CHUNK_GENERATION) return;
        int extra = (rate - 100) / 100 + (random.nextInt(100) < (rate - 100) % 100 ? 1 : 0);
        if (extra <= 0) return;
        EntityType<?> kind = mob.getType();
        double x = event.getX(), y = event.getY(), z = event.getZ();
        level.getServer().execute(() -> {
            for (int i = 0; i < extra; i++) spawnExtra(level, kind, x, y, z);
        });
    }

    /** Vrai pendant qu'on fait apparaître les mobs « en plus » d'une zone (ils ne repassent pas par le taux). */
    private static boolean extraSpawn = false;

    private static void spawnExtra(ServerLevel level, EntityType<?> kind, double x, double y, double z) {
        if (!(kind.create(level) instanceof Mob extra)) return;
        RandomSource random = level.getRandom();
        double px = x + random.nextInt(3) - 1, pz = z + random.nextInt(3) - 1;
        extra.moveTo(px, y, pz, random.nextFloat() * 360F, 0F);
        if (!level.noCollision(extra) || !extra.checkSpawnObstruction(level)) {
            extra.moveTo(x, y, z, random.nextFloat() * 360F, 0F);
            if (!level.noCollision(extra)) {
                extra.discard();
                return;
            }
        }
        extraSpawn = true;
        try {
            extra.finalizeSpawn(level, level.getCurrentDifficultyAt(extra.blockPosition()), MobSpawnType.NATURAL, null);
            level.addFreshEntityWithPassengers(extra);
        } finally {
            extraSpawn = false;
        }
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        Mobs.load(MobData.get(event.getServer()).state());
        Zones.load(MobData.get(event.getServer()).zones());
        Mobs.applyAll(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        Mobs.load("");
        Zones.load("");
        TO_REMOVE.clear();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, new AllPayload(Mobs.json()));
            PacketDistributor.sendToPlayer(player, new ZonesPayload(Zones.json()));
        }
    }

    /** Un monstre du mod qui arrive dans le monde (apparition ou chargement) prend les réglages actuels. */
    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (event.getEntity() instanceof Mobs.Custom custom) custom.applyStats();
        if (!(event.getEntity() instanceof Mob mob)) return;
        if (Zones.zones().isEmpty() && !Zones.vanillaMonsters() && !Zones.vanillaOthers()) return;
        if (!event.loadedFromDisk()) {
            // Arrivée toute neuve d'un mob interdit ici : on regarde d'où il vient.
            if (!shouldRemove(mob)) return;
            MobSpawnType type = mob.getSpawnType();
            if ((type != null && !Zones.blockable(type)) || (type == null && mob.isBaby())) {
                // Voulu par quelqu'un (œuf, commande, reproduction…) : on le garde pour de bon.
                mob.getPersistentData().putBoolean(WANTED, true);
            } else {
                // Apparition naturelle (ou par un chemin qui a échappé au premier blocage) : refusée.
                event.setCanceled(true);
            }
            return;
        }
        // Mob rechargé depuis la sauvegarde (reconnexion, chunk rechargé) : s'il est interdit ici, il ne revient pas.
        // Retiré au tick suivant seulement : le retirer pendant son arrivée laissait un « fantôme » figé chez le joueur.
        if (shouldRemove(mob)) TO_REMOVE.add(mob);
    }

    /** Mobs interdits rechargés depuis la sauvegarde, à retirer une fois bien installés dans le monde. */
    private static final java.util.Queue<Mob> TO_REMOVE = new java.util.concurrent.ConcurrentLinkedQueue<>();

    @SubscribeEvent
    public static void onServerTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        Mob mob;
        while ((mob = TO_REMOVE.poll()) != null) {
            if (mob.isAlive() && !mob.isRemoved()) mob.discard();
        }
    }
}
