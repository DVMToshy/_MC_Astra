package fr.pandoramc.agriculture;

import net.neoforged.neoforge.common.world.AuxiliaryLightManager;
import fr.pandoramc.mob.Chenille;
import fr.pandoramc.mob.Rat;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.phys.AABB;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.ToIntFunction;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.agriculture.Plant.Etat;
import fr.pandoramc.generateur.Bases;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;

/** Ce qui pousse dans un bac : ses plants, son eau, sa lumière. Tout est calculé par le serveur, une fois par seconde. */
public class BacBlockEntity extends BlockEntity {
    /** Zone verte de la jauge d'eau, et limites (en %). */
    public static final float SEC = 12, BAS = 35, HAUT = 80, NOYE = 92;

    /** Un plant à dessiner : modèle, point du bac (pixels), taille, quart de tour. */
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
    private boolean jour;
    /** Lumière des lampes, gardée quand le bac n'est plus chargé. */
    private int lampe;
    /** Le bac a le courant qu'il lui faut (bacs hydroponiques). */
    private boolean courant = true;
    /** Ce que donnent les lampes autour, par position. */
    private record Apport(int lumiere, int vitesse, int seche, long heure) {}

    /** Dernier passage d'un arrosage automatique et d'un brumisateur (heure du monde). */
    private long auto = -1000, brume = -1000;
    private final Map<BlockPos, Apport> apports = new HashMap<>();
    private long charge;
    /** Dernier joueur à s'en être occupé : rien ne meurt pendant son absence. */
    @Nullable
    UUID jardinier;
    private long dernier;
    private int vu;
    /** Force du terreau, 0 à 100 : chaque récolte l'use. */
    private float terreau = 100;
    /** Secondes de protection contre les maladies (purin). */
    private float purin;
    /** Lumière des plants lumineux, 0 à 15. */
    private int lueur;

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

    public float terreau() {
        return terreau;
    }

    public boolean purin() {
        return purin > 0;
    }

    public Vec3 monde(int i) {
        float[] p = bloc().places()[i];
        return BacBlock.monde(getBlockState(), worldPosition, p[0], p[1], p[2]);
    }

    public boolean courant() {
        return courant;
    }

    /** Distance de côté entre cette position et l'emplacement le plus proche, en blocs. */
    double distance(BlockPos p) {
        double d = Double.MAX_VALUE;
        for (int i = 0; i < plants.length; i++) {
            Vec3 v = monde(i);
            d = Math.min(d, Math.max(Math.abs(v.x - p.getX() - 0.5), Math.abs(v.z - p.getZ() - 0.5)));
        }
        return Math.max(0, d - 0.5);
    }

    /** Le même écart, le long d'un seul axe. */
    double ecart(BlockPos p, Direction.Axis axe) {
        double d = Double.MAX_VALUE;
        for (int i = 0; i < plants.length; i++) d = Math.min(d, Math.abs(monde(i).get(axe) - p.get(axe) - 0.5));
        return d;
    }

    /** Un arrosage automatique s'occupe de ce bac. */
    void automatique(boolean brumisateur) {
        auto = level.getGameTime();
        if (brumisateur) brume = auto;
        for (Plant p : plants) if (p != null && !p.mur()) p.auto = true;
    }

    /** Lumière des autres lampes que celle-ci. */
    int eclaireSans(BlockPos lampe) {
        return apports.entrySet().stream().filter(e -> !e.getKey().equals(lampe)).mapToInt(e -> e.getValue().lumiere).sum() / bloc().bac().blocs;
    }

    /** Une lampe éclaire ce bac ; {@code lumiere} : force × blocs éclairés. */
    void eclairer(BlockPos lampe, int lumiere, int vitesse, int seche) {
        apports.put(lampe.immutable(), new Apport(lumiere, vitesse, seche, level.getGameTime()));
    }

    @Override
    public void onLoad() {
        super.onLoad();
        charge = level.getGameTime();
        Agriculture.charge(this, true);
    }

    @Override
    public void setRemoved() {
        Agriculture.charge(this, false);
        super.setRemoved();
    }

