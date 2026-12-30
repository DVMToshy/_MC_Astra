package fr.pandoramc.content;

import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** Propriétaire, code et porte d'un digicode (au mur, ou intégré à une porte blindée : {@link PorteBlindeeEntity}). Tout reste sur le serveur : rien n'est envoyé aux joueurs. */
public class DigicodeBlockEntity extends BlockEntity implements ACode {
    private UUID owner;
    private String code = "";
    /** Bas de la porte reliée, ou null. */
    @Nullable
    private BlockPos porte;
    /** Quand refermer la porte (temps du monde). */
    long fermeture;
    /** Après un mauvais code, pas de nouvel essai avant ce moment. */
    long lockedUntil;

    public DigicodeBlockEntity(BlockPos pos, BlockState state) {
        this(Digicodes.DIGICODE.get(), pos, state);
    }

    protected DigicodeBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    /** {@link DigicodeBlock#ATTENTE}, OUVERT ou REFUS. */
    int etat() {
        return getBlockState().getValue(DigicodeBlock.ETAT);
    }

    /** Change l'écran et les voyants, visibles par tous. */
    void setEtat(ServerLevel level, int etat) {
        BlockState s = level.getBlockState(worldPosition);
        if (s.getBlock() instanceof DigicodeBlock && s.getValue(DigicodeBlock.ETAT) != etat) level.setBlock(worldPosition, s.setValue(DigicodeBlock.ETAT, etat), Block.UPDATE_ALL);
    }

    @Override
    public UUID owner() {
        return owner;
    }

    String code() {
        return code;
    }

    boolean hasCode() {
        return !code.isEmpty();
    }

    @Nullable
    BlockPos porte() {
        return porte;
    }

    /** Qui choisit le premier code et la porte : celui qui l'a posé, et les admins. */
    boolean canManage(Player player) {
        return owner == null || owner.equals(player.getUUID()) || fr.pandoramc.staff.Staff.isOp(player);
    }

    void setOwner(UUID owner) {
        this.owner = owner;
        change();
    }

    void setPorte(@Nullable BlockPos porte) {
        this.porte = porte;
        change();
    }

    /** Le code de ce digicode seulement ; pour toute la porte : {@link Digicodes#code}. */
    void setCode(String code) {
        this.code = code;
        change();
    }

    @Override
    public void setCodeByStaff(String code) {
        if (level instanceof ServerLevel server) Digicodes.code(server, this, code);
    }

    @Override
    public void clearCode() {
        setCodeByStaff("");
    }

    private void change() {
        setChanged();
        track();
    }

    /** Liste du menu staff F6 › Coffres-forts et digicodes. */
    private void track() {
        if (level instanceof ServerLevel server) Safes.update(server, worldPosition, owner, hasCode(), true);
    }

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
        if (porte != null) tag.putLong("Porte", porte.asLong());
        if (fermeture > 0) tag.putLong("Fermeture", fermeture);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        owner = tag.hasUUID("Proprietaire") ? tag.getUUID("Proprietaire") : null;
        code = tag.getString("Code");
        porte = tag.contains("Porte") ? BlockPos.of(tag.getLong("Porte")) : null;
        fermeture = tag.getLong("Fermeture");
    }
}
