package fr.pandoramc.immobilier;

import java.util.List;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.carnet.Carnet;
import fr.pandoramc.content.ContentBlock;
import fr.pandoramc.document.Documents;
import fr.pandoramc.immobilier.Immobilier.Bien;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/** Sonnette posée sur un mur (champ "sonnette") : elle porte le nom du bien du catalogue et prévient l'habitant quand on sonne. */
public class SonnetteBlock extends ContentBlock implements EntityBlock {
    /** On sonne chez l'habitant s'il est à moins de ça (blocs) ; et de combien la sonnette peut s'écarter du terrain. */
    private static final int PORTEE = 64, ECART = 4;
    private static final int REPOS = 30;
    private final MapCodec<SonnetteBlock> codec;

    public SonnetteBlock(Properties properties, double[][] boxes) {
        super(properties.explosionResistance(3600000F), boxes);
        this.codec = simpleCodec(p -> new SonnetteBlock(p, boxes));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    /** Pourquoi ce joueur ne peut pas poser ici la sonnette de ce bien, ou null. */
    static String refus(ServerPlayer p, int bien, BlockPos pos) {
        ImmobilierData data = ImmobilierData.get(p.server);
        String cle = data.cleDuBien(bien);
        Bien b = cle == null ? null : data.agences.get(cle).bien(bien);
        if (b == null || b.supprime > 0) return "Cette sonnette n'est liée à aucun logement.";
        if (!ImmobilierNetwork.peut(p, b, 0) && !p.getUUID().equals(b.habitant)) return "Tu ne t'occupes pas de ce logement.";
        if (b.terrain == null || !b.terrain.pres(p.level(), pos, ECART)) return "Pose-la devant le logement (à " + ECART + " blocs au plus).";
        return null;
    }

    /** Où est posée la sonnette de ce bien, ou null ; vérifie qu'elle y est toujours (bloc remplacé par une commande...). */
    @Nullable
    static BlockPos posee(MinecraftServer server, Bien b) {
        int i = b.sonnette.indexOf('|');
        if (i < 0) return null;
        for (net.minecraft.server.level.ServerLevel level : server.getAllLevels()) {
            if (!level.dimension().location().toString().equals(b.sonnette.substring(0, i))) continue;
            BlockPos pos = BlockPos.of(Long.parseLong(b.sonnette.substring(i + 1)));
            if (level.getBlockEntity(pos) instanceof SonnetteBlockEntity be && be.bien() == b.id) return pos;
        }
        b.sonnette = "";
        ImmobilierNetwork.change(server);
        return null;
    }

    // ---------------------------------------------------------------- pose

    @Override
    @Nullable
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        if (context.getClickedFace().getAxis().isVertical()) return null;
        BlockState s = defaultBlockState().setValue(FACING, context.getClickedFace());
        return s.canSurvive(context.getLevel(), context.getClickedPos()) ? s : null;
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        Direction d = state.getValue(FACING);
        BlockPos mur = pos.relative(d.getOpposite());
        return !level.getBlockState(mur).getCollisionShape(level, mur).isEmpty();
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction cote, BlockState voisin, LevelAccessor level, BlockPos pos, BlockPos autre) {
        return cote == state.getValue(FACING).getOpposite() && !state.canSurvive(level, pos) ? Blocks.AIR.defaultBlockState()
                : super.updateShape(state, cote, voisin, level, pos, autre);
    }

    @Override
    @Nullable
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new SonnetteBlockEntity(pos, state);
    }

    @Override
    @Nullable
    @SuppressWarnings("unchecked")
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide || type != SonnetteBlockEntity.TYPE.get() ? null : (BlockEntityTicker<T>) (BlockEntityTicker<SonnetteBlockEntity>) SonnetteBlockEntity::tick;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.getServer() == null || !(level.getBlockEntity(pos) instanceof SonnetteBlockEntity be)) return;
        be.lier(SonnetteItem.bien(stack));
        Bien b = be.fiche();
        if (b == null) return;
        b.sonnette = Bien.lieu(level, pos);
        ImmobilierNetwork.change(level.getServer());
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState neuf, boolean pousse) {
        if (!state.is(neuf.getBlock()) && level.getBlockEntity(pos) instanceof SonnetteBlockEntity be) {
            Bien b = be.fiche();
            if (b != null && b.sonnette.equals(Bien.lieu(level, pos))) {
                b.sonnette = "";
                ImmobilierNetwork.change(level.getServer());
            }
        }
        super.onRemove(state, level, pos, neuf, pousse);
    }

    // ---------------------------------------------------------------- sonner

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        // Un avis affiché se lit en passant.
        if (level.isClientSide && level.getBlockEntity(pos) instanceof SonnetteBlockEntity be && be.avis() != null) {
            ItemStack avis = new ItemStack(Documents.DOCUMENT.get());
            avis.set(Documents.DOC.get(), be.avis());
            Documents.openDoc.accept(avis);
        }
        if (player instanceof ServerPlayer p && level.getBlockEntity(pos) instanceof SonnetteBlockEntity be) sonner(p, level, pos, be);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (Expulsions.numero(stack) == 0) return super.useItemOn(stack, state, level, pos, player, hand, hit);
        if (player instanceof ServerPlayer p && level.getBlockEntity(pos) instanceof SonnetteBlockEntity be) Expulsions.coller(p, stack, be);
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    static void sonner(ServerPlayer p, Level level, BlockPos pos, SonnetteBlockEntity be) {
        if (!be.repos(REPOS)) return;
        level.playSound(null, pos, SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.BLOCKS, 1.6F, 1.5F);
        level.playSound(null, pos, SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, 0.5F, 1.9F);
        Bien b = be.fiche();
        if (b == null || b.supprime > 0) {
            p.displayClientMessage(Component.literal("Ce logement n'est plus au catalogue."), true);
            return;
        }
        String nom = b.nom.isEmpty() ? "ce logement" : "« " + b.nom + " »";
        MinecraftServer server = p.server;
        ServerPlayer lui = b.habitant == null ? null : server.getPlayerList().getPlayer(b.habitant);
        if (lui != null && lui != p && lui.level() == level && lui.distanceToSqr(pos.getCenter()) < PORTEE * PORTEE) {
            lui.playNotifySound(SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.BLOCKS, 0.7F, 1.5F);
            lui.sendSystemMessage(Component.literal(Carnet.rpName(p) + " sonne à " + nom + ".").withStyle(net.minecraft.ChatFormatting.GOLD));
        }
        if (p.getUUID().equals(b.habitant)) {
            p.displayClientMessage(Component.literal("Maj + clic droit : choisis qui peut entrer chez toi."), true);
            return;
        }
        // Qui habite là ne se dit pas à la porte.
        p.displayClientMessage(Component.literal(b.etat == Immobilier.LIBRE ? "Personne n'habite " + nom + " : il est libre." : "Tu sonnes à " + nom + "."), true);
    }

    // ---------------------------------------------------------------- ramassage

    @Override
    protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof SonnetteBlockEntity be)) return super.getDestroyProgress(state, player, level, pos);
        boolean metier = player instanceof ServerPlayer sp ? ImmobilierNetwork.metier(sp, be.agence()) : ImmobilierNetwork.metiers.dans(be.agence());
        return metier ? super.getDestroyProgress(state, player, level, pos) : 0F;
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        ItemStack stack = new ItemStack(this);
        if (params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof SonnetteBlockEntity be) {
            Bien b = be.fiche();
            if (b != null) SonnetteItem.lier(stack, b);
        }
        return List.of(stack);
    }
}
