package fr.pandoramc.peche;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

/** Les prises : où elles vivent, quand elles mordent, à quoi, leur poids et leur façon de se battre. */
public enum Espece {
    GARDON("Gardon", 40, 900, 38, 100, 0.10F, 0.7F),
    PERCHE("Perche", 60, 1800, 48, 70, 0.12F, 0.9F),
    TRUITE("Truite", 150, 5000, 75, 70, 0.17F, 1.15F),
    CRAPET("Crapet", 40, 600, 28, 60, 0.11F, 0.9F),
    BLACK_BASS("Black-bass", 300, 5000, 60, 55, 0.15F, 1.2F),
    POISSON_CHAT("Poisson-chat", 150, 4000, 70, 60, 0.09F, 1),
    CARPE("Carpe", 1000, 20000, 105, 40, 0.12F, 1.1F),
    BROCHET("Brochet", 700, 14000, 125, 35, 0.19F, 1.1F),
    ANGUILLE("Anguille", 200, 3000, 110, 40, 0.11F, 1),
    SILURE("Silure", 5000, 90000, 240, 14, 0.13F, 1.15F),
    CARPE_A_DEUX_TETES("Carpe à deux têtes", 2000, 25000, 110, 7, 0.12F, 1.2F),
    BROCHET_ECORCHE("Brochet écorché", 1500, 18000, 135, 7, 0.2F, 1.25F),
    POISSON_AVEUGLE("Aveugle des cavernes", 100, 2500, 50, 90, 0.13F, 1),
    /** Seulement dans les nasses. */
    ECREVISSE("Écrevisse", 20, 180, 18, 0, 0, 0);

    public enum Eau { RIVIERE("rivière"), LAC("lac"), MARE("petite mare"), MARAIS("marais"), GROTTE("eau souterraine");
        public final String nom;

        Eau(String nom) {
            this.nom = nom;
        }
    }

    public final String nom;
    /** Poids en grammes, longueur à ce poids en centimètres. */
    public final int min, max, cm;
    /** Nombre d'individus, comparé aux autres ; vitesse de nage en blocs par tick ; force pour son poids. */
    public final int nombre;
    public final float vitesse, force;

    public final Set<Eau> eaux = EnumSet.noneOf(Eau.class);
    private final Map<Appat, Integer> gouts = new EnumMap<>(Appat.class);
    /** Mord surtout la nuit ; surtout à l'aube et au crépuscule ; saute hors de l'eau ; chair toxique. */
    public boolean nuit, aube, saute, mutant;
    /** Profondeur d'eau demandée, et taille de canne. */
    public int fond = 1;

    Espece(String nom, int min, int max, int cm, int nombre, float vitesse, float force) {
        this.nom = nom;
        this.min = min;
        this.max = max;
        this.cm = cm;
        this.nombre = nombre;
        this.vitesse = vitesse;
        this.force = force;
    }

    private Espece mange(Object... g) {
        for (int i = 0; i < g.length; i += 2) gouts.put((Appat) g[i], (Integer) g[i + 1]);
        return this;
    }

    private Espece vit(Eau... e) {
        eaux.addAll(Set.of(e));
        return this;
    }

