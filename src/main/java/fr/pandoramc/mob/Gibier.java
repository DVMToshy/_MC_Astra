package fr.pandoramc.mob;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.blessures.Blessure;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import org.jetbrains.annotations.Nullable;

/**
 * Le gibier : cerf, biche, sanglier, castor et lièvre, et la version mutante de chacun. Bâti sur le rat (mêmes
 * comportements et réglages) ; tout ce qui les distingue est dans {@link Espece}. Les animaux normaux apparaissent
 * seuls autour des joueurs ({@link Apparitions}) et détalent, sauf le sanglier qui charge quand on le blesse.
 * Les mutants attaquent et n'apparaissent pas seuls tant qu'on ne l'a pas réglé dans Systèmes › Mob.
 */
public class Gibier extends Rat {
    /** Ses bruits : blessé, mort, et de temps en temps (null = silencieux). */
    private record Voix(SoundEvent blesse, SoundEvent mort, @Nullable SoundEvent ambiance, float ton) {}

    /**
     * Une espèce. Tailles en blocs, vitesses en dixièmes de bloc par seconde ; {@code pas} et {@code foulee} = distance
     * d'un cycle de marche et de course du modèle ; {@code grandeur} = grossissement du modèle à 100 %.
     */
    public enum Espece {
        CERF("cerf", "Cerf", "Grand gibier des bois, très farouche", 0x8E5A34, 0xD9C9AC, 1.6F, 2.8F, 1.55F, 0.97F, 2.94F, 24, 5, 14, 82),
        BICHE("biche", "Biche", "Gibier des bois, vit en petit groupe", 0xA86C3C, 0xE8DCC4, 1.35F, 2.4F, 1.35F, 0.97F, 2.94F, 18, 3, 14, 80),
        SANGLIER("sanglier", "Sanglier", "Fouille le sol, charge si on le blesse", 0x42362A, 0xC58A7B, 1.5F, 1.55F, 1.6F, 0.71F, 2.12F, 26, 5, 11, 62),
        CASTOR("castor", "Castor", "Vit au bord de l'eau, ronge du bois", 0x6A3A20, 0xE08A28, 0.6F, 0.45F, 1.15F, 0.27F, 0.64F, 10, 2, 7, 32),
        LIEVRE("lievre", "Lièvre", "Petit gibier des prés, très rapide", 0x8F7554, 0xE8DCC4, 0.45F, 0.5F, 1.1F, 0.27F, 1.67F, 5, 1, 8, 74),
        CERF_MUTANT("cerf_mutant", "Cerf mutant", "Charge avec sa ramure déformée", 0x4A382E, 0xFF5A1E, 1.85F, 3.2F, 1.75F, 0.84F, 2.71F, 60, 9, 13, 64),
        BICHE_MUTANT("biche_mutant", "Biche mutante", "Une seconde tête lui pousse au cou", 0x4A382E, 0xC6CE3E, 1.6F, 2.8F, 1.55F, 0.84F, 2.71F, 45, 7, 13, 64),
        SANGLIER_MUTANT("sanglier_mutant", "Sanglier mutant", "Énorme, quatre défenses et une crête d'os", 0x33262A, 0xFF5A1E, 1.9F, 2.0F, 2F, 0.71F, 2.12F, 80, 11, 11, 58),
        CASTOR_MUTANT("castor_mutant", "Castor mutant", "Incisives géantes, queue couverte de lames", 0x402A20, 0xE08A28, 1.0F, 0.75F, 1.9F, 0.27F, 0.64F, 35, 7, 8, 44),
        LIEVRE_MUTANT("lievre_mutant", "Lièvre mutant", "Quatre oreilles, dents de sabre, bondit sur sa proie", 0x4C3E36, 0xFF5A1E, 0.85F, 0.95F, 2.0F, 0.27F, 1.67F, 20, 5, 10, 68);

        public final String id, nom;
        private final String description;
        final int teinte, teinte2, vie, degats, marche, course;
        final float largeur, hauteur, grandeur, pas, foulee;

