package fr.pandoramc.mob;

import java.util.function.Consumer;
import java.util.function.Supplier;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.coma.Coma;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import org.joml.Quaternionf;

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
 * Porter un mob mort sur les épaules, avec ou sans sa peau : clic droit à main nue sur le corps pour le charger ; clic droit,
 * Maj + clic ou un objet pris en main pour le poser devant soi. Les deux gestes durent un instant, sans bouger, et tout le monde les voit. Le corps entier est gardé sur le joueur (même s'il se déconnecte) et repart tel quel : ce qui était
 * dépecé ou découpé le reste. Plus il est gros, plus on marche lentement ; on ne court pas, on ne frappe pas, mais on ouvre les portes.
 */
public final class Portage {
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, PandoraMC.MODID);
    /** Le corps porté ; vide s'il ne porte rien. */
    private static final Supplier<AttachmentType<CompoundTag>> PORTE = ATTACHMENTS.register("portage",
            () -> AttachmentType.builder(() -> new CompoundTag()).serialize(CompoundTag.CODEC, t -> !t.isEmpty()).build());
    private static final ResourceLocation POIDS = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "portage");
    private static final String LOURD = "pandoramc_lourd";
    /** Sa pose de mort, comme s'il était tourné vers le sud. */
    private static final String POSE_MORT = "pandoramc_pose_mort";

    /** Ce que fait le porteur : rien de spécial, il charge le corps, il le pose. */
    public static final int RIEN = 0, LEVE = 1, POSE = 2;
    /** Durée de ces gestes, en ticks. */
    public static final int DUREE = 26;

    /** Un geste en cours : jusqu'à quand, et où est (ou sera) le corps au sol. */
    private record Action(int geste, long fin, Vec3 lieu, float cap) {}

    private static final java.util.Map<java.util.UUID, Action> ACTIONS = new java.util.HashMap<>();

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
        if (body instanceof Morts.Cadavre c && c.poseMort().x >= 1F) {
            Quaternionf q = Morts.tourne(c.poseMort(), -body.yBodyRot);
            tag.putIntArray(POSE_MORT, new int[]{(int) q.x, Math.round(q.y * 1000), Math.round(q.z * 1000), Math.round(q.w * 1000)});
        }
        Action a = new Action(LEVE, player.level().getGameTime() + DUREE, body.position(), body.yBodyRot);
        body.discard();
        player.setData(PORTE, tag);
        ACTIONS.put(player.getUUID(), a);
        player.setSprinting(false);
        peser(player);
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 1F, 0.7F);
        player.displayClientMessage(Component.literal("Clic droit, Maj + clic ou un objet en main : poser le corps."), true);
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new Vue(player.getId(), tag, LEVE, a.lieu, a.cap));
    }

    /** Quelqu'un d'humain garde, dans les bras et une fois reposé, la pose qu'il avait au sol. */
    public static void poseMort(LivingEntity corps, CompoundTag tag, float cap) {
        int[] q = tag.getIntArray(POSE_MORT);
        if (q.length == 4 && corps instanceof Morts.Cadavre c) c.poseMort(Morts.tourne(new Quaternionf(q[0], q[1] / 1000F, q[2] / 1000F, q[3] / 1000F), cap));
    }

    private static void peser(ServerPlayer player) {
        AttributeInstance vitesse = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (vitesse == null) return;
        // Pendant qu'il le charge ou le pose, il ne bouge pas.
        if (porte(player)) vitesse.addOrUpdateTransientModifier(new AttributeModifier(POIDS, ACTIONS.containsKey(player.getUUID()) ? -1 : -player.getData(PORTE).getFloat(LOURD), AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        else vitesse.removeModifier(POIDS);
    }

    /** Il se met à genoux pour le poser ; le corps n'est au sol qu'à la fin du geste. */
    private static void commencePose(ServerPlayer player, Poser p) {
        if (!porte(player) || ACTIONS.containsKey(player.getUUID())) return;
        float cap = player.getYRot() + fini(p.tourne, -180, 180);
        Vec3 milieu = place(player, player.serverLevel(), fini(p.loin, 0.7F, 1.7F)), lieu = milieu;
        // Couché, il n'est pas juste au-dessus de ses pieds : c'est son milieu qu'on pose là.
        Vec3 pieds = milieu.subtract(new Vec3(fini(p.x, -1.5F, 1.5F), 0, fini(p.z, -1.5F, 1.5F)).yRot(-cap * ((float) Math.PI / 180)));
        if (player.level().clip(new ClipContext(milieu.add(0, 0.3, 0), pieds.add(0, 0.3, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getType() == HitResult.Type.MISS
                && player.level().clip(new ClipContext(pieds.add(0, 0.3, 0), pieds.add(0, -0.1, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS) lieu = pieds;
        Action a = new Action(POSE, player.level().getGameTime() + DUREE, lieu, cap);
        ACTIONS.put(player.getUUID(), a);
        peser(player);
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 0.8F, 0.6F);
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new Vue(player.getId(), new CompoundTag(), POSE, a.lieu, a.cap));
    }

    private static float fini(float x, float min, float max) {
        return Float.isFinite(x) ? Math.clamp(x, min, max) : min;
    }

    /** Pose le corps devant lui, tout de suite ; à ses pieds s'il n'y a pas la place. */
    private static void poser(ServerPlayer player) {
        poser(player, place(player, player.serverLevel(), 1), player.getYRot() + 90);
    }

    private static void poser(ServerPlayer player, Vec3 lieu, float sens) {
        ACTIONS.remove(player.getUUID());
        if (!porte(player)) return;
        CompoundTag tag = player.getData(PORTE).copy();
        ServerLevel level = player.serverLevel();
        Entity e = EntityType.loadEntityRecursive(tag, level, x -> {
            x.moveTo(lieu.x, lieu.y, lieu.z, sens, 0);
            x.setDeltaMovement(Vec3.ZERO);
            return x;
        });
        if (e instanceof LivingEntity body) {
            body.setYBodyRot(sens);
            body.setYHeadRot(sens);
            body.yBodyRotO = body.yHeadRotO = sens;
            poseMort(body, tag, sens);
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

    private static Vec3 place(ServerPlayer player, ServerLevel level, double loin) {
        Vec3 pied = player.position(), devant = Vec3.directionFromRotation(0, player.getYRot());
        for (double d : new double[]{loin, 0.8}) {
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
            if (context.player() instanceof ServerPlayer player) commencePose(player, p);
        });
    }

    // ---- tant qu'il porte ----

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !porte(player)) return;
        if (player.isSprinting()) player.setSprinting(false);
        // Il s'écroule, monte dans un véhicule… : le corps tombe.
        if (Coma.actif(player) || player.isPassenger() || player.isSpectator() || player.isSleeping()) {
            poser(player);
            return;
        }
        Action a = ACTIONS.get(player.getUUID());
        if (a == null) {
            // Un objet en main : il lui faut ses deux mains, il pose le corps.
            if (!player.getMainHandItem().isEmpty()) commencePose(player, new Poser(0, 0, 1, 90));
        } else if (player.level().getGameTime() >= a.fin || a.lieu.distanceToSqr(player.position()) > 36) {
            ACTIONS.remove(player.getUUID());
            if (a.geste == POSE && a.lieu.distanceToSqr(player.position()) <= 36) poser(player, a.lieu, a.cap);
            else peser(player);
        }
    }

    /** Les mains prises, ce qu'il ramasse va dans son sac, pas dans sa main. */
    @SubscribeEvent
    public static void onRamasse(net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent.Pre event) {
        var sac = event.getPlayer().getInventory();
        if (!event.getPlayer().level().isClientSide && porte(event.getPlayer()) && sac.getFreeSlot() == sac.selected && sac.getSlotWithRemainingSpace(event.getItemEntity().getItem()) == -1)
            event.setCanPickup(net.neoforged.neoforge.common.util.TriState.FALSE);
    }

    @SubscribeEvent
    public static void onPart(PlayerEvent.PlayerLoggedOutEvent event) {
        ACTIONS.remove(event.getEntity().getUUID());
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

    /** Serveur → joueurs autour : le corps que porte ce joueur (vide : plus rien, sauf s'il est en train de le poser), son geste, et où est le corps au sol. */
    public record Vue(int joueur, CompoundTag corps, int geste, Vec3 lieu, float cap) implements CustomPacketPayload {
        public static final Type<Vue> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "portage_vue"));
        public static final StreamCodec<ByteBuf, Vue> STREAM_CODEC = StreamCodec.of((b, v) -> {
            ByteBufCodecs.VAR_INT.encode(b, v.joueur);
            ByteBufCodecs.COMPOUND_TAG.encode(b, v.corps);
            b.writeByte(v.geste);
            b.writeDouble(v.lieu.x).writeDouble(v.lieu.y).writeDouble(v.lieu.z).writeFloat(v.cap);
        }, b -> new Vue(ByteBufCodecs.VAR_INT.decode(b), ByteBufCodecs.COMPOUND_TAG.decode(b), b.readByte(), new Vec3(b.readDouble(), b.readDouble(), b.readDouble()), b.readFloat()));

        public Vue(int joueur, CompoundTag corps) {
            this(joueur, corps, RIEN, Vec3.ZERO, 0);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : il pose ce qu'il porte ; où est le milieu du corps couché par rapport à ses pieds, à quelle distance le poser, et de quel côté est sa tête. */
    public record Poser(float x, float z, float loin, float tourne) implements CustomPacketPayload {
        public static final Type<Poser> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "portage_poser"));
        public static final StreamCodec<ByteBuf, Poser> STREAM_CODEC = StreamCodec.of((b, p) -> b.writeFloat(p.x).writeFloat(p.z).writeFloat(p.loin).writeFloat(p.tourne), b -> new Poser(b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
