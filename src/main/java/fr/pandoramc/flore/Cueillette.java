package fr.pandoramc.flore;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.loot.LootNetwork;
import fr.pandoramc.loot.SearchAnim;
import fr.pandoramc.mob.Corps;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.VarInt;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Cueillette des champignons et plantes : clic droit, puis mini-jeu joué sur la plante (tirer sans casser la tige).
 * Réussi, la plante sort de terre et va dans l'inventaire ; tige cassée, elle est perdue ; abandon, elle reste en place.
 * Les racines restent dans le sol et la plante repousse (voir {@link Repousse}). Réglages : {@link FloreReglages}.
 * Avec un couteau de cueillette en main, on coupe au lieu de tirer : des lignes à suivre sur la tige, comme au dépeçage.
 * Une seule personne à la fois par plante. Les joueurs proches voient le geste et la plante qui plie. Rien n'est écrit pendant le mini-jeu : la couleur guide.
 */
public final class Cueillette {
    /** Résultats envoyés par le client, et étapes montrées aux joueurs proches. */
    public static final int FAIL = 0, OK = 1, ABANDON = 2, TIRE = 3, RATE = 4;
    private static final double REACH = 6;
    /** Il s'est approché de la plante avant de la cueillir : de plus loin, ce n'est pas possible. */
    private static final double PRES = 4;
    /** Le temps de se relever, avant de regarder ce qu'il a cueilli. */
    private static final int RELEVE = 21;
    /** Temps minimum d'une coupe au couteau : plus vite, ce n'est pas un joueur. */
    private static final int COUPE_TICKS = 4;
    public static final ResourceLocation COUTEAU = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "couteau_de_cueillette");

    /** Côté client : ouvre le mini-jeu, et montre la cueillette d'un joueur (branchés par le client). */
    public static Consumer<Open> opener = p -> {};
    public static Consumer<Vue> receiver = p -> {};

    /** {@code limit} : plus long que le mini-jeu, au-delà la plante est libérée. {@code couteau} : commencé au couteau, il faut le garder en main. */
    private record Lock(UUID player, long since, int ticks, int limit, boolean couteau) {}

    /** Plantes en train d'être cueillies. */
    private static final Map<GlobalPos, Lock> LOCKS = new ConcurrentHashMap<>();

    private Cueillette() {}

    /** Main qui tient un couteau utile à la cueillette, ou null (aussi quand les réglages le rendent inutile). Serveur et client. */
    public static InteractionHand knife(LivingEntity entity) {
        FloreReglages.Couteau c = FloreReglages.get().couteau();
        if (!c.actif()) return null;
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = entity.getItemInHand(hand);
            if (stack.isEmpty()) continue;
            if (BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(COUTEAU) || c.autres() && Corps.isKnife(stack)) return hand;
        }
        return null;
    }

    // ---- début, abandon, fin ----

    /** Clic droit sur la plante. */
    static void start(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state) {
        if (player.isSpectator() || !level.mayInteract(player, pos)) return;
        if (state.getValue(FloreBlock.AGE) < FloreBlock.MUR) {
            player.displayClientMessage(Component.literal(Repousse.describe(level, pos, state)), true);
            return;
        }
        FloreReglages.Plante s = FloreReglages.get().plante(state);
        FloreReglages.Couteau c = FloreReglages.get().couteau();
        boolean knife = knife(player) != null;
        if (!knife && c.actif() && c.obligatoire()) {
            player.displayClientMessage(Component.literal("Il te faut un couteau de cueillette en main."), true);
            return;
        }
        GlobalPos key = GlobalPos.of(level.dimension(), pos.immutable());
        Lock old = LOCKS.get(key);
        if (old != null && !old.player().equals(player.getUUID()) && valid(level, pos, old)) {
            player.displayClientMessage(Component.literal("Quelqu'un cueille déjà cette plante."), true);
            return;
        }
        releaseAll(player, key);
        if (!s.miniJeu()) {
            LOCKS.remove(key);
            show(player, pos, TIRE, 0, 0);
            if (NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos, state, player)).isCanceled()) show(player, pos, ABANDON, 0, 0);
            else end(player, level, pos, state, true, 0.5F);
            return;
        }
        int ticks = effort(level, pos, state) * s.resistance() / 100;
        int zone = s.zone(), vitesse = s.vitesse(), craquements = s.craquements(), temps = s.temps();
        if (knife) {
            ticks = c.coupes() * COUPE_TICKS;
            zone = Math.min(300, zone * c.zone() / 100);
            vitesse = Math.max(20, vitesse * c.vitesse() / 100);
            craquements += c.craquements();
            temps += c.temps();
        } else {
            ticks = Math.max(10, ticks);
        }
        LOCKS.put(key, new Lock(player.getUUID(), level.getGameTime(), ticks, (temps + 10) * 20, knife));
        if (!state.getValue(FloreBlock.CUEILLIE)) level.setBlock(pos, state.setValue(FloreBlock.CUEILLIE, true), QUIET);
        level.scheduleTick(pos, state.getBlock(), 10);
        PacketDistributor.sendToPlayer(player, new Open(pos, knife ? c.coupes() : 0, ticks, zone, vitesse, craquements, temps));
        show(player, pos, TIRE, 0, 0);
    }

    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /** Durée de traction dans le vert : une petite pousse vient vite, une souche ou un parasol géant résistent. */
    private static int effort(ServerLevel level, BlockPos pos, BlockState state) {
        var box = state.getShape(level, pos).bounds();
        double size = Math.max(box.getXsize(), Math.max(box.getYsize(), box.getZsize()));
        return (int) Math.round(Math.min(90, 28 + 28 * size + (state.getDestroySpeed(level, pos) >= 1 ? 16 : 0)));
    }

    /** Le joueur est-il toujours là, à portée, et le mini-jeu pas trop vieux ? */
    private static boolean valid(ServerLevel level, BlockPos pos, Lock l) {
        return level.getPlayerByUUID(l.player()) instanceof ServerPlayer p && p.isAlive()
                && p.distanceToSqr(Vec3.atCenterOf(pos)) <= REACH * REACH
                && Math.abs(level.getGameTime() - l.since()) <= l.limit()
                && (!l.couteau() || knife(p) != null);
    }

    /** Un joueur ne cueille qu'une plante à la fois. */
    private static void releaseAll(ServerPlayer player, GlobalPos except) {
        for (Iterator<Map.Entry<GlobalPos, Lock>> it = LOCKS.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (!e.getValue().player().equals(player.getUUID()) || e.getKey().equals(except)) continue;
            it.remove();
            ServerLevel level = player.server.getLevel(e.getKey().dimension());
            if (level != null && level.isLoaded(e.getKey().pos())) replant(level, e.getKey().pos());
        }
    }

    /** La plante redevient un bloc normal. */
    private static void replant(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof FloreBlock && state.getValue(FloreBlock.CUEILLIE)) {
            level.setBlock(pos, state.setValue(FloreBlock.CUEILLIE, false), QUIET);
        }
    }

    /** Vérification régulière pendant la cueillette (aussi après un redémarrage) : personne ne tire, on remet la plante. */
    static void tick(ServerLevel level, BlockPos pos, BlockState state) {
        if (!state.getValue(FloreBlock.CUEILLIE)) return;
        GlobalPos key = GlobalPos.of(level.dimension(), pos.immutable());
        Lock l = LOCKS.get(key);
        if (l != null && valid(level, pos, l)) {
            level.scheduleTick(pos, state.getBlock(), 10);
            return;
        }
        LOCKS.remove(key);
        if (l != null && level.getServer().getPlayerList().getPlayer(l.player()) instanceof ServerPlayer p) show(p, pos, ABANDON, 0, 0);
        replant(level, pos);
    }

    /** Il regardera ce qu'il a cueilli une fois relevé. */
    private record Regard(UUID player, int tick, ItemStack stack) {}

    private static final List<Regard> REGARDS = new ArrayList<>();

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (REGARDS.isEmpty()) return;
        REGARDS.removeIf(r -> {
            if (event.getServer().getTickCount() < r.tick()) return false;
            ServerPlayer p = event.getServer().getPlayerList().getPlayer(r.player());
            // Déjà sur une autre plante : ses mains sont prises.
            if (p != null && LOCKS.values().stream().noneMatch(l -> l.player().equals(r.player()))) LootNetwork.anim(p, SearchAnim.INSPECT, r.stack());
            return true;
        });
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        LOCKS.clear();
        REGARDS.clear();
    }

    private static void show(ServerPlayer player, BlockPos pos, int etape, float progres, float tension) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new Vue(player.getId(), pos, etape, progres, tension));
    }

    private static void handle(Effort p, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            ServerLevel level = player.serverLevel();
            GlobalPos key = GlobalPos.of(level.dimension(), p.pos());
            Lock l = LOCKS.get(key);
            if (l == null || !l.player().equals(player.getUUID())) return;
            float progres = p.progres() >= 0 && p.progres() <= 1 ? p.progres() : 0;
            float tension = p.tension() >= 0 && p.tension() <= 1 ? p.tension() : 0;
            if (p.etape() == TIRE || p.etape() == RATE) {
                PacketDistributor.sendToPlayersTrackingEntity(player, new Vue(player.getId(), p.pos(), p.etape(), progres, tension));
                return;
            }
            LOCKS.remove(key);
            BlockState state = level.getBlockState(p.pos());
            boolean there = state.getBlock() instanceof FloreBlock && state.getValue(FloreBlock.CUEILLIE);
            // Trop loin, trop rapide pour être vrai, ou bloc protégé : la plante reste en place.
            if (!there || p.etape() == ABANDON || !valid(level, p.pos(), l)
                    || p.etape() == OK && player.distanceToSqr(Vec3.atCenterOf(p.pos())) > PRES * PRES
                    || p.etape() == OK && level.getGameTime() - l.since() < l.ticks() * 3L / 4
                    || NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, p.pos(), state, player)).isCanceled()) {
                show(player, p.pos(), ABANDON, 0, 0);
                if (there) replant(level, p.pos());
                return;
            }
            end(player, level, p.pos(), state, p.etape() == OK, tension);
        });
    }

    private static void end(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state, boolean ok, float rates) {
        show(player, pos, ok ? OK : FAIL, 1, 0);
        FloreReglages.Plante s = FloreReglages.get().plante(state);
        boolean roots = s.repousse() && (ok || s.racinesSiRate());
        if (roots) Repousse.start(level, pos, state);
        else level.removeBlock(pos, false);
        InteractionHand hand = knife(player);
        FloreReglages.Couteau couteau = FloreReglages.get().couteau();
        if (hand != null && couteau.usure() > 0) {
            player.getItemInHand(hand).hurtAndBreak(couteau.usure(), player, LivingEntity.getSlotForHand(hand));
        }
        Vec3 c = Vec3.atCenterOf(pos);
        if (!ok) {
            level.levelEvent(LevelEvent.PARTICLES_DESTROY_BLOCK, pos, Block.getId(state));
            level.playSound(null, pos, SoundEvents.BAMBOO_BREAK, SoundSource.PLAYERS, 0.9F, 0.7F);
            return;
        }
        List<ItemStack> butin = FloreButin.roll(state, s.butin(), player.getRandom());
        if (hand != null && player.getRandom().nextInt(100) < couteau.chance()) butin.forEach(i -> i.setCount(i.getCount() * 2));
        // Labo : ce qui se met au séchoir garde la note de la cueillette (3 au couteau sans rater, 1 si presque tout a craqué).
        int note = rates <= 0 && hand != null ? 3 : rates < 0.6F ? 2 : 1;
        for (ItemStack i : butin) if (fr.pandoramc.labo.LaboReglages.Objet.SECHOIR_ENTREE.est(i)) i.set(fr.pandoramc.labo.Lot.TYPE.get(), fr.pandoramc.labo.Lot.of(note, 1));
        // Un peu de terre (ou du mur) part avec les racines.
        Direction out = FloreBlock.outward(state);
        BlockState ground = level.getBlockState(pos.relative(out.getOpposite()));
        Vec3 base = c.relative(out, -0.42);
        if (!ground.isAir()) level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ground), base.x, base.y, base.z, 14, 0.14, 0.08, 0.14, 0.05);
        level.playSound(null, pos, SoundEvents.CROP_BREAK, SoundSource.PLAYERS, 1F, 0.8F);
        if (hand != null) level.playSound(null, pos, SoundEvents.GROWING_PLANT_CROP, SoundSource.PLAYERS, 1F, 1F);
        else level.playSound(null, pos, SoundEvents.ROOTED_DIRT_BREAK, SoundSource.PLAYERS, 0.8F, 0.9F);
        if (butin.isEmpty()) return;
        ItemStack shown = butin.getFirst().copyWithCount(1);
        for (ItemStack stack : butin) {
            if (!player.getInventory().add(stack) && !stack.isEmpty()) player.drop(stack, false);
        }
        REGARDS.add(new Regard(player.getUUID(), level.getServer().getTickCount() + RELEVE, shown));
    }

    /** Cassée à la main : écrasée, rien à ramasser. */
    static void crushed(Player player, ServerLevel level, BlockPos pos, BlockState state) {
        if (state.getValue(FloreBlock.AGE) < FloreBlock.MUR) {
            player.displayClientMessage(Component.literal("Racines arrachées : la plante ne repoussera plus."), true);
            return;
        }
        if (FloreReglages.get().plante(state).repousse() && state.canSurvive(level, pos)) Repousse.start(level, pos, state);
        player.displayClientMessage(Component.literal("Plante écrasée. Fais un clic droit pour la cueillir."), true);
    }

    // ---- réseau ----

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> id(String name) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, name));
    }

    /** Serveur → client : lance le mini-jeu ; {@code coupes} = lignes à couper au couteau (0 = à mains nues, {@code ticks} = durée à tirer), puis la difficulté réglée. */
    public record Open(BlockPos pos, int coupes, int ticks, int zone, int vitesse, int craquements, int temps) implements CustomPacketPayload {
        public static final Type<Open> TYPE = id("cueillette");
        public static final StreamCodec<ByteBuf, Open> STREAM_CODEC = StreamCodec.of((b, p) -> {
            BlockPos.STREAM_CODEC.encode(b, p.pos);
            for (int v : new int[]{p.coupes, p.ticks, p.zone, p.vitesse, p.craquements, p.temps}) VarInt.write(b, v);
        }, b -> new Open(BlockPos.STREAM_CODEC.decode(b), VarInt.read(b), VarInt.read(b), VarInt.read(b), VarInt.read(b), VarInt.read(b), VarInt.read(b)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : avancée du mini-jeu ({@link #TIRE}, {@link #RATE}) ou sa fin. Au couteau, {@code tension} est la place de la lame sur la ligne. */
    public record Effort(BlockPos pos, int etape, float progres, float tension) implements CustomPacketPayload {
        public static final Type<Effort> TYPE = id("cueillette_effort");
        public static final StreamCodec<ByteBuf, Effort> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Effort::pos, ByteBufCodecs.VAR_INT, Effort::etape,
                ByteBufCodecs.FLOAT, Effort::progres, ByteBufCodecs.FLOAT, Effort::tension, Effort::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → joueurs proches : où en est la cueillette de ce joueur. */
    public record Vue(int entity, BlockPos pos, int etape, float progres, float tension) implements CustomPacketPayload {
        public static final Type<Vue> TYPE = id("cueillette_vue");
        public static final StreamCodec<ByteBuf, Vue> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Vue::entity, BlockPos.STREAM_CODEC, Vue::pos, ByteBufCodecs.VAR_INT, Vue::etape,
                ByteBufCodecs.FLOAT, Vue::progres, ByteBufCodecs.FLOAT, Vue::tension, Vue::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1");
        r.playToClient(Open.TYPE, Open.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> opener.accept(p)));
        r.playToClient(Vue.TYPE, Vue.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> receiver.accept(p)));
        r.playToServer(Effort.TYPE, Effort.STREAM_CODEC, Cueillette::handle);
    }
}
