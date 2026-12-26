package fr.pandoramc.blason;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** Un drapeau posé : la faction de celui qui l'a posé (vide : drapeau vierge). */
public class DrapeauBlockEntity extends BlockEntity {
    private String faction = "";

    public DrapeauBlockEntity(BlockPos pos, BlockState state) {
        super(Drapeaux.TYPE.get(), pos, state);
    }

    public String faction() {
        return faction;
    }

    /** Ce que ce client sait de la faction, ou null (vierge, ou faction dissoute). */
    @Nullable
    public Drapeaux.Fiche fiche() {
        return Drapeaux.recues.get(faction);
    }

    void mettre(String faction) {
        this.faction = faction;
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("Faction", faction);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        faction = tag.getString("Faction");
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
