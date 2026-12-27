package fr.pandoramc.agriculture;

import fr.pandoramc.generateur.Bases;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Ce qui est posé sur une table de greffe, et l'avancée de l'opération. */
public class GreffeBlockEntity extends BlockEntity {
    public enum Etape { VIDE, EN_COURS, FINI }

    private ItemStack semence = ItemStack.EMPTY, donneur = ItemStack.EMPTY;
    private Etape etape = Etape.VIDE;
    private float secondes;
    private boolean courant = true;

    public GreffeBlockEntity(BlockPos pos, BlockState state) {
        super(Agriculture.GREFFE.get(), pos, state);
    }

    public ItemStack semence() {
        return semence;
    }

    public ItemStack donneur() {
        return donneur;
    }

    public Etape etape() {
        return etape;
    }

    public boolean courant() {
        return courant;
    }

    private static int r(String param) {
        return AgriReglages.v("ogm", "table", param);
    }

    /** Avancée, 0 à 1. */
    public float avancee() {
        return Math.min(1, secondes / Math.max(1, r("minutes") * 60));
    }

    static boolean outil(ItemStack s) {
        return ArrosoirItem.est(s, "scalpel") || ArrosoirItem.est(s, "seringue");
    }

    /** Ce qu'il manque pour greffer. */
    public String conseil() {
        return etape == Etape.EN_COURS ? courant ? "Greffe en cours" : "Pas de courant" : etape == Etape.FINI ? "Main vide : reprendre"
                : semence.isEmpty() ? "Pose des graines" : donneur.isEmpty() ? "Pose un donneur" : "Prends un scalpel";
    }

    void clic(ServerPlayer p, ItemStack stack) {
        String dit = agir(p, stack);
        if (dit != null) p.displayClientMessage(Component.literal(dit), true);
    }

    @Nullable
    private String agir(ServerPlayer p, ItemStack stack) {
        if (!AgriReglages.oui("actif") || r("actif") == 0) return "La table de greffe ne sert pas pour l’instant";
        if (etape == Etape.EN_COURS) return courant ? "Greffe en cours : " + Math.round(avancee() * 100) + " %" : Bases.noPower((ServerLevel) level, worldPosition);
        if (stack.isEmpty()) {
            if (semence.isEmpty() && donneur.isEmpty()) return conseil();
            Gestes.donner(p, semence);
            Gestes.donner(p, donneur);
            semence = donneur = ItemStack.EMPTY;
            etape = Etape.VIDE;
            geste(p, Gestes.Type.REMPLIR, SoundEvents.ITEM_FRAME_REMOVE_ITEM);
            return null;
        }
        if (etape == Etape.FINI) return "Reprends d’abord les graines, main vide";
        Genes g = Genes.de(semence);
        if (Plante.deSemence(stack) != null) {
            if (!semence.isEmpty()) return "Il y a déjà des graines sur la table";
            semence = stack.split(Math.min(stack.getCount(), r("graines")));
            geste(p, Gestes.Type.REMPLIR, SoundEvents.ITEM_FRAME_ADD_ITEM);
            return conseil();
        }
        Trait t = Trait.deDonneur(stack);
        if (t != null) {
            if (!donneur.isEmpty()) return "Il y a déjà un donneur sur la table";
            if (t.v("actif") == 0) return "Ce trait ne se greffe pas pour l’instant";
            donneur = stack.split(1);
            geste(p, Gestes.Type.REMPLIR, SoundEvents.ITEM_FRAME_ADD_ITEM);
            return t.nom + " : " + t.texte.toLowerCase();
        }
        t = Trait.deDonneur(donneur);
        if (semence.isEmpty() || t == null) return conseil();
        if (g != null && g.traits().contains(t)) return "Ces graines ont déjà ce trait";
        if (g != null && g.traits().size() >= r("traits")) return "Ces graines ont déjà " + g.traits().size() + " traits, c’est le maximum";
        if (r("conso") > 0 && !Bases.powered((ServerLevel) level, worldPosition)) return Bases.noPower((ServerLevel) level, worldPosition);
        if (stack.isDamageableItem()) stack.hurtAndBreak(1, p, net.minecraft.world.entity.EquipmentSlot.MAINHAND);
        etape = Etape.EN_COURS;
        courant = true;
        secondes = 0;
        geste(p, Gestes.Type.GREFFER, SoundEvents.SHEEP_SHEAR);
        return "Greffe lancée : " + t.nom;
    }

