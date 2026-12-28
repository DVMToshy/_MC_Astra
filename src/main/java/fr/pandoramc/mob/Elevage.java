package fr.pandoramc.mob;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.blessures.Blessure;
import fr.pandoramc.mob.Espece.Accouplement;
import fr.pandoramc.mob.Espece.Etape;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import org.jetbrains.annotations.Nullable;

/**
 * Les animaux d'élevage et leur version mutante : tout ce qui change d'une espèce à l'autre (taille, voix, réglages
 * de base, méthode d'apprivoisement et de reproduction, butin). Le reste est commun : {@link Betail} pour les animaux,
 * {@link BetailMutant} pour les mutants. Pour en ajouter un : une constante ici, ses modèles et ses traductions.
 */
public enum Elevage {
    MOUTON("mouton", "Mouton", "Animal d'élevage, donne de la laine", 0xF0E9DA, 0xE2D6C1, new Forme(0.85F, 1.0F, 0.85F, 0.517F, 1.358F),
            List.of(new Mobs.Variant("Blanc", 0xE8E0CF), new Mobs.Variant("Noir", 0x4A4140), new Mobs.Variant("Tête noire", 0x8A8076),
                    new Mobs.Variant("Brun", 0x76543C),
                    new Mobs.Variant("Gris", 0x9A9693),
                    new Mobs.Variant("Roux", 0xB9804F),
                    new Mobs.Variant("Tacheté", 0xA08D78)),
            new String[] {"blanc", "noir", "tete_noire", "brun", "gris", "roux", "tachete"}, Comportement.PAISIBLE, new Stats(8, 8, 40, 1), new Adopt(120, 30, 2, 60, 60),
            Produit.LAINE, 40, new Voix(() -> SoundEvents.SHEEP_AMBIENT, () -> SoundEvents.SHEEP_HURT, () -> SoundEvents.SHEEP_DEATH, () -> SoundEvents.SHEEP_STEP, 1F),
            new Espece("Bélier", "Brebis", "Agneau", Espece.aliments("herbe"), "du blé, du trèfle ou du foin",
                    List.of(Etape.patienter(15, Espece.ACCROUPI_IMMOBILE, "Accroupis-toi près de lui et ne bouge plus : il viendra te sentir."),
                            Etape.donner(Espece.aliments("herbe"), 2, 5, Espece.ACCROUPI, "Donne-lui 2 fois du blé ou du trèfle, toujours accroupi.",
                                    "Debout, tu lui fais peur : accroupis-toi.")),
                    new Accouplement(Espece.aliments("herbe"), (a, j) -> Betail.troupeau(a, 12) >= 3, "Il lui faut un troupeau : au moins 3 moutons ensemble.",
                            false, 1, "Dans un troupeau d'au moins 3 moutons, donne du blé au bélier et à la brebis."), false),
            new Mutant("mouton_mutant", "Mouton mutant", "Bélier difforme aux crocs de carnassier", new Stats(26, 9, 46, 5), 1.15F),
            List.of(drop("minecraft:mutton", 2, 4, 100), drop("minecraft:leather", 1, 1, 70), drop("pandoramc:laine", 1, 3, 100), drop("pandoramc:os", 1, 2, 60))),

