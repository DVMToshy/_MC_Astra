package fr.pandoramc.agriculture;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.agriculture.Plant.Etat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;

/** Ce qui pousse dans un bac : ses plants, son eau, sa lumière. Tout est calculé par le serveur, une fois par seconde. */
public class BacBlockEntity extends BlockEntity {
    /** Zone verte de la jauge d'eau, et limites (en %). */
    public static final float SEC = 12, BAS = 35, HAUT = 80, NOYE = 92;

    /** Un plant à dessiner : modèle, point du bac (pixels), taille et quart de tour. */
    public record Pose(String modele, float x, float y, float z, float taille, int tour) {}

    public static final ModelProperty<List<Pose>> POSES = new ModelProperty<>();

    private final Plant[] plants;
    float eau = 50;
    /** Part d'eau non filtrée, 0 à 1. */
    float sale;
    /** Lumière reçue : 0 ombre, 1 moyenne, 2 forte, 3 et plus : trop. */
    int lumiere;
    /** Il fait nuit et aucune lampe n'éclaire : ce n'est pas un défaut, la pousse ralentit seulement. */
    boolean nuit, plein;
    /** Dernier joueur à s'en être occupé : rien ne meurt pendant son absence. */
    @Nullable
    UUID jardinier;
    private long dernier;
    private int vu;

    public BacBlockEntity(BlockPos pos, BlockState state) {
        super(Agriculture.BAC.get(), pos, state);
        plants = new Plant[((BacBlock) state.getBlock()).places().length];
    }

    public BacBlock bloc() {
        return (BacBlock) getBlockState().getBlock();
    }

    public int places() {
        return plants.length;
    }

    @Nullable
    public Plant plant(int i) {
        return i < 0 || i >= plants.length ? null : plants[i];
    }

    public float eau() {
        return eau;
    }

    public float sale() {
        return sale;
    }

    public int lumiere() {
        return lumiere;
    }

    public boolean nuit() {
        return nuit;
    }

    public Vec3 monde(int i) {
        float[] p = bloc().places()[i];
        return BacBlock.monde(getBlockState(), worldPosition, p[0], p[1], p[2]);
    }

    /** Emplacement visé. */
    public int vise(Vec3 point) {
        return proches(point).getFirst();
    }

    /** Emplacements du plus proche au plus loin de ce point. */
    List<Integer> proches(Vec3 vise) {
        double[] v = BacBlock.modele(getBlockState(), worldPosition, vise);
        float[][] pl = bloc().places();
        List<Integer> l = new ArrayList<>();
        for (int i = 0; i < plants.length; i++) l.add(i);
        l.sort(java.util.Comparator.comparingDouble(i -> Mth.square(pl[i][0] - v[0]) + Mth.square(pl[i][2] - v[2])
                + Mth.square(Math.min(0, v[1] - pl[i][1])) + Mth.square(Math.max(0, v[1] - pl[i][1] - 8))));
        return l;
    }

    // ---- la vie du bac ----

    static void serverTick(Level level, BlockPos pos, BlockState state, BacBlockEntity be) {
        if ((level.getGameTime() + pos.asLong() & 0xF) != 0 && be.dernier != 0) return;
        be.vivre((ServerLevel) level);
    }

    private void vivre(ServerLevel level) {
        long now = level.getGameTime();
        float dt = dernier == 0 ? 0 : Math.max(0, now - dernier) / 20F;
        dernier = now;
        setChanged();
        if (AgriReglages.oui("actif") && bloc().bac().v("actif") > 0) {
            regarderLumiere(level);
            if (dt > 10) {
                // Le bac n'était pas chargé : on rattrape, sans rien laisser mourir.
                if (AgriReglages.oui("hors_ligne")) for (float t = Math.min(dt, 7 * 86400); t > 0; t -= 30) avancer(level, Math.min(30, t), true);
            } else if (dt > 0) {
                avancer(level, dt, false);
            }
        }
        montrer();
    }

    private void regarderLumiere(ServerLevel level) {
        BlockPos haut = worldPosition.above();
        int ciel = level.getBrightness(LightLayer.SKY, haut);
        plein = level.canSeeSky(haut);
        boolean gris = level.isRaining();
        int naturelle = plein ? gris ? 1 : 2 : ciel >= 8 ? 1 : 0;
        nuit = !level.isDay() && naturelle > 0;
        lumiere = naturelle;
    }

    /** Ce que vaut la lumière pour cette plante : -1 pas assez, 0 bien, 1 trop. */
    public int convient(Plante p) {
        int veut = p.v("lumiere");
        if (nuit) return 0;
        if (veut == 0) return lumiere >= 2 ? 1 : 0;
        return lumiere >= 4 ? 1 : lumiere == 0 ? -1 : 0;
    }

