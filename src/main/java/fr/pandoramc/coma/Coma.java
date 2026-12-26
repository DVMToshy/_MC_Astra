package fr.pandoramc.coma;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.blessures.Blessures;
import fr.pandoramc.mob.Morts;
import fr.pandoramc.staff.Staff;
import fr.pandoramc.thirst.Thirst;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * Au lieu de mourir, un joueur tombe dans le coma : il reste couché là où il est tombé, avec ses affaires, sans pouvoir agir
 * ni être blessé, puis se relève tout seul. Le serveur compte le temps (seulement quand le joueur est connecté) et prévient
 * ceux qui le voient. Seuls le vide et un {@code /kill} pendant le coma tuent encore pour de bon.
 */
public final class Coma {
    /** Durée du coma, en ticks : 5 minutes. */
    public static final int DUREE = 5 * 60 * 20;
    /** Temps pour se relever, en ticks. */
    public static final int RELEVE = 40;
    /** À peine relevé, il ne peut pas être blessé pendant ce temps, en ticks. */
    private static final int REPIT = RELEVE + 100;
    /** Faim et soif au réveil, au moins (sur 20) : sinon il retomberait aussitôt. */
    private static final int REVEIL_FAIM = 6;

    /** @param reste ticks avant de se relever ; @param depuis ticks depuis la chute */
    private record Etat(int reste, int depuis) {
        static final Codec<Etat> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.fieldOf("reste").forGetter(Etat::reste), Codec.INT.fieldOf("depuis").forGetter(Etat::depuis)).apply(i, Etat::new));
        static final Etat RIEN = new Etat(0, 0);
    }

    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, PandoraMC.MODID);
    /** Gardé quand il se déconnecte, pas après une vraie mort. */
    private static final Supplier<AttachmentType<Etat>> ETAT = ATTACHMENTS.register("coma",
            () -> AttachmentType.builder(() -> Etat.RIEN).serialize(Etat.CODEC).build());

    /** Où son corps est couché, et comment. */
    private record Corps(Vec3 lieu, float sens, Quaternionf pose) {}

    private static final Map<Player, Corps> CORPS = new WeakHashMap<>();

    /** Comment ce joueur est couché, à donner à {@link Morts#solve} ; null s'il est debout. */
    @Nullable
    public static Quaternionf pose(Player player) {
        Corps c = CORPS.get(player);
        return c == null ? null : c.pose;
    }

    /** Joueurs qui viennent de se relever → instant (en ticks du joueur) où ils redeviennent vulnérables. */
    private static final Map<Player, Integer> REPITS = new WeakHashMap<>();

    private static final ResourceLocation IMMOBILE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "coma");

    /** Côté client : un joueur dans le coma, ou qui se relève. */
    public static final class Vu {
        public int reste, depuis;
        /** Ticks depuis qu'il se relève, -1 tant qu'il est dans le coma. */
        public int leve = -1;
        public Quaternionf pose;

        Vu(int reste, int depuis, Quaternionf pose) {
            this.reste = reste;
            this.depuis = depuis;
            this.pose = pose;
        }
    }

    public static final Map<UUID, Vu> CLIENT = new ConcurrentHashMap<>();

    private Coma() {}

    public static void register(IEventBus modEventBus) {
        ATTACHMENTS.register(modEventBus);
        modEventBus.addListener(Coma::payloads);
    }

    /** Ce joueur est-il dans le coma ? Des deux côtés (client et serveur). */
    public static boolean actif(@Nullable Player player) {
        if (player == null) return false;
        if (player.level().isClientSide) {
            Vu vu = CLIENT.get(player.getUUID());
            return vu != null && vu.leve < 0;
        }
        return player.getData(ETAT).reste > 0;
    }

    // --- Tomber et se relever ---------------------------------------------------------------------

    /** Avant tout le monde : les affaires ne tombent pas, puisqu'il ne meurt pas. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()) return;
        // Déjà dans le coma (/kill), ou tombé dans le vide : il meurt vraiment.
        if (actif(player) || event.getSource().is(DamageTypes.FELL_OUT_OF_WORLD)) return;
        event.setCanceled(true);
        commencer(player, Morts.sens(player, event.getSource()));
    }

    private static void commencer(ServerPlayer player, float sens) {
        player.setHealth(1F);
        player.setData(ETAT, new Etat(DUREE, 0));
        REPITS.remove(player);
        if (player.isSleeping()) player.stopSleeping();
        player.stopRiding();
        player.stopFallFlying();
        player.stopUsingItem();
        if (player.containerMenu != player.inventoryMenu) player.closeContainer();
        if (player.getAbilities().flying) {
            player.getAbilities().flying = false;
            player.onUpdateAbilities();
        }
        player.setSprinting(false);
        // Il s'écroule sur place.
        player.setDeltaMovement(player.getDeltaMovement().multiply(0.2, 1, 0.2));
        player.hurtMarked = true;
        immobiliser(player, true);
        coucher(player, sens);
        for (Mob mob : player.serverLevel().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(64))) oublier(mob, player);
        envoyer(player);
    }

    /** Ce mob le laisse tranquille. */
    private static void oublier(Mob mob, ServerPlayer player) {
        if (mob.getLastHurtByMob() == player) mob.setLastHurtByMob(null);
        if (mob.getTarget() != player) return;
        mob.setTarget(null);
        if (mob.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)) mob.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
        if (mob instanceof NeutralMob neutre) neutre.stopBeingAngry();
        mob.getNavigation().stop();
    }

    private static void coucher(ServerPlayer player, float sens) {
        player.setForcedPose(Pose.SWIMMING);
        CORPS.put(player, new Corps(player.position(), sens, Morts.choisir(player, sens, true)));
    }

    private static void immobiliser(ServerPlayer player, boolean oui) {
        modifier(player.getAttribute(Attributes.MOVEMENT_SPEED), oui, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        modifier(player.getAttribute(Attributes.JUMP_STRENGTH), oui, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        modifier(player.getAttribute(Attributes.KNOCKBACK_RESISTANCE), oui, 1, AttributeModifier.Operation.ADD_VALUE);
    }

    private static void modifier(@Nullable AttributeInstance attribut, boolean oui, double valeur, AttributeModifier.Operation operation) {
        if (attribut == null) return;
        if (oui) attribut.addOrUpdateTransientModifier(new AttributeModifier(IMMOBILE, valeur, operation));
        else attribut.removeModifier(IMMOBILE);
    }

    /** Il se relève là où il est, à moitié de sa vie, sans ses blessures. */
    private static void reveiller(ServerPlayer player) {
        player.setData(ETAT, Etat.RIEN);
        CORPS.remove(player);
        REPITS.put(player, player.tickCount + REPIT);
        immobiliser(player, false);
        player.setForcedPose(null);
        player.removeAllEffects();
        Blessures.repartir(player);
        player.setHealth(player.getMaxHealth() / 2);
        player.getFoodData().setFoodLevel(Math.max(REVEIL_FAIM, player.getFoodData().getFoodLevel()));
        Thirst.set(player, Math.max(REVEIL_FAIM, Thirst.get(player)));
        abriter(player);
        envoyer(player);
    }

    /** Réanimé par quelqu'un avant la fin : il se relève tout de suite, avec cette part de sa vie (0 à 1). */
    public static void reanimer(ServerPlayer player, float vie) {
        if (!actif(player)) return;
        reveiller(player);
        player.setHealth(player.getMaxHealth() * vie);
    }

    /** Tombé dans la lave ou le feu : il se relève à l'endroit sûr le plus proche, sinon il retomberait sans fin. */
    private static void abriter(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        if (!player.isInLava() && !brule(level, player.blockPosition())) return;
        for (BlockPos pos : BlockPos.withinManhattan(player.blockPosition(), 16, 12, 16)) {
            if (!level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), net.minecraft.core.Direction.UP) || !libre(level, pos)
                    || !libre(level, pos.above()) || level.getBlockState(pos.below()).is(Blocks.MAGMA_BLOCK)) continue;
            player.teleportTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            return;
        }
        ServerLevel monde = player.server.overworld();
        BlockPos depart = monde.getSharedSpawnPos();
        player.teleportTo(monde, depart.getX() + 0.5, depart.getY(), depart.getZ() + 0.5, player.getYRot(), 0F);
    }

    private static boolean brule(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).is(BlockTags.FIRE) || level.getBlockState(pos.below()).is(Blocks.MAGMA_BLOCK);
    }

    private static boolean libre(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty() && level.getFluidState(pos).isEmpty() && !brule(level, pos);
    }

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Etat e = player.getData(ETAT);
        if (e.reste <= 0 || !player.isAlive()) return;
        if (e.reste == 1) {
            reveiller(player);
            return;
        }
        player.setData(ETAT, new Etat(e.reste - 1, e.depuis + 1));
        player.setAirSupply(player.getMaxAirSupply());
        player.clearFire();
        player.resetFallDistance();
        if (player.isPassenger()) player.stopRiding();
        if (player.isUsingItem()) player.stopUsingItem();
        if (player.containerMenu != player.inventoryMenu) player.closeContainer();
        // Tombé plus bas, ou emporté par l'eau : il prend la pose qui va à cet endroit.
        Corps corps = CORPS.get(player);
        if (corps == null || player.onGround() && player.position().distanceToSqr(corps.lieu) > 0.3 * 0.3) {
            coucher(player, corps == null ? player.yBodyRot + 180F : corps.sens);
            envoyer(player);
        } else if (e.reste % 200 == 0) {
            PacketDistributor.sendToPlayer(player, payload(player));   // le compte à rebours reste juste même si le serveur rame
        }
    }

    // --- Dans le coma, rien ne l'atteint et il ne fait rien ---------------------------------------

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDamage(LivingIncomingDamageEvent event) {
        DamageSource source = event.getSource();
        if (event.getEntity() instanceof ServerPlayer player && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                && (actif(player) || player.tickCount < REPITS.getOrDefault(player, 0))) {
            event.setCanceled(true);
        } else if (source.getEntity() instanceof ServerPlayer auteur && source.getDirectEntity() == auteur && actif(auteur)) {
            event.setCanceled(true);
        }
    }

    /** Son corps ne récupère pas pendant le coma (cela viderait sa faim pour rien) : sa vie revient au réveil. */
    @SubscribeEvent
    public static void onHeal(LivingHealEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && actif(player)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onTarget(LivingChangeTargetEvent event) {
        LivingEntity cible = event.getNewAboutToBeSetTarget();
        if (cible instanceof ServerPlayer player && actif(player)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onTravel(EntityTravelToDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && actif(player)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onPickup(ItemEntityPickupEvent.Pre event) {
        if (actif(event.getPlayer())) event.setCanPickup(TriState.FALSE);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(AttackEntityEvent event) {
        bloquer(event.getEntity(), event);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUseItem(PlayerInteractEvent.RightClickItem event) {
        bloquer(event.getEntity(), event);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUseBlock(PlayerInteractEvent.RightClickBlock event) {
        bloquer(event.getEntity(), event);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onHitBlock(PlayerInteractEvent.LeftClickBlock event) {
        bloquer(event.getEntity(), event);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUseEntity(PlayerInteractEvent.EntityInteract event) {
        bloquer(event.getEntity(), event);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUseEntityAt(PlayerInteractEvent.EntityInteractSpecific event) {
        bloquer(event.getEntity(), event);
    }

    private static void bloquer(Player player, ICancellableEvent event) {
        if (actif(player)) event.setCanceled(true);
    }

    // --- Réseau -----------------------------------------------------------------------------------

    /** Serveur → clients : ce joueur est dans le coma, ou se relève ({@code reste} = 0). */
    public record Payload(UUID joueur, int reste, int depuis, Quaternionf pose) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "coma"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Payload> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Payload::joueur, ByteBufCodecs.VAR_INT, Payload::reste, ByteBufCodecs.VAR_INT, Payload::depuis,
                ByteBufCodecs.QUATERNIONF, Payload::pose, Payload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void payloads(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Payload.TYPE, Payload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            Vu vu = CLIENT.get(p.joueur);
            if (p.reste <= 0) {
                if (vu != null && vu.leve < 0) vu.leve = 0;
            } else if (vu == null || vu.leve >= 0) {
                CLIENT.put(p.joueur, new Vu(p.reste, p.depuis, p.pose));
            } else {
                vu.reste = p.reste;
                vu.pose = p.pose;
            }
        }));
    }

    private static Payload payload(ServerPlayer player) {
        Etat e = player.getData(ETAT);
        Corps corps = CORPS.get(player);
        return new Payload(player.getUUID(), e.reste, e.depuis, corps == null ? new Quaternionf() : corps.pose);
    }

    private static void envoyer(ServerPlayer player) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, payload(player));
    }

    /** Reconnecté pendant son coma : il le reprend où il en était. */
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !actif(player)) return;
        immobiliser(player, true);
        coucher(player, player.yBodyRot + 180F);
        envoyer(player);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) envoyer(player);
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer cible && event.getEntity() instanceof ServerPlayer moi) {
            PacketDistributor.sendToPlayer(moi, payload(cible));
        }
    }

    // --- Commande ---------------------------------------------------------------------------------

    /** /coma [joueur] et /coma fin [joueur], pour les admins. */
    @SubscribeEvent
    public static void onCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("coma").requires(Coma::admin)
                .executes(ctx -> commande(ctx.getSource(), ctx.getSource().getPlayerOrException(), true))
                .then(Commands.literal("fin")
                        .executes(ctx -> commande(ctx.getSource(), ctx.getSource().getPlayerOrException(), false))
                        .then(Commands.argument("joueur", EntityArgument.player())
                                .executes(ctx -> commande(ctx.getSource(), EntityArgument.getPlayer(ctx, "joueur"), false))))
                .then(Commands.argument("joueur", EntityArgument.player())
                        .executes(ctx -> commande(ctx.getSource(), EntityArgument.getPlayer(ctx, "joueur"), true))));
    }

    /** En LAN, tout le monde a le niveau OP : on ne garde que les vrais OP (voir {@link Staff#isOp}). */
    private static boolean admin(CommandSourceStack source) {
        return source.hasPermission(2) && (!(source.getEntity() instanceof ServerPlayer player) || Staff.isOp(player));
    }

    private static int commande(CommandSourceStack source, ServerPlayer player, boolean tomber) {
        String nom = player.getGameProfile().getName();
        if (tomber == actif(player) || !player.isAlive() || player.isSpectator()) {
            source.sendFailure(Component.literal(nom + (tomber ? " ne peut pas tomber dans le coma maintenant." : " n'est pas dans le coma.")));
            return 0;
        }
        if (tomber) commencer(player, player.yBodyRot + 180F);
        else reveiller(player);
        source.sendSuccess(() -> Component.literal(nom + (tomber ? " tombe dans le coma." : " se relève.")), true);
        return 1;
    }
}
