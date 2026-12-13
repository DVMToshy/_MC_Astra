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

    static final ModConfigSpec SPEC = BUILDER.build();
}