    @Override
    public void onChunkUnloaded() {
        Agriculture.charge(this, false);
        super.onChunkUnloaded();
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
            if (dt > 10) {
                // Le bac n'était pas chargé : on rattrape, sans rien laisser mourir.
                if (AgriReglages.oui("hors_ligne")) for (float t = Math.min(dt, 7 * 86400); t > 0; t -= 30) {
                    long heure = Math.floorMod(level.getDayTime() - (long) (t * 20), 24000L);
                    regarderLumiere(level, heure < 12500 || heure > 23500, false);
                    if (now - auto < 60 + dt * 20) eau = Math.max(eau, AgriReglages.g("auto_niveau"));   // l'arrosage automatique marchait
                    avancer(level, Math.min(30, t), true);
                }
            }
            lampes(now);
            brancher(level);
            regarderLumiere(level, level.isDay(), level.isRaining());
            eclairerMonde();
            if (dt > 0 && dt <= 10) {
                avancer(level, dt, false);
            }
            if (now % 200 < 16) attirer(level);
        }
        montrer();
    }

    /** Additionne les lampes ; juste après le chargement, on garde la valeur d'avant le temps qu'elles s'allument. */
    private void lampes(long now) {
        apports.values().removeIf(a -> now - a.heure > 50);
        if (apports.isEmpty() && now - charge < 60) return;
        lampe = apports.values().stream().mapToInt(Apport::lumiere).sum() / bloc().bac().blocs;
    }

    private void brancher(ServerLevel level) {
        Bac bac = bloc().bac();
        int conso = bac.v("conso");
        courant = conso == 0 || Arrays.stream(plants).allMatch(Objects::isNull) || Bases.powered(level, worldPosition);
        if (conso > 0 && courant && !Arrays.stream(plants).allMatch(Objects::isNull)) Courant.marque(level, worldPosition, bac.nom, conso);
    }

    private void regarderLumiere(ServerLevel level, boolean jour, boolean gris) {
        this.jour = jour;
        BlockPos haut = worldPosition.above();
        int ciel = level.getBrightness(LightLayer.SKY, haut);
        plein = level.canSeeSky(haut);
        lueur = lueur();
        int lampe = Math.max(this.lampe, lueur > 0 ? 1 : 0);
        int naturelle = plein ? gris ? 1 : 2 : ciel >= 8 ? 1 : 0;
        nuit = !jour && naturelle > 0 && lampe == 0;
        lumiere = jour ? Math.max(naturelle, lampe) : lampe > 0 ? lampe : naturelle;
    }

    /** Force de la lumière des plants lumineux, dès leur plantation. */
    private int lueur() {
        return Arrays.stream(plants).filter(p -> p != null && p.brille()).mapToInt(p -> Genes.effet(p.genes, Trait.LUMINEUX)).max().orElse(0);
    }

    /** Lumière que les plants lumineux donnent autour ; le serveur et chaque joueur la calculent de leur côté. */
    private void eclairerMonde() {
        AuxiliaryLightManager m = level == null ? null : level.getAuxLightManager(worldPosition);
        if (m != null && m.getLightAt(worldPosition) != lueur) m.setLightAt(worldPosition, lueur);
    }

    /** Ce que vaut la lumière pour ce plant : -1 pas assez, 0 bien, 1 trop. */
    public int convient(Plant x) {
        int c = convient(x.plante);
        return c < 0 && x.trait(Trait.NOCTURNE) > 0 ? 0 : c;
    }

    /** Vitesse due à la lumière : une plante nocturne dort le jour et se passe de lampe la nuit. */
    public float vitesseLumiere(Plant x) {
        float nocturne = x.trait(Trait.NOCTURNE);
        return nocturne == 0 ? vitesseLumiere(x.plante) : jour ? 0 : nocturne;
    }

    private int convient(Plante p) {
        int veut = p.v("lumiere");
        if (nuit) return 0;
        if (veut == 0) return lumiere >= 2 ? 1 : 0;
        return lumiere >= 4 ? 1 : lumiere == 0 ? -1 : 0;
    }

    private float vitesseLumiere(Plante p) {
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
            soif += p.plante.v("eau") / 100F * (p.mur() ? 0.5F : 1) * (1 - p.trait(Trait.SOBRE)) * (p.trait(Trait.GEANT) > 0 ? 2 : 1);
            vivants++;
        }
        if (vivants > 0) {
            float seche = (courant || absent ? 1 : AgriReglages.g("sans_courant") / 100F) * (1 + bonus(Apport::seche)) * bac.v("seche") / 100F * (plein && !nuit && !absent ? bac.v("soleil") / 100F : 1);
            eau -= 100F / (AgriReglages.g("tenue") * 60F) * soif / vivants * seche * dt;
        }
        Biome.Precipitation ciel = absent ? Biome.Precipitation.NONE : meteo(level);
        boolean pluie = ciel == Biome.Precipitation.RAIN, neige = ciel == Biome.Precipitation.SNOW;
        // La pluie remplit la zone verte ; si elle dure trop, le bac déborde.
        float plafond = Arrays.stream(plants).anyMatch(p -> p != null && !p.mort && p.trempe()) ? NOYE - 1 : HAUT;
        if (pluie && AgriReglages.oui("pluie") && eau < plafond) verser(Math.min(plafond - eau, 100F / AgriReglages.g("pluie_duree") * dt), 0);
        eau = Mth.clamp(eau, 0, 100);
        purin = Math.max(0, purin - dt);
        boolean protege = absent || protege();
        for (Plant p : plants) if (p != null && !p.mort) {
            p.pluie = souffre(p.pluie, pluie, dt, "mort_pluie", p.trempe(), p, protege);
            p.gel = souffre(p.gel, neige && AgriReglages.g("mort_gel") > 0, dt, "mort_gel", p, protege);
            pousser(level.random, p, bac, dt, protege);
        }
    }

    /** Ce qui tombe sur ce bac : pluie, neige, ou rien s'il fait beau ou s'il a un toit. */
    public Biome.Precipitation meteo(Level level) {
        BlockPos haut = worldPosition.above();
        return level.isRaining() && level.canSeeSky(haut) && level.getHeight(Heightmap.Types.MOTION_BLOCKING, haut.getX(), haut.getZ()) <= haut.getY()
                ? level.getBiome(haut).value().getPrecipitationAt(haut) : Biome.Precipitation.NONE;
    }

    /** Le jardinier n'est pas là : rien ne meurt, sauf si le réglage le permet. */
    private boolean protege() {
        return !AgriReglages.oui("mort_absent") && (jardinier == null || level.getServer().getPlayerList().getPlayer(jardinier) == null);
    }

    /** Cette chenille mangerait-elle ce plant ? Le purin les éloigne, et en l'absence du jardinier elles laissent de quoi repartir. */
    boolean appetissant(int i, String chenille) {
        Plant p = plants[i];
        return p != null && !p.mort && Chenilles.mange(chenille, p.plante) && !(purin > 0 && Chenilles.oui("purin"))
                && (p.mange < 0.7F || Chenilles.oui("tue") && !protege());
    }

    /** Une chenille mange cette part du plant (1 : tout). */
    void grignoter(int i, float part) {
        Plant p = plants[i];
        boolean tue = Chenilles.oui("tue") && !protege();
        p.mange = Math.min(tue ? 1 : 0.7F, p.mange + part);
        p.mordu = level.getGameTime();
        if (p.mange > 0.3F) p.abime = true;
        if (p.mange >= 1) p.mort = true;
        setChanged();
        montrer();
    }

    /** Le plus fort effet des lampes, 0,2 pour 20 %. */
    private float bonus(ToIntFunction<Apport> effet) {
        return apports.values().stream().mapToInt(effet).max().orElse(0) / 100F;
    }

    private void pousser(RandomSource r, Plant p, Bac bac, float dt, boolean protege) {
        int lum = convient(p);
        p.sec = souffre(p.sec, eau < SEC, dt, "mort_sec", p, protege);
        p.noye = souffre(p.noye, eau > NOYE, dt, "mort_noye", p, protege);
        p.brule = souffre(p.brule, lum > 0, dt, "mort_brule", p, protege);
        p.pale = souffre(p.pale, lum < 0, p.plante.v("lumiere") == 1 ? dt / 2 : dt, "mort_pale", p, protege);
        if (p.estMalade) p.malade = souffre(p.malade, true, dt, "mort_malade", p, protege);
        int repousse = Chenilles.v("tout", "repousse");
        if (p.mange > 0 && !p.mort && repousse > 0 && level.getGameTime() - p.mordu > 200) p.mange = Math.max(0, p.mange - dt / (repousse * 60F));
        if (p.mort || p.mur()) return;
        p.total += dt;
        if (eau >= BAS && eau <= HAUT) p.bon += dt;
        float duree = Math.max(1, p.plante.v("minutes")) * 60F;
        float risque = (1 - p.trait(Trait.RESISTANT)) * p.plante.v("maladie") / 100F * bac.v("maladie") / 100F * (1 + (AgriReglages.oui("eau_sale") ? 3 * sale : 0));
        boolean brumeux = level.getGameTime() - brume < 60;
        if (brumeux && !p.plante.champignon) risque *= 1 + Materiel.BRUMISATEUR.v("malade") / 100F;
        if (!p.estMalade && purin <= 0 && r.nextFloat() < risque * dt / duree) {
            p.estMalade = true;
            p.malade = 0;
        }
        float v = AgriReglages.g("vitesse") / 100F * bac.v("vitesse") / 100F * vitesseLumiere(p) * (1 + p.trait(Trait.RAPIDE)) * (1 + bonus(Apport::vitesse)) * (brumeux && p.plante.champignon ? 1 + Materiel.BRUMISATEUR.v("vitesse") / 100F : 1)
                * (p.engrais == Engrais.ENGRAIS_CHIMIQUE ? 1 + p.engrais.v("effet") / 100F : 1)
                * (1 - p.mange)
                * (p.gel >= Plant.VISIBLE ? 0 : p.trempe() ? 0.4F : 1)
                * (p.estMalade || eau <= SEC ? 0 : eau < BAS ? 0.6F : eau > NOYE ? 0.4F : 1);
        p.age = Math.min(1, p.age + v * dt / duree);
    }

    /** Temps passé avec un défaut : il monte tant que le défaut dure, redescend deux fois plus vite ensuite, et tue à la fin du délai réglé (0 = jamais). */
    private static float souffre(float s, boolean mal, float dt, String delai, Plant p, boolean protege) {
        return souffre(s, mal, dt, delai, s + dt > Plant.VISIBLE, p, protege);
    }

    private static float souffre(float s, boolean mal, float dt, String delai, boolean visible, Plant p, boolean protege) {
        if (!mal) return Math.max(0, s - 2 * dt);
        float n = s + dt, max = AgriReglages.g(delai) * 60F;
        if (visible) p.abime = true;
        if (max > 0 && n >= max) {
            if (!protege) p.mort = true;
            else n = Math.max(Plant.VISIBLE, max - 30);   // au retour du joueur, il lui reste une demi-minute pour sauver le plant
        }
        return Math.min(n, Math.max(max, 600));
    }

    /** Le fumier fait venir les rats, le purin les monstres. */
    private void attirer(ServerLevel level) {
        int rats = Arrays.stream(plants).anyMatch(p -> p != null && p.engrais == Engrais.FUMIER) ? Engrais.FUMIER.v("attire") : 0;
        Vec3 ici = Vec3.atCenterOf(worldPosition);
        if (rats > 0) for (Rat rat : level.getEntitiesOfClass(Rat.class, new AABB(worldPosition).inflate(rats, 6, rats), r -> !(r instanceof Chenille))) {
            if (rat.position().distanceTo(ici) > 2.5) {
                rat.getNavigation().moveTo(ici.x, ici.y, ici.z, 1);
            } else if (Engrais.FUMIER.v("grignote") > 0) {
                Plant p = plants[level.random.nextInt(plants.length)];
                if (p == null || p.mort || p.plante.champignon) continue;
                p.abime = true;
                p.age = Math.max(0, p.age - 0.05F);
                level.playSound(null, worldPosition, SoundEvents.GENERIC_EAT, SoundSource.BLOCKS, 0.4F, 1.6F);
            }
        }
        int monstres = purin > 0 ? Engrais.PURIN_DE_FOUGERE.v("attire") : 0;
        if (monstres > 0) for (Mob m : level.getEntitiesOfClass(Mob.class, new AABB(worldPosition).inflate(monstres, 8, monstres), m -> m instanceof Enemy && m.getTarget() == null)) {
            if (m.position().distanceTo(ici) > 3) m.getNavigation().moveTo(ici.x, ici.y, ici.z, 1);
        }
    }

    // ---- les gestes ----

    /** Pourquoi cet engrais ne sert à rien ici ; null s'il peut être versé. */
    @Nullable
    String refuse(Engrais e) {
        if (e.v("actif") == 0) return "Cet engrais ne sert pas pour l’instant";
        if (bloc().bac().sansTerreau() && !e.sansTerreau) return "Il n’y a pas de terreau dans ce bac";
        if (e == Engrais.COMPOSTEUR) return terreau >= 99.5F ? "Le terreau est déjà riche" : null;
        if (e == Engrais.PURIN_DE_FOUGERE) return null;
        List<Plant> jeunes = Arrays.stream(plants).filter(p -> p != null && !p.mort && !p.mur()).toList();
        if (jeunes.isEmpty()) return "Cet engrais se donne à des plants qui poussent";
        if (jeunes.stream().noneMatch(p -> e.profite(p.plante) || tue(e, p))) return "Cet engrais n’aide pas ces plantes";
        return null;
    }

    private static boolean tue(Engrais e, Plant p) {
        return e == Engrais.SEAU_DE_CENDRE && p.plante.champignon && e.v("tue") > 0;
    }

    /** Verse une dose dans tout le bac et dit ce qui s'est passé. */
    String fertiliser(Engrais e) {
        String dit = e == Engrais.ENGRAIS_CHIMIQUE ? "Versé : la pousse va plus vite" : "Versé : la récolte sera plus grosse";
        if (e == Engrais.COMPOSTEUR) {
            terreau = Math.min(100, terreau + e.v("effet"));
            dit = "Le terreau a retrouvé sa force";
        } else if (e == Engrais.PURIN_DE_FOUGERE) {
            purin = e.v("effet") * 60F;
            dit = "Bac protégé des maladies pendant " + e.v("effet") + " min";
        } else {
            if (e == Engrais.ENGRAIS_CHIMIQUE) terreau = Math.max(0, terreau - e.v("epuise"));
            for (Plant p : plants) {
                if (p == null || p.mort || p.mur()) continue;
                if (tue(e, p)) {
                    p.mort = true;
                    dit = "La cendre a tué les champignons";
                } else if (p.engrais == null) {
                    p.engrais = e;
                } else if (e.v("brule") > 0) {
                    // Une dose de trop abîme, encore une de trop tue.
                    if (p.brule > Plant.VISIBLE) p.mort = true;
                    p.brule = Plant.VISIBLE + 200;
                    p.abime = true;
                    dit = "Trop d’engrais : les plants brûlent";
                }
            }
        }
        change();
        return dit;
    }

    /** Ajoute de l'eau ; {@code salete} : 1 si elle n'est pas filtrée. */
    void verser(float quantite, float salete) {
        if (quantite <= 0) return;
        sale = Mth.clamp((sale * eau + salete * quantite) / (eau + quantite), 0, 1);
        eau = Math.min(100, eau + quantite);
    }

    void semer(int i, Plante p) {
        semer(i, p, null);
    }

    void semer(int i, Plante p, @Nullable Genes genes) {
        plants[i] = new Plant(p);
        plants[i].genes = genes == null ? null : genes.germer(level.random);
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
        float finale = Mth.clamp((p.noteEau() + note) / 2 - (p.abime ? 0.5F : 0), 1, 3);
        if (p.engrais == Engrais.ENGRAIS_CHIMIQUE) finale = Math.min(finale, p.engrais.v("note"));
        int min = p.plante.v("min"), max = Math.max(min, p.plante.v("max"));
        int n = min + Math.round((max - min) * Mth.clamp((finale - 1) / 2 + (r.nextFloat() - 0.5F) * 0.5F, 0, 1));
        float rend = p.engrais != null && p.engrais.auPlant() && p.engrais != Engrais.ENGRAIS_CHIMIQUE && p.engrais.profite(p.plante) ? 1 + p.engrais.v("effet") / 100F : 1;
        rend *= (1 + p.trait(Trait.GEANT)) * (p.trait(Trait.SOBRE) > 0 ? 0.75F : 1);
        rend *= 1 - p.mange;
        Genes suite = p.genes == null ? null : p.genes.suivante();
        int recoltes = AgriReglages.g("terreau");
        if (recoltes > 0 && !bloc().bac().sansTerreau()) {
            // Un terreau épuisé donne moitié moins ; les légumineuses, elles, le nourrissent.
            rend *= 0.5F + terreau / 200;
            float use = 100F / recoltes / plants.length * (Genes.effet(p.genes, Trait.NOURRISSANT) > 0 ? 2 : 1);
            terreau = Mth.clamp(terreau + (p.plante.legumineuse() ? use / 2 : -use), 0, 100);
        }
        n = (int) (n * rend + r.nextFloat() * 0.999F);
        List<ItemStack> l = new ArrayList<>();
        if (n > 0) {
            ItemStack s = new ItemStack(Plante.item(p.plante.recolte), n);
            Agriculture.noter(s, finale);
            Genes.mettre(s, suite);
            l.add(s);
        }
        if (r.nextInt(100) < AgriReglages.g("graine_rendue")) {
            ItemStack s = new ItemStack(Plante.item(p.plante.semence()));
            Genes.mettre(s, suite);
            l.add(s);
        }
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
        // Un plant lumineux semé ou arraché se voit tout de suite.
        if (level != null && !level.isClientSide && AgriReglages.oui("actif")) {
            lueur = lueur();
            eclairerMonde();
        }
        vu = 0;
        montrer();
    }

    // ---- enregistrement et envoi aux clients ----

    /** N'envoie le bac aux joueurs que si quelque chose se voit. */
    private void montrer() {
        int h = Math.round(eau / 2) * 31 + Math.round(terreau) * 1009 + (purin > 0 ? 77 : 0) + lueur * 211 + lumiere * 7 + (courant ? 0 : 5) + (nuit ? 3 : 0) + (jour ? 23 : 0) + 1;
        for (Plant p : plants) h = h * 31 + (p == null ? 0 : p.modele().hashCode() + p.etat().ordinal() * 97 + (p.engrais == null ? 0 : 401 + p.engrais.ordinal() * 53) + (int) (p.age * 50) * 13);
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
        tag.putFloat("Terreau", terreau);
        tag.putFloat("Purin", purin);
        tag.putInt("Lueur", lueur);
        tag.putInt("Lumiere", lumiere);
        tag.putBoolean("Nuit", nuit);
        tag.putBoolean("Jour", jour);
        tag.putInt("Lampe", lampe);
        tag.putLong("Auto", auto);
        tag.putBoolean("Courant", courant);
        tag.putLong("Dernier", dernier);
        if (jardinier != null) tag.putUUID("Jardinier", jardinier);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        Arrays.fill(plants, null);
        for (Tag t : tag.getList("Plants", Tag.TAG_COMPOUND)) {
            int i = ((CompoundTag) t).getInt("Place");
            if (i >= 0 && i < plants.length) plants[i] = Plant.load((CompoundTag) t);
        }
        eau = tag.contains("Eau") ? tag.getFloat("Eau") : 50;
        sale = tag.getFloat("Sale");
        terreau = tag.contains("Terreau") ? tag.getFloat("Terreau") : 100;
        purin = tag.getFloat("Purin");
        lueur = tag.getInt("Lueur");
        lumiere = tag.getInt("Lumiere");
        nuit = tag.getBoolean("Nuit");
        jour = tag.getBoolean("Jour");
        lampe = tag.getInt("Lampe");
        auto = tag.contains("Auto") ? tag.getLong("Auto") : -1000;
        courant = !tag.contains("Courant") || tag.getBoolean("Courant");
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
        eclairerMonde();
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
            l.add(new Pose(p.modele(), pl[i][0], pl[i][1], pl[i][2], bloc().echelle(p.plante) * p.taille() * (p.trait(Trait.GEANT) > 0 ? 1.3F : 1) * (0.93F + (h >>> 4 & 7) * 0.02F), h & 3));
        }
        return l;
    }

    @Override
    public ModelData getModelData() {
        return ModelData.builder().with(POSES, poses()).build();
    }
}
