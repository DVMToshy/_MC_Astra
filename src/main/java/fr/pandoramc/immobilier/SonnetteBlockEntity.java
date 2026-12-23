package fr.pandoramc.immobilier;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import fr.pandoramc.document.Documents.Doc;
import fr.pandoramc.immobilier.Immobilier.Bien;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;

/** Le bien d'une sonnette ; son nom et son état suivent le catalogue. */
public class SonnetteBlockEntity extends BlockEntity {
    private static final List<DeferredBlock<? extends Block>> BLOCKS = new ArrayList<>();
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SonnetteBlockEntity>> TYPE = ImmobilierBlockEntity.BLOCK_ENTITIES.register("sonnette",
            () -> BlockEntityType.Builder.of(SonnetteBlockEntity::new, BLOCKS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    private int bien;
    private String nom = "", agence = "";
    /** -1 : le bien n'existe plus. */
    private int etat = -1;
    /** L'avis d'expulsion affiché, ou null. */
    private Doc avis;
    private long sonnee;

    public SonnetteBlockEntity(BlockPos pos, BlockState state) {
        super(TYPE.get(), pos, state);
    }

    public static void add(DeferredBlock<? extends Block> block) {
        BLOCKS.add(block);
    }

    int bien() {
        return bien;
    }

    public String nom() {
        return nom;
    }

    public int etat() {
        return etat;
    }

    public Doc avis() {
        return avis;
    }

    String agence() {
        return agence;
    }

    void lier(int id) {
        bien = id;
        suivre();
    }

    /** Vrai si on peut sonner à nouveau. */
    boolean repos(int ticks) {
        long t = level.getGameTime();
        if (t - sonnee < ticks && t >= sonnee) return false;
        sonnee = t;
        return true;
    }

    /** Côté serveur : la fiche du bien, ou null. */
    Bien fiche() {
        if (level == null || level.getServer() == null || bien == 0) return null;
        ImmobilierData data = ImmobilierData.get(level.getServer());
        String cle = data.cleDuBien(bien);
        return cle == null ? null : data.agences.get(cle).bien(bien);
    }

    static void tick(Level level, BlockPos pos, BlockState state, SonnetteBlockEntity be) {
        if ((level.getGameTime() + pos.asLong()) % 20 == 0) be.suivre();
    }

    /** Recopie le nom et l'état du catalogue s'ils ont changé. */
    void suivre() {
        Bien b = fiche();
        String n = b == null ? "" : b.nom, a = b == null ? agence : ImmobilierData.get(level.getServer()).cleDuBien(bien);
        int e = b == null || b.supprime > 0 ? -1 : b.etat;
        Doc d = b == null || b.supprime > 0 || b.expulsion == null || b.expulsion.fin() == 0 ? null : Expulsions.texte(level.getServer(), a, b);
        if (n.equals(nom) && e == etat && a.equals(agence) && Objects.equals(d, avis)) return;
        avis = d;
        nom = n;
        etat = e;
        agence = a;
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Bien", bien);
        tag.putString("Nom", nom);
        tag.putString("Agence", agence);
        tag.putInt("Etat", etat);
        if (avis != null) Doc.CODEC.encodeStart(NbtOps.INSTANCE, avis).result().ifPresent(t -> tag.put("Avis", t));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        bien = tag.getInt("Bien");
        nom = tag.getString("Nom");
        agence = tag.getString("Agence");
        etat = tag.getInt("Etat");
        avis = tag.contains("Avis") ? Doc.CODEC.parse(NbtOps.INSTANCE, tag.get("Avis")).result().orElse(null) : null;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