    CHEVRE("chevre", "Chèvre", "Animal d'élevage têtu, donne du lait", 0xA9774A, 0x3A2A22, new Forme(0.75F, 1.1F, 0.95F, 0.517F, 1.358F),
            List.of(new Mobs.Variant("Chamoisée", 0xA9774A), new Mobs.Variant("Blanche", 0xDAD3C4), new Mobs.Variant("Pie", 0x3A3536),
                    new Mobs.Variant("Noire", 0x211D1E),
                    new Mobs.Variant("Tête rousse", 0x8A4526),
                    new Mobs.Variant("Grise", 0x8C8A8A),
                    new Mobs.Variant("Tachetée", 0xC08A5C)),
            new String[] {"chamoisee", "blanche", "pie", "noire", "boer", "grise", "tachetee"}, Comportement.NEUTRE, new Stats(10, 10, 48, 3), new Adopt(120, 30, 2, 60, 60),
            Produit.LAIT, 25, new Voix(() -> SoundEvents.GOAT_AMBIENT, () -> SoundEvents.GOAT_HURT, () -> SoundEvents.GOAT_DEATH, () -> SoundEvents.GOAT_STEP, 1F),
            new Espece("Bouc", "Chèvre", "Chevreau", Espece.aliments("feuillage"), "des feuilles ou de l'herbe",
                    List.of(Etape.donner(Espece.aliments("feuillage"), 2, 5, Espece.TOUJOURS, "Donne-lui 2 fois des feuilles d'arbre ou de l'herbe.", ""),
                            Etape.special(3, "Elle te teste : reste accroupi contre elle et encaisse 3 coups de tête.")),
                    new Accouplement(Espece.aliments("feuillage"), (a, j) -> a.getY() >= j.getY() + 0.9, "Elle doit être perchée : au moins un bloc plus haut que toi.",
                            false, 1, "Quand ils sont perchés au moins un bloc plus haut que toi, donne-leur des feuilles."), false),
            new Mutant("chevre_mutante", "Chèvre mutante", "Quatre cornes, un œil au milieu du front", new Stats(28, 11, 52, 6), 1.15F),
            List.of(drop("minecraft:mutton", 1, 3, 100), drop("minecraft:leather", 1, 1, 80), drop("pandoramc:os", 1, 2, 60), drop("pandoramc:tendons", 1, 1, 40))),

    VACHE("vache", "Vache", "Animal d'élevage, donne du lait", 0xE2DCD0, 0x2B2728, new Forme(0.98F, 1.5F, 1.3F, 0.922F, 2.421F),
            List.of(new Mobs.Variant("Pie noire", 0xB9B4AC), new Mobs.Variant("Rousse", 0x9A5530), new Mobs.Variant("Brune", 0x5A4334),
                    new Mobs.Variant("Noire", 0x2C2829),
                    new Mobs.Variant("Blanche", 0xE9E1CF),
                    new Mobs.Variant("Pie rouge", 0xB8765A),
                    new Mobs.Variant("Grise", 0xA7A19A),
                    new Mobs.Variant("Bringée", 0x6A3F28)),
            new String[] {"pie_noire", "rousse", "brune", "noire", "blanche", "pie_rouge", "grise", "bringee"}, Comportement.PAISIBLE, new Stats(20, 9, 40, 4), new Adopt(120, 45, 1, 90, 90),
            Produit.LAIT, 20, new Voix(() -> SoundEvents.COW_AMBIENT, () -> SoundEvents.COW_HURT, () -> SoundEvents.COW_DEATH, () -> SoundEvents.COW_STEP, 1F),
            new Espece("Taureau", "Vache", "Veau", Espece.aliments("herbe"), "du blé, du trèfle ou du foin",
                    List.of(Etape.donner(Espece.aliments("herbe"), 3, 8, Espece.TOUJOURS, "Donne-lui 3 fois du blé, du trèfle ou du foin, sans te presser.", ""),
                            Etape.caresser(4, 2, Betail::surLeFlanc, "Caresse-la 4 fois, main vide, en te tenant sur son flanc.",
                                    "Pas devant ni derrière elle : mets-toi sur son flanc.")),
                    new Accouplement(Espece.aliments("herbe"), Espece.JOUR.et((a, j) -> a.level().getBlockState(a.blockPosition().below()).is(Blocks.GRASS_BLOCK)),
                            "Il lui faut un pré : de l'herbe sous ses pattes, en plein jour.", false, 1,
                            "De jour, sur de l'herbe, donne du blé ou du foin au taureau et à la vache."), false),
            new Mutant("vache_mutante", "Vache mutante", "Deux têtes, les côtes à nu", new Stats(60, 10, 44, 9), 1.1F),
            List.of(drop("pandoramc:boeuf_cru", 3, 6, 100), drop("minecraft:leather", 1, 3, 100), drop("pandoramc:os", 2, 3, 80), drop("pandoramc:tendons", 1, 2, 50))),

