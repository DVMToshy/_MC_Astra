package fr.pandoramc.tente;

import java.util.List;

import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Les meubles installés dans une tente, un par emplacement. */
public class TenteBlockEntity extends BlockEntity {
    private final NonNullList<ItemStack> objets;

    public TenteBlockEntity(BlockPos pos, BlockState state) {
        super(Tentes.TENTE.get(), pos, state);
        objets = NonNullList.withSize(emplacements().size(), ItemStack.EMPTY);
    }

    public List<Tentes.Emplacement> emplacements() {
        return getBlockState().getBlock() instanceof TenteBlock tente ? tente.emplacements() : List.of();
    }

    public ItemStack objet(int i) {
        return objets.get(i);
    }

    NonNullList<ItemStack> objets() {
        return objets;
    }

    void poser(int i, ItemStack stack) {
        objets.set(i, stack);
        setChanged();
        if (level == null) return;
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        eclairer();
    }

    /** La tente éclaire comme sa lampe la plus forte. À faire des deux côtés : le client calcule aussi sa lumière. */
    private void eclairer() {
        int lumiere = 0;
        for (ItemStack s : objets) if (s.getItem() instanceof BlockItem item) lumiere = Math.max(lumiere, item.getBlock().defaultBlockState().getLightEmission());
        var lumieres = level.getAuxLightManager(worldPosition);
        if (lumieres != null) lumieres.setLightAt(worldPosition, lumiere);
    }

    /** Nouvelle tente posée là où il y en avait une autre : le client oublie l'ancienne lumière. */
    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && level.isClientSide) eclairer();
    }

    // ---- Géométrie ----

    /** Milieu du dessous d'un meuble dans son propre modèle (pixels) et taille à laquelle il tient dans l'emplacement. */
    public record Cadre(double x, double z, float taille) {}

    public static Cadre cadre(Tentes.Emplacement e, ItemStack stack) {
        // Lits et sacs de couchage : deux cases de long, vers le sud de leur modèle.
        if (e.lit() || !(stack.getItem() instanceof BlockItem item)) return new Cadre(8, 16, 1);
        VoxelShape forme = item.getBlock().defaultBlockState().getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        if (forme.isEmpty()) return new Cadre(8, 8, 1);
        AABB b = forme.bounds();
        double k = Math.min(1, Math.min(e.boite()[0] / 16 / b.getXsize(), Math.min(e.boite()[1] / 16 / b.maxY, e.boite()[2] / 16 / b.getZsize())));
        return new Cadre((b.minX + b.maxX) * 8, (b.minZ + b.maxZ) * 8, (float) k);
    }

    /** Rotation de la tente en degrés, comme son modèle (nord = 0, est = 90...). */
    public float tour() {
        return Mth.wrapDegrees(getBlockState().getValue(HorizontalDirectionalBlock.FACING).toYRot() - 180F);
    }

    /** Point de la tente (pixels, tournée vers le nord) → position dans le monde. */
    public Vec3 monde(double x, double y, double z) {
        Vec3 p = tourner(x - 8, z - 8, tour());
        return new Vec3(worldPosition.getX() + 0.5 + p.x / 16, worldPosition.getY() + y / 16, worldPosition.getZ() + 0.5 + p.z / 16);
    }

    private static Vec3 tourner(double x, double z, float degres) {
        double a = Math.toRadians(degres), c = Math.cos(a), s = Math.sin(a);
        return new Vec3(x * c - z * s, 0, x * s + z * c);
    }

    /** Où s'installer dans le monde, sur le meuble de cet emplacement. */
    Vec3 point(int i, ContentBlock.Seat place) {
        Tentes.Emplacement e = emplacements().get(i);
        Cadre c = cadre(e, objet(i));
        Vec3 p = tourner((place.x() - c.x()) * c.taille(), (place.z() - c.z()) * c.taille(), e.tour());
        return monde(e.x() + p.x, e.y() + place.y() * c.taille(), e.z() + p.z);
    }

    /** Direction (yaw) de l'avant du meuble. */
    float avant(int i) {
        return Mth.wrapDegrees(180F + tour() + emplacements().get(i).tour());
    }

    /** Place occupée par l'emplacement, dans le monde. */
    public AABB zone(int i) {
        Tentes.Emplacement e = emplacements().get(i);
        double w = e.boite()[0] / 2, l = e.boite()[2] / 2;
        return new AABB(monde(e.x() - w, e.y(), e.z() - l), monde(e.x() + w, e.y() + e.boite()[1], e.z() + l));
    }

    // ---- Sauvegarde et envoi aux joueurs ----

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, objets, registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        objets.clear();
        ContainerHelper.loadAllItems(tag, objets, registries);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }

    @Override
    public void onDataPacket(Connection connection, ClientboundBlockEntityDataPacket packet, HolderLookup.Provider registries) {
        super.onDataPacket(connection, packet, registries);
        eclairer();
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
