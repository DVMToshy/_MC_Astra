package fr.pandoramc.agriculture;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Le tuyau à eau d'un robinet d'arrosage. On le prend main vide au robinet, il reste attaché, et le clic droit tenu envoie un jet qui
 * arrose les bacs de loin. Ce n'est pas un vrai objet : dès qu'il quitte la main, il retourne au robinet.
 */
public class Lance extends Item {
    public static final String ID = "lance_d_arrosage";
    /** Trajet du jet : points, et ticks entre deux points. */
    private static final int PAS = 24;
    /** Marge avant que le tuyau échappe des mains, en blocs (le joueur est déjà retenu avant). */
    private static final double MARGE = 3;

    private record Prise(ServerLevel level, BlockPos pos) {}

    private static final Map<UUID, Prise> PRISES = new HashMap<>();

    public Lance(Properties properties) {
        super(properties);
    }

    private static int v(String param) {
        return Materiel.ROBINET_D_ARROSAGE.v(param);
    }

    public static double longueur() {
        return v("longueur");
    }

    /** Le robinet de ce tuyau, s'il est dans ce monde et chargé. */
    @Nullable
    public static MaterielBlockEntity robinet(Level level, ItemStack s) {
        BlockPos p = s.getItem() instanceof Lance ? s.get(Agriculture.ROBINET.get()) : null;
        return p != null && level.isLoaded(p) && level.getBlockEntity(p) instanceof MaterielBlockEntity m && m.materiel() == Materiel.ROBINET_D_ARROSAGE ? m : null;
    }

    /** Ce joueur envoie de l'eau. */
    public static boolean arrose(LivingEntity e) {
        return e.isUsingItem() && e.getUseItem().getItem() instanceof Lance;
    }

    // ---- prendre et ranger ----

    /** Clic droit sur le robinet : prend le tuyau, ou le remet. */
    static void clic(ServerPlayer p, MaterielBlockEntity r) {
        Prise prise = PRISES.get(p.getUUID());
        if (prise != null) {
            ranger(p, prise.pos.equals(r.getBlockPos()) ? "Tuyau rangé" : "Le tuyau est retourné à son robinet");
            return;
        }
        String refus = !p.getMainHandItem().isEmpty() ? "Libère ta main pour prendre le tuyau" : r.porteur() >= 0 ? "Quelqu’un utilise déjà ce tuyau" : r.refus(r.cuve());
        if (refus != null) {
            p.displayClientMessage(Component.literal(refus), true);
            return;
        }
        ItemStack s = new ItemStack(Plante.item(ID));
        s.set(Agriculture.ROBINET.get(), r.getBlockPos());
        p.setItemInHand(InteractionHand.MAIN_HAND, s);
        PRISES.put(p.getUUID(), new Prise(p.serverLevel(), r.getBlockPos()));
        r.porteur(p.getId());
        p.level().playSound(null, r.getBlockPos(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.BLOCKS, 0.9F, 0.8F);
        p.displayClientMessage(Component.literal("Garde le clic droit pour arroser. Clic droit sur le robinet pour ranger le tuyau"), true);
    }

    private static void ranger(ServerPlayer p, @Nullable String dit) {
        Prise prise = PRISES.remove(p.getUUID());
        if (arrose(p)) p.stopUsingItem();
        retirer(p);
        if (prise == null) return;
        if (prise.level.isLoaded(prise.pos) && prise.level.getBlockEntity(prise.pos) instanceof MaterielBlockEntity r && r.porteur() == p.getId()) r.porteur(-1);
        prise.level.playSound(null, prise.pos, SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.BLOCKS, 0.9F, 0.6F);
        if (dit != null) p.displayClientMessage(Component.literal(dit), true);
    }

    private static void retirer(ServerPlayer p) {
        p.getInventory().clearOrCountMatchingItems(s -> s.getItem() instanceof Lance, -1, p.inventoryMenu.getCraftSlots());
        if (p.containerMenu.getCarried().getItem() instanceof Lance) p.containerMenu.setCarried(ItemStack.EMPTY);
    }

    /** Un tuyau sans robinet (ancien monde, objet copié) disparaît. */
    @Override
    public void inventoryTick(ItemStack s, Level level, Entity e, int slot, boolean tenu) {
        if (e instanceof ServerPlayer p && !PRISES.containsKey(p.getUUID())) s.setCount(0);
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        if (PRISES.isEmpty()) return;
        for (UUID id : new ArrayList<>(PRISES.keySet())) {
            Prise prise = PRISES.get(id);
            ServerPlayer p = event.getServer().getPlayerList().getPlayer(id);
            if (p == null) {
                PRISES.remove(id);
                continue;
            }
            MaterielBlockEntity r = p.serverLevel() == prise.level ? robinet(prise.level, p.getMainHandItem()) : null;
            if (!p.isAlive() || r == null || !r.getBlockPos().equals(prise.pos)) {
                ranger(p, "Le tuyau est retourné au robinet");
                continue;
            }
            if (p.position().distanceTo(Vec3.atBottomCenterOf(prise.pos)) > longueur() + MARGE) {
                ranger(p, "Trop loin : le tuyau t’a échappé");
                continue;
            }
            if (arrose(p)) jet(p, r);
        }
    }

    // ---- le jet ----

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack s = player.getItemInHand(hand);
        MaterielBlockEntity r = robinet(level, s);
        if (hand != InteractionHand.MAIN_HAND || r == null) return InteractionResultHolder.pass(s);
        if (player instanceof ServerPlayer p) {
            String refus = r.refus(r.cuve());
            if (refus != null) {
                p.displayClientMessage(Component.literal(refus), true);
                return InteractionResultHolder.fail(s);
            }
        } else if (r.sansCuve()) return InteractionResultHolder.fail(s);
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(s);
    }