        Espece(String id, String nom, String description, int teinte, int teinte2, float largeur, float hauteur, float grandeur,
               float pas, float foulee, int vie, int degats, int marche, int course) {
            this.id = id;
            this.nom = nom;
            this.description = description;
            this.teinte = teinte;
            this.teinte2 = teinte2;
            this.largeur = largeur;
            this.hauteur = hauteur;
            this.grandeur = grandeur;
            this.pas = pas;
            this.foulee = foulee;
            this.vie = vie;
            this.degats = degats;
            this.marche = marche;
            this.course = course;
        }

        public boolean mutant() {
            return ordinal() >= CERF_MUTANT.ordinal();
        }

        /** Rayon de l'ombre au sol, avant grossissement. */
        public float ombre() {
            return largeur / grandeur * 0.55F;
        }

        /** L'animal normal dont il est la version mutante (ou lui-même). */
        Espece origine() {
            return values()[ordinal() % CERF_MUTANT.ordinal()];
        }

        private boolean petit() {
            return this == CASTOR || this == LIEVRE;
        }
    }

    /** Un pelage : sa texture (et son nom dans la sauvegarde), son nom dans le menu, une teinte pour le reconnaître. */
    private record Pelage(String texture, String nom, int teinte) {}

    /** Les couleurs d'une espèce. En ajouter à la fin seulement : les réglages retiennent leur rang. */
    private static List<Pelage> pelages(Espece e) {
        return switch (e) {
            case SANGLIER -> List.of(new Pelage("sauvage", "Sauvage", 0x5A4838), new Pelage("roux", "Roux", 0x9A5426), new Pelage("gris", "Gris", 0x8A8785),
                    new Pelage("noir", "Noir", 0x262324), new Pelage("blond", "Blond", 0xC29A66), new Pelage("tachete", "Tacheté", 0xD8B79C));
            case LIEVRE -> List.of(new Pelage("sauvage", "Sauvage", 0x8F7554), new Pelage("roux", "Roux", 0xB8682C), new Pelage("gris", "Gris", 0x8E8C8A),
                    new Pelage("noir", "Noir", 0x2A2728), new Pelage("blanc", "Blanc", 0xEDEAE4), new Pelage("tachete", "Tacheté", 0xC9A27C));
            default -> List.of(new Pelage(e.mutant() ? "mutant" : "sauvage", e.mutant() ? "Mutant" : "Sauvage", e.teinte));
        };
    }

    private static final Map<Espece, String[]> COULEURS = new EnumMap<>(Espece.class);

    static {
        for (Espece e : Espece.values()) COULEURS.put(e, pelages(e).stream().map(Pelage::texture).toArray(String[]::new));
    }

    /** Les textures d'une espèce, dans l'ordre de ses couleurs. */
    public static String[] couleurs(Espece e) {
        return COULEURS.get(e);
    }

    /** Le sanglier et le lièvre n'avaient qu'une couleur avant la version 3 des réglages. */
    static boolean nouvellesCouleurs(String id) {
        return id.equals(Espece.SANGLIER.id) || id.equals(Espece.LIEVRE.id);
    }

    private static final Map<String, Espece> PAR_ID = new LinkedHashMap<>();
    private static final Map<Espece, DeferredHolder<EntityType<?>, EntityType<Gibier>>> TYPES = new EnumMap<>(Espece.class);
    private static final Map<Espece, DeferredItem<DeferredSpawnEggItem>> OEUFS = new EnumMap<>(Espece.class);

