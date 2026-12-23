package fr.pandoramc.agriculture;

import java.util.Comparator;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.generateur.Bases;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Une lampe : une fois par seconde, elle vérifie le courant et éclaire les bacs à sa portée. */
public class MaterielBlockEntity extends BlockEntity {
    private boolean marche = true, grille, courant;
    /** Blocs de bac servis en ce moment. */
    private int servis;

    public MaterielBlockEntity(BlockPos pos, BlockState state) {
        super(Agriculture.MATERIEL.get(), pos, state);
    }

    public Materiel materiel() {
        return ((MaterielBlock) getBlockState().getBlock()).materiel();
    }

    public boolean marche() {
        return marche;
    }

    public boolean grille() {
        return grille;
    }

    public boolean courant() {
        return courant;
    }

    public int servis() {
        return servis;
    }

    /** Allume ou éteint ; renvoie ce qui empêche de marcher, s'il y a lieu. */
    @Nullable
    String basculer() {
        marche = !marche;
        vivre((ServerLevel) level);
        return !marche ? null : grille ? "L’ampoule a grillé : il faut une ampoule neuve" : !courant ? Bases.noPower((ServerLevel) level, worldPosition) : null;
    }

    void reparer() {
        grille = false;
        marche = true;
        vivre((ServerLevel) level);
    }

    static void serverTick(Level level, BlockPos pos, BlockState state, MaterielBlockEntity be) {
        if ((level.getGameTime() + pos.asLong()) % 20 == 0) be.vivre((ServerLevel) level);
    }

    private void vivre(ServerLevel level) {
        Materiel m = materiel();
        int conso = m.v("conso");
        boolean solaire = m == Materiel.REFLECTEUR_SOLAIRE;
        courant = solaire ? level.isDay() && !level.isRaining() && level.canSeeSky(worldPosition.above()) : conso == 0 || Bases.powered(level, worldPosition);
        boolean on = AgriReglages.oui("actif") && m.v("actif") > 0 && marche && !grille && courant;
        if (on && level.random.nextFloat() < m.v("grille") / 100F / 3600) {
            grille = true;
            on = false;
            level.playSound(null, worldPosition, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 0.6F, 1.6F);
        }
        int avant = servis;
        servis = 0;
        if (on) {
            if (conso > 0) Courant.marque(level, worldPosition, m.nom, conso);
            servis = eclairer(level, m);
        }
        setChanged();
        BlockState s = getBlockState();
        boolean allume = on && !solaire;
        if (s.getValue(MaterielBlock.LIT) != allume) level.setBlock(worldPosition, s.setValue(MaterielBlock.LIT, allume), Block.UPDATE_ALL);
        else if (avant != servis) level.sendBlockUpdated(worldPosition, s, s, Block.UPDATE_CLIENTS);
    }

    /** Partage la lumière entre les bacs, du plus proche au plus loin. Sous un plafond : jusqu'à 5 blocs plus bas. */
    private int eclairer(ServerLevel level, Materiel m) {
        int max = m.v("bacs"), portee = max <= 1 ? 1 : 2;
        List<BacBlockEntity> bacs = Agriculture.autour(level, worldPosition, portee, m.plafond() ? 5 : 1, m.plafond() ? 0 : 1);
        bacs.sort(Comparator.comparingDouble(b -> b.distance(worldPosition)));
        int reste = max;
        for (BacBlockEntity b : bacs) {
            if (reste <= 0) break;
            // Un bac un peu loin, déjà bien éclairé par une autre lampe, est laissé : deux lampes voisines ne le brûlent pas.
            if (b.distance(worldPosition) > 1 && b.eclaireSans(worldPosition) >= 2) continue;
            int part = Math.min(reste, b.bloc().bac().blocs);
            b.eclairer(worldPosition, m.v("lumiere") * part, m.v("vitesse"), m.v("seche"));
            reste -= part;
        }
        return max - reste;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("Marche", marche);
        tag.putBoolean("Grille", grille);
        tag.putBoolean("Courant", courant);
        tag.putInt("Servis", servis);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        marche = !tag.contains("Marche") || tag.getBoolean("Marche");
        grille = tag.getBoolean("Grille");
        courant = tag.getBoolean("Courant");
        servis = tag.getInt("Servis");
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
