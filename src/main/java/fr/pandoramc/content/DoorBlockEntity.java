package fr.pandoramc.content;

import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Bloc-entité des blocs qui s'ouvrent : garde l'animation de la porte côté client,
 * et côté serveur empêche de recliquer pendant qu'elle bouge.
 */
public class DoorBlockEntity extends BlockEntity implements ACode {
    /** Serveur : pas de nouveau clic avant ce moment (temps du monde). */
    long busyUntil;
    /** Serveur : après un mauvais code, pas de nouvel essai avant ce moment (contre les essais en rafale). */
    long lockedUntil;

    // Serveur, enregistrés avec le monde (jamais envoyés aux joueurs) : propriétaire et code du pavé numérique.
    private UUID owner;
    private String code = "";
    /** Coffre énigme : la photo (ou le post-it...) qui donne le code, un 2e indice si le code est coupé en deux, et quand son loot réapparaît (temps du monde, 0 : rien n'a été pris). */
    BlockPos cadre, cadre2;
    long renouveler;
    /** Serveur : coffre énigme déjà vidé, la porte va se refermer toute seule. */
    boolean refermer;

    /** Les 9 cases du coffre (enregistrées avec le monde, gardées quand le bloc passe d'ouvert à fermé). */
    private final Contents items = new Contents();
    /** Serveur : joueurs qui regardent le contenu en ce moment. Le dernier qui ferme referme la porte. */
    private int viewers;
    /** Serveur : la porte est en train de se refermer. */
    boolean closing;
    /** Serveur : joueur qui vient de taper le code ; le contenu s'ouvre pour lui quand la porte a fini de pivoter. */
    UUID pendingViewer;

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

    String code() {
        return code;
    }

    /** Coffre énigme : le code écrit sur cet indice, ou coupé sur ces deux-là (code vide : plus relié). */
    void relier(String code, BlockPos cadre, BlockPos cadre2) {
        this.code = code;
        this.cadre = cadre;
        this.cadre2 = cadre2;
        setChanged();
    }

    boolean checkCode(String typed) {
        return hasCode() && code.equals(typed);
    }

    /**
     * Qui peut choisir le code quand le coffre n'en a pas : le propriétaire (celui qui l'a posé) et les admins ;
     * sans propriétaire, le premier venu. Une fois choisi, seul le staff peut le changer (menu F6, {@link SafeAdmin}).
     */
    boolean canManage(Player player) {
        return owner == null || owner.equals(player.getUUID()) || fr.pandoramc.staff.Staff.isOp(player);
    }

    public Container items() {
        return items;
    }

    @Override
    public UUID owner() {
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
    @Override
    public void setCodeByStaff(String code) {
        this.code = code;
        setChanged();
        track();
    }

    /** Menu staff : plus de code, le propriétaire en choisira un nouveau à son prochain clic. */
    @Override
    public void clearCode() {
        code = "";
        setChanged();
        track();
    }

    /** Reprend le propriétaire et le code de l'autre version du bloc (ouvert ↔ fermé). */
    void copyLock(DoorBlockEntity from) {
        owner = from.owner;
        code = from.code;
        cadre = from.cadre;
        cadre2 = from.cadre2;
        renouveler = from.renouveler;
        for (int i = 0; i < items.getContainerSize(); i++) items.setItem(i, from.items.getItem(i));
        setChanged();
        track();
    }

    /** Tient à jour la liste des coffres-forts du menu staff. */
    private void track() {
        if (level instanceof ServerLevel server && getBlockState().getBlock() instanceof ContentDoorBlock block && block.door().code() && !block.door().enigme()) {
            Safes.update(server, worldPosition, owner, hasCode(), false);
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
        if (cadre != null) tag.putLong("Cadre", cadre.asLong());
        if (cadre2 != null) tag.putLong("Cadre2", cadre2.asLong());
        if (renouveler > 0) tag.putLong("Renouveler", renouveler);
        ContainerHelper.saveAllItems(tag, items.getItems(), registries);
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
        cadre = tag.contains("Cadre") ? BlockPos.of(tag.getLong("Cadre")) : null;
        cadre2 = tag.contains("Cadre2") ? BlockPos.of(tag.getLong("Cadre2")) : null;
        renouveler = tag.getLong("Renouveler");
        NonNullList<ItemStack> list = NonNullList.withSize(items.getContainerSize(), ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, list, registries);
        for (int i = 0; i < list.size(); i++) items.getItems().set(i, list.get(i));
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

    /** Le contenu du coffre : prévient le bloc à chaque changement, et compte les joueurs qui le regardent. */
    private class Contents extends SimpleContainer {
        Contents() {
            super(9);
        }

        @Override
        public void setChanged() {
            super.setChanged();
            DoorBlockEntity.this.setChanged();
        }

        @Override
        public boolean stillValid(Player player) {
            return Container.stillValidBlockEntity(DoorBlockEntity.this, player);
        }

        @Override
        public void startOpen(Player player) {
            if (!player.isSpectator()) viewers++;
        }

        @Override
        public void stopOpen(Player player) {
            if (player.isSpectator()) return;
            viewers = Math.max(0, viewers - 1);
            if (viewers == 0 && level instanceof ServerLevel server
                    && getBlockState().getBlock() instanceof ContentDoorBlock block && block.door().open()) {
                block.closeDoor(server, worldPosition, DoorBlockEntity.this);
            }
        }
    }

    int viewers() {
        return viewers;
    }
}