    static {
        for (Espece e : Espece.values()) {
            PAR_ID.put(e.id, e);
            // La taille de la boîte est divisée par le grossissement, que l'attribut « scale » rajoute.
            DeferredHolder<EntityType<?>, EntityType<Gibier>> type = Mobs.ENTITIES.register(e.id, () -> EntityType.Builder
                    .of(Gibier::new, e.mutant() ? MobCategory.MONSTER : MobCategory.CREATURE)
                    .sized(e.largeur / e.grandeur, e.hauteur / e.grandeur)
                    .eyeHeight(e.hauteur / e.grandeur * 0.85F)
                    .clientTrackingRange(10)
                    .build(e.id));
            TYPES.put(e, type);
            OEUFS.put(e, PandoraMC.ITEMS.register(e.id + "_spawn_egg",
                    () -> new DeferredSpawnEggItem(type, e.teinte, e.teinte2, new Item.Properties())));
        }
    }

    public static EntityType<Gibier> type(Espece e) {
        return TYPES.get(e).get();
    }

    static List<DeferredSpawnEggItem> oeufs() {
        return OEUFS.values().stream().map(Supplier::get).toList();
    }

    public static void oeufs(java.util.function.Consumer<net.minecraft.world.level.ItemLike> sortie) {
        oeufs().forEach(sortie);
    }

    // ---- ce que chaque système du mod doit savoir d'eux ----

    /** Leurs lignes dans le menu Mob. */
    static List<Mobs.Def> defs() {
        List<Mobs.Def> defs = new ArrayList<>();
        for (Espece e : Espece.values()) {
            String sol = switch (e.origine()) {
                case SANGLIER -> "Fouille";
                case CASTOR, LIEVRE -> "Mange";
                default -> "Broute";
            };
            String debout = switch (e.origine()) {
                case CASTOR -> "Ronge";
                case LIEVRE -> "Se dresse";
                default -> "Alerte";
            };
            int apparition = switch (e) {
                case CERF -> 1;
                case BICHE -> 4;
                case SANGLIER, LIEVRE -> 3;
                case CASTOR -> 2;
                default -> 0;
            };
            List<Mobs.Stat> stats = new ArrayList<>(List.of(
                    new Mobs.Stat("vie", "Vie", "PV", 1, 1000, e.vie, 1),
                    new Mobs.Stat("taille", "Taille", "%", 50, 400, 100, 1),
                    new Mobs.Stat("marche", "Vitesse de marche", "blocs/s", 2, 40, e.marche, 10),
                    new Mobs.Stat("course", "Vitesse de course", "blocs/s", 5, 120, e.course, 10),
                    new Mobs.Stat("morsure", "Dégâts", "PV", 0, 100, e.degats, 1)));
            stats.addAll(Apparitions.reglages(apparition, e.petit() ? 8 : 12));
            defs.add(new Mobs.Def(e.id, e.mutant() ? Famille.MUTANT : Famille.GIBIER, e.nom, e.description, e.teinte, TYPES.get(e),
                    pelages(e).stream().map(p -> new Mobs.Variant(p.nom(), p.teinte())).toList(),
                    List.of(new Mobs.Anim("idle", "Repos"), new Mobs.Anim("cherche", sol), new Mobs.Anim("renifle", debout),
                            new Mobs.Anim("marche", "Marche"), new Mobs.Anim("course", "Course"), new Mobs.Anim("morsure", "Attaque"),
                            new Mobs.Anim("mort", "Mort")),
                    List.copyOf(stats), comportement(e)));
        }
        return defs;
    }

    private static List<Comportement.Setting> comportement(Espece e) {
        if (e.mutant()) return Comportement.settings(Comportement.AGRESSIF, 22, 16, 6, 8, 12, 36);
        return switch (e) {
            case SANGLIER -> Comportement.settings(Comportement.NEUTRE, 16, 14, 6, 8, 16, 24);
            case CASTOR -> Comportement.settings(Comportement.FUYANT, 14, 14, 7, 6, 14, 24);
            case LIEVRE -> Comportement.settings(Comportement.FUYANT, 16, 20, 8, 8, 24, 24);
            default -> Comportement.settings(Comportement.FUYANT, 26, 22, 14, 14, 30, 40);
        };
    }

