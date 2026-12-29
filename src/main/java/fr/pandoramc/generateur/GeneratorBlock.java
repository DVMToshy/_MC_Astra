package fr.pandoramc.generateur;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.agriculture.TuyauBlock;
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
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Groupe électrogène : trois blocs de contenu (éteint, allumé, en panne) qui se remplacent l'un l'autre.
 * Clic droit : allume / éteint. Allumé, il peut tomber en panne au hasard ; en panne, on le répare
 * avec le tournevis : mini-jeu (voir Reparation), réussi = il repart. Les animations du tableau de bord sont
 * des textures animées ; la fumée et les étincelles sont des particules (positions en pixels du modèle tourné vers le nord).
 */
public class GeneratorBlock extends ContentBlock {
    /** Les pièces d'amélioration montées, un bit par {@link Piece} : le client les dessine sur le moteur. */
    public static final IntegerProperty PIECES = IntegerProperty.create("pieces", 0, (1 << Piece.values().length) - 1);

    public enum Etat { ETEINT, ALLUME, PANNE }


    private final Etat etat;
    private final Modele modele;
    private final ResourceLocation eteint, allume, panne;
    private final MapCodec<GeneratorBlock> codec;

    public GeneratorBlock(Properties properties, double[][] boxes, Etat etat, ResourceLocation eteint, ResourceLocation allume, ResourceLocation panne) {
        super(properties, boxes);
        this.etat = etat;
        this.modele = Modele.parId(eteint.getPath());
        this.eteint = eteint;
        this.allume = allume;
        this.panne = panne;
        this.codec = simpleCodec(p -> new GeneratorBlock(p, boxes, etat, eteint, allume, panne));
        registerDefaultState(defaultBlockState().setValue(PIECES, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(PIECES);
    }

    /** Met le modèle à jour quand une pièce vient d'être montée ou retirée. */
    BlockState montrer(ServerLevel level, BlockPos pos, BlockState state, int pieces) {
        int avant = state.getValue(PIECES);
        if (avant == pieces) return state;
        BlockState s = state.setValue(PIECES, pieces);
        level.setBlock(pos, s, Block.UPDATE_ALL);
        level.playSound(null, pos, (pieces & ~avant) != 0 ? SoundEvents.SMITHING_TABLE_USE : SoundEvents.ARMOR_EQUIP_IRON.value(), SoundSource.BLOCKS, 0.7F, 0.9F);
        return s;
    }

    /** Châssis renforcé : trois fois plus long à casser. */
    @Override
    protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        return super.getDestroyProgress(state, player, level, pos) / (Piece.CHASSIS.dans(state.getValue(PIECES)) ? 3 : 1);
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

    public Modele modele() {
        return modele;
    }

    /** Le bloc du même modèle en panne, ou réparé (allumé) : pour le mini-jeu de réparation. */
    public BlockState vue(boolean repare) {
        return BuiltInRegistries.BLOCK.get(repare ? allume : panne).defaultBlockState();
    }

    /** Les terminaux trouvent leur générateur dans la liste des générateurs posés (voir Bases). */
    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (level instanceof ServerLevel sl) Bases.placed(sl, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (level instanceof ServerLevel sl && !(now.getBlock() instanceof GeneratorBlock)) {
            Carburant.dropAll(sl, pos);
            Bases.removed(sl, pos);
        }
        super.onRemove(state, level, pos, now, moving);
    }

    /** Passe à l'état voulu (carburant épuisé, usure). */
    void switchTo(Level level, BlockPos pos, BlockState state, Etat to) {
        become(level, pos, state, to == Etat.ALLUME ? allume : to == Etat.PANNE ? panne : eteint);
    }

    /** Bouton Démarrer / Arrêter de l'interface. */
    void toggle(Level level, BlockPos pos, BlockState state) {
        if (etat == Etat.ETEINT) {
            become(level, pos, state, allume);
            level.playSound(null, pos, SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 0.7F, 0.6F);
            level.playSound(null, pos, SoundEvents.IRON_GOLEM_REPAIR, SoundSource.BLOCKS, 0.5F, 0.5F);
        } else if (etat == Etat.ALLUME) {
            become(level, pos, state, eteint);
            level.playSound(null, pos, SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 0.7F, 0.5F);
        }
    }

    /** Usure trop forte : il tombe en panne. */
    void breakDown(ServerLevel level, BlockPos pos, BlockState state) {
        if (etat != Etat.ALLUME) return;
        become(level, pos, state, panne);
        level.playSound(null, pos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 0.4F, 1.8F);
        for (double[] f : modele.fumees) {
            Vec3 p = at(state, pos, f);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, p.x, p.y, p.z, 12, 0.15, 0.2, 0.15, 0.03);
        }
    }

    /** Passe à un autre état en gardant l'orientation. */
    private static void become(Level level, BlockPos pos, BlockState state, ResourceLocation id) {
        Block target = BuiltInRegistries.BLOCK.get(id);
        if (!(target instanceof GeneratorBlock)) return;
        level.setBlock(pos, target.defaultBlockState().setValue(FACING, state.getValue(FACING)).setValue(PIECES, state.getValue(PIECES)), Block.UPDATE_ALL);
    }

    /** Le même, éteint, dans une autre taille : même sens, mêmes pièces montées. */
    BlockState en(Modele m, BlockState state) {
        return BuiltInRegistries.BLOCK.get(rl(m.id)).defaultBlockState().setValue(FACING, state.getValue(FACING)).setValue(PIECES, state.getValue(PIECES));
    }

    private static boolean repairs(ItemStack stack) {
        return rl("tournevis").equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        // Tuyau en main : on le pose contre le générateur.
        if (stack.getItem() instanceof BlockItem b && TuyauBlock.carburant(b.getBlock().defaultBlockState())) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if (etat != Etat.PANNE || !repairs(stack)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (player instanceof net.minecraft.server.level.ServerPlayer sp) Reparation.start(sp, pos);
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Mini-jeu réussi : le moteur repart. */
    void repaired(Level level, BlockPos pos, BlockState state, Player player) {
        if (etat != Etat.PANNE) return;
        become(level, pos, state, allume);
        if (level instanceof ServerLevel sl) Carburant.reset(sl.getServer(), Bases.key(sl, pos));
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

    /**
     * Une seule faction par joueur : un joueur déjà membre d'une faction ne peut pas poser de générateur
     * (il créerait une faction qu'il ne pourrait pas diriger). Les admins, eux, peuvent en poser pour les autres.
     */
    @Override
    public BlockState getStateForPlacement(net.minecraft.world.item.context.BlockPlaceContext context) {
        if (context.getLevel() instanceof ServerLevel sl && context.getPlayer() instanceof net.minecraft.server.level.ServerPlayer sp
                && !BaseAdmin.isAdmin(sp)) {
            String other = Comptes.factionOf(sl.getServer(), sp.getStringUUID(), "");
            if (other != null) {
                sp.displayClientMessage(Component.literal("Tu es déjà membre de « " + other + " » : une seule faction par joueur."), true);
                // Le client a déjà retiré l'objet de sa main en croyant le poser : on lui renvoie le vrai inventaire.
                sp.containerMenu.sendAllDataToRemote();
                return null;
            }
        }
        return super.getStateForPlacement(context);
    }

    /** Les tuyaux de carburant déjà posés à côté s'y branchent. Un admin qui le pose règle tout de suite sa faction (nom, couleur…). */
    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, net.minecraft.world.entity.LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide) TuyauBlock.brancher(level, pos);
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
            // Interface : carburant, jauges, démarrer / arrêter, maintenance.
            Carburant.open(sp, sl, pos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Les pannes viennent maintenant de l'usure (voir Carburant), plus du hasard seul. */
    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
    }

    /** Point du modèle (pixels, tourné vers le nord) dans le monde, selon l'orientation du bloc. */
    private static Vec3 at(BlockState state, BlockPos pos, double[] p) {
        double x = p[0], y = p[1], z = p[2];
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
        double large = 0.08 * (1 + modele.ordinal() * 0.5);
        if (etat == Etat.ALLUME) {
            // Bouffées de fumée grise par les cheminées et ronronnement du moteur.
            for (double[] f : modele.fumees) {
                Vec3 pot = at(state, pos, f);
                for (int i = 0; i < 5 + modele.ordinal() * 2; i++) {
                    level.addParticle(i % 2 == 0 ? ParticleTypes.SMOKE : ParticleTypes.WHITE_SMOKE,
                            pot.x + (random.nextDouble() - 0.5) * large, pot.y + i * 0.08, pot.z + (random.nextDouble() - 0.5) * large,
                            (random.nextDouble() - 0.5) * 0.01, 0.05 + random.nextDouble() * 0.03, (random.nextDouble() - 0.5) * 0.01);
                }
            }
            if (random.nextInt(2) == 0) {
                level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, SoundEvents.BEACON_AMBIENT, SoundSource.BLOCKS,
                        0.6F + modele.ordinal() * 0.35F, 0.5F + random.nextFloat() * 0.1F, false);
            }
            return;
        }
        // En panne : fumée noire (cheminées + bornes), étincelles sur la batterie et les bornes, grésillements.
        for (double[] f : modele.fumees) {
            Vec3 pot = at(state, pos, f);
            for (int i = 0; i < 4; i++) {
                level.addParticle(ParticleTypes.LARGE_SMOKE, pot.x + (random.nextDouble() - 0.5) * large, pot.y + i * 0.1,
                        pot.z + (random.nextDouble() - 0.5) * large, 0, 0.04 + random.nextDouble() * 0.03, 0);
            }
        }
        Vec3 bornes = at(state, pos, modele.bornes);
        level.addParticle(ParticleTypes.SMOKE, bornes.x, bornes.y + 0.05, bornes.z, 0, 0.03, 0);
        for (Vec3 s : new Vec3[]{at(state, pos, modele.batterie), bornes}) {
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
