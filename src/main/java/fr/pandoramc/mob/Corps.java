package fr.pandoramc.mob;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.carnet.Recipes;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jetbrains.annotations.Nullable;

/**
 * Cadavres des mobs du mod : après son animation de mort, le mob reste couché au sol le temps réglé
 * (Systèmes › Mob › Butin et cadavre). Clic droit dessus avec un couteau de cuisine : mini-jeu de
 * dépeçage ; réussi, on récupère les items « Dépeçage » de son butin ; raté, le corps est abîmé.
 * Vaut pour toutes les entrées de {@link Mobs#DEFS} : un mob qui garde la mort de Minecraft passe par
 * le mixin de {@code LivingEntity.tickDeath}, un mob qui a sa propre animation appelle {@link #tickDeath}.
 */
public final class Corps {
    /** Plus long qu'un mini-jeu (60 s) : au-delà, le corps est libéré pour les autres. */
    private static final long LOCK_TICKS = 90 * 20;
    /** Le temps minimum d'une coupe, contre les clients trop pressés. */
    private static final int MIN_TICKS_PER_CUT = 6;

    /** Côté client : ouvre le mini-jeu (branché par le client). */
    public static Consumer<Open> opener = p -> {};

    private record Lock(UUID player, long since) {}

    /** Corps en train d'être dépecé : corps → joueur. */
    private static final Map<UUID, Lock> LOCKS = new ConcurrentHashMap<>();

    private Corps() {}

    /** Id du mob dans le système Mob (« fossoyeur »…), ou null si ce n'est pas un mob du mod. */
    public static @Nullable String id(Entity entity) {
        ResourceLocation key = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        if (!key.getNamespace().equals(PandoraMC.MODID)) return null;
        return Mobs.def(key.getPath()) != null ? key.getPath() : null;
    }

    public static boolean handles(Entity entity) {
        return id(entity) != null;
    }

    /**
     * À appeler à chaque tick de mort à la place de celui de Minecraft. {@code animTicks} = durée de
     * l'animation de mort ; le corps reste ensuite le temps réglé, et tant qu'on le dépèce.
     */
    public static void tickDeath(LivingEntity e, int animTicks) {
        if (e.deathTime < 30_000) ++e.deathTime;
        if (e.level().isClientSide() || e.isRemoved()) return;
        String id = id(e);
        int total = animTicks + (id == null ? 0 : Butin.of(e, id).corps() * 20);
        if (e.deathTime >= total && !locked(e)) vanish(e);
    }

    private static void vanish(LivingEntity e) {
        LOCKS.remove(e.getUUID());
        e.level().broadcastEntityEvent(e, (byte) 60);
        e.remove(Entity.RemovalReason.KILLED);
    }

    private static boolean locked(LivingEntity e) {
        Lock l = LOCKS.get(e.getUUID());
        if (l == null) return false;
        if (e.level().getGameTime() - l.since() > LOCK_TICKS) {
            LOCKS.remove(e.getUUID());
            return false;
        }
        return true;
    }

    static void clear() {
        LOCKS.clear();
    }

    /** Couteau de chasse : le dépeçage est plus facile (zone verte plus grande, lame plus lente, un raté de plus). */
    public static final String HUNTING_KNIFE = PandoraMC.MODID + ":couteau_de_chasse";

    public static boolean isKnife(ItemStack stack) {
        if (stack.isEmpty()) return false;
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return id.equals(Recipes.KNIFE) || id.equals(HUNTING_KNIFE);
    }

    public static boolean isHuntingKnife(ItemStack stack) {
        return !stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(HUNTING_KNIFE);
    }