    @Override
    public int getUseDuration(ItemStack s, LivingEntity e) {
        return 72000;
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack avant, ItemStack apres, boolean slotChanged) {
        return slotChanged || avant.getItem() != apres.getItem();
    }

    /** Du bec jusqu'où l'eau tombe : une courbe, coupée par le premier obstacle. */
    public static List<Vec3> trajet(LivingEntity e, float partiel) {
        Vec3 vue = e.getViewVector(partiel), p = e.getEyePosition(partiel).add(0, -0.15, 0);
        // Tiré à plat, le jet retombe au sol juste à la portée réglée.
        double g = 0.02, vitesse = v("portee") / Math.sqrt(2 * 1.5 / g), duree = v("portee") / vitesse * 1.6;
        Vec3 elan = vue.scale(vitesse);
        List<Vec3> l = new ArrayList<>(List.of(p));
        for (int i = 1; i <= PAS * 2; i++) {
            double t = duree * i / PAS;
            Vec3 q = l.getFirst().add(elan.scale(t)).add(0, -g * t * t / 2, 0);
            HitResult h = e.level().clip(new ClipContext(l.getLast(), q, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, e));
            l.add(h.getLocation());
            if (h.getType() != HitResult.Type.MISS) break;
        }
        return l;
    }

    private static void jet(ServerPlayer p, MaterielBlockEntity r) {
        MaterielBlockEntity c = r.cuve();
        String refus = r.refus(c);
        if (refus != null) {
            p.stopUsingItem();
            p.displayClientMessage(Component.literal(refus), true);
            return;
        }
        ServerLevel level = p.serverLevel();
        Vec3 v = trajet(p, 1).getLast();
        long h = level.getGameTime();
        int large = v("largeur");
        float debit = 100F / Gestes.REMPLIR * v("vitesse") / 100F;
        for (BacBlockEntity b : Agriculture.autour(level, BlockPos.containing(v), large, 2, 1)) {
            // Au-dessus de la zone verte, l'eau déborde : on ne noie pas une plante avec le jet.
            float q = Math.min(debit, BacBlockEntity.HAUT - b.eau());
            if (q <= 0) continue;
            c.donner(b, q);
            b.jardinier = p.getUUID();
            if (h % 4 == 0) b.change();
        }
        if (h % 2 == 0) level.sendParticles(ParticleTypes.SPLASH, v.x, v.y + 0.1, v.z, 8, 0.25 + large * 0.25, 0.05, 0.25 + large * 0.25, 0);
        if (h % 6 == 0) level.playSound(null, v.x, v.y, v.z, SoundEvents.WEATHER_RAIN, SoundSource.BLOCKS, 0.3F, 1.3F);
        if (h % 8 == 0) level.playSound(null, p.blockPosition(), SoundEvents.WATER_AMBIENT, SoundSource.PLAYERS, 0.35F, 1.8F);
    }

    // ---- il ne quitte jamais la main ----

    /** Tuyau en main, le clic arrose au lieu d'ouvrir une porte ou un coffre ; seul le robinet répond. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onBloc(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity().getMainHandItem().getItem() instanceof Lance)) return;
        BlockState s = event.getLevel().getBlockState(event.getPos());
        if (!(s.getBlock() instanceof MaterielBlock m) || m.materiel() != Materiel.ROBINET_D_ARROSAGE) event.setUseBlock(TriState.FALSE);
    }

    @SubscribeEvent
    public static void onJette(ItemTossEvent event) {
        if (!(event.getEntity().getItem().getItem() instanceof Lance)) return;
        event.setCanceled(true);
        if (event.getPlayer() instanceof ServerPlayer p) ranger(p, "Le tuyau est retourné au robinet");
    }

    @SubscribeEvent
    public static void onMort(LivingDropsEvent event) {
        event.getDrops().removeIf(i -> i.getItem().getItem() instanceof Lance);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && PRISES.containsKey(p.getUUID())) ranger(p, null);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        PRISES.clear();
    }
}