    /** Où ils apparaissent, et à combien. */
    static Map<String, Apparitions.Regle> regles() {
        Map<String, Apparitions.Regle> regles = new LinkedHashMap<>();
        for (Espece e : Espece.values()) {
            regles.put(e.id, switch (e.origine()) {
                case BICHE -> new Apparitions.Regle(2, 4, Apparitions.Milieu.FORET);
                case SANGLIER -> new Apparitions.Regle(1, 3, Apparitions.Milieu.FORET);
                case CASTOR -> new Apparitions.Regle(1, 2, Apparitions.Milieu.EAU);
                case LIEVRE -> new Apparitions.Regle(1, 2, Apparitions.Milieu.PRE);
                default -> new Apparitions.Regle(1, 1, Apparitions.Milieu.FORET);
            });
        }
        return regles;
    }

    /** Ce qu'on récupère en les dépeçant. */
    static Map<String, Butin.Entry> butins() {
        Map<String, Butin.Entry> butins = new LinkedHashMap<>();
        for (Espece e : Espece.values()) {
            boolean mutant = e.mutant(), petit = e.origine().petit();
            String nom = e.origine() == Espece.BICHE ? "cerf" : e.origine().id;
            List<Butin.Drop> drops = new ArrayList<>();
            if (mutant) drops.add(Butin.skin("viande_mutante", petit ? 1 : 2, petit ? 2 : 4, 100));
            else drops.add(Butin.skin("viande_de_" + nom, petit ? 1 : 2, petit ? 2 : 4, 100));
            drops.add(Butin.skin("peau_de_" + nom, 1, petit ? 1 : 2, mutant ? 60 : 100));
            drops.add(Butin.skin("os", 1, petit ? 1 : 3, petit ? 40 : 80));
            if (!petit) drops.add(Butin.skin("tendons", 1, 2, 50));
            if (!mutant && (e.origine() == Espece.SANGLIER || e.origine() == Espece.CASTOR)) drops.add(Butin.GRAISSE);
            switch (e.origine()) {
                case CERF -> drops.add(Butin.skin("bois_de_cerf", 1, mutant ? 1 : 2, 100));
                case SANGLIER -> drops.add(Butin.skin("defense_de_sanglier", 1, mutant ? 4 : 2, 80));
                case CASTOR -> drops.add(Butin.skin("queue_de_castor", 1, 1, 100));
                case LIEVRE -> drops.add(Butin.skin("patte_de_lievre", 1, 2, 50));
                default -> { }
            }
            butins.put(e.id, new Butin.Entry(Butin.CORPS_DEF * (petit ? 1 : 2), petit ? 3 : 5, drops));
        }
        return butins;
    }

    /** La marque que leurs coups laissent sur la peau. */
    static List<Marques.Ligne> marques() {
        List<Marques.Ligne> lignes = new ArrayList<>();
        for (Espece e : Espece.values()) {
            int marque = switch (e.origine()) {
                case CERF, SANGLIER -> Blessure.COUPURE;
                case BICHE -> e.mutant() ? Blessure.MORSURE : Blessure.BLEU;
                default -> Blessure.MORSURE;
            };
            lignes.add(new Marques.Ligne(PandoraMC.MODID + ":" + e.id, e.nom, marque));
        }
        return lignes;
    }

    // ---- l'animal ----

    /** Au repos : la tête au sol deux fois sur trois, sinon il se redresse et guette. L'attaque n'est pas spontanée. */
    private static final Geste[] GESTES = {new Geste("cherche", 100), new Geste("cherche", 100), new Geste("renifle", 70), new Geste("morsure", 21)};
    private static final int ATTAQUE = 3;

    public Gibier(EntityType<? extends Gibier> type, Level level) {
        super(type, level);
        xpReward = espece().mutant() ? 5 : 2;
        if (espece().origine() == Espece.CASTOR) {
            setPathfindingMalus(PathType.WATER, 0F);
            setPathfindingMalus(PathType.WATER_BORDER, 0F);
        }
    }