    COCHON("cochon", "Cochon", "Animal d'élevage, fouille le sol", 0xDDA193, 0xCC7C74, new Forme(0.85F, 0.85F, 0.6F, 0.360F, 0.945F),
            List.of(new Mobs.Variant("Rose", 0xDDA193), new Mobs.Variant("Tacheté", 0x8E6F6A), new Mobs.Variant("Noir", 0x453C3D),
                    new Mobs.Variant("Roux", 0xA4583A),
                    new Mobs.Variant("Ceinturé", 0x8A605A),
                    new Mobs.Variant("Gris", 0x8A8182),
                    new Mobs.Variant("Brun", 0x6E4E3A)),
            new String[] {"rose", "tachete", "noir", "roux", "ceinture", "gris", "brun"}, Comportement.PAISIBLE, new Stats(12, 8, 42, 3), new Adopt(90, 30, 5, 60, 60),
            Produit.RIEN, 0, new Voix(() -> SoundEvents.PIG_AMBIENT, () -> SoundEvents.PIG_HURT, () -> SoundEvents.PIG_DEATH, () -> SoundEvents.PIG_STEP, 1F),
            new Espece("Verrat", "Truie", "Porcelet", Espece.aliments("racines"), "des légumes, des pommes ou du pain",
                    List.of(Etape.jeter(Espece.aliments("racines"), 3, "Jette-lui 3 légumes par terre : il aime fouiller pour manger."),
                            Etape.caresser(5, 1, Espece.TOUJOURS, "Gratte-lui le dos 5 fois, main vide.", "")),
                    new Accouplement(Espece.aliments("racines"), Espece.PRES_DE_L_EAU, "Il lui faut de l'eau tout près pour se vautrer.",
                            false, 3, "Près de l'eau, donne un légume au verrat et à la truie."), false),
            new Mutant("cochon_mutant", "Cochon mutant", "Bossu, défenses énormes", new Stats(36, 9, 48, 7), 1.2F),
            List.of(drop("pandoramc:cotelette_de_porc_crue", 2, 5, 100), drop("minecraft:leather", 1, 1, 60), drop("pandoramc:os", 1, 2, 60))),

    POULE("poule", "Poule", "Volaille, pond des œufs", 0xA55C33, 0xC2352E, new Forme(0.4F, 0.45F, 0.36F, 0.189F, 0.476F),
            List.of(new Mobs.Variant("Rousse", 0xA55C33), new Mobs.Variant("Blanche", 0xE9E3D6), new Mobs.Variant("Noire", 0x2B292E),
                    new Mobs.Variant("Cendrée", 0x8B8F98),
                    new Mobs.Variant("Herminée", 0xC9C4BA),
                    new Mobs.Variant("Coucou", 0x85848A),
                    new Mobs.Variant("Dorée", 0xC99545)),
            new String[] {"rousse", "blanche", "noire", "cendree", "herminee", "coucou", "doree"}, Comportement.PAISIBLE, new Stats(4, 6, 35, 1), new Adopt(90, 15, 5, 30, 40),
            Produit.OEUFS, 15, new Voix(() -> SoundEvents.CHICKEN_AMBIENT, () -> SoundEvents.CHICKEN_HURT, () -> SoundEvents.CHICKEN_DEATH, () -> SoundEvents.CHICKEN_STEP, 1F),
            new Espece("Coq", "Poule", "Poussin", Espece.aliments("graines"), "des graines",
                    List.of(Etape.jeter(Espece.aliments("graines"), 4, "Jette-lui 4 fois des graines par terre."),
                            Etape.caresser(1, 0, Espece.ACCROUPI, "Accroupis-toi et attrape-la en douceur, main vide.", "Accroupis-toi, sinon elle se sauve.")),
                    new Accouplement(Espece.aliments("graines"), (a, j) -> Betail.nid(a), "Il lui faut un nid : une botte de foin à moins de 3 blocs.",
                            true, 2, "Avec une botte de foin tout près pour le nid, donne des graines au coq et à la poule. Elle couve ensuite ses œufs."), false),
            new Mutant("poule_mutante", "Poule mutante", "Déplumée, le bec plein de dents", new Stats(14, 8, 50, 4), 1.9F),
            List.of(drop("pandoramc:poulet_cru", 1, 1, 100), drop("minecraft:feather", 1, 3, 100))),

