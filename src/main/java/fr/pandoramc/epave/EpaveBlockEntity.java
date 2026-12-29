package fr.pandoramc.epave;

import java.util.Arrays;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.epave.EpaveBlock.Ouvrant;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;

/** Quelles pièces d'une épave sont ouvertes (enregistré, envoyé à tous les joueurs), et l'animation côté client. */
public class EpaveBlockEntity extends BlockEntity {
    /** Pour le modèle : pièces ouvertes, et pièces en mouvement (dessinées à part par EpaveRenderer). */
    public record Pose(int ouvertes, int mobiles) {}

    public static final ModelProperty<Pose> POSE = new ModelProperty<>();
    /** Client : la pièce arrivée reste dessinée à part ce temps-là, le temps que le bloc soit redessiné. */
    private static final int RESTE = 8;

    private int masque;
    /** Début du dernier mouvement de chaque pièce (temps du monde) ; MIN_VALUE : au repos. */
    private final long[] debut = new long[32];
    /** Client : pièces retirées du dessin du bloc. */
    private int mobiles;

    public EpaveBlockEntity(BlockPos pos, BlockState state) {
        super(Epaves.TYPE.get(), pos, state);
        Arrays.fill(debut, Long.MIN_VALUE);
    }

    public int masque() {
        return masque;
    }

    public boolean ouvert(Ouvrant o) {
        return (masque >> o.bit() & 1) != 0;
    }

    /** Serveur : elle est encore en train de bouger. */
    boolean bouge(Ouvrant o) {
        long d = debut[o.bit()];
        return d != Long.MIN_VALUE && level != null && level.getGameTime() - d >= 0 && level.getGameTime() - d < EpaveBlock.DUREE;
    }

    void changer(Ouvrant o, boolean ouvrir) {
        masque = ouvrir ? masque | 1 << o.bit() : masque & ~(1 << o.bit());
        debut[o.bit()] = level.getGameTime();
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    // ---------------------------------------------------------------- client

    /** Ouverture de 0 (fermée) à 1 (ouverte) d'une pièce en mouvement, ou -1 si le bloc la dessine lui-même. */
    public float ouverture(Ouvrant o, float partiel) {
        long d = debut[o.bit()];
        if (d == Long.MIN_VALUE || level == null) return -1;
        float t = Math.clamp((level.getGameTime() - d + partiel) / EpaveBlock.DUREE, 0F, 1F);
        t = t * t * (3 - 2 * t);
        return ouvert(o) ? t : 1 - t;
    }

    void tickClient() {
        for (int i = 0; i < debut.length; i++) {
            if (debut[i] == Long.MIN_VALUE) continue;
            long t = level.getGameTime() - debut[i];
            if (t >= EpaveBlock.DUREE + RESTE || t < 0) debut[i] = Long.MIN_VALUE;
            if ((t >= EpaveBlock.DUREE || t < 0) && (mobiles >> i & 1) != 0) {
                mobiles &= ~(1 << i);
                redessiner();
            }
        }
    }

    private void redessiner() {
        requestModelDataUpdate();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_IMMEDIATE);
    }

    @Override
    public ModelData getModelData() {
        return ModelData.of(POSE, new Pose(masque, mobiles));
    }

    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket pkt, HolderLookup.Provider registries) {
        int avant = masque;
        super.onDataPacket(net, pkt, registries);
        for (int i = 0; i < debut.length; i++) {
            if (((avant ^ masque) >> i & 1) == 0) continue;
            debut[i] = level.getGameTime();
            mobiles |= 1 << i;
        }
        if (avant != masque) redessiner();
    }

    @Override
    public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
        super.handleUpdateTag(tag, registries);
        requestModelDataUpdate();
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }

    // ---------------------------------------------------------------- enregistrement (par nom : l'ordre des pièces peut changer)

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ListTag l = new ListTag();
        if (getBlockState().getBlock() instanceof EpaveBlock b) for (Ouvrant o : b.ouvrants()) if (ouvert(o)) l.add(StringTag.valueOf(o.nom()));
        tag.put("Ouverts", l);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        masque = 0;
        ListTag l = tag.getList("Ouverts", Tag.TAG_STRING);
        if (getBlockState().getBlock() instanceof EpaveBlock b) for (Ouvrant o : b.ouvrants()) if (l.contains(StringTag.valueOf(o.nom()))) masque |= 1 << o.bit();
    }
}
