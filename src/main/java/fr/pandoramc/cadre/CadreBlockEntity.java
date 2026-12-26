package fr.pandoramc.cadre;

import fr.pandoramc.cadre.Cadres.Tirage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import org.jetbrains.annotations.Nullable;

/** Ce que montre un cadre posé : tiré par le serveur à la pose, puis gardé avec le monde et envoyé à tous les joueurs. */
public class CadreBlockEntity extends BlockEntity {
    public static final ModelProperty<Tirage> TIRAGE = new ModelProperty<>();
    /** Présent tant que le serveur n'a pas encore dit ce que montre un cadre qu'on vient de poser : on ne dessine rien. */
    public static final ModelProperty<Boolean> ATTENTE = new ModelProperty<>();

    @Nullable
    private Tirage tirage;
    private boolean attente;

    public CadreBlockEntity(BlockPos pos, BlockState state) {
        super(Cadres.TYPE.get(), pos, state);
    }

    /** Ce qui est affiché (le cadre d'origine si rien n'a été tiré). */
    public Tirage tirage() {
        return tirage != null && tirage.existe() ? tirage : Cadres.DEFAUT;
    }

    /** Serveur : choisit la photo, le cadre et la taille, une seule fois. */
    void tirer(RandomSource hasard) {
        if (tirage != null || level == null || level.isClientSide) return;
        tirage = Cadres.tirer(hasard);
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    /** Client : le joueur vient de poser le cadre, la réponse du serveur arrive. */
    void attendre() {
        if (tirage != null) return;
        attente = true;
        requestModelDataUpdate();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (tirage == null) return;
        tag.putString("Photo", tirage.photo());
        tag.putString("Cadre", tirage.style());
        tag.putFloat("Taille", tirage.taille());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        String photo = tag.getString("Photo");
        tirage = photo.indexOf('/') < 0 ? null : new Tirage(photo, tag.getString("Cadre"), Mth.clamp(tag.getFloat("Taille"), 0.25F, 1));
        attente = false;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket pkt, HolderLookup.Provider registries) {
        // Pas de super : il ignore un message vide, et le cadre resterait invisible.
        loadWithComponents(pkt.getTag(), registries);
        requestModelDataUpdate();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_IMMEDIATE | Block.UPDATE_CLIENTS);
    }

    @Override
    public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
        super.handleUpdateTag(tag, registries);
        requestModelDataUpdate();
    }

    @Override
    public ModelData getModelData() {
        return attente ? ModelData.builder().with(ATTENTE, true).build() : ModelData.builder().with(TIRAGE, tirage()).build();
    }
}
