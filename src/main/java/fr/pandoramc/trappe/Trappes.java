package fr.pandoramc.trappe;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.coma.Coma;
import fr.pandoramc.mob.Mobs;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Trappe de bunker cachée dans le sol. Clic droit : le joueur s'agenouille et tourne le volant, les verrous rentrent et le
 * couvercle se lève ; s'il s'éloigne avant la fin, elle reste verrouillée. Encore un clic : elle retombe et se verrouille.
 * Pas de clé ni de code : ce qui la protège, c'est de ne pas être vue. Elle s'ouvre aussi d'en dessous.
 */
public final class Trappes {
    /** Le joueur se place à cette distance du volant, et le lâche au-delà de l'autre. */
    public static final double PLACE = 1.2, LACHE = 1.9;
    /** Temps laissé pour s'approcher (ticks). */
    public static final int APPROCHE = 16;

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);
    private static final List<DeferredBlock<TrappeBlock>> BLOCS = new ArrayList<>();
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TrappeBlockEntity>> TYPE = BLOCK_ENTITIES.register("trappe",
            () -> BlockEntityType.Builder.of(TrappeBlockEntity::new, BLOCS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    private Trappes() {}

    /** Bloc de contenu "trappe". */
    public static DeferredBlock<TrappeBlock> bloc(String id, float durete) {
        DeferredBlock<TrappeBlock> b = PandoraMC.BLOCKS.register(id, () -> new TrappeBlock(durete));
        BLOCS.add(b);
        return b;
    }

    /** Toutes les trappes, pour leur dessin. */
    public static List<String> ids() {
        return BLOCS.stream().map(b -> b.getId().getPath()).toList();
    }

    static void dire(Player player, String texte) {
        player.displayClientMessage(Component.literal(texte), true);
    }

    /** Il est sous la trappe, dans le bunker. */
    public static boolean dessous(Player player, TrappeBlockEntity be) {
        return player.getY() < be.getBlockPos().getY() + 0.5;
    }

    private static AABB zone(TrappeBlockEntity be, double bord, double bas, double haut) {
        return TrappeBlock.tourne(be.getBlockState().getValue(TrappeBlock.FACING), bord, bas, bord, 32 - bord, haut, 32 - bord).move(be.getBlockPos());
    }

    private static boolean libre(ServerLevel level, AABB zone) {
        return level.getEntitiesOfClass(LivingEntity.class, zone, e -> !e.isSpectator()).isEmpty();
    }

    /** Les cases où le couvercle se dresse sont-elles vides (herbe et neige comprises) ? */
    static boolean place(Level level, BlockPos pos, Direction facing) {
        for (int p = 4; p < 8; p++) {
            BlockState s = level.getBlockState(pos.offset(TrappeBlock.decalage(facing, p)));
            if (!s.canBeReplaced() || !s.getFluidState().isEmpty()) return false;
        }
        return true;
    }

    private static void son(ServerLevel level, TrappeBlockEntity be, SoundEvent son, float force) {
        Vec3 c = be.centre(false);
        level.playSound(null, c.x, c.y, c.z, son, SoundSource.BLOCKS, force, 0.96F + level.random.nextFloat() * 0.08F);
    }

    // ---------------------------------------------------------------- clic

    static void clic(ServerPlayer player, ServerLevel level, TrappeBlockEntity be) {
        if (be.phase != TrappeBlockEntity.REPOS || Coma.actif(player)) return;
        if (be.ouverte()) {
            if (!libre(level, zone(be, 4, 11, 24))) {
                dire(player, "Quelqu'un est dans le passage.");
                return;
            }
            player.swing(InteractionHand.MAIN_HAND, true);
            be.phase(TrappeBlockEntity.BAISSE, -1);
            return;
        }
        boolean dessous = dessous(player, be);
        if (!dessous && !libre(level, zone(be, 5, 16, 24))) {
            dire(player, player.getBoundingBox().intersects(zone(be, 5, 16, 24)) ? "Tu es dessus : mets-toi à côté pour l'ouvrir." : "Quelqu'un est dessus.");
            return;
        }
        if (!place(level, be.getBlockPos(), be.getBlockState().getValue(TrappeBlock.FACING))) {
            dire(player, "Quelque chose bloque le couvercle.");
            return;
        }
        if (be.centre(dessous).subtract(player.position()).horizontalDistance() > 3) {
            dire(player, "Approche-toi du volant.");
            return;
        }
        be.phase(TrappeBlockEntity.TOURNE, player.getId());
    }

    // ---------------------------------------------------------------- mouvement

    static void tick(ServerLevel level, TrappeBlockEntity be) {
        if (be.phase == TrappeBlockEntity.REPOS) return;
        int t = (int) be.temps(0);
        switch (be.phase) {
            case TrappeBlockEntity.TOURNE -> {
                if (!(level.getEntity(be.qui) instanceof ServerPlayer p) || !tient(p, be, t)) {
                    be.phase(TrappeBlockEntity.REPOS, -1);
                } else if (t >= TrappeBlockEntity.TOUR) {
                    son(level, be, Mobs.TRAPPE_VERROU.get(), 1);
                    leve(level, be, p);
                } else if (t % TrappeBlockEntity.GESTE == 1) son(level, be, Mobs.TRAPPE_VOLANT.get(), 0.7F);
            }
            case TrappeBlockEntity.LEVE -> {
                if (t < TrappeBlockEntity.LEVEE - 8) terre(level, be, 3);
                if (t >= TrappeBlockEntity.LEVEE) be.phase(TrappeBlockEntity.REPOS, -1);
            }
            default -> {
                if (t >= TrappeBlockEntity.DESCENTE) ferme(level, be);
            }
        }
    }

    /** Il a toujours les mains sur le volant. */
    private static boolean tient(ServerPlayer p, TrappeBlockEntity be, int t) {
        if (!p.isAlive() || p.isSpectator() || p.isPassenger() || Coma.actif(p) || p.hurtTime > 0) return false;
        double d = be.centre(false).subtract(p.position()).horizontalDistance(), dy = p.getY() - be.getBlockPos().getY();
        return d < (t < APPROCHE ? 3.2 : LACHE) && dy > -2.6 && dy < 2;
    }

    private static void leve(ServerLevel level, TrappeBlockEntity be, ServerPlayer p) {
        Direction f = be.getBlockState().getValue(TrappeBlock.FACING);
        boolean dessus = !libre(level, zone(be, 5, 16, 24));
        if (dessus || !place(level, be.getBlockPos(), f)) {
            dire(p, dessus ? "Quelqu'un est dessus." : "Quelque chose bloque le couvercle.");
            be.phase(TrappeBlockEntity.REPOS, -1);
            return;
        }
        etat(level, be, f, true);
        BlockState s = level.getBlockState(be.getBlockPos());
        for (int q = 4; q < 8; q++) level.setBlock(be.getBlockPos().offset(TrappeBlock.decalage(f, q)), s.setValue(TrappeBlock.PARTIE, q), Block.UPDATE_ALL);
        be.phase(TrappeBlockEntity.LEVE, -1);
        son(level, be, Mobs.TRAPPE_LEVE.get(), 1);
        terre(level, be, 24);
    }

    private static void ferme(ServerLevel level, TrappeBlockEntity be) {
        Direction f = be.getBlockState().getValue(TrappeBlock.FACING);
        etat(level, be, f, false);
        for (int q = 4; q < 8; q++) {
            BlockPos p = be.getBlockPos().offset(TrappeBlock.decalage(f, q));
            if (level.getBlockState(p).getBlock() instanceof TrappeBlock) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        // Passé entre-temps : il se retrouve sur le couvercle, pas dedans.
        double haut = be.getBlockPos().getY() + 1;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, zone(be, 3, 12.5, 15.9))) if (e.getY() > haut - 0.8) e.teleportTo(e.getX(), haut, e.getZ());
        be.phase(TrappeBlockEntity.REPOS, -1);
        son(level, be, Mobs.TRAPPE_CLAQUE.get(), 1.3F);
        terre(level, be, 30);
    }

    private static void etat(ServerLevel level, TrappeBlockEntity be, Direction f, boolean ouverte) {
        BlockPos p0 = be.getBlockPos();
        for (int q = 0; q < 4; q++) {
            BlockPos p = p0.offset(TrappeBlock.decalage(f, q));
            BlockState s = level.getBlockState(p);
            if (s.getBlock() instanceof TrappeBlock) level.setBlock(p, s.setValue(TrappeBlock.OPEN, ouverte), Block.UPDATE_ALL);
        }
    }

    /** La terre qui la cachait tombe des bords. */
    private static void terre(ServerLevel level, TrappeBlockEntity be, int n) {
        Direction f = be.getBlockState().getValue(TrappeBlock.FACING);
        for (int i = 0; i < n; i++) {
            float a = level.random.nextFloat() * 28 + 2;
            int cote = level.random.nextInt(3);
            double[] c = TrappeBlock.tourne(f, cote == 0 ? 2 : cote == 1 ? 30 : a, cote == 2 ? 30 : a);
            BlockState s = be.sol(level.random.nextInt(4));
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), be.getBlockPos().getX() + c[0], be.getBlockPos().getY() + 1.05, be.getBlockPos().getZ() + c[1], 1, 0.05, 0.03, 0.05, 0.02);
        }
    }

    // ---------------------------------------------------------------- casser

    /** Seuls celui qui l'a posée et le staff peuvent la casser. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void surCasse(BlockEvent.BreakEvent event) {
        if (!(event.getState().getBlock() instanceof TrappeBlock) || !(event.getLevel() instanceof ServerLevel level)) return;
        if (!(level.getBlockEntity(TrappeBlock.principale(event.getState(), event.getPos())) instanceof TrappeBlockEntity be) || be.canManage(event.getPlayer())) return;
        event.setCanceled(true);
        dire(event.getPlayer(), "Cette trappe n'est pas à toi.");
    }
}
