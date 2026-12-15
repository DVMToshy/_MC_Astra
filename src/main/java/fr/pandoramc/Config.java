package fr.pandoramc;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Configuration du mod, enregistrée dans config/pandoramc-common.toml.
 * Ajoute ici les futurs réglages du serveur RP.
 */
public class Config {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.ConfigValue<String> WELCOME_MESSAGE = BUILDER
            .comment("Message affiché dans les logs au démarrage du serveur")
            .define("welcomeMessage", "Bienvenue sur PandoraMC !");

    // --- Synchronisation des stations et PNJ avec la plateforme (via GitHub) ---

    public static final ModConfigSpec.ConfigValue<String> SYNC_TOKEN = BUILDER
            .comment("Jeton GitHub (Contents : Read and write sur le dépôt) pour synchroniser",
                    "les stations et PNJ avec la plateforme. Vide = synchronisation désactivée.",
                    "Ne le partage jamais : il donne accès au dépôt.")
            .define("sync.githubToken", "");

    public static final ModConfigSpec.ConfigValue<String> SYNC_REPO = BUILDER
            .comment("Dépôt GitHub qui stocke les données (propriétaire/nom)")
            .define("sync.repository", "DVMToshy/_MC_Astra");

    public static final ModConfigSpec.ConfigValue<String> SYNC_BRANCH = BUILDER
            .comment("Branche où sont rangées les stations et PNJ (créée automatiquement)")
            .define("sync.branch", "donnees-jeu");

    public static final ModConfigSpec.IntValue SYNC_SECONDS = BUILDER
            .comment("Toutes les combien de secondes le jeu regarde les changements faits sur la plateforme")
            .defineInRange("sync.intervalSeconds", 15, 5, 3600);

    // --- Péremption des aliments ---

    public static final ModConfigSpec.DoubleValue FOOD_DEFAULT_EXPIRY_DAYS = BUILDER
            .comment("Durée de conservation des aliments de Minecraft, en jours de jeu (1 jour = 20 minutes).",
                    "Les aliments de la plateforme ont leur propre réglage. 0 = ne se périment pas.")
            .defineInRange("food.defaultExpiryDays", 3.0, 0.0, 3650.0);

    // --- Soif ---

    public static final ModConfigSpec.BooleanValue THIRST_ENABLED = BUILDER
            .comment("Active la barre de soif (au-dessus de la faim)")
            .define("thirst.enabled", true);

    public static final ModConfigSpec.DoubleValue THIRST_MINUTES = BUILDER
            .comment("Minutes pour passer d'une barre de soif pleine à vide (deux fois plus vite en courant).",
                    "20 minutes = 1 journée de jeu.")
            .defineInRange("thirst.minutesToEmpty", 20.0, 1.0, 600.0);

    public static final ModConfigSpec SPEC = BUILDER.build();
}