    /** Vitesse due à la lumière, 0 à 1. */
    public float vitesseLumiere(Plante p) {
        int veut = p.v("lumiere");
        if (nuit) return veut == 0 ? 1 : AgriReglages.g("nuit") / 100F;
        if (veut == 0) return lumiere >= 2 ? 0.5F : 1;
        if (lumiere >= veut) return 1;
        return veut == 2 && lumiere == 0 ? 0 : 0.5F;
    }

    private void avancer(ServerLevel level, float dt, boolean absent) {
        Bac bac = bloc().bac();
        // Eau bue : la moyenne des plants, un bac vide ne sèche pas.
        float soif = 0;
        int vivants = 0;
        for (Plant p : plants) {
            if (p == null || p.mort) continue;
            soif += p.plante.v("eau") / 100F * (p.mur() ? 0.5F : 1);
            vivants++;
        }
        if (vivants > 0) {
            float seche = bac.v("seche") / 100F * (plein && !nuit && !absent ? bac.v("soleil") / 100F : 1);
            eau -= 100F / (AgriReglages.g("tenue") * 60F) * soif / vivants * seche * dt;
        }
        if (!absent && AgriReglages.oui("pluie") && plein && level.isRainingAt(worldPosition.above()) && eau < 75) verser(Math.min(75 - eau, 0.4F * dt), 0);
        eau = Mth.clamp(eau, 0, 100);
        boolean protege = absent || !AgriReglages.oui("mort_absent") && (jardinier == null || level.getServer().getPlayerList().getPlayer(jardinier) == null);
        for (Plant p : plants) if (p != null && !p.mort) pousser(level.random, p, bac, dt, protege);
    }

    private void pousser(RandomSource r, Plant p, Bac bac, float dt, boolean protege) {
        int lum = convient(p.plante);
        p.sec = souffre(p.sec, eau < SEC, dt, "mort_sec", p, protege);
        p.noye = souffre(p.noye, eau > NOYE, dt, "mort_noye", p, protege);
        p.brule = souffre(p.brule, lum > 0, dt, "mort_brule", p, protege);
        p.pale = souffre(p.pale, lum < 0, p.plante.v("lumiere") == 1 ? dt / 2 : dt, "mort_pale", p, protege);
        if (p.estMalade) p.malade = souffre(p.malade, true, dt, "mort_malade", p, protege);
        if (p.mort || p.mur()) return;
        p.total += dt;
        if (eau >= BAS && eau <= HAUT) p.bon += dt;
        float duree = Math.max(1, p.plante.v("minutes")) * 60F;
        float risque = p.plante.v("maladie") / 100F * bac.v("maladie") / 100F * (1 + (AgriReglages.oui("eau_sale") ? 3 * sale : 0));
        if (!p.estMalade && r.nextFloat() < risque * dt / duree) {
            p.estMalade = true;
            p.malade = 0;
        }
        float v = AgriReglages.g("vitesse") / 100F * bac.v("vitesse") / 100F * vitesseLumiere(p.plante)
                * (p.estMalade || eau <= SEC ? 0 : eau < BAS ? 0.6F : eau > NOYE ? 0.4F : 1);
        p.age = Math.min(1, p.age + v * dt / duree);
    }

    /** Temps passé avec un défaut : il monte tant que le défaut dure, redescend deux fois plus vite ensuite, et tue à la fin du délai réglé (0 = jamais). */
    private static float souffre(float s, boolean mal, float dt, String delai, Plant p, boolean protege) {
        if (!mal) return Math.max(0, s - 2 * dt);
        float n = s + dt, max = AgriReglages.g(delai) * 60F;
        if (n > Plant.VISIBLE) p.abime = true;
        if (max > 0 && n >= max) {
            if (!protege) p.mort = true;
            else n = Math.max(Plant.VISIBLE, max - 30);   // au retour du joueur, il lui reste une demi-minute pour sauver le plant
        }
        return Math.min(n, Math.max(max, 600));
    }

    // ---- les gestes ----

    /** Ajoute de l'eau ; {@code salete} : 1 si elle n'est pas filtrée. */
    void verser(float quantite, float salete) {
        if (quantite <= 0) return;
        sale = Mth.clamp((sale * eau + salete * quantite) / (eau + quantite), 0, 1);
        eau = Math.min(100, eau + quantite);
    }

    void semer(int i, Plante p, float note) {
        plants[i] = new Plant(p, note);
        change();
    }

    void arracher(int i) {
        plants[i] = null;
        change();
    }