    static {
        GARDON.vit(Eau.RIVIERE, Eau.LAC, Eau.MARE, Eau.MARAIS).mange(Appat.VER, 3, Appat.ASTICOTS, 5, Appat.PATE, 3);
        PERCHE.vit(Eau.RIVIERE, Eau.LAC, Eau.MARE).mange(Appat.VER, 4, Appat.ASTICOTS, 1, Appat.CUILLERE, 5, Appat.LEURRE, 3, Appat.VIF, 1);
        TRUITE.vit(Eau.RIVIERE).mange(Appat.VER, 3, Appat.ASTICOTS, 2, Appat.CUILLERE, 5, Appat.LEURRE, 1).aube = TRUITE.saute = true;
        CRAPET.vit(Eau.LAC, Eau.MARE, Eau.MARAIS).mange(Appat.VER, 4, Appat.ASTICOTS, 4, Appat.PATE, 1);
        BLACK_BASS.vit(Eau.LAC, Eau.MARAIS).mange(Appat.VER, 1, Appat.CUILLERE, 3, Appat.LEURRE, 6, Appat.VIF, 3).aube = BLACK_BASS.saute = true;
        POISSON_CHAT.vit(Eau.RIVIERE, Eau.LAC, Eau.MARE, Eau.MARAIS).mange(Appat.VER, 3, Appat.PATE, 4, Appat.ASTICOTS, 1).nuit = true;
        CARPE.vit(Eau.RIVIERE, Eau.LAC, Eau.MARE).mange(Appat.PATE, 6, Appat.VER, 1, Appat.ASTICOTS, 1).fond = 2;
        BROCHET.vit(Eau.RIVIERE, Eau.LAC, Eau.MARAIS).mange(Appat.VIF, 8, Appat.CUILLERE, 4, Appat.LEURRE, 4).saute = true;
        BROCHET.fond = 2;
        ANGUILLE.vit(Eau.RIVIERE, Eau.MARAIS, Eau.LAC).mange(Appat.VER, 5, Appat.VIF, 1).nuit = true;
        SILURE.vit(Eau.RIVIERE, Eau.LAC).mange(Appat.VIF, 9, Appat.VER, 1).nuit = true;
        SILURE.fond = 4;
        CARPE_A_DEUX_TETES.vit(Eau.LAC, Eau.MARE, Eau.MARAIS, Eau.RIVIERE).mange(Appat.PATE, 5, Appat.VER, 2).mutant = true;
        CARPE_A_DEUX_TETES.fond = 2;
        BROCHET_ECORCHE.vit(Eau.LAC, Eau.MARAIS, Eau.RIVIERE).mange(Appat.VIF, 6, Appat.LEURRE, 3, Appat.CUILLERE, 2).mutant = BROCHET_ECORCHE.nuit = BROCHET_ECORCHE.saute = true;
        BROCHET_ECORCHE.fond = 2;
        POISSON_AVEUGLE.vit(Eau.GROTTE).mange(Appat.VER, 5, Appat.ASTICOTS, 4, Appat.PATE, 1).mutant = true;
        ECREVISSE.vit(Eau.RIVIERE, Eau.LAC, Eau.MARE, Eau.MARAIS);
    }

    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    public static Espece de(int i) {
        return i < 0 || i >= values().length ? null : values()[i];
    }

    public static Espece de(net.minecraft.world.item.ItemStack s) {
        net.minecraft.resources.ResourceLocation id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem());
        if (id.getNamespace().equals(fr.pandoramc.PandoraMC.MODID)) for (Espece e : values()) if (e.id().equals(id.getPath())) return e;
        return null;
    }

    public int gout(Appat a) {
        return gouts.getOrDefault(a, 0);
    }

    /** L'appât préféré, pour le carnet. */
    public Appat prefere() {
        return gouts.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(Appat.NU);
    }

    /** Un poids au hasard : les gros sont rares. */
    public int poids(RandomSource r, float chance) {
        double k = Math.pow((r.nextDouble() + r.nextDouble() + r.nextDouble()) / 3, 1.2 / Math.max(0.3, chance));
        return (int) Math.round(min * Math.pow(max / (double) min, k));
    }

    /** Longueur en millimètres pour ce poids. */
    public int longueur(int grammes, RandomSource r) {
        return (int) (10 * cm * Math.cbrt(grammes / (double) max) * (0.96 + 0.08 * r.nextDouble()));
    }

    /** Chance qu'il soit là et qu'il ait faim à cette heure (0 à 24000), par rapport aux autres. */
    public float faim(long heure, boolean pluie) {
        boolean noir = heure > 13000 && heure < 23000, doux = heure > 22500 || heure < 1500 || heure > 11500 && heure < 13500;
        float f = nuit ? noir ? 1.6F : 0.3F : noir ? 0.55F : 1;
        if (aube) f *= doux ? 1.8F : 0.8F;
        return f * (pluie ? 1.2F : 1);
    }

    /** Longueur dessinée, en blocs : un peu plus que la vraie, pour qu'on le voie. */
    public static float vue(int mm) {
        return Mth.clamp(mm / 1000F * 1.25F + 0.1F, 0.34F, 2.7F);
    }
}
