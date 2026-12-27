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
import net.minecraft.world.item.ItemStack;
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

    /** Code d'un coffre énigme écrit au feutre sur la photo (voir {@link fr.pandoramc.content.Enigmes}). */
    public static final ModelProperty<String> CODE = new ModelProperty<>();

    @Nullable
    private Tirage tirage;
    private String code = "";
    /** Serveur seulement : le coffre énigme que ce code ouvre. */
    @Nullable
    private BlockPos coffre;
    private boolean attente;
    private ItemStack instantanee = ItemStack.EMPTY;

    public CadreBlockEntity(BlockPos pos, BlockState state) {
        super(Cadres.TYPE.get(), pos, state);
    }

    /** Ce qui est affiché (le cadre d'origine si rien n'a été tiré). */
    public Tirage tirage() {
        return tirage != null && tirage.existe() ? tirage : Cadres.defaut(getBlockState());
    }

    /** Serveur : choisit la photo, le cadre et la taille, une seule fois. */
    void tirer(RandomSource hasard) {
        if (tirage != null || level == null || level.isClientSide) return;
        tirage = Cadres.tirer(hasard, getBlockState().getBlock() instanceof CadreBlock c ? c.indice() : null);
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    /** La photo instantanée mise dans un cadre vide, ou rien. */
    public ItemStack instantanee() {
        return instantanee;
    }

    /** Serveur : met cette photo dans le cadre (vide : l'enlève). */
    void mettre(ItemStack photo) {
        instantanee = photo;
        envoyer();
    }

    /** Serveur : cadre vide, forme ou taille suivante. */
    void changer(boolean taille) {
        tirage = Cadres.suivant(tirage(), taille);
        envoyer();
    }

    private void envoyer() {
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Nullable
    public BlockPos coffre() {
        return coffre;
    }

    public String code() {
        return code;
    }

    /** Serveur : écrit le code de ce coffre sur la photo (vide et null : l'efface). */
    public void ecrire(String code, @Nullable BlockPos coffre) {
        this.code = code;
        this.coffre = coffre;
        envoyer();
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
        if (!code.isEmpty()) tag.putString("Code", code);
        if (coffre != null) tag.putLong("Coffre", coffre.asLong());
        if (!instantanee.isEmpty()) tag.put("Instantanee", instantanee.save(registries));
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
        code = tag.getString("Code");
        coffre = tag.contains("Coffre") ? BlockPos.of(tag.getLong("Coffre")) : null;
        instantanee = tag.contains("Instantanee") ? ItemStack.parseOptional(registries, tag.getCompound("Instantanee")) : ItemStack.EMPTY;
        attente = false;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = saveCustomOnly(registries);
        tag.remove("Coffre");   // l'endroit du coffre reste sur le serveur
        return tag;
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
        return attente ? ModelData.builder().with(ATTENTE, true).build() : ModelData.builder().with(TIRAGE, tirage()).with(CODE, code).build();
    }
}
