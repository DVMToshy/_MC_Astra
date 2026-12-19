package fr.pandoramc.generateur;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Groupe électrogène : trois blocs de contenu (éteint, allumé, en panne) qui se remplacent l'un l'autre.
 * Clic droit : allume / éteint. Allumé, il peut tomber en panne au hasard ; en panne, on le répare
 * avec le tournevis : mini-jeu (voir Reparation), réussi = il repart. Les animations du tableau de bord sont
 * des textures animées ; la fumée et les étincelles sont des particules (positions en pixels du modèle tourné vers le nord).
 */
public class GeneratorBlock extends ContentBlock {
    public enum Etat { ETEINT, ALLUME, PANNE }

    /** Allumé : une chance sur PANNE à chaque tick aléatoire (~ toutes les 68 s) => panne au bout de ~45 min en moyenne. */
    private static final int PANNE = 40;

    private final Etat etat;
    private final ResourceLocation eteint, allume, panne;
    private final MapCodec<GeneratorBlock> codec;

    public GeneratorBlock(Properties properties, double[][] boxes, Etat etat, ResourceLocation eteint, ResourceLocation allume, ResourceLocation panne) {
        super(properties, boxes);
        this.etat = etat;
        this.eteint = eteint;
        this.allume = allume;
        this.panne = panne;
        this.codec = simpleCodec(p -> new GeneratorBlock(p, boxes, etat, eteint, allume, panne));
    }

    /** "generateur": {"eteint": id, "allume": id, "panne": id} ; l'état de ce bloc = celui qui porte son id. */
    public static GeneratorBlock fromJson(Properties properties, double[][] boxes, String id, com.google.gson.JsonObject g) {
        String e = g.get("eteint").getAsString(), a = g.get("allume").getAsString(), p = g.get("panne").getAsString();
        Etat etat = id.equals(a) ? Etat.ALLUME : id.equals(p) ? Etat.PANNE : Etat.ETEINT;
        if (etat == Etat.ALLUME) properties.randomTicks();   // pannes au hasard
        return new GeneratorBlock(properties, boxes, etat, rl(e), rl(a), rl(p));
    }

    /** Le bloc éteint (celui qu'on range dans l'inventaire créatif). */
    public static boolean shownInTab(String id, com.google.gson.JsonObject g) {
        return g.get("eteint").getAsString().equals(id);
    }

