package fr.pandoramc.station;

import net.minecraft.resources.ResourceLocation;

/** Les skins Minecraft par défaut, en version large puis fine (bras de 3 pixels). */
public final class MerchantSkins {
    private static final String[] NAMES = {"steve", "alex", "ari", "efe", "kai", "makena", "noor", "sunny", "zuri"};
    public static final int COUNT = NAMES.length * 2;

    private MerchantSkins() {}

    public static int wrap(int index) {
        return Math.floorMod(index, COUNT);
    }

    public static boolean slim(int index) {
        return wrap(index) >= NAMES.length;
    }

    public static String label(int index) {
        String name = NAMES[wrap(index) % NAMES.length];
        return Character.toUpperCase(name.charAt(0)) + name.substring(1) + (slim(index) ? " (fin)" : "");
    }

    public static ResourceLocation texture(int index) {
        String name = NAMES[wrap(index) % NAMES.length];
        return ResourceLocation.withDefaultNamespace(
                "textures/entity/player/" + (slim(index) ? "slim/" : "wide/") + name + ".png");
    }
}
