package fr.pandoramc.agriculture;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/** Les doses d'un bloc d'engrais, et celles qui se préparent. */
public class EngraisBlockEntity extends BlockEntity {
    private int doses, dechets;
    /** Secondes passées sur la prochaine dose. */
    private float progres;
    /** Une dose se prépare en ce moment. */
    private boolean travaille;
    private long dernier;

    public EngraisBlockEntity(BlockPos pos, BlockState state) {
        super(Agriculture.ENGRAIS.get(), pos, state);
        doses = engrais().neuf;
    }

    public Engrais engrais() {
        return ((EngraisBlock) getBlockState().getBlock()).engrais();
    }

    public int doses() {
        return doses;
    }

    public int dechets() {
        return dechets;
    }

    public boolean travaille() {
        return travaille;
    }

    /** Minutes avant la prochaine dose. */
    public int reste() {
        return Math.max(1, (int) Math.ceil(engrais().v("minutes") - progres / 60));
    }

    void poser(@Nullable Integer gardees) {
        doses = gardees != null ? gardees : Math.min(engrais().neuf, engrais().v("doses"));
        change();
    }

    void prendre(ServerPlayer p) {
        Engrais e = engrais();
        if (doses <= 0) {
            p.displayClientMessage(Component.literal(travaille ? "Encore " + reste() + " min avant la prochaine dose" : "Vide. Il faut : " + e.entree.toLowerCase()), true);
            return;
        }
        int n = p.isShiftKeyDown() ? doses : 1;
        doses -= n;
        Gestes.donner(p, new ItemStack(Plante.item(e.dose), n));
        Gestes.geste(p, Gestes.Type.REMPLIR);
        level.playSound(null, worldPosition, e == Engrais.PURIN_DE_FOUGERE ? SoundEvents.BOTTLE_FILL : SoundEvents.SHOVEL_FLATTEN, SoundSource.BLOCKS, 0.7F, 1.1F);
        change();
    }

    void remplir(ServerPlayer p, ItemStack stack) {
        Engrais e = engrais();
        int max = e.v("doses"), parDose = Math.max(1, e.v("dechets"));
        int n = 0;
        do {
            // Ce qui est déjà là, une fois transformé, ne doit pas dépasser la place.
            if (doses + dechets / parDose >= max) break;
            dechets += e.apport(stack);
            stack.consume(1, p);
            n++;
        } while (p.isShiftKeyDown() && !stack.isEmpty() && !p.hasInfiniteMaterials());
        if (n == 0) {
            p.displayClientMessage(Component.literal(e.nom + " : plein"), true);
            return;
        }
        if (e.v("minutes") == 0) {
            int faites = Math.min(max - doses, dechets / parDose);
            doses += faites;
            dechets = doses >= max ? 0 : dechets - faites * parDose;
        }
        Gestes.geste(p, Gestes.Type.REMPLIR);
        level.playSound(null, worldPosition, SoundEvents.COMPOSTER_FILL, SoundSource.BLOCKS, 0.8F, 1);
        change();
    }

    static void serverTick(Level level, BlockPos pos, BlockState state, EngraisBlockEntity be) {
        if ((level.getGameTime() + pos.asLong()) % 20 == 0) be.vivre((ServerLevel) level);
    }

    private void vivre(ServerLevel level) {
        Engrais e = engrais();
        long now = level.getGameTime();
        float dt = dernier == 0 ? 0 : Math.max(0, now - dernier) / 20F;
        dernier = now;
        boolean avant = travaille;
        int reste = reste(), minutes = e.v("minutes"), max = e.v("doses"), parDose = Math.max(1, e.v("dechets"));
        boolean betes = e == Engrais.FUMIER;
        travaille = AgriReglages.oui("actif") && minutes > 0 && doses < max && (betes
                ? !level.getEntitiesOfClass(Animal.class, new AABB(worldPosition).inflate(8, 3, 8)).isEmpty() : e.v("dechets") > 0 && dechets >= parDose);
        if (!travaille) {
            if (avant) change();
            return;
        }
        progres += betes ? Math.min(dt, 10) : dt;   // les bêtes doivent être là, le compost, lui, travaille tout seul
        boolean fait = false;
        while (progres >= minutes * 60F && doses < max && (betes || dechets >= parDose)) {
            progres -= minutes * 60F;
            doses++;
            if (!betes) dechets -= parDose;
            fait = true;
        }
        if (fait) {
            progres = Math.min(progres, minutes * 60F);
            level.playSound(null, worldPosition, SoundEvents.COMPOSTER_READY, SoundSource.BLOCKS, 0.6F, 1);
        }
        if (level.random.nextInt(4) == 0) level.sendParticles(e == Engrais.PURIN_DE_FOUGERE ? ParticleTypes.BUBBLE_POP : ParticleTypes.MYCELIUM, worldPosition.getX() + 0.5, worldPosition.getY() + 0.9, worldPosition.getZ() + 0.5, 3, 0.2, 0.05, 0.2, 0.01);
        setChanged();
        if (fait || !avant || reste != reste()) change();
    }

    private void change() {
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Doses", doses);
        tag.putInt("Dechets", dechets);
        tag.putFloat("Progres", progres);
        tag.putBoolean("Travaille", travaille);
        tag.putLong("Dernier", dernier);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        doses = tag.getInt("Doses");
        dechets = tag.getInt("Dechets");
        progres = tag.getFloat("Progres");
        travaille = tag.getBoolean("Travaille");
        dernier = tag.getLong("Dernier");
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
