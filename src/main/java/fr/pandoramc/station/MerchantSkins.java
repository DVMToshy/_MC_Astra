package fr.pandoramc.station;

import net.minecraft.resources.ResourceLocation;

/**
 * Skins des PNJ. Une « source » de skin peut être :
 * <ul>
 *   <li>{@code default:steve} … : un des 9 skins de Minecraft ;</li>
 *   <li>un pseudo Minecraft (ex. {@code Notch}) : le skin de ce joueur ;</li>
 *   <li>un lien {@code https://…png} : une image de skin 64×64 (ou HD 128×128) trouvée sur internet ;</li>
 *   <li>{@code custom:<16 hex>} : un skin dessiné dans le jeu, gardé par le serveur ({@link SkinLibrary}).</li>
 * </ul>
 */
public final class MerchantSkins {
    public static final String[] PRESETS = {"steve", "alex", "ari", "efe", "kai", "makena", "noor", "sunny", "zuri"};

    private MerchantSkins() {}

    public enum Kind { PRESET, PLAYER, URL, CUSTOM }

    public static Kind kind(String source) {
        if (source.startsWith("http://") || source.startsWith("https://")) return Kind.URL;
        if (source.startsWith("custom:")) return Kind.CUSTOM;
        if (source.isEmpty() || source.startsWith("default:")) return Kind.PRESET;
        return Kind.PLAYER;
    }

    /** Nettoie ce que l'admin a tapé ; null si ce n'est ni un pseudo, ni un lien, ni un skin de base. */
    public static String normalize(String input) {
        String s = input.strip();
        if (s.isEmpty()) return "default:steve";
        if (s.startsWith("http://") || s.startsWith("https://")) {
            return s.length() <= StationConfig.MAX_SKIN_LENGTH && !s.contains(" ") ? s : null;
        }
        if (s.startsWith("custom:")) return s.matches("custom:[0-9a-f]{16}") ? s : null;
        String lower = s.toLowerCase();
        if (lower.startsWith("default:")) lower = lower.substring(8);
        for (String preset : PRESETS) if (preset.equals(lower)) return "default:" + preset;
        return s.matches("[A-Za-z0-9_]{1,16}") ? s : null;
    }

    /** Index du skin de base (0 = Steve). */
    public static int presetIndex(String source) {
        String name = source.startsWith("default:") ? source.substring(8) : "steve";
        for (int i = 0; i < PRESETS.length; i++) if (PRESETS[i].equals(name)) return i;
        return 0;
    }

    public static String preset(int index) {
        return "default:" + PRESETS[Math.floorMod(index, PRESETS.length)];
    }

    public static ResourceLocation presetTexture(String source, boolean slim) {
        String name = PRESETS[presetIndex(source)];
        return ResourceLocation.withDefaultNamespace("textures/entity/player/" + (slim ? "slim/" : "wide/") + name + ".png");
    }

    /** Texte court pour l'écran de configuration. */
    public static String label(String source) {
        return switch (kind(source)) {
            case PRESET -> {
                String name = PRESETS[presetIndex(source)];
                yield Character.toUpperCase(name.charAt(0)) + name.substring(1);
            }
            case PLAYER -> "Joueur " + source;
            case URL -> "Image en ligne";
            case CUSTOM -> "Skin créé en jeu";
        };
    }
}