    void soigner(int i) {
        plants[i].estMalade = false;
        plants[i].malade = 0;
        change();
    }

    /** Enlève un plant mûr et rend ce qu'il donne. {@code note} : celle du geste, 1 à 3. */
    List<ItemStack> recolter(int i, float note, RandomSource r) {
        Plant p = plants[i];
        plants[i] = null;
        float finale = Mth.clamp((p.semis + p.noteEau() + note) / 3 - (p.abime ? 0.5F : 0), 1, 3);
        int min = p.plante.v("min"), max = Math.max(min, p.plante.v("max"));
        int n = min + Math.round((max - min) * Mth.clamp((finale - 1) / 2 + (r.nextFloat() - 0.5F) * 0.5F, 0, 1));
        List<ItemStack> l = new ArrayList<>();
        if (n > 0) {
            ItemStack s = new ItemStack(Plante.item(p.plante.recolte), n);
            Agriculture.noter(s, finale);
            l.add(s);
        }
        if (r.nextInt(100) < AgriReglages.g("graine_rendue")) l.add(new ItemStack(Plante.item(p.plante.semence())));
        change();
        return l;
    }

    /** Bac cassé : ce qui est mûr tombe. */
    void casser() {
        if (level == null || level.isClientSide) return;
        for (int i = 0; i < plants.length; i++) {
            if (plants[i] == null || !plants[i].mur()) continue;
            Vec3 v = monde(i);
            for (ItemStack s : recolter(i, 1, level.random)) Containers.dropItemStack(level, v.x, v.y, v.z, s);
        }
    }

    void change() {
        setChanged();
        vu = 0;
        montrer();
    }

    // ---- enregistrement et envoi aux clients ----

    /** N'envoie le bac aux joueurs que si quelque chose se voit. */
    private void montrer() {
        int h = Math.round(eau / 2) * 31 + lumiere * 7 + (nuit ? 3 : 0) + 1;
        for (Plant p : plants) h = h * 31 + (p == null ? 0 : p.modele().hashCode() + p.etat().ordinal() * 97 + (int) (p.age * 50) * 13);
        if (h == vu || level == null) return;
        vu = h;
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ListTag l = new ListTag();
        for (int i = 0; i < plants.length; i++) {
            if (plants[i] == null) continue;
            CompoundTag t = plants[i].save();
            t.putInt("Place", i);
            l.add(t);
        }
        tag.put("Plants", l);
        tag.putFloat("Eau", eau);
        tag.putFloat("Sale", sale);
        tag.putInt("Lumiere", lumiere);
        tag.putBoolean("Nuit", nuit);
        tag.putLong("Dernier", dernier);
        if (jardinier != null) tag.putUUID("Jardinier", jardinier);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        java.util.Arrays.fill(plants, null);
        for (Tag t : tag.getList("Plants", Tag.TAG_COMPOUND)) {
            int i = ((CompoundTag) t).getInt("Place");
            if (i >= 0 && i < plants.length) plants[i] = Plant.load((CompoundTag) t);
        }
        eau = tag.contains("Eau") ? tag.getFloat("Eau") : 50;
        sale = tag.getFloat("Sale");
        lumiere = tag.getInt("Lumiere");
        nuit = tag.getBoolean("Nuit");
        dernier = tag.getLong("Dernier");
        jardinier = tag.hasUUID("Jardinier") ? tag.getUUID("Jardinier") : null;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag t = new CompoundTag();
        saveAdditional(t, registries);
        t.remove("Jardinier");
        return t;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket pkt, HolderLookup.Provider registries) {
        List<Pose> avant = poses();
        super.onDataPacket(net, pkt, registries);
        if (!avant.equals(poses())) redessiner();
    }

    @Override
    public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
        super.handleUpdateTag(tag, registries);
        requestModelDataUpdate();
    }

    private void redessiner() {
        requestModelDataUpdate();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_IMMEDIATE | Block.UPDATE_CLIENTS);
    }

    private List<Pose> poses() {
        List<Pose> l = new ArrayList<>();
        float[][] pl = bloc().places();
        for (int i = 0; i < plants.length; i++) {
            Plant p = plants[i];
            if (p == null) continue;
            // Un quart de tour et une taille à peu près différents d'un plant à l'autre.
            int h = Mth.murmurHash3Mixer(worldPosition.hashCode() * 31 + i);
            l.add(new Pose(p.modele(), pl[i][0], pl[i][1], pl[i][2], bloc().echelle(p.plante) * p.taille() * (0.93F + (h >>> 4 & 7) * 0.02F), h & 3));
        }
        return l;
    }

    @Override
    public ModelData getModelData() {
        return ModelData.builder().with(POSES, poses()).build();
    }
}