    DINDON("dindon", "Dindon", "Grosse volaille, fait la roue", 0x5E4630, 0xC4332D, new Forme(0.6F, 0.95F, 0.8F, 0.378F, 0.951F),
            List.of(new Mobs.Variant("Bronze", 0x5E4630), new Mobs.Variant("Blanc", 0xE6E0D4),
                    new Mobs.Variant("Noir", 0x2A272D),
                    new Mobs.Variant("Ardoise", 0x737E8C),
                    new Mobs.Variant("Roux", 0x7E3A22)),
            new String[] {"bronze", "blanc", "noir", "ardoise", "roux"}, Comportement.NEUTRE, new Stats(8, 7, 38, 2), new Adopt(90, 20, 4, 40, 50),
            Produit.OEUFS, 40, new Voix(() -> SoundEvents.CHICKEN_AMBIENT, () -> SoundEvents.CHICKEN_HURT, () -> SoundEvents.CHICKEN_DEATH, () -> SoundEvents.CHICKEN_STEP, 0.6F),
            new Espece("Dindon", "Dinde", "Dindonneau", Espece.aliments("graines"), "des graines",
                    List.of(Etape.special(4, "Reste près de lui, debout. Dès qu'il glougloute, réponds-lui en t'accroupissant (4 fois)."),
                            Etape.donner(Espece.aliments("graines"), 2, 4, Espece.TOUJOURS, "Donne-lui 2 fois des graines ou du maïs dans la main.", "")),
                    new Accouplement(Espece.aliments("graines"), (a, j) -> Betail.parade(a), "Attends que le dindon fasse la roue.",
                            true, 2, "Le dindon fait la roue près d'une dinde, en plein jour. Juste après, donne des graines aux deux. Elle couve ensuite ses œufs."), false),
            new Mutant("dindon_mutant", "Dindon mutant", "La queue en os, le cou couvert de pustules", new Stats(22, 9, 48, 5), 1.35F),
            List.of(drop("pandoramc:poulet_cru", 2, 4, 100), drop("minecraft:feather", 2, 5, 100), drop("pandoramc:os", 1, 1, 40)));

    /** Boîte de collision, hauteur des yeux, et blocs parcourus par cycle de marche et de course (donnés par le script des modèles). */
    public record Forme(float largeur, float hauteur, float yeux, float marche, float course) {}

    /** Vie (PV), vitesses de marche et de course (dixièmes de bloc par seconde), dégâts. */
    public record Stats(int vie, int marche, int course, int morsure) {}

    /** Durées en minutes, voir {@link Adoption#reglages}. */
    public record Adopt(int faim, int gestation, int petits, int croissance, int repos) {}

    public record Voix(Supplier<SoundEvent> cri, Supplier<SoundEvent> blesse, Supplier<SoundEvent> mort, Supplier<SoundEvent> pas, float hauteur) {}

    public record Mutant(String id, String nom, String desc, Stats stats, float grandeur) {
        private boolean feminin() {
            return id.endsWith("mutante");
        }

        /** Fichiers des textures, dans l'ordre des {@link #variantes}. */
        public String[] pelages() {
            return new String[] {feminin() ? "mutante" : "mutant", "cendre", "ecorche", "moisi"};
        }

        List<Mobs.Variant> variantes() {
            String e = feminin() ? "e" : "";
            return List.of(new Mobs.Variant("Mutant" + e, 0x8E4344), new Mobs.Variant("Cendré" + e, 0xB9B4AE), new Mobs.Variant("Écorché" + e, 0xB0483C), new Mobs.Variant("Moisi" + e, 0x7A8A54));
        }
    }

    /** Ce qu'il donne vivant, et le nom du réglage qui dit en combien de temps. */
    public enum Produit {
        RIEN(""), LAINE("Laine repousse en"), LAIT("Lait revient en"), OEUFS("Pond un œuf toutes les");

        final String reglage;

        Produit(String reglage) {
            this.reglage = reglage;
        }
    }

    /** Clé du réglage de production, en minutes. */
    static final String PRODUCTION = "production";

    public final String id, nom, desc;
    public final Forme forme;
    /** Les pelages, dans l'ordre : fichiers des textures et noms dans la sauvegarde. */
    public final String[] pelages;
    public final Produit produit;
    public final Voix voix;
    public final Espece espece;
    public final Mutant mutant;
    public final DeferredHolder<EntityType<?>, EntityType<Betail>> type;
    public final DeferredHolder<EntityType<?>, EntityType<BetailMutant>> typeMutant;
    private final DeferredItem<DeferredSpawnEggItem> oeuf, oeufMutant;
    private final List<Mobs.Variant> variantes;
    private final Comportement comportement;
    private final Stats stats;
    private final Adopt adopt;
    private final int minutes, couleur;
    private final List<Butin.Drop> butin;

