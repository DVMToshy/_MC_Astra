package fr.pandoramc.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Bloc-entité des blocs qui s'ouvrent : garde l'animation de la porte côté client,
 * et côté serveur empêche de recliquer pendant qu'elle bouge.
 */
public class DoorBlockEntity extends BlockEntity {
    /** Serveur : pas de nouveau clic avant ce moment (temps du monde). */
    long busyUntil;

    // Client : animation en cours (de animFrom à animTo degrés, à partir de animStart).
    private boolean loaded;
    private long animStart = Long.MIN_VALUE;
    private float animFrom, animTo;

    public DoorBlockEntity(BlockPos pos, BlockState state) {
        super(ContentDoors.DOOR.get(), pos, state);
    }

    boolean busy(Level level) {
        return level.getGameTime() < busyUntil;
    }

    @Override
    public void setLevel(Level level) {
        super.setLevel(level);
        // Côté client, un bloc ouvert qui apparaît pendant la partie (et pas au chargement du monde)
        // vient d'être ouvert : sa porte part de la position fermée.
        if (level.isClientSide && !loaded && getBlockState().getBlock() instanceof ContentDoorBlock block && block.door().open()) {
            animate(block.door().partnerAngle(), block.door().angle(), level.getGameTime());
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        // Chargé avec le monde : la porte est déjà à sa place.
        loaded = true;
        animStart = Long.MIN_VALUE;
    }

    /** Envoyé avec le chunk : sert seulement à savoir que le bloc vient du chargement du monde. */
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("charge", true);
        return tag;
    }

    @Override
    public boolean triggerEvent(int id, int param) {
        if (id == ContentDoorBlock.EVENT_CLOSE) {
            if (level != null && level.isClientSide && getBlockState().getBlock() instanceof ContentDoorBlock block) {
                animate(angle(block, 0f), block.door().partnerAngle(), level.getGameTime());
            }
            return true;
        }
        return super.triggerEvent(id, param);
    }

    private void animate(float from, float to, long start) {
        animFrom = from;
        animTo = to;
        animStart = start;
    }

    /** Angle actuel de la porte (degrés autour de Y), avec un mouvement doux au départ et à l'arrivée. */
    public float angle(ContentDoorBlock block, float partialTick) {
        if (animStart == Long.MIN_VALUE || level == null) return block.door().angle();
        float t = (level.getGameTime() - animStart + partialTick) / ContentDoorBlock.ANIMATION_TICKS;
        if (t <= 0f) return animFrom;
        if (t >= 1f) return animTo;
        float smooth = t * t * (3f - 2f * t);
        return animFrom + (animTo - animFrom) * smooth;
    }
}
