package fr.pandoramc.catalogue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Contenu d'un catalogue posé. Les joueurs autour ne reçoivent que son propriétaire et les quatre premiers articles (dessinés
 * sur ses pages) ; tout le reste est envoyé à celui qui l'ouvre.
 */
public class CatalogueBlockEntity extends BlockEntity {
    /** Articles dessinés sur la double page du bloc. */
    public static final int VITRINE = 4;
    private CompoundTag data = new CompoundTag();
    /** Change à chaque modification : ceux qui le lisent redemandent le contenu. */
    private int version;
    // Côté client seulement.
    private List<ItemStack> showcase = List.of();
    private UUID owner;

    public CatalogueBlockEntity(BlockPos pos, BlockState state) {
        super(Catalogues.CATALOGUE.get(), pos, state);
    }

    public CompoundTag data() {
        return data;
    }

    public int version() {
        return version;
    }

    public List<ItemStack> showcase() {
        return showcase;
    }

    public void setData(CompoundTag data) {
        this.data = data;
        version++;
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    public boolean isOwner(Player player) {
        UUID id = level != null && level.isClientSide ? owner : Catalogues.owner(data).orElse(null);
        return id == null || id.equals(player.getUUID());
    }

    public ItemStack toItem() {
        ItemStack stack = new ItemStack(getBlockState().getBlock());
        Catalogues.setData(stack, data.copy());
        return stack;
    }

    @Override
    protected void applyImplicitComponents(DataComponentInput input) {
        super.applyImplicitComponents(input);
        CustomData d = input.get(Catalogues.CONTENU.get());
        if (d != null) data = d.copyTag();
    }

    @Override
    protected void collectImplicitComponents(DataComponentMap.Builder components) {
        super.collectImplicitComponents(components);
        if (!data.isEmpty()) components.set(Catalogues.CONTENU.get(), CustomData.of(data));
    }

    @Override
    @SuppressWarnings("deprecation")
    public void removeComponentsFromTag(CompoundTag tag) {
        super.removeComponentsFromTag(tag);
        tag.remove("Catalogue");
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("Catalogue", data);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("Catalogue", Tag.TAG_COMPOUND)) data = tag.getCompound("Catalogue");
        if (!tag.contains("Vitrine", Tag.TAG_LIST)) return;
        version = tag.getInt("Version");
        owner = tag.hasUUID("Proprio") ? tag.getUUID("Proprio") : null;
        List<ItemStack> items = new ArrayList<>();
        ListTag list = tag.getList("Vitrine", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) items.add(ItemStack.parseOptional(registries, list.getCompound(i)));
        showcase = items;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Version", version);
        Catalogues.owner(data).ifPresent(id -> tag.putUUID("Proprio", id));
        ListTag items = new ListTag(), articles = Catalogues.articles(data);
        for (int i = 0; i < articles.size() && i < VITRINE; i++) items.add(articles.getCompound(i).getCompound("Item").copy());
        tag.put("Vitrine", items);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