    static AttributeSupplier.Builder attributs() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.ATTACK_DAMAGE, 3.0)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.STEP_HEIGHT, 1.0);
    }

    static void attributs(net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent event) {
        for (Espece e : Espece.values()) event.put(type(e), attributs().build());
    }

    /** Lue dans son type : le constructeur du rat en a besoin avant que nos champs existent. */
    public Espece espece() {
        return PAR_ID.get(BuiltInRegistries.ENTITY_TYPE.getKey(getType()).getPath());
    }

    @Override
    public String id() {
        return espece().id;
    }

    @Override
    public String[] colors() {
        return couleurs(espece());
    }

    @Override
    public Geste[] gestes() {
        return GESTES;
    }

    @Override
    protected int gestesLibres() {
        return ATTAQUE;
    }

    @Override
    protected int gesteChance() {
        return 60;
    }

    @Override
    public float grandeur() {
        return espece().grandeur;
    }

    @Override
    public float walkCycle() {
        return espece().pas;
    }

    /** Au-delà de 5 blocs par seconde, Minecraft ne compte plus la distance : on raccourcit la foulée d'autant. */
    @Override
    public float runCycle() {
        double vitesse = getDeltaMovement().horizontalDistance() * 20;
        return espece().foulee * (float) Math.min(1, 5 / Math.max(5, vitesse));
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        showGeste(ATTAQUE);
        boolean touche = super.doHurtTarget(target);
        if (touche) playSound(espece().mutant() ? SoundEvents.HOGLIN_ATTACK : SoundEvents.GOAT_RAM_IMPACT, 0.8F, getVoicePitch());
        return touche;
    }

    /** Ramure, queue et cou dépassent de sa boîte. */
    @Override
    public AABB getBoundingBoxForCulling() {
        double s = getScale();
        return espece().origine().petit() ? getBoundingBox().inflate(0.6 * s) : getBoundingBox().inflate(1.2 * s, 0.9 * s, 1.2 * s);
    }

    // ---- bruits ----

    private Voix voix() {
        Espece e = espece();
        if (e.mutant()) {
            return switch (e.origine()) {
                case SANGLIER -> new Voix(SoundEvents.HOGLIN_HURT, SoundEvents.HOGLIN_DEATH, SoundEvents.HOGLIN_AMBIENT, 0.8F);
                case CASTOR, LIEVRE -> new Voix(SoundEvents.ZOGLIN_HURT, SoundEvents.ZOGLIN_DEATH, SoundEvents.ZOGLIN_AMBIENT, 1.6F);
                default -> new Voix(SoundEvents.ZOGLIN_HURT, SoundEvents.ZOGLIN_DEATH, SoundEvents.ZOGLIN_AMBIENT, 0.7F);
            };
        }
        return switch (e) {
            case SANGLIER -> new Voix(SoundEvents.PIG_HURT, SoundEvents.PIG_DEATH, SoundEvents.PIG_AMBIENT, 0.65F);
            case CASTOR -> new Voix(SoundEvents.FOX_HURT, SoundEvents.FOX_DEATH, null, 1.1F);
            case LIEVRE -> new Voix(SoundEvents.RABBIT_HURT, SoundEvents.RABBIT_DEATH, null, 0.9F);
            case CERF -> new Voix(SoundEvents.GOAT_HURT, SoundEvents.GOAT_DEATH, null, 0.6F);
            default -> new Voix(SoundEvents.GOAT_HURT, SoundEvents.GOAT_DEATH, null, 0.95F);
        };
    }

    @Override
    protected @Nullable SoundEvent getAmbientSound() {
        return voix().ambiance();
    }

    @Override
    public int getAmbientSoundInterval() {
        return 240;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return voix().blesse();
    }

    @Override
    protected SoundEvent getDeathSound() {
        return voix().mort();
    }

    @Override
    public float getVoicePitch() {
        return voix().ton() + (random.nextFloat() - 0.5F) * 0.15F;
    }

    /** On entend marcher les gros. */
    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        if (!espece().petit()) playSound(state.getSoundType(level(), pos, this).getStepSound(), 0.15F, 0.9F);
    }
}
