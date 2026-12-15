package fr.pandoramc.content;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.serialization.MapCodec;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Un bloc de contenu qui s'ouvre au clic droit (coffre-fort...). Il existe en deux blocs, fermé et ouvert :
 *  - fermé -> clic droit : il devient tout de suite le bloc ouvert, dont la porte pivote de l'angle fermé à l'angle ouvert ;
 *  - ouvert -> clic droit : la porte pivote jusqu'à l'angle fermé, puis il redevient le bloc fermé.
 * La porte (groupe « porte » du modèle) est dessinée par {@link fr.pandoramc.content.client.DoorRenderer}.
 */
public class ContentDoorBlock extends ContentBlock implements EntityBlock {
    /** Durée du mouvement de la porte, en ticks (20 ticks = 1 seconde). */
    public static final int ANIMATION_TICKS = 12;
    /** Événement de bloc envoyé aux joueurs proches : la porte se referme. */
    static final int EVENT_CLOSE = 1;

    /**
     * @param open         true pour la version ouverte
     * @param partner      l'autre version (ouverte ou fermée)
     * @param model        modèle de la porte seule
     * @param angle        angle de la porte (autour de Y) dans ce bloc, en degrés
     * @param partnerAngle angle de la porte dans l'autre version
     * @param pivot        charnière, en pixels (modèle tourné vers le nord)
     * @param code         true : un pavé numérique demande un code pour l'ouvrir
     */
    public record Door(boolean open, ResourceLocation partner, ResourceLocation model, float angle, float partnerAngle,
                       float[] pivot, boolean code) {
        static Door fromJson(JsonObject json) {
            JsonArray p = json.getAsJsonArray("pivot");
            return new Door(json.get("open").getAsBoolean(),
                    ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, json.get("partner").getAsString()),
                    ResourceLocation.parse(json.get("model").getAsString()),
                    json.get("angle").getAsFloat(), json.get("partnerAngle").getAsFloat(),
                    new float[] {p.get(0).getAsFloat(), p.get(1).getAsFloat(), p.get(2).getAsFloat()},
                    json.has("code") && json.get("code").getAsBoolean());
        }
    }

    private final Door door;
    private final MapCodec<ContentDoorBlock> codec;

    public ContentDoorBlock(Properties properties, double[] shape, Door door) {
        super(properties, shape);
        this.door = door;
        this.codec = simpleCodec(p -> new ContentDoorBlock(p, shape, door));
    }

    public Door door() {
        return door;
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new DoorBlockEntity(pos, state);
    }

    /** Celui qui pose le bloc en est le propriétaire : c'est lui qui choisit le code. */
    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && placer instanceof Player player && level.getBlockEntity(pos) instanceof DoorBlockEntity entity) {
            entity.setOwner(player.getUUID());
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof DoorBlockEntity entity) || entity.busy(level)) return InteractionResult.CONSUME;
        if (!(BuiltInRegistries.BLOCK.get(door.partner()) instanceof ContentDoorBlock)) return InteractionResult.PASS;

        if (!door.open()) {
            if (door.code() && player instanceof ServerPlayer serverPlayer) {
                // Pavé numérique : taper le code, ou le choisir si le propriétaire n'en a pas encore mis.
                if (entity.hasCode()) {
                    Keypad.open(serverPlayer, pos, false);
                    return InteractionResult.CONSUME;
                }
                if (entity.canManage(player)) {
                    Keypad.open(serverPlayer, pos, true);
                    return InteractionResult.CONSUME;
                }
            }
            openDoor(level, pos, state);
        } else {
            // Ouvert -> la porte se referme chez les joueurs, puis le bloc redevient fermé (voir tick).
            entity.busyUntil = Long.MAX_VALUE;
            level.blockEvent(pos, this, EVENT_CLOSE, 0);
            level.scheduleTick(pos, this, ANIMATION_TICKS);
        }
        return InteractionResult.CONSUME;
    }

    /** Fermé -> ouvert tout de suite : c'est le bloc ouvert qui fait pivoter sa porte. */
    void openDoor(Level level, BlockPos pos, BlockState state) {
        if (door.open() || !swap(level, pos, state)) return;
        if (level.getBlockEntity(pos) instanceof DoorBlockEntity opened) opened.busyUntil = level.getGameTime() + ANIMATION_TICKS;
        level.playSound(null, pos, SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 1f, 0.9f);
    }

    /** Fin de la fermeture : le bloc ouvert redevient le bloc fermé. */
    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!door.open() || !swap(level, pos, state)) return;
        level.playSound(null, pos, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 1f, 0.9f);
    }

    /** Remplace ce bloc par l'autre version (même orientation), en gardant le propriétaire et le code. */
    private boolean swap(Level level, BlockPos pos, BlockState state) {
        if (!(BuiltInRegistries.BLOCK.get(door.partner()) instanceof ContentDoorBlock partner)) return false;
        DoorBlockEntity old = level.getBlockEntity(pos) instanceof DoorBlockEntity e ? e : null;
        level.setBlock(pos, partner.defaultBlockState().setValue(FACING, state.getValue(FACING)), Block.UPDATE_ALL);
        if (old != null && level.getBlockEntity(pos) instanceof DoorBlockEntity now) now.copyLock(old);
        return true;
    }

    /** Coffre cassé (et pas remplacé par son autre version) : il sort de la liste du menu staff. */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (level instanceof ServerLevel server && !(newState.getBlock() instanceof ContentDoorBlock)) Safes.remove(server, pos);
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    protected boolean triggerEvent(BlockState state, Level level, BlockPos pos, int id, int param) {
        BlockEntity entity = level.getBlockEntity(pos);
        return entity != null && entity.triggerEvent(id, param);
    }
}
