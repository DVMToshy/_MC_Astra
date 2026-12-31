package fr.pandoramc.mob;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ServerLevelAccessor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jetbrains.annotations.Nullable;

/**
 * Système Mob : les monstres du mod et leurs réglages (vie, dégâts, vitesse…), modifiables en jeu
 * dans le menu Systèmes › Mob. Les réglages sont gardés dans la sauvegarde du monde et appliqués
 * tout de suite aux monstres déjà présents.
 * Pour ajouter un monstre : son entité, son œuf, puis une ligne dans {@link #DEFS}, avec sa {@link Famille}.
 */
public final class Mobs {
    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, PandoraMC.MODID);

    /** Sons du mod (fichiers dans assets/pandoramc/sounds, déclarés dans sounds.json). */
    public static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, PandoraMC.MODID);

    // Sons du Fossoyeur, créés avec elevenlabs.io.
    public static final DeferredHolder<SoundEvent, SoundEvent> FOSSOYEUR_BREATH = sound("mob.fossoyeur.souffle");
    public static final DeferredHolder<SoundEvent, SoundEvent> FOSSOYEUR_GROWL = sound("mob.fossoyeur.grognement");
    public static final DeferredHolder<SoundEvent, SoundEvent> FOSSOYEUR_ROAR = sound("mob.fossoyeur.rugissement");
    public static final DeferredHolder<SoundEvent, SoundEvent> FOSSOYEUR_CLAW = sound("mob.fossoyeur.griffe");
    public static final DeferredHolder<SoundEvent, SoundEvent> FOSSOYEUR_HURT = sound("mob.fossoyeur.blessure");
    public static final DeferredHolder<SoundEvent, SoundEvent> FOSSOYEUR_DEATH = sound("mob.fossoyeur.mort");
    public static final DeferredHolder<SoundEvent, SoundEvent> FOSSOYEUR_STEP = sound("mob.fossoyeur.pas");
    // Sons du Veilleur (« le Sombre ») : identité sonore psychique, faite avec ElevenLabs.
    public static final DeferredHolder<SoundEvent, SoundEvent> VEILLEUR_MURMURE = sound("mob.veilleur.murmure");
    public static final DeferredHolder<SoundEvent, SoundEvent> VEILLEUR_DETECTION = sound("mob.veilleur.detection");
    public static final DeferredHolder<SoundEvent, SoundEvent> VEILLEUR_GUTTURAL = sound("mob.veilleur.guttural");
    public static final DeferredHolder<SoundEvent, SoundEvent> VEILLEUR_AGRESSIF = sound("mob.veilleur.agressif");
    public static final DeferredHolder<SoundEvent, SoundEvent> VEILLEUR_DISPARITION = sound("mob.veilleur.disparition");
    public static final DeferredHolder<SoundEvent, SoundEvent> VEILLEUR_PAS = sound("mob.veilleur.pas");

    /** Choc du défibrillateur, créé avec ElevenLabs. */
    public static final DeferredHolder<SoundEvent, SoundEvent> SIPHON_COULE = sound("siphon.coule");
    public static final DeferredHolder<SoundEvent, SoundEvent> SIPHON_VIDE = sound("siphon.vide");
    public static final DeferredHolder<SoundEvent, SoundEvent> SIPHON_PLEIN = sound("siphon.plein");
    public static final DeferredHolder<SoundEvent, SoundEvent> DEFIBRILLATEUR_DECHARGE = sound("defibrillateur.decharge");
    /** Bon et mauvais code tapés sur un digicode. */
    public static final DeferredHolder<SoundEvent, SoundEvent> DIGICODE_REUSSITE = sound("digicode.reussite");
    public static final DeferredHolder<SoundEvent, SoundEvent> DIGICODE_ECHEC = sound("digicode.echec");
    /** Trappe de bunker : le volant grince, les verrous rentrent, le couvercle se lève, il retombe. */
    public static final DeferredHolder<SoundEvent, SoundEvent> TRAPPE_VOLANT = sound("trappe.volant"), TRAPPE_VERROU = sound("trappe.verrou"),
            TRAPPE_LEVE = sound("trappe.leve"), TRAPPE_CLAQUE = sound("trappe.claque");

    private static DeferredHolder<SoundEvent, SoundEvent> sound(String name) {
        return SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(
                ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, name)));
    }

    // --- Fossoyeur ---

    public static final DeferredHolder<EntityType<?>, EntityType<Fossoyeur>> FOSSOYEUR =
            ENTITIES.register(Fossoyeur.ID, () -> EntityType.Builder.of(Fossoyeur::new, MobCategory.MONSTER)
                    .sized(1.3F, 1.5F)
                    .eyeHeight(1.15F)
                    .clientTrackingRange(10)
                    .build(Fossoyeur.ID));

    public static final DeferredItem<DeferredSpawnEggItem> FOSSOYEUR_EGG =
            PandoraMC.ITEMS.register("fossoyeur_spawn_egg",
                    () -> new DeferredSpawnEggItem(FOSSOYEUR, 0x3B3435, 0x9A3F3B, new Item.Properties()));

    // --- Rat ---

    public static final DeferredHolder<EntityType<?>, EntityType<Rat>> RAT =
            ENTITIES.register(Rat.ID, () -> EntityType.Builder.of(Rat::new, MobCategory.CREATURE)
                    .sized(0.3F, 0.18F)
                    .eyeHeight(0.1F)
                    .clientTrackingRange(8)
                    .build(Rat.ID));

    public static final DeferredItem<DeferredSpawnEggItem> RAT_EGG =
            PandoraMC.ITEMS.register("rat_spawn_egg",
                    () -> new DeferredSpawnEggItem(RAT, 0x4A4343, 0xD9908A, new Item.Properties()));

    // --- Mulot ---

    public static final DeferredHolder<EntityType<?>, EntityType<Mulot>> MULOT =
            ENTITIES.register(Mulot.ID, () -> EntityType.Builder.of(Mulot::new, MobCategory.CREATURE)
                    .sized(0.16F, 0.1F)
                    .eyeHeight(0.06F)
                    .clientTrackingRange(8)
                    .build(Mulot.ID));

    public static final DeferredItem<DeferredSpawnEggItem> MULOT_EGG =
            PandoraMC.ITEMS.register("mulot_spawn_egg",
                    () -> new DeferredSpawnEggItem(MULOT, 0x7A5A42, 0xE0A39C, new Item.Properties()));

    // --- Raton laveur ---

    public static final DeferredHolder<EntityType<?>, EntityType<RatonLaveur>> RATON_LAVEUR =
            ENTITIES.register(RatonLaveur.ID, () -> EntityType.Builder.of(RatonLaveur::new, MobCategory.CREATURE)
                    .sized(0.5F, 0.32F)
                    .eyeHeight(0.2F)
                    .clientTrackingRange(8)
                    .build(RatonLaveur.ID));

    public static final DeferredItem<DeferredSpawnEggItem> RATON_LAVEUR_EGG =
            PandoraMC.ITEMS.register("raton_laveur_spawn_egg",
                    () -> new DeferredSpawnEggItem(RATON_LAVEUR, 0x7A6E62, 0x1E1B1A, new Item.Properties()));

    // --- Chenille ---

    public static final DeferredHolder<EntityType<?>, EntityType<Chenille>> CHENILLE =
            ENTITIES.register(Chenille.ID, () -> EntityType.Builder.of(Chenille::new, MobCategory.CREATURE)
                    .sized(0.5F, 0.28F)
                    .eyeHeight(0.15F)
                    .clientTrackingRange(8)
                    .build(Chenille.ID));

    public static final DeferredItem<DeferredSpawnEggItem> CHENILLE_EGG =
            PandoraMC.ITEMS.register("chenille_spawn_egg",
                    () -> new DeferredSpawnEggItem(CHENILLE, 0x6B7A35, 0xC8702F, new Item.Properties()));

    // --- Veilleur ---

    public static final DeferredHolder<EntityType<?>, EntityType<Veilleur>> VEILLEUR =
            ENTITIES.register(Veilleur.ID, () -> EntityType.Builder.of(Veilleur::new, MobCategory.MONSTER)
                    .sized(0.9F, 2.9F)
                    .eyeHeight(2.55F)
                    .clientTrackingRange(10)
                    .build(Veilleur.ID));

    public static final DeferredItem<DeferredSpawnEggItem> VEILLEUR_EGG =
            PandoraMC.ITEMS.register("veilleur_spawn_egg",
                    () -> new DeferredSpawnEggItem(VEILLEUR, 0x2E241C, 0xD9772B, new Item.Properties()));

    // --- Loups et ours (et leurs mutants) ---

    public static final DeferredHolder<EntityType<?>, EntityType<Loup>> LOUP =
            ENTITIES.register(Loup.ID, () -> EntityType.Builder.of(Loup::new, MobCategory.CREATURE)
                    .sized(0.57F, 0.9F)
                    .eyeHeight(0.78F)
                    .clientTrackingRange(10)
                    .build(Loup.ID));

    public static final DeferredHolder<EntityType<?>, EntityType<Loup>> LOUP_MUTANT =
            ENTITIES.register(Loup.MUTANT, () -> EntityType.Builder.of(Loup::new, MobCategory.MONSTER)
                    .sized(0.57F, 0.9F)
                    .eyeHeight(0.78F)
                    .clientTrackingRange(10)
                    .build(Loup.MUTANT));

    public static final DeferredHolder<EntityType<?>, EntityType<Ours>> OURS =
            ENTITIES.register(Ours.ID, () -> EntityType.Builder.of(Ours::new, MobCategory.CREATURE)
                    .sized(1.15F, 1.2F)
                    .eyeHeight(1.0F)
                    .clientTrackingRange(10)
                    .build(Ours.ID));

    public static final DeferredHolder<EntityType<?>, EntityType<Ours>> OURS_MUTANT =
            ENTITIES.register(Ours.MUTANT, () -> EntityType.Builder.of(Ours::new, MobCategory.MONSTER)
                    .sized(0.9F, 1.2F)
                    .eyeHeight(1.0F)
                    .clientTrackingRange(10)
                    .build(Ours.MUTANT));

    /** Pose l'alpha, qui amène sa meute. Déclaré avant l'œuf simple, qui reste celui du clic du milieu. */
    public static final DeferredItem<DeferredSpawnEggItem> MEUTE_LOUPS_EGG =
            PandoraMC.ITEMS.register("meute_de_loups_spawn_egg",
                    () -> new DeferredSpawnEggItem(LOUP, 0xB9BCC2, 0x3A3B40, meute(Loup.ID, "alpha")));

    public static final DeferredItem<DeferredSpawnEggItem> LOUP_EGG =
            PandoraMC.ITEMS.register("loup_spawn_egg",
                    () -> new DeferredSpawnEggItem(LOUP, 0x74706C, 0xC9BFB0, new Item.Properties()));

    /** Pose l'alpha, qui amène sa meute. Déclaré avant l'œuf simple, qui reste celui du clic du milieu. */
    public static final DeferredItem<DeferredSpawnEggItem> MEUTE_LOUPS_MUTANTS_EGG =
            PandoraMC.ITEMS.register("meute_de_loups_mutants_spawn_egg",
                    () -> new DeferredSpawnEggItem(LOUP_MUTANT, 0x8E8480, 0xB5D23C, meute(Loup.MUTANT, "mutant_alpha")));

    public static final DeferredItem<DeferredSpawnEggItem> LOUP_MUTANT_EGG =
            PandoraMC.ITEMS.register("loup_mutant_spawn_egg",
                    () -> new DeferredSpawnEggItem(LOUP_MUTANT, 0x4A3F3E, 0xB5D23C, new Item.Properties()));

    public static final DeferredItem<DeferredSpawnEggItem> OURS_EGG =
            PandoraMC.ITEMS.register("ours_spawn_egg",
                    () -> new DeferredSpawnEggItem(OURS, 0x5B3E28, 0xA98058, new Item.Properties()));

    public static final DeferredItem<DeferredSpawnEggItem> OURS_MUTANT_EGG =
            PandoraMC.ITEMS.register("ours_mutant_spawn_egg",
                    () -> new DeferredSpawnEggItem(OURS_MUTANT, 0x3E2E28, 0xB5D23C, new Item.Properties()));

    // --- Rat mutant ---

    public static final DeferredHolder<EntityType<?>, EntityType<RatMutant>> RAT_MUTANT =
            ENTITIES.register(RatMutant.ID, () -> EntityType.Builder.of(RatMutant::new, MobCategory.MONSTER)
                    .sized(0.5F, 0.5F)
                    .eyeHeight(0.36F)
                    .clientTrackingRange(10)
                    .build(RatMutant.ID));

    /** En pose huit d'un coup, de quoi former une marée. Déclaré avant l'œuf simple, qui reste celui du clic du milieu. */
    public static final DeferredItem<DeferredSpawnEggItem> NUEE_RATS_EGG =
            PandoraMC.ITEMS.register("nuee_de_rats_mutants_spawn_egg",
                    () -> new DeferredSpawnEggItem(RAT_MUTANT, 0x8A6F68, 0xB5D23C, nuee(7)));

    public static final DeferredItem<DeferredSpawnEggItem> RAT_MUTANT_EGG =
            PandoraMC.ITEMS.register("rat_mutant_spawn_egg",
                    () -> new DeferredSpawnEggItem(RAT_MUTANT, 0x4A3B39, 0xC98A84, new Item.Properties()));

    private static Item.Properties nuee(int autres) {
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        tag.putString("id", PandoraMC.MODID + ":" + RatMutant.ID);
        tag.putInt("Nuee", autres);
        return new Item.Properties().component(net.minecraft.core.component.DataComponents.ENTITY_DATA,
                net.minecraft.world.item.component.CustomData.of(tag));
    }

    private static Item.Properties meute(String id, String alpha) {
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        tag.putString("id", PandoraMC.MODID + ":" + id);
        tag.putString("Couleur", alpha);
        return new Item.Properties().component(net.minecraft.core.component.DataComponents.ENTITY_DATA,
                net.minecraft.world.item.component.CustomData.of(tag));
    }

    // --- Bandit ---

    public static final DeferredHolder<EntityType<?>, EntityType<Bandit>> BANDIT =
            ENTITIES.register(Bandit.ID, () -> EntityType.Builder.of(Bandit::new, MobCategory.MONSTER)
                    .sized(0.6F, 1.8F)
                    .eyeHeight(1.62F)
                    .clientTrackingRange(10)
                    .build(Bandit.ID));

    public static final DeferredItem<DeferredSpawnEggItem> BANDIT_EGG =
            PandoraMC.ITEMS.register("bandit_spawn_egg",
                    () -> new DeferredSpawnEggItem(BANDIT, 0x3A3F36, 0xB0463C, new Item.Properties()));

    // --- Chiens et chats (à adopter), et leurs mutants ---

    public static final DeferredHolder<EntityType<?>, EntityType<Chien>> CHIEN =
            ENTITIES.register(Chien.ID, () -> EntityType.Builder.of(Chien::new, MobCategory.CREATURE)
                    .sized(0.75F, 0.72F)
                    .eyeHeight(0.62F)
                    .clientTrackingRange(10)
                    .build(Chien.ID));

    public static final DeferredItem<DeferredSpawnEggItem> CHIEN_EGG =
            PandoraMC.ITEMS.register("chien_spawn_egg",
                    () -> new DeferredSpawnEggItem(CHIEN, 0x8A6746, 0x2E2723, new Item.Properties()));

    public static final DeferredHolder<EntityType<?>, EntityType<Chat>> CHAT =
            ENTITIES.register(Chat.ID, () -> EntityType.Builder.of(Chat::new, MobCategory.CREATURE)
                    .sized(0.42F, 0.4F)
                    .eyeHeight(0.3F)
                    .clientTrackingRange(10)
                    .build(Chat.ID));

    public static final DeferredItem<DeferredSpawnEggItem> CHAT_EGG =
            PandoraMC.ITEMS.register("chat_spawn_egg",
                    () -> new DeferredSpawnEggItem(CHAT, 0xD2CABC, 0xA0622F, new Item.Properties()));

    public static final DeferredHolder<EntityType<?>, EntityType<ChienMutant>> CHIEN_MUTANT =
            ENTITIES.register(ChienMutant.ID, () -> EntityType.Builder.of(ChienMutant::new, MobCategory.MONSTER)
                    .sized(0.75F, 0.75F)
                    .eyeHeight(0.65F)
                    .clientTrackingRange(10)
                    .build(ChienMutant.ID));

    public static final DeferredItem<DeferredSpawnEggItem> CHIEN_MUTANT_EGG =
            PandoraMC.ITEMS.register("chien_mutant_spawn_egg",
                    () -> new DeferredSpawnEggItem(CHIEN_MUTANT, 0x3B3330, 0xF0431C, new Item.Properties()));

    public static final DeferredHolder<EntityType<?>, EntityType<ChatMutant>> CHAT_MUTANT =
            ENTITIES.register(ChatMutant.ID, () -> EntityType.Builder.of(ChatMutant::new, MobCategory.MONSTER)
                    .sized(0.42F, 0.4F)
                    .eyeHeight(0.3F)
                    .clientTrackingRange(10)
                    .build(ChatMutant.ID));

    public static final DeferredItem<DeferredSpawnEggItem> CHAT_MUTANT_EGG =
            PandoraMC.ITEMS.register("chat_mutant_spawn_egg",
                    () -> new DeferredSpawnEggItem(CHAT_MUTANT, 0xA88A84, 0xF2A21C, new Item.Properties()));

    /** Délimiteur de zone : pose les zones anti-spawn (catégories réglées dans Systèmes › Mob). */
    public static final DeferredItem<ZoneWandItem> ZONE_WAND =
            PandoraMC.ITEMS.register("delimiteur_zone", () -> new ZoneWandItem(new Item.Properties()));

    // --- Réglages ---

    /** Réglage spécial : les couleurs qui peuvent apparaître (un bit par couleur). */
    public static final String VARIANTS = "couleurs";
    /** Dans la sauvegarde : combien de couleurs existaient ; celles ajoutées depuis sont permises. */
    private static final String VARIANTS_VUES = "couleursVues";

    /** Un réglage d'un monstre. La valeur est un entier ; {@code div} = 10 quand elle compte des dixièmes. */
    public record Stat(String key, String label, String unit, int min, int max, int def, int div) {}

    /** Une animation qu'on peut regarder dans l'aperçu du menu. */
    public record Anim(String id, String label) {}

    /** Une couleur du monstre : son nom et une teinte pour la reconnaître dans le menu. */
    public record Variant(String name, int color) {
        /** Nom sans accents ni majuscules (« mute »), gardé dans la sauvegarde des zones. */
        public String key() {
            return java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                    .toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
        }
    }

    public record Def(String id, Famille famille, String name, String desc, int color,
                      Supplier<? extends EntityType<? extends LivingEntity>> type,
                      List<Variant> variants, List<Anim> anims, List<Stat> stats,
                      List<Comportement.Setting> ai) {
        public Def {
            // Les mutants s'en prennent à tous les animaux, le loup chasse ; l'ours peut chasser si on le règle.
            if (famille == Famille.MUTANT || famille == Famille.PREDATEUR) {
                List<Comportement.Setting> tous = new java.util.ArrayList<>(ai);
                tous.addAll(Comportement.chasse(!id.equals(Ours.ID), famille == Famille.MUTANT ? 5 : 90));
                ai = List.copyOf(tous);
            }
        }

        public @Nullable Stat stat(String key) {
            for (Stat s : stats) if (s.key().equals(key)) return s;
            for (Comportement.Setting a : ai) if (a.stat().key().equals(key)) return a.stat();
            return null;
        }

        /** Tous les réglages : ceux du monstre puis ceux de son comportement. */
        public List<Stat> all() {
            List<Stat> list = new java.util.ArrayList<>(stats);
            for (Comportement.Setting a : ai) list.add(a.stat());
            return list;
        }

        /** Valeur de base d'un réglage (toutes les couleurs pour {@link #VARIANTS}). */
        public int base(String key) {
            if (key.equals(VARIANTS)) return (1 << variants.size()) - 1;
            Stat s = stat(key);
            return s == null ? 0 : s.def();
        }

        /** Remet une valeur dans ses bornes. */
        public int clamp(String key, int value) {
            if (key.equals(VARIANTS)) {
                int v = value & ((1 << variants.size()) - 1);
                return v == 0 ? 1 : v;
            }
            Stat s = stat(key);
            return s == null ? 0 : Math.max(s.min(), Math.min(s.max(), value));
        }
    }

    /** Ce que le système Mob demande à un monstre du mod. */
    public interface Custom {
        /** Relit ses réglages (vie, vitesse…) et les applique. */
        void applyStats();

        /** Change sa couleur. */
        void setVariant(int variant);

        /** Sa couleur, dans l'ordre de {@link Def#variants()} ; -1 s'il n'en a pas (bandit). */
        default int getVariant() {
            return -1;
        }

        /** Aperçu dans le menu : animation jouée, temps écoulé (en ticks) et couleur. */
        void preview(String anim, float ticks, int variant);

        /** Agrandissement en plus dans l'aperçu, pour un modèle plus petit que sa boîte de collision. */
        default float previewZoom() {
            return 1F;
        }
    }

    @SafeVarargs
    private static List<Stat> stats(List<Stat>... groupes) {
        return java.util.Arrays.stream(groupes).flatMap(List::stream).toList();
    }

    @SafeVarargs
    private static List<Def> defs(List<Def>... groupes) {
        return java.util.Arrays.stream(groupes).flatMap(List::stream).toList();
    }

    public static final List<Def> DEFS = defs(List.of(
            new Def(Fossoyeur.ID, Famille.MONSTRE, "Fossoyeur", "Bête mutante, rapide et hostile", 0x9A3F3B, FOSSOYEUR,
                    List.of(new Variant("Standard", 0x8A4A47), new Variant("Muté", 0x9C8A45),
                            new Variant("Cendré", 0xC4BCBD)),
                    List.of(new Anim("idle", "Repos"), new Anim("marche", "Marche"), new Anim("course", "Course"),
                            new Anim("morsure", "Morsure"), new Anim("griffe", "Griffe"), new Anim("saisie", "Attrape"),
                            new Anim("traine", "Traîne"), new Anim("mort", "Mort")),
                    stats(List.of(
                            new Stat("vie", "Vie", "PV", 1, 1000, 40, 1),
                            new Stat("armure", "Armure", "", 0, 30, 4, 1),
                            new Stat("recul", "Résistance au recul", "%", 0, 100, 50, 1),
                            new Stat("morsure", "Dégâts de morsure", "PV", 0, 200, 8, 1),
                            new Stat("griffe", "Dégâts de griffe", "PV", 0, 200, 6, 1),
                            new Stat("cadence", "Délai entre attaques", "s", 10, 100, 16, 10),
                            new Stat("marche", "Vitesse de marche", "blocs/s", 2, 60, 9, 10),
                            new Stat("course", "Vitesse de course", "blocs/s", 5, 120, 54, 10)),
                            Traine.REGLAGES,
                            // Une maladie ou un effet par couleur : standard, muté, cendré.
                            Contagion.reglages(new Contagion.Base(Contagion.AUCUNE, 30, 10, 1),
                                    new Contagion.Base(Contagion.POISON, 35, 8, 1), new Contagion.Base(Contagion.INFECTION, 40, 10, 1))),
                    Comportement.settings(Comportement.AGRESSIF, 24, 16, 5, 8, 12, 40)),
            new Def(Veilleur.ID, Famille.MONSTRE, "Veilleur", "Grand monstre voûté, attrape et mord à la gorge", 0xB5793F, VEILLEUR,
                    List.of(new Variant("Standard", 0x5C4A3A), new Variant("Noir", 0x26262B)),
                    List.of(new Anim("idle", "Repos"), new Anim("marche", "Marche"), new Anim("course", "Course"),
                            new Anim("griffe", "Griffe"), new Anim("morsure", "Morsure mortelle"), new Anim("mort", "Mort"),
                            new Anim("porte_passe", "Porte"), new Anim("trou_bras", "Trou")),
                    List.of(
                            new Stat("vie", "Vie", "PV", 1, 1000, 80, 1),
                            new Stat("armure", "Armure", "", 0, 30, 6, 1),
                            new Stat("recul", "Résistance au recul", "%", 0, 100, 80, 1),
                            new Stat("griffe", "Dégâts de griffe", "PV", 0, 200, 9, 1),
                            new Stat("cadence", "Délai entre attaques", "s", 10, 100, 20, 10),
                            // Morsure mortelle : il attrape le joueur et le tue. 0 % = jamais.
                            new Stat("morsure_chance", "Morsure mortelle", "%", 0, 100, 30, 1),
                            new Stat("morsure_delai", "Délai entre morsures", "s", 0, 600, 20, 1),
                            new Stat("marche", "Vitesse de marche", "blocs/s", 2, 60, 12, 10),
                            new Stat("course", "Vitesse de course", "blocs/s", 5, 120, 48, 10),
                            // Portes : il ouvre celles qui le séparent de sa proie (pas les portes en fer) et passe dessous ;
                            // sans proie, il franchit parfois celles qui sont restées ouvertes.
                            new Stat("portes", "Franchit les portes", "", 0, 1, 1, 1),
                            // 1 = il passe le bras par un trou d'un bloc dans un mur quand sa proie est juste derrière.
                            new Stat("trous", "Bras par les trous", "", 0, 1, 1, 1)),
                    Comportement.settings(Comportement.AGRESSIF, 28, 16, 5, 8, 12, 48)),
            // Bandit : apparences (créateur de personnage + tenue) et armes réglées à part, voir Bandits.
            new Def(Bandit.ID, Famille.HUMAIN, "Bandit", "Humain hostile, armé (armes à feu TaCZ ou armes blanches)", 0xB0463C, BANDIT,
                    List.of(),
                    List.of(new Anim("idle", "Repos"), new Anim("marche", "Marche"), new Anim("course", "Course")),
                    List.of(
                            new Stat("vie", "Vie", "PV", 1, 1000, 20, 1),
                            new Stat("armure", "Armure", "", 0, 30, 2, 1),
                            new Stat("recul", "Résistance au recul", "%", 0, 100, 0, 1),
                            // Corps à corps : s'ajoute aux dégâts de l'arme blanche tenue.
                            new Stat("poing", "Dégâts corps à corps", "PV", 0, 200, 3, 1),
                            new Stat("cadence", "Délai entre coups", "s", 5, 100, 12, 10),
                            // Armes à feu : % des dégâts normaux de l'arme TaCZ.
                            new Stat("degats_balles", "Dégâts des balles", "%", 0, 500, 100, 1),
                            new Stat("precision", "Précision", "%", 0, 100, 70, 1),
                            new Stat("portee", "Distance de tir", "blocs", 4, 64, 20, 1),
                            new Stat("rafale", "Tirs par rafale", "", 1, 30, 3, 1),
                            new Stat("pause", "Pause entre rafales", "s", 0, 100, 15, 10),
                            new Stat("reaction", "Temps de réaction", "s", 0, 50, 8, 10),
                            new Stat("marche", "Vitesse de marche", "blocs/s", 2, 60, 25, 10),
                            new Stat("course", "Vitesse de course", "blocs/s", 5, 120, 50, 10)),
                    Comportement.settings(Comportement.AGRESSIF, 32, 16, 5, 8, 12, 48)),
            // Loups et ours : dangereux, ils n'apparaissent pas tout seuls au départ (réglable).
            new Def(Loup.ID, Famille.PREDATEUR, "Loup", "Chasse en meute derrière un loup alpha", 0x8C8F96, LOUP,
                    List.of(new Variant("Gris", 0x8A8782), new Variant("Brun", 0x7A5A3E), new Variant("Noir", 0x2C2B2E), new Variant("Alpha", 0xC9CCD2)),
                    List.of(new Anim("idle", "Repos"), new Anim("renifle", "Renifle"), new Anim("hurle", "Hurle"), new Anim("menace", "Menace"), new Anim("marche", "Marche"), new Anim("course", "Course"), new Anim("morsure", "Morsure"), new Anim("mort", "Mort")),
                    stats(List.of(
                            new Stat("vie", "Vie", "PV", 1, 1000, 16, 1),
                            new Stat("armure", "Armure", "", 0, 30, 0, 1),
                            new Stat("recul", "Résistance au recul", "%", 0, 100, 0, 1),
                            new Stat("taille", "Taille", "%", 50, 400, 100, 1),
                            new Stat("morsure", "Dégâts de morsure", "PV", 0, 200, 3, 1),
                            new Stat("cadence", "Délai entre attaques", "s", 5, 100, 16, 10),
                            new Stat("marche", "Vitesse de marche", "blocs/s", 2, 60, 14, 10),
                            new Stat("course", "Vitesse de course", "blocs/s", 5, 120, 58, 10),
                            // Meute : combien de loups l'alpha amène avec lui, et combien attaquent en même temps.
                            new Stat("meute_taille", "Loups amenés par l'alpha", "", 0, 12, 5, 1),
                            new Stat("assaut", "Loups qui attaquent à la fois", "", 1, 12, 2, 1),
                            new Stat("alpha_vie", "Vie de l'alpha", "%", 100, 500, 200, 1),
                            new Stat("alpha_degats", "Morsure de l'alpha", "%", 100, 500, 150, 1),
                            // 0 = la meute reste sans chef.
                            new Stat("succession", "Nouvel alpha après", "min", 0, 60, 5, 1)),
                            Apparitions.reglages(0, 30)),
                    Comportement.settings(Comportement.AGRESSIF, 20, 14, 5, 8, 12, 40)),
            new Def(Loup.MUTANT, Famille.MUTANT, "Loup mutant", "Chasse en meute, sa morsure infecte", 0xB5D23C, LOUP_MUTANT,
                    List.of(new Variant("Mutant", 0x6A5A55), new Variant("Alpha", 0xA89F9C)),
                    List.of(new Anim("idle", "Repos"), new Anim("renifle", "Renifle"), new Anim("hurle", "Hurle"), new Anim("menace", "Menace"), new Anim("marche", "Marche"), new Anim("course", "Course"), new Anim("morsure", "Morsure"), new Anim("mort", "Mort")),
                    stats(List.of(
                            new Stat("vie", "Vie", "PV", 1, 1000, 30, 1),
                            new Stat("armure", "Armure", "", 0, 30, 2, 1),
                            new Stat("recul", "Résistance au recul", "%", 0, 100, 20, 1),
                            new Stat("taille", "Taille", "%", 50, 400, 100, 1),
                            new Stat("morsure", "Dégâts de morsure", "PV", 0, 200, 5, 1),
                            new Stat("cadence", "Délai entre attaques", "s", 5, 100, 14, 10),
                            new Stat("marche", "Vitesse de marche", "blocs/s", 2, 60, 14, 10),
                            new Stat("course", "Vitesse de course", "blocs/s", 5, 120, 60, 10),
                            // Meute : combien de loups l'alpha amène avec lui, et combien attaquent en même temps.
                            new Stat("meute_taille", "Loups amenés par l'alpha", "", 0, 12, 5, 1),
                            new Stat("assaut", "Loups qui attaquent à la fois", "", 1, 12, 2, 1),
                            new Stat("alpha_vie", "Vie de l'alpha", "%", 100, 500, 200, 1),
                            new Stat("alpha_degats", "Morsure de l'alpha", "%", 100, 500, 150, 1),
                            // 0 = la meute reste sans chef.
                            new Stat("succession", "Nouvel alpha après", "min", 0, 60, 5, 1)),
                            Contagion.reglages(new Contagion.Base(Contagion.INFECTION, 25, 10, 1), new Contagion.Base(Contagion.INFECTION, 35, 10, 1)),
                            Apparitions.reglages(0, 45)),
                    Comportement.settings(Comportement.AGRESSIF, 26, 16, 5, 8, 12, 48)),
            new Def(Ours.ID, Famille.PREDATEUR, "Ours", "Solitaire ; se dresse et rugit avant de charger", 0x7A5434, OURS,
                    List.of(new Variant("Brun", 0x6B4A2E), new Variant("Noir", 0x2A2624)),
                    List.of(new Anim("idle", "Repos"), new Anim("renifle", "Renifle"), new Anim("dresse", "Se dresse"), new Anim("marche", "Marche"), new Anim("course", "Course"), new Anim("morsure", "Morsure"), new Anim("griffe", "Griffe"), new Anim("mort", "Mort")),
                    stats(List.of(
                            new Stat("vie", "Vie", "PV", 1, 1000, 60, 1),
                            new Stat("armure", "Armure", "", 0, 30, 4, 1),
                            new Stat("recul", "Résistance au recul", "%", 0, 100, 70, 1),
                            new Stat("taille", "Taille", "%", 50, 400, 100, 1),
                            new Stat("morsure", "Dégâts de morsure", "PV", 0, 200, 9, 1),
                            new Stat("griffe", "Dégâts de griffe", "PV", 0, 200, 7, 1),
                            new Stat("cadence", "Délai entre attaques", "s", 5, 100, 20, 10),
                            new Stat("marche", "Vitesse de marche", "blocs/s", 2, 60, 10, 10),
                            new Stat("course", "Vitesse de course", "blocs/s", 5, 120, 54, 10)),
                            Apparitions.reglages(0, 40)),
                    Comportement.settings(Comportement.AGRESSIF, 16, 12, 5, 8, 12, 36)),
            new Def(Ours.MUTANT, Famille.MUTANT, "Ours mutant", "Énorme et enragé, ses coups infectent", 0x8FA83A, OURS_MUTANT,
                    List.of(new Variant("Mutant", 0x5A4038)),
                    List.of(new Anim("idle", "Repos"), new Anim("renifle", "Renifle"), new Anim("dresse", "Se dresse"), new Anim("marche", "Marche"), new Anim("course", "Course"), new Anim("morsure", "Morsure"), new Anim("griffe", "Griffe"), new Anim("mort", "Mort")),
                    stats(List.of(
                            new Stat("vie", "Vie", "PV", 1, 1000, 120, 1),
                            new Stat("armure", "Armure", "", 0, 30, 8, 1),
                            new Stat("recul", "Résistance au recul", "%", 0, 100, 90, 1),
                            new Stat("taille", "Taille", "%", 50, 400, 100, 1),
                            new Stat("morsure", "Dégâts de morsure", "PV", 0, 200, 13, 1),
                            new Stat("griffe", "Dégâts de griffe", "PV", 0, 200, 14, 1),
                            new Stat("cadence", "Délai entre attaques", "s", 5, 100, 22, 10),
                            new Stat("marche", "Vitesse de marche", "blocs/s", 2, 60, 10, 10),
                            new Stat("course", "Vitesse de course", "blocs/s", 5, 120, 52, 10)),
                            Contagion.reglages(new Contagion.Base(Contagion.INFECTION, 30, 10, 1)),
                            Apparitions.reglages(0, 60)),
                    Comportement.settings(Comportement.AGRESSIF, 22, 16, 5, 8, 12, 44)),
            new Def(RatMutant.ID, Famille.MUTANT, "Rat mutant", "À plusieurs, une marée qui engloutit le joueur", 0xC98A84, RAT_MUTANT,
                    List.of(new Variant("Mutant", 0x6A5552)),
                    List.of(new Anim("idle", "Repos"), new Anim("renifle", "Renifle"), new Anim("marche", "Marche"), new Anim("course", "Course"), new Anim("morsure", "Morsure"), new Anim("griffe", "Griffe"), new Anim("mort", "Mort")),
                    stats(List.of(
                            new Stat("vie", "Vie", "PV", 1, 1000, 18, 1),
                            new Stat("armure", "Armure", "", 0, 30, 0, 1),
                            new Stat("recul", "Résistance au recul", "%", 0, 100, 0, 1),
                            new Stat("taille", "Taille", "%", 50, 400, 100, 1),
                            new Stat("morsure", "Dégâts de morsure", "PV", 0, 200, 4, 1),
                            new Stat("griffe", "Dégâts de griffe", "PV", 0, 200, 3, 1),
                            new Stat("cadence", "Délai entre attaques", "s", 5, 100, 16, 10),
                            new Stat("marche", "Vitesse de marche", "blocs/s", 2, 60, 12, 10),
                            new Stat("course", "Vitesse de course", "blocs/s", 5, 120, 52, 10)),
                            Maree.REGLAGES,
                            Contagion.reglages(new Contagion.Base(Contagion.INFECTION, 12, 10, 1)),
                            Apparitions.reglages(0, 45)),
                    Comportement.settings(Comportement.AGRESSIF, 20, 16, 5, 8, 12, 40)),
            new Def(Rat.ID, Famille.PETIT, "Rat", "Petit animal d'ambiance, discret", 0xD9908A, RAT,
                    List.of(new Variant("Classique", 0x5A5152), new Variant("Urbain", 0x7A5536),
                            new Variant("Albinos", 0xE6E2DC)),
                    List.of(new Anim("idle", "Repos"), new Anim("renifle", "Renifle"), new Anim("marche", "Marche"),
                            new Anim("course", "Course"), new Anim("mort", "Mort")),
                    List.of(
                            new Stat("vie", "Vie", "PV", 1, 100, 4, 1),
                            new Stat("taille", "Taille", "%", 50, 400, 100, 1),
                            new Stat("marche", "Vitesse de marche", "blocs/s", 2, 40, 8, 10),
                            new Stat("course", "Vitesse de course", "blocs/s", 5, 100, 40, 10),
                            new Stat("morsure", "Dégâts de morsure", "PV", 0, 40, 1, 1)),
                    Comportement.settings(Comportement.FUYANT, 12, 10, 5, 6, 12, 24)),
            new Def(Mulot.ID, Famille.PETIT, "Mulot", "Petite souris d'ambiance, discrète", 0xE0A39C, MULOT,
                    List.of(new Variant("Sauvage", 0x7A5A42), new Variant("Gris", 0x8A8A8E),
                            new Variant("Noir", 0x2E2D2F), new Variant("Albinos", 0xE6E2DC)),
                    List.of(new Anim("idle", "Repos"), new Anim("renifle", "Renifle"), new Anim("marche", "Marche"),
                            new Anim("course", "Course"), new Anim("mort", "Mort")),
                    List.of(
                            new Stat("vie", "Vie", "PV", 1, 100, 2, 1),
                            new Stat("taille", "Taille", "%", 50, 400, 100, 1),
                            new Stat("marche", "Vitesse de marche", "blocs/s", 2, 40, 6, 10),
                            new Stat("course", "Vitesse de course", "blocs/s", 5, 100, 35, 10),
                            new Stat("morsure", "Dégâts de morsure", "PV", 0, 40, 1, 1)),
                    Comportement.settings(Comportement.FUYANT, 10, 10, 5, 5, 10, 20)),
            new Def(RatonLaveur.ID, Famille.PETIT, "Raton laveur", "Animal d'ambiance, fouille le sol et fuit", 0xB8A78E, RATON_LAVEUR,
                    List.of(new Variant("Sauvage", 0x7A6E62)),
                    List.of(new Anim("idle", "Repos"), new Anim("cherche", "Cherche"), new Anim("renifle", "Renifle"),
                            new Anim("marche", "Marche"), new Anim("course", "Course"), new Anim("mort", "Mort")),
                    List.of(
                            new Stat("vie", "Vie", "PV", 1, 100, 10, 1),
                            new Stat("taille", "Taille", "%", 50, 400, 100, 1),
                            new Stat("marche", "Vitesse de marche", "blocs/s", 2, 40, 9, 10),
                            new Stat("course", "Vitesse de course", "blocs/s", 5, 100, 45, 10),
                            new Stat("morsure", "Dégâts de morsure", "PV", 0, 40, 2, 1)),
                    Comportement.settings(Comportement.FUYANT, 14, 12, 6, 6, 14, 24)),
            // Très lente et peu méfiante : elle ne remarque un joueur que de près.
            new Def(Chenille.ID, Famille.PETIT, "Chenille", "Animal d'ambiance, très lent", 0xC8702F, CHENILLE,
                    List.of(new Variant("Verte", 0x6B7A35), new Variant("Ourson", 0x9A5228), new Variant("Rayée", 0xD9B23C),
                            new Variant("Épineuse", 0x2E3040), new Variant("Luisante", 0xB4CC48), new Variant("Cornue", 0x3F8C7C)),
                    List.of(new Anim("idle", "Repos"), new Anim("grignote", "Grignote"), new Anim("dresse", "Se dresse"),
                            new Anim("boule", "Boule"), new Anim("marche", "Marche"), new Anim("course", "Fuite"),
                            new Anim("mort", "Mort")),
                    List.of(
                            new Stat("vie", "Vie", "PV", 1, 100, 4, 1),
                            new Stat("taille", "Taille", "%", 50, 400, 100, 1),
                            new Stat("marche", "Vitesse de marche", "blocs/s", 2, 40, 2, 10),
                            new Stat("course", "Vitesse de course", "blocs/s", 2, 100, 4, 10),
                            new Stat("morsure", "Dégâts de morsure", "PV", 0, 40, 1, 1)),
                    Comportement.settings(Comportement.FUYANT, 5, 4, 2, 4, 6, 12)),
            // Chiens et chats : apprivoisement et reproduction, voir Adoption.
            new Def(Chien.ID, Famille.COMPAGNON, "Chien", "Chien errant, qu'on peut adopter", 0x8A6746, CHIEN,
                    List.of(new Variant("Berger", 0x8A6746), new Variant("Noir et feu", 0x3A2A22), new Variant("Tacheté", 0xD8D0C2), new Variant("Sable", 0xC2A377)),
                    List.of(new Anim("idle", "Repos"), new Anim("marche", "Marche"), new Anim("course", "Course"), new Anim("renifle", "Renifle"), new Anim("aboie", "Aboie"), new Anim("mange", "Mange"), new Anim("content", "Content"), new Anim("assis", "Assis"), new Anim("dort", "Couché"), new Anim("morsure", "Morsure"), new Anim("mort", "Mort")),
                    stats(List.of(
                            new Stat("vie", "Vie", "PV", 1, 1000, 24, 1),
                            new Stat("taille", "Taille", "%", 50, 400, 100, 1),
                            new Stat("marche", "Vitesse de marche", "blocs/s", 2, 60, 14, 10),
                            new Stat("course", "Vitesse de course", "blocs/s", 5, 120, 62, 10),
                            new Stat("morsure", "Dégâts de morsure", "PV", 0, 200, 4, 1)),
                            Adoption.reglages(Chien.ESPECE, 120, 40, 5, 60, 60), Apparitions.reglages(2, 20)),
                    Comportement.settings(Comportement.CURIEUX, 14, 14, 3, 5, 12, 24)),
            new Def(Chat.ID, Famille.COMPAGNON, "Chat", "Chat errant, qu'on peut adopter", 0xA0622F, CHAT,
                    List.of(new Variant("Calico", 0xD2CABC), new Variant("Tigré", 0x857A6B), new Variant("Noir", 0x2C292C), new Variant("Roux", 0xB07340)),
                    List.of(new Anim("idle", "Repos"), new Anim("marche", "Marche"), new Anim("course", "Course"), new Anim("renifle", "Renifle"), new Anim("toilette", "Toilette"), new Anim("mange", "Mange"), new Anim("content", "Content"), new Anim("assis", "Assis"), new Anim("dort", "Couché"), new Anim("morsure", "Morsure"), new Anim("mort", "Mort")),
                    stats(List.of(
                            new Stat("vie", "Vie", "PV", 1, 1000, 10, 1),
                            new Stat("taille", "Taille", "%", 50, 400, 100, 1),
                            new Stat("marche", "Vitesse de marche", "blocs/s", 2, 60, 10, 10),
                            new Stat("course", "Vitesse de course", "blocs/s", 5, 120, 56, 10),
                            new Stat("morsure", "Dégâts de morsure", "PV", 0, 200, 3, 1)),
                            Adoption.reglages(Chat.ESPECE, 100, 30, 5, 45, 60), Apparitions.reglages(2, 20)),
                    Comportement.settings(Comportement.CURIEUX, 14, 14, 4, 6, 12, 24)),
            new Def(ChienMutant.ID, Famille.MUTANT, "Chien mutant", "Hostile, mâchoire fendue ; se soumet au plus fort", 0xF0431C, CHIEN_MUTANT,
                    List.of(new Variant("Mutant", 0x3B3330)),
                    List.of(new Anim("idle", "Repos"), new Anim("marche", "Marche"), new Anim("course", "Course"), new Anim("renifle", "Renifle"), new Anim("aboie", "Aboie"), new Anim("mange", "Mange"), new Anim("content", "Content"), new Anim("assis", "Assis"), new Anim("dort", "Couché"), new Anim("morsure", "Morsure"), new Anim("griffe", "Griffe"), new Anim("mort", "Mort")),
                    stats(List.of(
                            new Stat("vie", "Vie", "PV", 1, 1000, 40, 1),
                            new Stat("taille", "Taille", "%", 50, 400, 100, 1),
                            new Stat("marche", "Vitesse de marche", "blocs/s", 2, 60, 12, 10),
                            new Stat("course", "Vitesse de course", "blocs/s", 5, 120, 50, 10),
                            new Stat("morsure", "Dégâts de morsure", "PV", 0, 200, 7, 1)),
                            Adoption.reglages(ChienMutant.ESPECE, 60, 60, 3, 90, 120), Apparitions.reglages(0, 40)),
                    Comportement.settings(Comportement.TRES_AGRESSIF, 20, 18, 5, 8, 12, 40)),
            new Def(ChatMutant.ID, Famille.MUTANT, "Chat mutant", "Hostile, trois yeux ; ne supporte pas la lumière", 0xF2A21C, CHAT_MUTANT,
                    List.of(new Variant("Mutant", 0xA88A84)),
                    List.of(new Anim("idle", "Repos"), new Anim("marche", "Marche"), new Anim("course", "Course"), new Anim("renifle", "Renifle"), new Anim("mange", "Mange"), new Anim("content", "Content"), new Anim("assis", "Assis"), new Anim("dort", "Couché"), new Anim("morsure", "Morsure"), new Anim("griffe", "Griffe"), new Anim("mort", "Mort")),
                    stats(List.of(
                            new Stat("vie", "Vie", "PV", 1, 1000, 22, 1),
                            new Stat("taille", "Taille", "%", 50, 400, 100, 1),
                            new Stat("marche", "Vitesse de marche", "blocs/s", 2, 60, 11, 10),
                            new Stat("course", "Vitesse de course", "blocs/s", 5, 120, 56, 10),
                            new Stat("morsure", "Dégâts de morsure", "PV", 0, 200, 5, 1)),
                            Adoption.reglages(ChatMutant.ESPECE, 60, 45, 3, 75, 120), Apparitions.reglages(0, 40)),
                    Comportement.settings(Comportement.AGRESSIF, 16, 18, 5, 8, 12, 32))),
            Gibier.defs(), Elevage.defs());

    /** Réglages actuels (serveur : la sauvegarde ; client : la copie envoyée par le serveur). */
    private static volatile Map<String, Map<String, Integer>> values = Map.of();

    /** Appelé quand les réglages changent (écran Mob ouvert). */
    public static Runnable listener = () -> {};

    private Mobs() {}

    public static void register(IEventBus modEventBus) {
        ENTITIES.register(modEventBus);
        SOUNDS.register(modEventBus);
        Zones.COMPONENTS.register(modEventBus);
        modEventBus.addListener(Mobs::attributes);
        modEventBus.addListener(Mobs::creativeTab);
        modEventBus.addListener(MobNetwork::register);
        // Marque laissée par chaque mob sur le skin des joueurs.
        modEventBus.addListener(Marques::register);
        NeoForge.EVENT_BUS.register(Marques.class);
        // Veilleur : le joueur qu'il tient ne peut ni se dégager ni se sauver en se déconnectant.
        NeoForge.EVENT_BUS.addListener(Veilleur::onMount);
        NeoForge.EVENT_BUS.addListener(Veilleur::onLogout);
        // Fossoyeur : le joueur traîné doit se débattre pour se libérer.
        modEventBus.addListener(Traine::register);
        NeoForge.EVENT_BUS.addListener(Traine::onMount);
        NeoForge.EVENT_BUS.addListener(Traine::onLogout);
        // Rats mutants : la marée qui engloutit un joueur.
        NeoForge.EVENT_BUS.addListener(Maree::onTick);
        NeoForge.EVENT_BUS.addListener(Maree::onLogout);
        NeoForge.EVENT_BUS.addListener(Maree::onStop);
        // Bandits : apparences et armes (menu Mob), dégâts de leurs balles.
        modEventBus.addListener(Bandits::register);
        modEventBus.addListener(BanditAdmin::register);
        NeoForge.EVENT_BUS.register(BanditRespawns.class);
        NeoForge.EVENT_BUS.register(Bandits.class);
        NeoForge.EVENT_BUS.addListener(Bandit::onIncomingDamage);
    }

    private static void attributes(EntityAttributeCreationEvent event) {
        event.put(FOSSOYEUR.get(), Fossoyeur.createAttributes().build());
        event.put(RAT.get(), Rat.createAttributes().build());
        event.put(MULOT.get(), Mulot.createAttributes().build());
        event.put(RATON_LAVEUR.get(), RatonLaveur.createAttributes().build());
        event.put(CHENILLE.get(), Chenille.createAttributes().build());
        Gibier.attributs(event);
        event.put(VEILLEUR.get(), Veilleur.createAttributes().build());
        event.put(LOUP.get(), Fauve.createAttributes().build());
        event.put(LOUP_MUTANT.get(), Fauve.createAttributes().build());
        event.put(OURS.get(), Fauve.createAttributes().build());
        event.put(OURS_MUTANT.get(), Fauve.createAttributes().build());
        event.put(RAT_MUTANT.get(), Fauve.createAttributes().build());
        event.put(BANDIT.get(), Bandit.createAttributes().build());
        event.put(CHIEN.get(), Chien.createAttributes().build());
        event.put(CHAT.get(), Chat.createAttributes().build());
        event.put(CHIEN_MUTANT.get(), ChienMutant.createAttributes().build());
        event.put(CHAT_MUTANT.get(), ChatMutant.createAttributes().build());
        Elevage.attributs(event::put);
    }

    /** Les œufs des monstres rejoignent aussi l'onglet « Œufs d'apparition » de Minecraft. */
    private static void creativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
            event.accept(FOSSOYEUR_EGG.get());
            event.accept(RAT_EGG.get());
            event.accept(MULOT_EGG.get());
            event.accept(RATON_LAVEUR_EGG.get());
            event.accept(CHENILLE_EGG.get());
            Gibier.oeufs(event::accept);
            event.accept(VEILLEUR_EGG.get());
            event.accept(LOUP_EGG.get());
            event.accept(MEUTE_LOUPS_EGG.get());
            event.accept(LOUP_MUTANT_EGG.get());
            event.accept(MEUTE_LOUPS_MUTANTS_EGG.get());
            event.accept(OURS_EGG.get());
            event.accept(OURS_MUTANT_EGG.get());
            event.accept(RAT_MUTANT_EGG.get());
            event.accept(NUEE_RATS_EGG.get());
            event.accept(BANDIT_EGG.get());
            event.accept(CHIEN_EGG.get());
            event.accept(CHAT_EGG.get());
            event.accept(CHIEN_MUTANT_EGG.get());
            event.accept(CHAT_MUTANT_EGG.get());
            Elevage.oeufs().forEach(event::accept);
        }
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES || event.getTabKey() == CreativeModeTabs.OP_BLOCKS) {
            event.accept(ZONE_WAND.get());
        }
    }

    public static @Nullable Def def(String id) {
        for (Def d : DEFS) if (d.id().equals(id)) return d;
        return null;
    }

    /** Valeur actuelle d'un réglage d'un monstre. */
    public static int get(String mob, String key) {
        Map<String, Integer> m = values.get(mob);
        Integer v = m == null ? null : m.get(key);
        if (v != null) return v;
        Def d = def(mob);
        return d == null ? 0 : d.base(key);
    }

    /** Le monstre du mod de ce type, ou null. */
    public static @Nullable Def def(EntityType<?> type) {
        for (Def d : DEFS) if (d.type().get() == type) return d;
        return null;
    }

    /**
     * À l'apparition : une couleur au hasard parmi celles cochées dans le menu, sans celles que la zone interdit
     * (sauf si le monstre est voulu par quelqu'un : œuf, commande…).
     */
    public static int pickVariant(Mob mob, ServerLevelAccessor level, MobSpawnType spawnType) {
        Def d = def(mob.getType());
        if (d == null || d.variants().isEmpty()) return 0;
        int mask = d.clamp(VARIANTS, get(d.id(), VARIANTS));
        if (Zones.blockable(spawnType)) {
            int allowed = mask & ~Zones.blockedVariants(d, level.getLevel().dimension().location().toString(), mob.getX(), mob.getZ());
            // Tout est interdit ici : l'apparition est refusée ailleurs (MobNetwork), la couleur n'a pas d'importance.
            if (allowed != 0) mask = allowed;
        }
        int n = mob.getRandom().nextInt(Integer.bitCount(mask));
        while (n-- > 0) mask &= mask - 1;
        return Integer.numberOfTrailingZeros(mask);
    }

    // ---- JSON ----

    public static void load(String json) {
        Map<String, Map<String, Integer>> all = new LinkedHashMap<>();
        if (json != null && !json.isBlank()) {
            try {
                JsonObject root = JsonParser.parseString(json).getAsJsonObject();
                JsonObject mobs = root.has("mobs") && root.get("mobs").isJsonObject() ? root.getAsJsonObject("mobs") : new JsonObject();
                boolean fourColors = !root.has("v");   // réglages d'avant le retrait de la couleur « blessé »
                // Avant la version 3, une seule couleur était cochée faute d'autres : les nouvelles le sont aussi.
                boolean oneColor = fourColors || root.get("v").getAsInt() < 3;
                for (Def d : DEFS) {
                    if (!mobs.has(d.id()) || !mobs.get(d.id()).isJsonObject()) continue;
                    JsonObject o = mobs.getAsJsonObject(d.id());
                    // Avant les comportements, la « détection » du Fossoyeur était sa vue.
                    if (o.has("detection") && !o.has("vue")) o.add("vue", o.get("detection"));
                    Map<String, Integer> m = new LinkedHashMap<>();
                    for (Map.Entry<String, JsonElement> e : o.entrySet()) {
                        String key = e.getKey();
                        if (!key.equals(VARIANTS) && d.stat(key) == null) continue;
                        try {
                            int value = (int) Math.round(e.getValue().getAsDouble());
                            if (fourColors && key.equals(VARIANTS) && d.id().equals(Fossoyeur.ID)) {
                                value = (value & 1) | ((value >> 2 & 1) << 1) | ((value >> 3 & 1) << 2);
                            }
                            if (key.equals(VARIANTS)) {
                                int vues = o.has(VARIANTS_VUES) ? o.get(VARIANTS_VUES).getAsInt() : Elevage.couleursAvant(d.id());
                                if (vues > 0) value |= d.base(VARIANTS) & -(1 << vues);
                            }
                            if (oneColor && key.equals(VARIANTS) && Gibier.nouvellesCouleurs(d.id())) value = d.base(VARIANTS);
                            m.put(key, d.clamp(key, value));
                        } catch (Exception ignored) {
                            // valeur illisible : on garde celle de base
                        }
                    }
                    all.put(d.id(), Map.copyOf(m));
                }
            } catch (Exception ignored) {
                // JSON abîmé : réglages de base plutôt que de planter.
            }
        }
        values = Map.copyOf(all);
    }

    public static String json() {
        Map<String, Map<String, Integer>> all = new LinkedHashMap<>();
        for (Def d : DEFS) {
            Map<String, Integer> m = new LinkedHashMap<>();
            for (Stat s : d.all()) m.put(s.key(), get(d.id(), s.key()));
            m.put(VARIANTS, get(d.id(), VARIANTS));
            all.put(d.id(), m);
        }
        return toJson(all);
    }

    public static String toJson(Map<String, Map<String, Integer>> all) {
        JsonObject mobs = new JsonObject();
        for (Map.Entry<String, Map<String, Integer>> e : all.entrySet()) {
            JsonObject o = new JsonObject();
            for (Map.Entry<String, Integer> v : e.getValue().entrySet()) o.addProperty(v.getKey(), v.getValue());
            Def d = def(e.getKey());
            if (d != null) o.addProperty(VARIANTS_VUES, d.variants().size());
            mobs.add(e.getKey(), o);
        }
        JsonObject root = new JsonObject();
        root.addProperty("v", 3);
        root.add("mobs", mobs);
        return root.toString();
    }

    /** Applique les réglages actuels à tous les monstres du mod déjà dans le monde. */
    public static void applyAll(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof Custom custom) custom.applyStats();
            }
        }
    }
}