    private static ResourceLocation rl(String id) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, id);
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    public Etat etat() {
        return etat;
    }

    /** Les terminaux trouvent leur générateur dans la liste des générateurs posés (voir Bases). */
    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (level instanceof ServerLevel sl) Bases.placed(sl, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (level instanceof ServerLevel sl && !(now.getBlock() instanceof GeneratorBlock)) Bases.removed(sl, pos);
        super.onRemove(state, level, pos, now, moving);
    }

    /** Passe à un autre état en gardant l'orientation. */
    private static void become(Level level, BlockPos pos, BlockState state, ResourceLocation id) {
        Block target = BuiltInRegistries.BLOCK.get(id);
        if (!(target instanceof GeneratorBlock)) return;
        level.setBlock(pos, target.defaultBlockState().setValue(FACING, state.getValue(FACING)), Block.UPDATE_ALL);
    }

    private static boolean repairs(ItemStack stack) {
        return rl("tournevis").equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (etat != Etat.PANNE || !repairs(stack)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (player instanceof net.minecraft.server.level.ServerPlayer sp) Reparation.start(sp, pos);
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Mini-jeu réussi : le moteur repart. */
    void repaired(Level level, BlockPos pos, BlockState state, Player player) {
        if (etat != Etat.PANNE) return;
        become(level, pos, state, allume);
        level.playSound(null, pos, SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 0.7F, 0.6F);
        level.playSound(null, pos, SoundEvents.IRON_GOLEM_REPAIR, SoundSource.BLOCKS, 0.6F, 0.5F);
        player.displayClientMessage(Component.literal("Générateur réparé : le moteur repart."), true);
    }

    /** Mini-jeu raté : reste en panne ; une décharge si le joueur s'est trompé de fil ou a fait caler le moteur. */
    void failed(Level level, BlockPos pos, Player player, boolean shock) {
        if (shock) {
            player.hurt(level.damageSources().generic(), 2.0F);
            level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.6F, 1.8F);
            if (level instanceof ServerLevel sl) {
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, player.getX(), player.getY() + 1.2, player.getZ(), 12, 0.3, 0.4, 0.3, 0.1);
            }
            player.displayClientMessage(Component.literal("Aïe ! Décharge électrique. Le générateur est toujours en panne."), true);
        } else {
            player.displayClientMessage(Component.literal("Réparation abandonnée : le générateur est toujours en panne."), true);
        }
    }

    /** Un admin qui pose un générateur règle tout de suite sa faction (nom, couleur…). */
    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, net.minecraft.world.entity.LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level instanceof ServerLevel sl && placer instanceof net.minecraft.server.level.ServerPlayer sp && BaseAdmin.isAdmin(sp)) {
            BaseAdmin.open(sp, sl, pos);
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel sl && player instanceof net.minecraft.server.level.ServerPlayer sp) {
            // Admin accroupi : réglages de la faction de ce générateur.
            if (player.isShiftKeyDown() && BaseAdmin.isAdmin(sp)) {
                BaseAdmin.open(sp, sl, pos);
                return InteractionResult.CONSUME;
            }
            if (etat != Etat.PANNE && Bases.locked(sl, pos, sp)) {
                level.playSound(null, pos, SoundEvents.DISPENSER_FAIL, SoundSource.BLOCKS, 0.6F, 1.2F);
                player.displayClientMessage(Component.literal("Générateur verrouillé : réservé aux membres de "
                        + Bases.name(sl.getServer(), Bases.key(sl, pos)) + "."), true);
                return InteractionResult.CONSUME;
            }
        }
        if (!level.isClientSide) {
            switch (etat) {
                case ETEINT -> {
                    become(level, pos, state, allume);
                    level.playSound(null, pos, SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 0.7F, 0.6F);
                    level.playSound(null, pos, SoundEvents.IRON_GOLEM_REPAIR, SoundSource.BLOCKS, 0.5F, 0.5F);
                }
                case ALLUME -> {
                    become(level, pos, state, eteint);
                    level.playSound(null, pos, SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 0.7F, 0.5F);
                }
                case PANNE -> {
                    level.playSound(null, pos, SoundEvents.DISPENSER_FAIL, SoundSource.BLOCKS, 0.8F, 0.7F);
                    player.displayClientMessage(Component.literal("Générateur en panne : clic droit avec un tournevis pour le réparer."), true);
                }
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (etat != Etat.ALLUME) return;
        // Fréquence réglée par l'admin : jamais, rares (x4 moins), normales, fréquentes (x4 plus).
        int chance = switch (Bases.pannes(level, pos)) {
            case 0 -> 0;
            case 1 -> PANNE * 4;
            case 3 -> PANNE / 4;
            default -> PANNE;
        };
        if (chance == 0 || random.nextInt(chance) != 0) return;
        become(level, pos, state, panne);
        level.playSound(null, pos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 0.4F, 1.8F);
        Vec3 p = at(state, pos, 6.8, 31, 12);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, p.x, p.y, p.z, 12, 0.15, 0.2, 0.15, 0.03);
    }

    /** Point du modèle (pixels, tourné vers le nord) dans le monde, selon l'orientation du bloc. */
    private static Vec3 at(BlockState state, BlockPos pos, double x, double y, double z) {
        double wx, wz;
        switch (state.getValue(FACING)) {
            case EAST -> { wx = 16 - z; wz = x; }
            case SOUTH -> { wx = 16 - x; wz = 16 - z; }
            case WEST -> { wx = z; wz = 16 - x; }
            default -> { wx = x; wz = z; }
        }
        return new Vec3(pos.getX() + wx / 16, pos.getY() + y / 16, pos.getZ() + wz / 16);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (etat == Etat.ETEINT) return;
        Vec3 pot = at(state, pos, 6.8, 30.8, 12);
        if (etat == Etat.ALLUME) {
            // Bouffées de fumée grise par la cheminée et ronronnement du moteur.
            for (int i = 0; i < 5; i++) {
                level.addParticle(i % 2 == 0 ? ParticleTypes.SMOKE : ParticleTypes.WHITE_SMOKE,
                        pot.x + (random.nextDouble() - 0.5) * 0.08, pot.y + i * 0.08, pot.z + (random.nextDouble() - 0.5) * 0.08,
                        (random.nextDouble() - 0.5) * 0.01, 0.05 + random.nextDouble() * 0.03, (random.nextDouble() - 0.5) * 0.01);
            }
            if (random.nextInt(2) == 0) {
                level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, SoundEvents.BEACON_AMBIENT, SoundSource.BLOCKS,
                        0.6F, 0.5F + random.nextFloat() * 0.1F, false);
            }
            return;
        }
        // En panne : fumée noire (cheminée + boîte à bornes), étincelles sur la batterie et les bornes, grésillements.
        for (int i = 0; i < 4; i++) {
            level.addParticle(ParticleTypes.LARGE_SMOKE, pot.x + (random.nextDouble() - 0.5) * 0.1, pot.y + i * 0.1,
                    pot.z + (random.nextDouble() - 0.5) * 0.1, 0, 0.04 + random.nextDouble() * 0.03, 0);
        }
        Vec3 bornes = at(state, pos, 16.7, 16.2, 6.5);
        level.addParticle(ParticleTypes.SMOKE, bornes.x, bornes.y, bornes.z, 0, 0.03, 0);
        for (Vec3 s : new Vec3[]{at(state, pos, 20.55, 9.3, 10), at(state, pos, 16.7, 15.3, 4.4)}) {
            if (random.nextInt(2) == 0) continue;
            for (int i = 0; i < 3; i++) {
                level.addParticle(ParticleTypes.ELECTRIC_SPARK, s.x, s.y, s.z,
                        (random.nextDouble() - 0.5) * 0.15, random.nextDouble() * 0.1, (random.nextDouble() - 0.5) * 0.15);
            }
        }
        if (random.nextInt(2) == 0) {
            level.playLocalSound(bornes.x, bornes.y, bornes.z, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS,
                    0.25F, 1.6F + random.nextFloat() * 0.3F, false);
        }
    }
}
