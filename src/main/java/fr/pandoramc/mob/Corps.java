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
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jetbrains.annotations.Nullable;

/**
 * Cadavres des mobs du mod : après son animation de mort, le mob reste couché au sol le temps réglé
 * (Systèmes › Mob › Butin et cadavre). Clic droit dessus avec un couteau de cuisine : mini-jeu de
 * dépeçage ; réussi, on récupère les items « Dépeçage » de son butin ; raté, le corps est abîmé.
 * La peau part morceau par morceau, et la carcasse reste au sol ({@link Etat}) : à la hache de boucher, on y découpe la viande tranche par tranche.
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

    /** Côté client : le geste de quelqu'un qui dépèce (branché par le client). */
    public static Consumer<Vue> spectateur = v -> {};

    /** Il faut être tout près : un bloc entre le joueur et le corps. */
    public static final double PORTEE = 1.0;
    /** Couché, un gros animal dépasse de sa boîte : le client mesure la distance à sa vraie peau, le serveur s'arrête à cette limite. */
    public static final double DEPASSE = 0.8;
    public static final String TROP_LOIN = "Approche-toi : il faut être à 1 bloc du corps.";
    /** Un peu de marge une fois commencé : le corps ou le joueur peut être poussé. */
    public static final double MARGE = 0.5;

    /** {@code peau}, {@code faits} : ce qui était déjà fait quand il a commencé. */
    private record Lock(UUID player, long since, float peau, int faits) {}

    /** Ce que le corps garde de son dépeçage, même après un redémarrage. */
    private static final String PEAU = "pandoramc_peau", SENS = "pandoramc_sens", COUPES = "pandoramc_coupes", RATES = "pandoramc_rates", BILAN = "pandoramc_bilan", FINI = "pandoramc_fini",
            TRANCHES = "pandoramc_tranches", PARTS = "pandoramc_parts", LOT = "pandoramc_lot", JOUR = "pandoramc_jour", POSE = "pandoramc_pose",
            ENTAILLE = "pandoramc_entaille", GACHE = "pandoramc_gache", RAMASSES = "pandoramc_ramasses", MANGE = "pandoramc_mange";
    /** Un corps vidé au couteau reste encore une minute ; tant qu'il y a de la viande dessus, dix ; un squelette, vingt. */
    private static final long CARCASSE_TICKS = 60 * 20, VIANDE_TICKS = 10 * 60 * 20, SQUELETTE_TICKS = 20 * 60 * 20;
    /** Le temps de ramasser un morceau du squelette. */
    private static final int OS_TICKS = 10;
    /** Le temps minimum d'une tranche. */
    private static final int MIN_TICKS_PAR_TRANCHE = 6;

    /** Côté client : où en est la peau d'un corps (branché par le client). */
    public static Consumer<Etat> peau = e -> {};

    /** Un humain n'est pas écorché : il garde ses entailles, c'est tout. */
    public static boolean ecorchable(Entity e) {
        return !(e instanceof Morts.Cadavre);
    }

    /** Sa viande se découpe à la hache ; un humain ou une chenille donnent tout au couteau. */
    public static boolean decoupable(Entity e) {
        return ecorchable(e) && !(e instanceof Chenille);
    }

    /** Il reste de la viande sur cette carcasse. */
    private static boolean aViande(LivingEntity body, Butin.Entry entry) {
        if (!decoupable(body)) return false;
        CompoundTag d = body.getPersistentData();
        if (d.contains(PARTS)) return d.getInt(TRANCHES) < d.getInt(PARTS);
        for (Butin.Drop drop : entry.drops()) if (drop.quand() == Butin.DECOUPE && Butin.fits(body, drop)) return true;
        return false;
    }

    /** Toute la viande du corps, morceau par morceau : le tirage est fait une fois pour toutes, puis réparti entre les tranches. */
    private static List<ItemStack> morceaux(LivingEntity body, Butin.Entry entry) {
        CompoundTag d = body.getPersistentData();
        if (!d.contains(LOT)) d.putLong(LOT, body.getRandom().nextLong());
        net.minecraft.util.RandomSource hasard = net.minecraft.util.RandomSource.create(d.getLong(LOT));
        List<ItemStack> out = new ArrayList<>();
        for (Butin.Drop drop : entry.drops()) {
            if (drop.quand() != Butin.DECOUPE || !Butin.fits(body, drop)) continue;
            ItemStack stack = drop.roll(hasard);
            for (int i = 0; i < stack.getCount(); i++) out.add(stack.copyWithCount(1));
        }
        net.minecraft.Util.shuffle(out, hasard);
        return out;
    }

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
        CompoundTag d = e.getPersistentData();
        if (d.contains(BILAN)) {
            boolean viande = aViande(e, Butin.of(e, id(e)));
            if (viande || squelette(e)) Charogne.signale(e);
            // Une carcasse ne part pas en fumée.
            if (Math.abs(e.level().getGameTime() - d.getLong(FINI)) > (viande ? VIANDE_TICKS : squelette(e) ? SQUELETTE_TICKS : CARCASSE_TICKS) && !locked(e)) e.remove(Entity.RemovalReason.KILLED);
            return;
        }
        // Quelqu'un l'a porté jusqu'ici : il reste aussi longtemps qu'une carcasse.
        if (d.contains(POSE)) {
            if (Math.abs(e.level().getGameTime() - d.getLong(POSE)) > VIANDE_TICKS && !locked(e)) vanish(e);
            return;
        }
        String id = id(e);
        int total = animTicks + (id == null ? 0 : Butin.of(e, id).corps() * 20);
        if (e.deathTime >= total && !locked(e)) vanish(e);
    }

    /** On vient de le poser : son temps au sol repart de zéro. */
    static void repose(LivingEntity e) {
        CompoundTag d = e.getPersistentData();
        long now = e.level().getGameTime();
        d.putLong(POSE, now);
        if (d.contains(BILAN)) d.putLong(FINI, now);
        // Déjà couché, il ne retombe pas.
        e.deathTime = Math.max(e.deathTime, 100);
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
        RAMASSEURS.clear();
        Charogne.clear();
    }

    /** Couteau de chasse : le dépeçage est plus facile (zone verte plus grande, lame plus lente, un raté de plus). */
    public static final String HUNTING_KNIFE = PandoraMC.MODID + ":couteau_de_chasse";

    public static boolean isKnife(ItemStack stack) {
        if (stack.isEmpty()) return false;
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return id.equals(Recipes.KNIFE) || id.equals(HUNTING_KNIFE);
    }

    public static final String HACHE = PandoraMC.MODID + ":hache_de_boucher";

    public static boolean isCleaver(ItemStack stack) {
        return !stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(HACHE);
    }

    public static final String DESOSSER = PandoraMC.MODID + ":couteau_a_desosser", SCIE = PandoraMC.MODID + ":scie_de_boucher";
    /** Les outils de la découpe : la hache va vite mais éclate l'os, le couteau à désosser coupe net et contourne l'os, la scie coupe net l'os. */
    public static final int A_LA_HACHE = 0, AU_COUTEAU = 1, A_LA_SCIE = 2;

    /** Quel outil de découpe c'est ({@link #A_LA_HACHE}…), ou -1. */
    public static int boucherie(ItemStack stack) {
        if (stack.isEmpty()) return -1;
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return id.equals(HACHE) ? A_LA_HACHE : id.equals(DESOSSER) ? AU_COUTEAU : id.equals(SCIE) ? A_LA_SCIE : -1;
    }

    /** Celui qu'il tient, dans une main ou dans l'autre. */
    public static int boucherie(Player p) {
        int n = boucherie(p.getMainHandItem());
        return n >= 0 ? n : boucherie(p.getOffhandItem());
    }

    public static boolean isHuntingKnife(ItemStack stack) {
        return !stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(HUNTING_KNIFE);
    }

    /** Le vide entre le joueur et le corps, en blocs (0 = il le touche). */
    public static double ecart(Player player, LivingEntity body) {
        AABB a = player.getBoundingBox(), b = body.getBoundingBox();
        // Un humain mort est couché, plus long que sa boîte.
        if (body instanceof Morts.Cadavre) b = b.inflate(0.5, 0, 0.5);
        double x = Math.max(0, Math.max(a.minX - b.maxX, b.minX - a.maxX)), y = Math.max(0, Math.max(a.minY - b.maxY, b.minY - a.maxY)),
                z = Math.max(0, Math.max(a.minZ - b.maxZ, b.minZ - a.maxZ));
        return Math.sqrt(x * x + y * y + z * z);
    }

    // ---- clic droit sur le cadavre ----

    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getTarget() instanceof LivingEntity body) || !body.isDeadOrDying()) return;
        String id = id(body);
        if (id == null) return;
        Butin.Entry entry = Butin.of(body, id);
        ItemStack held = event.getItemStack();
        if (boucherie(held) >= 0) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            if (event.getEntity() instanceof ServerPlayer player) decoupe(player, body, entry);
            return;
        }
        if (event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND && held.isEmpty() && !isKnife(event.getEntity().getOffhandItem()) && boucherie(event.getEntity().getOffhandItem()) < 0) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            if (!(event.getEntity() instanceof ServerPlayer player) || body.deathTime < 20) return;
            String non = ecart(player, body) > PORTEE + DEPASSE ? TROP_LOIN : locked(body) ? "Quelqu'un s'occupe déjà de ce corps." : null;
            if (non != null) player.displayClientMessage(Component.literal(non), true);
            // D'un squelette, on ramasse les os ; accroupi, on le porte comme un autre corps.
            else if (squelette(body) && !player.isShiftKeyDown()) ramasse(player, body);
            else Portage.prendre(player, body);
            return;
        }
        if (boucherie(event.getEntity()) >= 0) return;
        if (!isKnife(held)) {
            // Autre chose en main : un petit rappel, une seule fois (main principale).
            if (event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND && entry.hasSkin()
                    && !isKnife(event.getEntity().getOffhandItem()) && event.getEntity() instanceof ServerPlayer p) {
                boolean fini = body.getPersistentData().contains(BILAN);
                if (!fini || aViande(body, entry)) p.displayClientMessage(Component.literal(fini ? HACHE_DIT : "Prends un couteau (de cuisine ou de chasse) pour dépecer ce corps."), true);
            }
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        int bilan = body.getPersistentData().getInt(BILAN);
        if (bilan != 0) {
            player.displayClientMessage(Component.literal(aViande(body, entry) ? HACHE_DIT : bilan == OK + 1 ? "Il ne reste rien à prendre sur cette carcasse." : "Ce corps est trop abîmé."), true);
            return;
        }
        if (!entry.hasSkin()) {
            player.displayClientMessage(Component.literal("Rien à récupérer sur ce corps."), true);
            return;
        }
        if (ecart(player, body) > PORTEE + DEPASSE) {
            player.displayClientMessage(Component.literal(TROP_LOIN), true);
            return;
        }
        Lock l = LOCKS.get(body.getUUID());
        if (l != null && !l.player().equals(player.getUUID()) && locked(body)) {
            player.displayClientMessage(Component.literal("Quelqu'un dépèce déjà ce corps."), true);
            return;
        }
        LOCKS.put(body.getUUID(), new Lock(player.getUUID(), player.level().getGameTime(), body.getPersistentData().getFloat(PEAU), faits(body, entry)));
        PacketDistributor.sendToPlayer(player, new Open(body.getId(), entry.coupes(), isHuntingKnife(held) ? 1 : 0, faits(body, entry), body.getPersistentData().getInt(RATES)));
    }

    private static final String HACHE_DIT = "Sa viande se découpe avec une hache de boucher, un couteau à désosser ou une scie de boucher.";

    /** Clic droit à la hache de boucher : la découpe de la carcasse, tranche par tranche. */
    private static void decoupe(ServerPlayer player, LivingEntity body, Butin.Entry entry) {
        CompoundTag d = body.getPersistentData();
        String non = !decoupable(body) ? "Cet outil ne sert à rien ici : prends un couteau."
                : !d.contains(BILAN) ? "Il faut d'abord dépecer ce corps avec un couteau."
                : !aViande(body, entry) ? "Il ne reste rien à prendre sur cette carcasse."
                : ecart(player, body) > PORTEE + DEPASSE ? TROP_LOIN : null;
        Lock l = LOCKS.get(body.getUUID());
        if (non == null && l != null && !l.player().equals(player.getUUID()) && locked(body)) non = "Quelqu'un découpe déjà cette carcasse.";
        if (non != null) {
            player.displayClientMessage(Component.literal(non), true);
            return;
        }
        if (!d.contains(PARTS)) d.putLong(JOUR, player.level().getGameTime());
        if (!d.contains(PARTS)) d.putInt(PARTS, Math.clamp(morceaux(body, entry).size(), 1, entry.coupes()));
        LOCKS.put(body.getUUID(), new Lock(player.getUUID(), player.level().getGameTime(), 1F, d.getInt(TRANCHES)));
        PacketDistributor.sendToPlayersTrackingEntity(body, etat(body));
        PacketDistributor.sendToPlayer(player, new Open(body.getId(), d.getInt(PARTS), 2, d.getInt(TRANCHES), 0));
    }

    // ---- le squelette ----

    /** Toute la viande est partie : il ne reste que les os. */
    public static boolean squelette(LivingEntity body) {
        CompoundTag d = body.getPersistentData();
        return d.getInt(BILAN) == OK + 1 && d.getInt(PARTS) > 0 && d.getInt(TRANCHES) >= d.getInt(PARTS);
    }

    /** Celui qui ramasse les os : de quel corps, et depuis où (s'il s'en va, il arrête). */
    private record Ramasseur(int corps, net.minecraft.world.phys.Vec3 lieu, long debut) {}

    private static final Map<UUID, Ramasseur> RAMASSEURS = new java.util.HashMap<>();

    /** Combien d'os donne ce squelette, d'un pour un lièvre à six pour un ours. */
    private static int os(LivingEntity body) {
        return Math.clamp(Math.round(1 + 2F * body.getBbWidth() * body.getBbWidth() * body.getBbHeight()), 1, 6);
    }

    /** En combien de gestes on le ramasse : un os tous les deux gestes. */
    private static int gestes(LivingEntity body) {
        return 2 * os(body) + 1;
    }

    private static void ramasse(ServerPlayer player, LivingEntity body) {
        if (RAMASSEURS.containsKey(player.getUUID()) || Portage.porte(player) || fr.pandoramc.coma.Coma.actif(player) || player.isPassenger() || player.isSpectator()) return;
        long now = player.level().getGameTime();
        LOCKS.put(body.getUUID(), new Lock(player.getUUID(), now, 1F, 0));
        RAMASSEURS.put(player.getUUID(), new Ramasseur(body.getId(), player.position(), now));
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new Vue(player.getId(), body.getId(), RAMASSE, List.of(0F, 0F, 0F)));
    }

    /** À genoux, il prend les os un par un ; le squelette disparaît avec le dernier. */
    @SubscribeEvent
    public static void onRamasse(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post event) {
        if (RAMASSEURS.isEmpty() || !(event.getEntity() instanceof ServerPlayer player)) return;
        Ramasseur r = RAMASSEURS.get(player.getUUID());
        if (r == null) return;
        LivingEntity body = player.serverLevel().getEntity(r.corps) instanceof LivingEntity e && !e.isRemoved() && squelette(e) ? e : null;
        if (body == null || !player.isAlive() || fr.pandoramc.coma.Coma.actif(player) || player.isPassenger() || !player.getMainHandItem().isEmpty()
                || player.hurtTime > 0 || player.position().distanceToSqr(r.lieu) > 0.3 * 0.3) {
            arrete(player, r, body);
            return;
        }
        long age = player.level().getGameTime() - r.debut;
        // Le premier geste laisse le temps de s'agenouiller.
        if (age < OS_TICKS + 6 || (age - 6) % OS_TICKS != 0) return;
        CompoundTag d = body.getPersistentData();
        int k = d.getInt(RAMASSES) + 1, n = gestes(body);
        d.putInt(RAMASSES, k);
        if (k % 2 == 0) {
            ItemStack os = new ItemStack(BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "os")).orElse(net.minecraft.world.item.Items.BONE));
            // Jamais dans la main : elle doit rester libre.
            if (!range(player, os)) player.drop(os, false);
        }
        player.level().playSound(null, body.getX(), body.getY(), body.getZ(), SoundEvents.BONE_BLOCK_HIT, SoundSource.PLAYERS, 0.7F, 0.9F + 0.3F * player.getRandom().nextFloat());
        PacketDistributor.sendToPlayersTrackingEntity(body, etat(body));
        if (k < n) {
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new Vue(player.getId(), body.getId(), RAMASSE, List.of(1F, 0F, 0F)));
            return;
        }
        player.level().playSound(null, body.getX(), body.getY(), body.getZ(), SoundEvents.BONE_BLOCK_BREAK, SoundSource.PLAYERS, 0.8F, 0.9F);
        arrete(player, r, body);
        body.remove(Entity.RemovalReason.KILLED);
    }

    private static boolean range(ServerPlayer player, ItemStack os) {
        var sac = player.getInventory();
        for (int i = 0; i < sac.items.size(); i++) {
            ItemStack la = sac.items.get(i);
            if (i == sac.selected || !(la.isEmpty() || ItemStack.isSameItemSameComponents(la, os) && la.getCount() < la.getMaxStackSize())) continue;
            if (sac.add(i, os)) return true;
        }
        return false;
    }

    private static void arrete(ServerPlayer player, Ramasseur r, @Nullable LivingEntity body) {
        RAMASSEURS.remove(player.getUUID());
        if (body != null) LOCKS.remove(body.getUUID());
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new Vue(player.getId(), r.corps, FIN, List.of()));
    }

    @SubscribeEvent
    public static void onPart(PlayerEvent.PlayerLoggedOutEvent event) {
        Ramasseur r = RAMASSEURS.remove(event.getEntity().getUUID());
        if (r != null && event.getEntity().level().getEntity(r.corps) instanceof LivingEntity body) LOCKS.remove(body.getUUID());
    }

    // ---- les animaux qui la mangent ----

    /** Quelqu'un s'en occupe : les animaux restent à l'écart. */
    static boolean occupe(LivingEntity body) {
        return locked(body);
    }

    /** Depuis combien de ticks elle est là, telle qu'elle est. */
    static long depuis(LivingEntity body) {
        return Math.abs(body.level().getGameTime() - body.getPersistentData().getLong(FINI));
    }

    /** Un animal en mange : la viande part tranche par tranche ; un squelette rongé disparaît plus vite. */
    static void mange(LivingEntity body, int bouchee) {
        CompoundTag d = body.getPersistentData();
        String id = id(body);
        if (id == null) return;
        Butin.Entry entry = Butin.of(body, id);
        if (!aViande(body, entry)) {
            d.putLong(FINI, d.getLong(FINI) - bouchee * 5L);
            return;
        }
        int m = d.getInt(MANGE) + bouchee;
        if (m >= TRANCHE_MANGEE) {
            m = 0;
            if (!d.contains(PARTS)) {
                d.putLong(JOUR, body.level().getGameTime());
                d.putInt(PARTS, Math.clamp(morceaux(body, entry).size(), 1, entry.coupes()));
            }
            d.remove(ENTAILLE);
            d.remove(GACHE);
            d.putInt(TRANCHES, d.getInt(TRANCHES) + 1);
            d.putLong(FINI, body.level().getGameTime());
            PacketDistributor.sendToPlayersTrackingEntity(body, etat(body));
        }
        d.putInt(MANGE, m);
    }

    /** Ce qu'il faut de bouchées pour une tranche : 30 secondes pour un loup. */
    private static final int TRANCHE_MANGEE = 2400;

    private static void handleTranche(Tranche t, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || !(player.serverLevel().getEntity(t.entity()) instanceof LivingEntity body)) return;
            Lock l = LOCKS.get(body.getUUID());
            String id = id(body);
            CompoundTag d = body.getPersistentData();
            long now = player.level().getGameTime();
            if (l == null || id == null || !l.player().equals(player.getUUID()) || body.isRemoved() || !d.contains(PARTS) || t.numero() != d.getInt(TRANCHES)) return;
            int parts = d.getInt(PARTS), k = t.numero();
            if (k >= parts || now - l.since() < MIN_TICKS_PAR_TRANCHE || ecart(player, body) > PORTEE + DEPASSE + 2 * MARGE) return;
            if (boucherie(player) < 0) return;
            // La lame doit avoir traversé.
            if (d.getFloat(ENTAILLE) < 0.9F) return;
            d.remove(ENTAILLE);
            int qualite = Qualite.niveau(Qualite.viande(body) - d.getFloat(GACHE));
            d.remove(GACHE);
            LOCKS.put(body.getUUID(), new Lock(l.player(), now, 1F, k + 1));
            d.putInt(TRANCHES, k + 1);
            d.putLong(FINI, now);
            List<ItemStack> tout = morceaux(body, Butin.of(body, id)), pris = new ArrayList<>();
            for (int i = k; i < tout.size(); i += parts) {
                ItemStack m = tout.get(i);
                ItemStack deja = pris.stream().filter(s -> ItemStack.isSameItem(s, m)).findFirst().orElse(null);
                if (deja == null) pris.add(m);
                else deja.grow(1);
            }
            for (ItemStack brut : pris) {
                ItemStack s = fr.pandoramc.food.Expiry.neuf(Qualite.pose(brut, qualite), d.getLong(JOUR));
                if (t.bien() && !player.getInventory().add(s)) player.drop(s, false);
            }
            PacketDistributor.sendToPlayersTrackingEntity(body, etat(body));
        });
    }

    /** Client → serveur : une tranche est détachée, bien coupée ou gâchée. */
    public record Tranche(int entity, int numero, boolean bien) implements CustomPacketPayload {
        public static final Type<Tranche> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "decoupe_tranche"));
        public static final StreamCodec<ByteBuf, Tranche> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Tranche::entity, ByteBufCodecs.VAR_INT, Tranche::numero, ByteBufCodecs.BOOL, Tranche::bien, Tranche::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Les coupes déjà faites par celui qui s'est arrêté en route ; il en reste toujours une. */
    private static int faits(LivingEntity body, Butin.Entry entry) {
        return Math.clamp(body.getPersistentData().getInt(COUPES), 0, Math.max(0, entry.coupes() - 1));
    }

    public static Etat etat(LivingEntity body) {
        CompoundTag d = body.getPersistentData();
        return new Etat(body.getId(), d.getFloat(PEAU), d.getInt(SENS), d.getInt(BILAN), d.getInt(TRANCHES), d.getInt(PARTS), body.deathTime, Math.round(d.getFloat(ENTAILLE) * 1000), d.getInt(RAMASSES) * 1000 / gestes(body));
    }

    /** Celui qui arrive après voit le corps comme les autres. */
    @SubscribeEvent
    public static void onVoit(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof LivingEntity body && event.getEntity() instanceof ServerPlayer p
                && (body.deathTime > 0 && handles(body) || body.getPersistentData().contains(PEAU) || body.getPersistentData().contains(BILAN))) PacketDistributor.sendToPlayer(p, etat(body));
    }

    // ---- réseau ----

    /** Serveur → client : ouvre le mini-jeu sur ce corps ; {@code hunting} : 0 couteau de cuisine, 1 couteau de chasse, 2 hache de boucher. */
    public record Open(int entity, int cuts, int hunting, int faits, int rates) implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "depecage"));
        public static final StreamCodec<ByteBuf, Open> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Open::entity, ByteBufCodecs.VAR_INT, Open::cuts, ByteBufCodecs.VAR_INT, Open::hunting, ByteBufCodecs.VAR_INT, Open::faits, ByteBufCodecs.VAR_INT, Open::rates, Open::new);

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

    /** Serveur → joueurs autour : la part de peau enlevée (0 à 1), de quel côté on a commencé (1 ou -1), et le bilan (0 en cours, 1 abîmé, 2 dépecé), puis les tranches de viande enlevées, sur combien, depuis combien de ticks il est mort, la profondeur de l'entaille de la tranche en cours (sur 1000), et la part des os déjà ramassés (sur 1000). */
    public record Etat(int entity, float peau, int sens, int bilan, int tranches, int parts, int mort, int entaille, int os) implements CustomPacketPayload {
        public static final Type<Etat> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "depecage_etat"));
        public static final StreamCodec<ByteBuf, Etat> STREAM_CODEC = StreamCodec.of((b, e) -> {
            for (int n : new int[]{e.entity, e.sens, e.bilan, e.tranches, e.parts, e.mort, e.entaille, e.os}) ByteBufCodecs.VAR_INT.encode(b, n);
            b.writeFloat(e.peau);
        }, b -> {
            int[] n = new int[8];
            for (int i = 0; i < 8; i++) n[i] = ByteBufCodecs.VAR_INT.decode(b);
            return new Etat(n[0], b.readFloat(), n[1], n[2], n[3], n[4], n[5], n[6], n[7]);
        });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Ce que fait le couteau : il suit la ligne, coupe, dérape, commence ou s'en va ; TIRE : la peau vient (part enlevée, sens, coupes faites).
     * À la hache : LEVE (où elle va frapper, puis sa direction et sa hauteur), FRAPPE (idem, elle tombe ; puis de combien elle est à côté, la profondeur de l'entaille après, et ce qu'elle touche : {@link #VIANDE}…).
     * À main nue : RAMASSE, il prend les os du squelette (1 : il vient d'en prendre un).
     * Au couteau à désosser et à la scie : SCIE_VA (comme FRAPPE, avec où en est la lame à la place de la hauteur). */
    public static final int BOUGE = 0, COUPE = 1, DERAPE = 2, DEBUT = 3, FIN = 4, TIRE = 5, LEVE = 6, FRAPPE = 7, SCIE_VA = 8, RAMASSE = 9;
    /** Ce que touche la hache : la viande au bon endroit, à côté du trait, l'os qui casse, l'os qui résiste. */
    public static final int VIANDE = 0, A_COTE = 1, OS = 2, RESISTE = 3;
    private static final StreamCodec<ByteBuf, List<Float>> POINTS = ByteBufCodecs.FLOAT.apply(ByteBufCodecs.list(18));

    /** Client → serveur : où est la pointe du couteau, par rapport au corps ; puis, pour une coupe, les points de l'entaille. */
    public record Geste(int entity, int etat, List<Float> points) implements CustomPacketPayload {
        public static final Type<Geste> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "depecage_geste"));
        public static final StreamCodec<ByteBuf, Geste> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Geste::entity,
                ByteBufCodecs.VAR_INT, Geste::etat, POINTS, Geste::points, Geste::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → joueurs autour : le geste de celui qui dépèce. */
    public record Vue(int joueur, int entity, int etat, List<Float> points) implements CustomPacketPayload {
        public static final Type<Vue> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "depecage_vue"));
        public static final StreamCodec<ByteBuf, Vue> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Vue::joueur, ByteBufCodecs.VAR_INT, Vue::entity,
                ByteBufCodecs.VAR_INT, Vue::etat, POINTS, Vue::points, Vue::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void handleGeste(Geste g, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || g.etat() < BOUGE || g.etat() > SCIE_VA || g.etat() == FIN) return;
            if (g.points().isEmpty() || g.points().size() % 3 != 0) return;
            for (float f : g.points()) if (!(Math.abs(f) <= 6)) return;
            if (!(player.serverLevel().getEntity(g.entity()) instanceof LivingEntity body)) return;
            Lock l = LOCKS.get(body.getUUID());
            if (l == null || !l.player().equals(player.getUUID())) return;
            if (g.etat() == TIRE) {
                tire(player, body, l, g.points().get(0), g.points().get(1) < 0 ? -1 : 1, Math.round(g.points().get(2)));
                return;
            }
            if (g.etat() == FRAPPE) {
                CompoundTag d = body.getPersistentData();
                if (g.points().size() < 9 || !d.contains(PARTS) || d.getInt(TRANCHES) >= d.getInt(PARTS)) return;
                float avant = d.getFloat(ENTAILLE);
                d.putFloat(ENTAILLE, Math.clamp(g.points().get(7), avant, Math.min(1F, avant + 0.55F)));
                int quoi = Math.round(g.points().get(8));
                d.putFloat(GACHE, d.getFloat(GACHE) + (quoi == A_COTE ? Qualite.ERREUR : quoi == OS ? Qualite.HACHE_OS : quoi == VIANDE ? Qualite.HACHE_VIANDE : 1));
                boolean os = g.points().get(8) > 1.5F;
                player.level().playSound(player, body.getX(), body.getY(), body.getZ(), os ? SoundEvents.BONE_BLOCK_BREAK : SoundEvents.AXE_STRIP, SoundSource.PLAYERS, 0.9F, 0.7F);
                player.level().playSound(player, body.getX(), body.getY(), body.getZ(), SoundEvents.SLIME_SQUISH, SoundSource.PLAYERS, 0.6F, 0.8F);
            }
            if (g.etat() == SCIE_VA) {
                CompoundTag d = body.getPersistentData();
                int outil = boucherie(player);
                if (g.points().size() < 9 || !d.contains(PARTS) || d.getInt(TRANCHES) >= d.getInt(PARTS) || outil <= A_LA_HACHE) return;
                if (Math.round(g.points().get(8)) == A_COTE) d.putFloat(GACHE, d.getFloat(GACHE) + Qualite.ERREUR);
                float avant = d.getFloat(ENTAILLE);
                boolean os = g.points().get(8) > 1.5F && avant > 0.28F && avant < 0.62F;
                float apres = Math.clamp(g.points().get(7), avant, Math.min(1F, avant + 0.12F));
                d.putFloat(ENTAILLE, apres);
                if (outil == A_LA_SCIE && !os) d.putFloat(GACHE, d.getFloat(GACHE) + (apres - avant) * Qualite.SCIE_VIANDE);
                if (player.tickCount % 8 < 2) player.level().playSound(player, body.getX(), body.getY(), body.getZ(), os ? SoundEvents.GRINDSTONE_USE : SoundEvents.SLIME_SQUISH_SMALL, SoundSource.PLAYERS, os ? 0.25F : 0.6F, os ? 1.5F : 0.8F);
            }
            if (g.etat() == COUPE) player.level().playSound(player, body.getX(), body.getY(), body.getZ(), SoundEvents.SHEEP_SHEAR, SoundSource.PLAYERS, 0.8F, 1.1F);
            // S'arrêter puis reprendre n'efface pas les ratés.
            if (g.etat() == DERAPE) body.getPersistentData().putInt(RATES, body.getPersistentData().getInt(RATES) + 1);
            if (g.etat() == DERAPE) player.level().playSound(player, body.getX(), body.getY(), body.getZ(), SoundEvents.SLIME_SQUISH_SMALL, SoundSource.PLAYERS, 0.7F, 0.7F);
            PacketDistributor.sendToPlayersTrackingEntity(player, new Vue(player.getId(), g.entity(), g.etat(), g.points()));
        });
    }

    /** La peau ne revient pas en arrière, et ne vient pas plus vite que les coupes. */
    private static void tire(ServerPlayer player, LivingEntity body, Lock l, float peau, int sens, int faits) {
        String id = id(body);
        if (id == null || !ecorchable(body) || body.getPersistentData().contains(BILAN)) return;
        int coupes = Math.max(1, Butin.of(body, id).coupes()), possibles = l.faits() + (int) ((player.level().getGameTime() - l.since()) / MIN_TICKS_PER_CUT);
        CompoundTag d = body.getPersistentData();
        d.putFloat(PEAU, Math.clamp(peau, d.getFloat(PEAU), Math.max(d.getFloat(PEAU), Math.min(1F, l.peau() + possibles * 2F / coupes))));
        d.putInt(COUPES, Math.clamp(faits, d.getInt(COUPES), Math.max(d.getInt(COUPES), Math.min(coupes, possibles))));
        if (!d.contains(SENS)) d.putInt(SENS, sens);
        if (player.tickCount % 10 < 2) player.level().playSound(player, body.getX(), body.getY(), body.getZ(), SoundEvents.HONEY_BLOCK_SLIDE, SoundSource.PLAYERS, 0.5F, 0.8F);
        PacketDistributor.sendToPlayersTrackingEntity(body, etat(body));
    }

    /** C'est fini : la carcasse reste là, telle qu'elle est. */
    private static void bilan(LivingEntity body, int resultat) {
        CompoundTag d = body.getPersistentData();
        d.putInt(BILAN, resultat + 1);
        d.putLong(FINI, body.level().getGameTime());
        if (resultat == OK && ecorchable(body)) d.putFloat(PEAU, 1F);
        PacketDistributor.sendToPlayersTrackingEntity(body, etat(body));
    }

    static void register(PayloadRegistrar registrar) {
        Portage.register(registrar);
        registrar.playToClient(Etat.TYPE, Etat.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> peau.accept(p)));
        registrar.playToServer(Tranche.TYPE, Tranche.STREAM_CODEC, Corps::handleTranche);
        registrar.playToServer(Geste.TYPE, Geste.STREAM_CODEC, Corps::handleGeste);
        registrar.playToClient(Vue.TYPE, Vue.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> spectateur.accept(p)));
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
            PacketDistributor.sendToPlayersTrackingEntity(player, new Vue(player.getId(), payload.entity(), FIN, List.of()));
            String id = id(body);
            if (id == null || !body.isDeadOrDying() || body.isRemoved() || payload.result() == ABANDON || body.getPersistentData().contains(BILAN)) return;
            if (ecart(player, body) > PORTEE + DEPASSE + 2 * MARGE) return;
            Butin.Entry entry = Butin.of(body, id);
            boolean ok = payload.result() == OK
                    && level.getGameTime() - l.since() >= (long) (entry.coupes() - l.faits()) * MIN_TICKS_PER_CUT;
            if (!ok) {
                level.playSound(null, body.getX(), body.getY(), body.getZ(), SoundEvents.SLIME_SQUISH, SoundSource.PLAYERS, 0.8F, 0.7F);
                bilan(body, FAIL);
                return;
            }
            float moins = Qualite.ERREUR * body.getPersistentData().getInt(RATES) + (isHuntingKnife(player.getMainHandItem()) || isHuntingKnife(player.getOffhandItem()) ? 0 : Qualite.CUISINE);
            for (Butin.Drop d : entry.drops()) {
                if (!d.skin() || d.quand() == Butin.DECOUPE && decoupable(body) || !Butin.fits(body, d)) continue;
                ItemStack stack = d.roll(body.getRandom());
                if (stack.isEmpty()) continue;
                boolean peau = Butin.peau(d.item());
                int qualite = Qualite.niveau((peau ? Qualite.peau(body) : Qualite.viande(body)) - moins);
                Qualite.pose(stack, qualite);
                // Une peau sans défaut donne un morceau de plus, une peau abîmée la moitié.
                if (peau) stack.setCount(qualite == Qualite.PARFAITE ? stack.getCount() + 1 : qualite == Qualite.ABIMEE ? (stack.getCount() + 1) / 2 : stack.getCount());
                if (!player.getInventory().add(stack)) player.drop(stack, false);
            }
            level.playSound(null, body.getX(), body.getY(), body.getZ(), SoundEvents.SHEEP_SHEAR, SoundSource.PLAYERS, 1F, 0.8F);
            bilan(body, OK);
        });
    }
}