    // ---- clic droit sur le cadavre ----

    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getTarget() instanceof LivingEntity body) || !body.isDeadOrDying()) return;
        String id = id(body);
        if (id == null) return;
        Butin.Entry entry = Butin.of(body, id);
        ItemStack held = event.getItemStack();
        if (!isKnife(held)) {
            // Main vide ou autre chose : un petit rappel, une seule fois (main principale).
            if (event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND && entry.hasSkin()
                    && !isKnife(event.getEntity().getOffhandItem()) && event.getEntity() instanceof ServerPlayer p) {
                p.displayClientMessage(Component.literal("Prends un couteau (de cuisine ou de chasse) pour dépecer ce corps."), true);
            }
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!entry.hasSkin()) {
            player.displayClientMessage(Component.literal("Rien à récupérer sur ce corps."), true);
            return;
        }
        Lock l = LOCKS.get(body.getUUID());
        if (l != null && !l.player().equals(player.getUUID()) && locked(body)) {
            player.displayClientMessage(Component.literal("Quelqu'un dépèce déjà ce corps."), true);
            return;
        }
        LOCKS.put(body.getUUID(), new Lock(player.getUUID(), player.level().getGameTime()));
        PacketDistributor.sendToPlayer(player, new Open(body.getId(), entry.coupes(), isHuntingKnife(held) ? 1 : 0));
    }

    // ---- réseau ----

    /** Serveur → client : ouvre le mini-jeu de dépeçage sur ce corps. */
    public record Open(int entity, int cuts, int hunting) implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "depecage"));
        public static final StreamCodec<ByteBuf, Open> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Open::entity, ByteBufCodecs.VAR_INT, Open::cuts, ByteBufCodecs.VAR_INT, Open::hunting, Open::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static final int FAIL = 0, OK = 1, ABANDON = 2;

    /** Client → serveur : fin du mini-jeu ({@link #OK}, {@link #FAIL} ou {@link #ABANDON}). */
    public record Done(int entity, int result) implements CustomPacketPayload {
        public static final Type<Done> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "depecage_fin"));
        public static final StreamCodec<ByteBuf, Done> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Done::entity, ByteBufCodecs.VAR_INT, Done::result, Done::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void register(PayloadRegistrar registrar) {
        registrar.playToClient(Open.TYPE, Open.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> opener.accept(p)));
        registrar.playToServer(Done.TYPE, Done.STREAM_CODEC, Corps::handleDone);
    }

    private static void handleDone(Done payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            ServerLevel level = player.serverLevel();
            if (!(level.getEntity(payload.entity()) instanceof LivingEntity body)) return;
            Lock l = LOCKS.get(body.getUUID());
            if (l == null || !l.player().equals(player.getUUID())) return;
            LOCKS.remove(body.getUUID());
            String id = id(body);
            if (id == null || !body.isDeadOrDying() || body.isRemoved() || payload.result() == ABANDON) return;
            if (player.distanceToSqr(body) > 8 * 8) return;
            Butin.Entry entry = Butin.of(body, id);
            boolean ok = payload.result() == OK
                    && level.getGameTime() - l.since() >= (long) entry.coupes() * MIN_TICKS_PER_CUT;
            if (!ok) {
                player.displayClientMessage(Component.literal("Raté : le corps est abîmé, rien à récupérer."), true);
                level.playSound(null, body.getX(), body.getY(), body.getZ(), SoundEvents.SLIME_SQUISH, SoundSource.PLAYERS, 0.8F, 0.7F);
                vanish(body);
                return;
            }
            List<String> got = new ArrayList<>();
            for (Butin.Drop d : entry.drops()) {
                if (!d.skin() || !Butin.fits(body, d)) continue;
                ItemStack stack = d.roll(body.getRandom());
                if (stack.isEmpty()) continue;
                got.add(stack.getCount() + " × " + stack.getHoverName().getString());
                if (!player.getInventory().add(stack)) player.drop(stack, false);
            }
            level.playSound(null, body.getX(), body.getY(), body.getZ(), SoundEvents.SHEEP_SHEAR, SoundSource.PLAYERS, 1F, 0.8F);
            player.displayClientMessage(Component.literal(got.isEmpty() ? "Dépecé, mais rien de bon à garder."
                    : "Dépecé : " + String.join(", ", got)), true);
            vanish(body);
        });
    }
}
