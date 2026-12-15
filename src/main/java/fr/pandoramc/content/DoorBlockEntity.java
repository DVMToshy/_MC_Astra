package fr.pandoramc.content;

import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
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
    /** Serveur : après un mauvais code, pas de nouvel essai avant ce moment (contre les essais en rafale). */
    long lockedUntil;

    // Serveur, enregistrés avec le monde (jamais envoyés aux joueurs) : propriétaire et code du pavé numérique.
    private UUID owner;
    private String code = "";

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

    boolean hasCode() {
        return !code.isEmpty();
    }

    boolean checkCode(String typed) {
        return hasCode() && code.equals(typed);
    }

    /**
     * Qui peut choisir le code quand le coffre n'en a pas : le propriétaire (celui qui l'a posé) et les admins ;
     * sans propriétaire, le premier venu. Une fois choisi, seul le staff peut le changer (menu F6, {@link SafeAdmin}).
     */
    boolean canManage(Player player) {
        return owner == null || owner.equals(player.getUUID()) || player.hasPermissions(2);
    }

    UUID owner() {
        return owner;
    }

    void setOwner(UUID owner) {
        this.owner = owner;
        setChanged();
        track();
    }

    void setCode(String code, Player by) {
        this.code = code;
        if (owner == null) owner = by.getUUID();
        setChanged();
        track();
    }

    /** Menu staff : nouveau code (le propriétaire ne change pas). */
    void setCodeByStaff(String code) {
        this.code = code;
        setChanged();
        track();
    }

    /** Menu staff : plus de code, le propriétaire en choisira un nouveau à son prochain clic. */
    void clearCode() {
        code = "";
        setChanged();
        track();
    }

    /** Reprend le propriétaire et le code de l'autre version du bloc (ouvert ↔ fermé). */
    void copyLock(DoorBlockEntity from) {
        owner = from.owner;
        code = from.code;
        setChanged();
        track();
    }

    /** Tient à jour la liste des coffres-forts du menu staff. */
    private void track() {
        if (level instanceof ServerLevel server && getBlockState().getBlock() instanceof ContentDoorBlock block && block.door().code()) {
            Safes.update(server, worldPosition, owner, hasCode());
        }
    }

    /** Coffre posé, ou chargé avec sa zone (les anciens coffres entrent ainsi dans la liste). */
    @Override
    public void onLoad() {
        super.onLoad();
        track();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (owner != null) tag.putUUID("Proprietaire", owner);
        if (!code.isEmpty()) tag.putString("Code", code);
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
        owner = tag.hasUUID("Proprietaire") ? tag.getUUID("Proprietaire") : null;
        code = tag.getString("Code");
        // Chargé avec le monde : la porte est déjà à sa place.
        loaded = true;
        animStart = Long.MIN_VALUE;
    }

    /** Envoyé avec le chunk : sert seulement à savoir que le bloc vient du chargement du monde (pas le code !). */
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
