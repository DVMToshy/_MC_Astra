package fr.pandoramc.mob;

import java.util.function.Consumer;
import java.util.function.Supplier;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.coma.Coma;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Porter un mob mort sur les épaules, avec ou sans sa peau : clic droit à main nue sur le corps pour le charger, clic droit
 * pour le poser devant soi. Le corps entier est gardé sur le joueur (même s'il se déconnecte) et repart tel quel : ce qui était
 * dépecé ou découpé le reste. Plus il est gros, plus on marche lentement ; on ne court pas, on ne frappe pas, mais on ouvre les portes.
 */
public final class Portage {
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, PandoraMC.MODID);
    /** Le corps porté ; vide s'il ne porte rien. */
    private static final Supplier<AttachmentType<CompoundTag>> PORTE = ATTACHMENTS.register("portage",
            () -> AttachmentType.builder(() -> new CompoundTag()).serialize(CompoundTag.CODEC, t -> !t.isEmpty()).build());
    private static final ResourceLocation POIDS = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "portage");
    private static final String LOURD = "pandoramc_lourd";

    /** Côté client : ce que porte un joueur (branché par le client). */
    public static Consumer<Vue> vue = v -> {};

    private Portage() {}

    public static void register(IEventBus modEventBus) {
        ATTACHMENTS.register(modEventBus);
    }

    static void register(PayloadRegistrar registrar) {
        registrar.playToClient(Vue.TYPE, Vue.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> vue.accept(p)));
        registrar.playToServer(Poser.TYPE, Poser.STREAM_CODEC, Portage::handlePoser);
    }

    /** Côté serveur. */
    public static boolean porte(Player player) {
        return player.hasData(PORTE) && !player.getData(PORTE).isEmpty();
    }

    /** Ce qu'on peut encore ouvrir ou pousser, les épaules chargées. */
    public static boolean passage(BlockState s) {
        return s.getBlock() instanceof DoorBlock || s.getBlock() instanceof FenceGateBlock || s.getBlock() instanceof TrapDoorBlock
                || s.getBlock() instanceof ButtonBlock || s.getBlock() instanceof LeverBlock || s.getBlock() instanceof fr.pandoramc.content.DigicodeBlock;
    }

    /** Clic droit à main nue sur un corps couché (voir {@link Corps#onInteract}). */
    static void prendre(ServerPlayer player, LivingEntity body) {
        if (porte(player) || Coma.actif(player) || player.isPassenger() || player.isSpectator() || body.isRemoved()) return;
        CompoundTag tag = new CompoundTag();
        if (!body.saveAsPassenger(tag)) return;
        // Un lièvre ne pèse rien, une vache est au plus lourd.
        double gros = body.getBbWidth() * body.getBbWidth() * body.getBbHeight();
        tag.putFloat(LOURD, (float) Math.clamp(0.08 + 0.3 * Math.sqrt(gros), 0.1, 0.6));
        body.discard();
        player.setData(PORTE, tag);
        player.setSprinting(false);
        peser(player);
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 1F, 0.7F);
        player.displayClientMessage(Component.literal("Clic droit pour poser le corps."), true);
        envoie(player);
    }

    private static void peser(ServerPlayer player) {
        AttributeInstance vitesse = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (vitesse == null) return;
        if (porte(player)) vitesse.addOrUpdateTransientModifier(new AttributeModifier(POIDS, -player.getData(PORTE).getFloat(LOURD), AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        else vitesse.removeModifier(POIDS);
    }

    /** Pose le corps devant lui ; à ses pieds s'il n'y a pas la place. */
    private static void poser(ServerPlayer player) {
        if (!porte(player)) return;
        CompoundTag tag = player.getData(PORTE).copy();
        ServerLevel level = player.serverLevel();
        Vec3 lieu = place(player, level);
        float sens = player.getYRot() + 90;
        Entity e = EntityType.loadEntityRecursive(tag, level, x -> {
            x.moveTo(lieu.x, lieu.y, lieu.z, sens, 0);
            x.setDeltaMovement(Vec3.ZERO);
            return x;
        });
        if (e instanceof LivingEntity body) {
            body.setYBodyRot(sens);
            body.setYHeadRot(sens);
            body.yBodyRotO = body.yHeadRotO = sens;
            Corps.repose(body);
            if (!level.addFreshEntity(body)) {
                // Quelqu'un a déjà cet identifiant : il en reçoit un neuf.
                body.setUUID(java.util.UUID.randomUUID());
                if (!level.addFreshEntity(body)) return;
            }
            level.playSound(null, lieu.x, lieu.y, lieu.z, SoundEvents.HONEY_BLOCK_FALL, SoundSource.PLAYERS, 0.8F, 0.7F);
        }
        player.setData(PORTE, new CompoundTag());
        peser(player);
        envoie(player);
    }

    private static Vec3 place(ServerPlayer player, ServerLevel level) {
        Vec3 pied = player.position(), devant = Vec3.directionFromRotation(0, player.getYRot());
        for (double d : new double[]{1.3, 0.8}) {
            Vec3 la = pied.add(devant.scale(d));
            // Rien entre lui et l'endroit, à hauteur de ceinture ; puis on descend jusqu'au sol.
            if (level.clip(new ClipContext(pied.add(0, 1.1, 0), la.add(0, 1.1, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS) continue;
            BlockHitResult sol = level.clip(new ClipContext(la.add(0, 1.1, 0), la.add(0, -2.5, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
            if (sol.getType() == HitResult.Type.BLOCK && sol.getDirection() == Direction.UP) return sol.getLocation();
        }
        return pied;
    }

    private static void handlePoser(Poser p, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) poser(player);
        });
    }

    // ---- tant qu'il porte ----

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !porte(player)) return;
        if (player.isSprinting()) player.setSprinting(false);
        // Il s'écroule, monte dans un véhicule… : le corps tombe.
        if (Coma.actif(player) || player.isPassenger() || player.isSpectator() || player.isSleeping()) poser(player);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onMort(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) poser(player);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onFrappe(AttackEntityEvent event) {
        if (!event.getEntity().level().isClientSide && porte(event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onBloc(PlayerInteractEvent.RightClickBlock event) {
        if (!event.getLevel().isClientSide && porte(event.getEntity()) && !passage(event.getLevel().getBlockState(event.getPos()))) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onObjet(PlayerInteractEvent.RightClickItem event) {
        if (!event.getLevel().isClientSide && porte(event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onEntite(PlayerInteractEvent.EntityInteract event) {
        if (!event.getLevel().isClientSide && porte(event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onCasse(PlayerInteractEvent.LeftClickBlock event) {
        if (!event.getLevel().isClientSide && porte(event.getEntity())) event.setCanceled(true);
    }

    // ---- réseau ----

    private static Vue vue(ServerPlayer player) {
        return new Vue(player.getId(), porte(player) ? player.getData(PORTE) : new CompoundTag());
    }

    private static void envoie(ServerPlayer player) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, vue(player));
    }

    @SubscribeEvent
    public static void onVoit(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer porteur && event.getEntity() instanceof ServerPlayer p) PacketDistributor.sendToPlayer(p, vue(porteur));
    }

    @SubscribeEvent
    public static void onArrive(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) reprend(p);
    }

    @SubscribeEvent
    public static void onRevient(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) reprend(p);
    }

    @SubscribeEvent
    public static void onMonde(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) reprend(p);
    }

    private static void reprend(ServerPlayer p) {
        peser(p);
        PacketDistributor.sendToPlayer(p, vue(p));
    }

    /** Serveur → joueurs autour : le corps que porte ce joueur (vide : plus rien). */
    public record Vue(int joueur, CompoundTag corps) implements CustomPacketPayload {
        public static final Type<Vue> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "portage_vue"));
        public static final StreamCodec<ByteBuf, Vue> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Vue::joueur, ByteBufCodecs.COMPOUND_TAG, Vue::corps, Vue::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : il pose ce qu'il porte. */
    public record Poser() implements CustomPacketPayload {
        public static final Type<Poser> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "portage_poser"));
        public static final StreamCodec<ByteBuf, Poser> STREAM_CODEC = StreamCodec.unit(new Poser());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