    Elevage(String id, String nom, String desc, int couleur, int couleur2, Forme forme, List<Mobs.Variant> variantes, String[] pelages, Comportement comportement,
            Stats stats, Adopt adopt, Produit produit, int minutes, Voix voix, Espece espece, Mutant mutant, List<Butin.Drop> butin) {
        this.id = id;
        this.nom = nom;
        this.desc = desc;
        this.couleur = couleur;
        this.forme = forme;
        this.variantes = variantes;
        this.pelages = pelages;
        this.comportement = comportement;
        this.stats = stats;
        this.adopt = adopt;
        this.produit = produit;
        this.minutes = minutes;
        this.voix = voix;
        this.espece = espece;
        this.mutant = mutant;
        this.butin = butin;
        type = Mobs.ENTITIES.register(id, () -> EntityType.Builder.<Betail>of(Betail::new, MobCategory.CREATURE)
                .sized(forme.largeur(), forme.hauteur()).eyeHeight(forme.yeux()).clientTrackingRange(10).build(id));
        typeMutant = Mobs.ENTITIES.register(mutant.id(), () -> EntityType.Builder.<BetailMutant>of(BetailMutant::new, MobCategory.MONSTER)
                .sized(forme.largeur(), forme.hauteur()).eyeHeight(forme.yeux()).clientTrackingRange(10).build(mutant.id()));
        oeuf = PandoraMC.ITEMS.register(id + "_spawn_egg", () -> new DeferredSpawnEggItem(type, couleur, couleur2, new Item.Properties()));
        oeufMutant = PandoraMC.ITEMS.register(mutant.id() + "_spawn_egg", () -> new DeferredSpawnEggItem(typeMutant, 0x5C4640, 0xD8E63C, new Item.Properties()));
    }

    private static Butin.Drop drop(String item, int min, int max, int chance) {
        return new Butin.Drop(item, min, max, chance, true);
    }

    public boolean volaille() {
        return this == POULE || this == DINDON;
    }

    /** L'espèce de ce type d'entité, animal ou mutant. */
    static Elevage de(EntityType<?> type) {
        for (Elevage e : values()) if (e.type.get() == type || e.typeMutant.get() == type) return e;
        throw new IllegalArgumentException("Pas un animal d'élevage : " + type);
    }

