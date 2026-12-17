package fr.pandoramc.mob;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEditsNetwork;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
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

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(AllPayload.TYPE, AllPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            Mobs.load(p.json());
            Mobs.listener.run();
        }));
        registrar.playToServer(SavePayload.TYPE, SavePayload.STREAM_CODEC, MobNetwork::handleSave);
        registrar.playToServer(SpawnPayload.TYPE, SpawnPayload.STREAM_CODEC, MobNetwork::handleSpawn);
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
            if (level.getDifficulty() == Difficulty.PEACEFUL) {
                player.displayClientMessage(Component.literal("Difficulté Paisible : les monstres hostiles disparaissent aussitôt."), false);
            }
        });
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        Mobs.load(MobData.get(event.getServer()).state());
        Mobs.applyAll(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        Mobs.load("");
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, new AllPayload(Mobs.json()));
    }

    /** Un monstre du mod qui arrive dans le monde (apparition ou chargement) prend les réglages actuels. */
    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof Mobs.Custom custom) custom.applyStats();
    }
}
