package fr.pandoramc.tente;

import java.util.Arrays;
import java.util.List;

import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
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

/** Les meubles installés dans une tente ou un abri, un par emplacement, et le contenu de ceux qui servent de rangement. */
public class TenteBlockEntity extends BlockEntity {
    private final NonNullList<ItemStack> objets;
    /** Serveur : contenu des rangements installés, par emplacement (null = jamais ouvert). */
    private final Rangement[] rangements;
    /** Client : emplacements dont le rangement n'est pas vide (un bit par emplacement). */
    private int pleins;

    public TenteBlockEntity(BlockPos pos, BlockState state) {
        super(Tentes.TENTE.get(), pos, state);
        objets = NonNullList.withSize(emplacements().size(), ItemStack.EMPTY);
        rangements = new Rangement[objets.size()];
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

    /** Le rangement installé dans cet emplacement contient quelque chose. */
    public boolean plein(int i) {
        if (level != null && level.isClientSide) return (pleins & 1 << i) != 0;
        return rangements[i] != null && !rangements[i].isEmpty();
    }

    /** Contenu du rangement de cet emplacement. */
    Rangement rangement(int i) {
        if (rangements[i] == null) rangements[i] = new Rangement(i, Tentes.cases(objets.get(i)));
        return rangements[i];
    }

    /** Tente cassée : tout ce que contiennent ses rangements tombe par terre. */
    void viderRangements() {
        for (Rangement r : rangements) if (r != null) Containers.dropContents(level, worldPosition, r);
    }

    /** Les cases d'une caisse installée. L'écran se ferme si on s'éloigne ou si la caisse n'est plus là. */
    final class Rangement extends SimpleContainer {
        private final int emplacement;
        private boolean plein;

        Rangement(int emplacement, int cases) {
            super(cases);
            this.emplacement = emplacement;
        }

        @Override
        public void setChanged() {
            super.setChanged();
            TenteBlockEntity.this.setChanged();
            if (plein == isEmpty()) {
                plein = !plein;
                if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
            }
        }

        @Override
        public boolean stillValid(Player player) {
            return rangements[emplacement] == this && Container.stillValidBlockEntity(TenteBlockEntity.this, player, 4F);
        }
    }

    void poser(int i, ItemStack stack) {
        objets.set(i, stack);
        rangements[i] = null;   // toujours vide ici, voir Tentes.amenager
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

    /** Milieu (z, en pixels) du modèle d'un meuble : les lits et sacs de couchage font deux cases de long, vers le sud. */
    public static double milieu(Tentes.Emplacement e) {
        return e.lit() ? 16 : 8;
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

    /** Point du modèle d'un meuble installé (pixels) → position dans le monde. */
    private Vec3 surMeuble(int i, double x, double y, double z) {
        Tentes.Emplacement e = emplacements().get(i);
        double[] pose = e.pose(objet(i));
        Vec3 p = tourner(x - 8, z - milieu(e), (float) pose[2]);
        return monde(pose[0] + p.x, e.y() + y, pose[1] + p.z);
    }

    /** Où s'installer dans le monde, sur le meuble de cet emplacement. */
    Vec3 point(int i, ContentBlock.Seat place) {
        return surMeuble(i, place.x(), place.y(), place.z());
    }

    /** Direction (yaw) de l'avant du meuble. */
    float avant(int i) {
        return Mth.wrapDegrees(180F + tour() + (float) emplacements().get(i).pose(objet(i))[2]);
    }

    /** Place occupée par le meuble de l'emplacement (ou par l'emplacement s'il est vide), dans le monde. */
    public AABB zone(int i) {
        Tentes.Emplacement e = emplacements().get(i);
        if (!e.lit() && objet(i).getItem() instanceof BlockItem item) {
            VoxelShape forme = item.getBlock().defaultBlockState().getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
            if (!forme.isEmpty()) {
                AABB b = forme.bounds();
                return new AABB(surMeuble(i, b.minX * 16, b.minY * 16, b.minZ * 16), surMeuble(i, b.maxX * 16, b.maxY * 16, b.maxZ * 16));
            }
        }
        double w = e.boite()[0] / 2, l = e.boite()[2] / 2;
        return new AABB(monde(e.x() - w, e.y(), e.z() - l), monde(e.x() + w, e.y() + e.boite()[1], e.z() + l));
    }

    /** L'intérieur : tous les emplacements réunis, un peu élargis. */
    public AABB interieur() {
        AABB zone = null;
        for (Tentes.Emplacement e : emplacements()) {
            double w = e.boite()[0] / 2, l = e.boite()[2] / 2;
            AABB z = new AABB(monde(e.x() - w, 0, e.z() - l), monde(e.x() + w, 40, e.z() + l));
            zone = zone == null ? z : zone.minmax(z);
        }
        return zone == null ? new AABB(worldPosition) : zone.inflate(0.2, 0, 0.2);
    }

    // ---- Sauvegarde et envoi aux joueurs ----

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, objets, registries);
        ListTag liste = new ListTag();
        for (int i = 0; i < rangements.length; i++) {
            if (!plein(i)) continue;
            CompoundTag r = new CompoundTag();
            r.putInt("Emplacement", i);
            r.putInt("Cases", rangements[i].getContainerSize());
            liste.add(ContainerHelper.saveAllItems(r, rangements[i].getItems(), registries));
        }
        if (!liste.isEmpty()) tag.put("Rangements", liste);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        objets.clear();
        ContainerHelper.loadAllItems(tag, objets, registries);
        pleins = tag.getInt("Pleins");
        Arrays.fill(rangements, null);
        for (Tag t : tag.getList("Rangements", Tag.TAG_COMPOUND)) {
            CompoundTag r = (CompoundTag) t;
            int i = r.getInt("Emplacement");
            if (i < 0 || i >= rangements.length) continue;
            Rangement contenu = new Rangement(i, r.getInt("Cases"));
            ContainerHelper.loadAllItems(r, contenu.getItems(), registries);
            contenu.plein = !contenu.isEmpty();
            rangements[i] = contenu;
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        // Les joueurs voient les meubles et s'ils sont remplis, pas ce qu'il y a dedans.
        CompoundTag tag = ContainerHelper.saveAllItems(new CompoundTag(), objets, registries);
        int bits = 0;
        for (int i = 0; i < rangements.length; i++) if (plein(i)) bits |= 1 << i;
        tag.putInt("Pleins", bits);
        return tag;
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
