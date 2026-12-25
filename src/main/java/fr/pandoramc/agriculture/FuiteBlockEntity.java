package fr.pandoramc.agriculture;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** La flaque sous un tuyau qui fuit : elle grossit tant que ça goutte, puis sèche une fois les boulons resserrés. */
public class FuiteBlockEntity extends BlockEntity {
    /** Une flaque entière sèche en tant de ticks. */
    private static final int SECHER = 400;

    private long debut = Long.MIN_VALUE, fin = -1;
    /** La vis : 0 desserrée, 100 serrée à fond. */
    private int serre;
    /** Côté client : la vis telle qu'on la voit, qui suit {@link #serre} en douceur, 0 à 1. */
    public float vue = -1;

    public FuiteBlockEntity(BlockPos pos, BlockState state) {
        super(Agriculture.FUITE.get(), pos, state);
    }

    /** Taille de la flaque, 0 à 1. */
    public float taille(float partiel) {
        if (level == null || debut == Long.MIN_VALUE) return 0;
        long now = level.getGameTime();
        float t = grossi((fin < 0 ? now : fin) - debut + (fin < 0 ? partiel : 0));
        return fin < 0 ? t : Math.max(0, t - (now - fin + partiel) / SECHER);
    }

    private static float grossi(float ticks) {
        float duree = AgriReglages.v("arrosage", TuyauBlock.FICHE, "flaque") * 1200F;
        return (float) Math.sqrt(Math.clamp(ticks / duree, 0, 1));
    }

    public int serre() {
        return serre;
    }

    void serrer(int n) {
        serre = n;
        change();
    }

    /** La fuite commence ; si l'ancienne flaque n'a pas fini de sécher, elle repart de là. */
    void couler() {
        float t = taille(0), duree = AgriReglages.v("arrosage", TuyauBlock.FICHE, "flaque") * 1200F;
        debut = level.getGameTime() - Math.round(t * t * duree);
        fin = -1;
        serre = 0;
        change();
    }

    void secher() {
        fin = level.getGameTime();
        serre = 100;
        change();
    }

    private void change() {
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    static void serverTick(Level level, BlockPos pos, BlockState state, FuiteBlockEntity be) {
        if (be.fin >= 0 && level.getGameTime() - be.fin > SECHER) level.removeBlockEntity(pos);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putLong("Debut", debut);
        tag.putLong("Fin", fin);
        tag.putInt("Serre", serre);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        debut = tag.getLong("Debut");
        fin = tag.getLong("Fin");
        serre = tag.getInt("Serre");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