    private void geste(ServerPlayer p, Gestes.Type type, SoundEvent son) {
        Gestes.geste(p, type);
        level.playSound(null, worldPosition, son, SoundSource.BLOCKS, 0.7F, 1.3F);
        change();
    }

    static void serverTick(Level level, BlockPos pos, BlockState state, GreffeBlockEntity be) {
        if (be.etape == Etape.EN_COURS && level.getGameTime() % 20 == 0) be.vivre((ServerLevel) level);
    }

    private void vivre(ServerLevel level) {
        int conso = r("conso");
        courant = conso == 0 || Bases.powered(level, worldPosition);
        if (courant) {
            if (conso > 0) Courant.marque(level, worldPosition, "Table de greffe", conso);
            secondes++;
            Vec3 v = BacBlock.monde(getBlockState(), worldPosition, 16, 16.5, 7);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, v.x, v.y, v.z, 3, 0.1, 0.05, 0.1, 0.02);
            if (secondes % 4 == 0) level.playSound(null, worldPosition, SoundEvents.BEACON_AMBIENT, SoundSource.BLOCKS, 0.3F, 1.8F);
            if (avancee() >= 1) finir(level);
        }
        change();
    }

    /** La greffe prend, donne autre chose, ou rate : les graines, elles, ne sont jamais perdues. */
    private void finir(ServerLevel level) {
        Genes g = Genes.de(semence);
        Trait t = Trait.deDonneur(donneur);
        boolean prise = level.random.nextInt(100) < r("reussite");
        if (!prise) {
            t = null;
            if (level.random.nextInt(100) < r("mutation")) {
                List<Trait> autres = Arrays.stream(Trait.values()).filter(x -> x.v("actif") > 0 && (g == null || !g.traits().contains(x))).toList();
                if (!autres.isEmpty()) t = autres.get(level.random.nextInt(autres.size()));
            }
        }
        donneur = ItemStack.EMPTY;
        etape = Etape.FINI;
        if (t != null) {
            semence.remove(DataComponents.CUSTOM_NAME);   // une nouvelle lignée commence, sans le nom de l'ancienne
            Genes.mettre(semence, Genes.greffer(g, t));
        }
        level.playSound(null, worldPosition, t != null ? SoundEvents.PLAYER_LEVELUP : SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.5F, t != null ? 1.6F : 1.2F);
        Vec3 v = BacBlock.monde(getBlockState(), worldPosition, 16, 17, 7);
        level.sendParticles(t != null ? ParticleTypes.HAPPY_VILLAGER : ParticleTypes.SMOKE, v.x, v.y, v.z, 12, 0.25, 0.15, 0.25, 0.01);
    }

    void vider() {
        for (ItemStack s : List.of(semence, donneur)) Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.8, worldPosition.getZ() + 0.5, s);
    }

    private void change() {
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("Semence", semence.saveOptional(registries));
        tag.put("Donneur", donneur.saveOptional(registries));
        tag.putInt("Etape", etape.ordinal());
        tag.putFloat("Secondes", secondes);
        tag.putBoolean("Courant", courant);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        semence = ItemStack.parseOptional(registries, tag.getCompound("Semence"));
        donneur = ItemStack.parseOptional(registries, tag.getCompound("Donneur"));
        etape = Etape.values()[Math.clamp(tag.getInt("Etape"), 0, 2)];
        secondes = tag.getFloat("Secondes");
        courant = tag.getBoolean("Courant");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag t = new CompoundTag();
        saveAdditional(t, registries);
        return t;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