    /** Un item du mod, ou celui de Minecraft si le contenu du mod n'est pas là. */
    static Item item(String mod, Item secours) {
        return BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, mod)).orElse(secours);
    }

    // ---- branchements (appelés par Mobs, Butin et le client) ----

    static List<Mobs.Def> defs() {
        List<Mobs.Def> list = new ArrayList<>();
        for (Elevage e : values()) {
            List<Mobs.Stat> stats = new ArrayList<>(reglages(e.stats, e.volaille() ? "Dégâts du bec" : "Dégâts du coup de tête"));
            if (e.produit != Produit.RIEN) stats.add(new Mobs.Stat(PRODUCTION, e.produit.reglage, "min", 1, 2880, e.minutes, 1));
            stats.addAll(Apparitions.reglages(e == MOUTON || e == POULE ? 4 : 3, 30));
            stats.addAll(Adoption.reglages(e.espece, e.adopt.faim(), e.adopt.gestation(), e.adopt.petits(), e.adopt.croissance(), e.adopt.repos()));
            List<Mobs.Anim> anims = new ArrayList<>(List.of(new Mobs.Anim("idle", "Repos"), new Mobs.Anim("mange", e.volaille() ? "Picore" : e == COCHON ? "Fouille" : "Broute"),
                    new Mobs.Anim("marche", "Marche"), new Mobs.Anim("course", "Course"), new Mobs.Anim("cri", "Cri"), new Mobs.Anim("secoue", "S'ébroue"),
                    new Mobs.Anim("content", "Content"), new Mobs.Anim("morsure", e.volaille() ? "Bec" : "Coup de tête"), new Mobs.Anim("assis", e.volaille() ? "Couve" : "Couché"),
                    new Mobs.Anim("dort", "Dort"), new Mobs.Anim("mort", "Mort")));
            if (e == DINDON) anims.add(2, new Mobs.Anim("roue", "Fait la roue"));
            list.add(new Mobs.Def(e.id, Famille.ELEVAGE, e.nom, e.desc, e.couleur, e.type, e.variantes, anims, stats, Comportement.settings(e.comportement, 10, 8, 4, 5, 12, 16)));
        }
        for (Elevage e : values()) {
            List<Mobs.Anim> anims = List.of(new Mobs.Anim("idle", "Repos"), new Mobs.Anim("mange", "Mange"), new Mobs.Anim("marche", "Marche"), new Mobs.Anim("course", "Course"),
                    new Mobs.Anim("cri", "Cri"), new Mobs.Anim("secoue", "S'ébroue"), new Mobs.Anim("morsure", "Morsure"), new Mobs.Anim("mort", "Mort"));
            list.add(new Mobs.Def(e.mutant.id(), Famille.MUTANT, e.mutant.nom(), e.mutant.desc(), 0x9A3F3B, e.typeMutant, e.mutant.variantes(), anims,
                    reglages(e.mutant.stats(), "Dégâts de morsure"), Comportement.settings(Comportement.AGRESSIF, 18, 14, 5, 6, 12, 32)));
        }
        return list;
    }

    private static List<Mobs.Stat> reglages(Stats s, String coup) {
        return List.of(new Mobs.Stat("vie", "Vie", "PV", 1, 400, s.vie(), 1), new Mobs.Stat("taille", "Taille", "%", 50, 300, 100, 1),
                new Mobs.Stat("marche", "Vitesse de marche", "blocs/s", 2, 40, s.marche(), 10), new Mobs.Stat("course", "Vitesse de course", "blocs/s", 5, 100, s.course(), 10),
                new Mobs.Stat("morsure", coup, "PV", 0, 100, s.morsure(), 1));
    }

    /** Ils apparaissent seuls dans les prés, par petits troupeaux, et ne disparaissent pas : on peut les avoir mis dans un enclos. */
    static Map<String, Apparitions.Regle> regles() {
        Map<String, Apparitions.Regle> map = new LinkedHashMap<>();
        for (Elevage e : values()) {
            int min = e == MOUTON || e == POULE ? 3 : 2;
            map.put(e.id, new Apparitions.Regle(min, min + 1, Apparitions.Milieu.PRE, true));
        }
        return map;
    }

    /** Marque laissée par leurs coups : bleu des cornes et des sabots, coupure du bec, morsure des mutants. */
    static List<Marques.Ligne> marques() {
        List<Marques.Ligne> list = new ArrayList<>();
        for (Elevage e : values()) {
            list.add(new Marques.Ligne(PandoraMC.MODID + ":" + e.id, e.nom, e.volaille() ? Blessure.COUPURE : Blessure.BLEU));
            list.add(new Marques.Ligne(PandoraMC.MODID + ":" + e.mutant.id(), e.mutant.nom(), Blessure.MORSURE));
        }
        return list;
    }

    /** Nombre de couleurs de ce mob dans la version 0.1.509, qui ne le notait pas dans la sauvegarde ; 0 = pas un animal d'élevage. */
    static int couleursAvant(String mob) {
        for (Elevage e : values()) {
            if (e.id.equals(mob)) return e == DINDON ? 2 : 3;
            if (e.mutant.id().equals(mob)) return 1;
        }
        return 0;
    }

    static void attributs(java.util.function.BiConsumer<EntityType<? extends LivingEntity>, AttributeSupplier> put) {
        for (Elevage e : values()) {
            put.accept(e.type.get(), Rat.createAttributes().build());
            put.accept(e.typeMutant.get(), Rat.createAttributes().build());
        }
    }

    public static List<Item> oeufs() {
        List<Item> list = new ArrayList<>();
        for (Elevage e : values()) list.add(e.oeuf.get());
        for (Elevage e : values()) list.add(e.oeufMutant.get());
        return list;
    }

    /** Butin de départ (dépeçage) d'un animal ou de son mutant, ou null. */
    static Butin.@Nullable Entry butin(String mob) {
        for (Elevage e : values()) {
            int coupes = e == VACHE ? 5 : e == POULE ? 2 : 3;
            if (e.id.equals(mob)) return new Butin.Entry(Butin.CORPS_DEF, coupes, e.butin);
            if (e.mutant.id().equals(mob)) {
                int n = e == VACHE ? 4 : e == POULE ? 1 : 2;
                return new Butin.Entry(Butin.CORPS_DEF, coupes, List.of(drop("pandoramc:viande_mutante", 1, n, 100), drop("pandoramc:os", 1, n, 70),
                        drop("pandoramc:oeil", 1, 2, 40), drop("pandoramc:tendons", 1, 2, 40)));
            }
        }
        return null;
    }
}
