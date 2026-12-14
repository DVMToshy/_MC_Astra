package fr.pandoramc.content;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.serialization.MapCodec;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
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
     */
    public record Door(boolean open, ResourceLocation partner, ResourceLocation model, float angle, float partnerAngle, float[] pivot) {
        static Door fromJson(JsonObject json) {
            JsonArray p = json.getAsJsonArray("pivot");
            return new Door(json.get("open").getAsBoolean(),
                    ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, json.get("partner").getAsString()),
                    ResourceLocation.parse(json.get("model").getAsString()),
                    json.get("angle").getAsFloat(), json.get("partnerAngle").getAsFloat(),
                    new float[] {p.get(0).getAsFloat(), p.get(1).getAsFloat(), p.get(2).getAsFloat()});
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

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof DoorBlockEntity entity) || entity.busy(level)) return InteractionResult.CONSUME;
        if (!(BuiltInRegistries.BLOCK.get(door.partner()) instanceof ContentDoorBlock partner)) return InteractionResult.PASS;

        if (!door.open()) {
            // Fermé -> ouvert tout de suite : c'est le bloc ouvert qui fait pivoter sa porte.
            level.setBlock(pos, partner.defaultBlockState().setValue(FACING, state.getValue(FACING)), Block.UPDATE_ALL);
            if (level.getBlockEntity(pos) instanceof DoorBlockEntity opened) opened.busyUntil = level.getGameTime() + ANIMATION_TICKS;
            level.playSound(null, pos, SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 1f, 0.9f);
        } else {
            // Ouvert -> la porte se referme chez les joueurs, puis le bloc redevient fermé (voir tick).
            entity.busyUntil = Long.MAX_VALUE;
            level.blockEvent(pos, this, EVENT_CLOSE, 0);
            level.scheduleTick(pos, this, ANIMATION_TICKS);
        }
        return InteractionResult.CONSUME;
    }

    /** Fin de la fermeture : le bloc ouvert redevient le bloc fermé. */
    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!door.open() || !(BuiltInRegistries.BLOCK.get(door.partner()) instanceof ContentDoorBlock partner)) return;
        level.setBlock(pos, partner.defaultBlockState().setValue(FACING, state.getValue(FACING)), Block.UPDATE_ALL);
        level.playSound(null, pos, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 1f, 0.9f);
    }

    @Override
    protected boolean triggerEvent(BlockState state, Level level, BlockPos pos, int id, int param) {
        BlockEntity entity = level.getBlockEntity(pos);
        return entity != null && entity.triggerEvent(id, param);
    }
}
