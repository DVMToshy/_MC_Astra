package fr.pandoramc.personnage.client;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import fr.pandoramc.station.client.SkinCache;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/**
 * Skins de personnage des joueurs connectés (envoyés par le serveur). Ils remplacent le skin du compte
 * Minecraft partout où le jeu le dessine : le joueur, son bras en vue 1re personne, sa tête dans la liste Tab.
 */
public final class PlayerSkins {
    private record Entry(String skin, boolean slim) {}

    private static final Map<UUID, Entry> SKINS = new ConcurrentHashMap<>();

    private PlayerSkins() {}

    public static void set(UUID player, String skin, boolean slim) {
        if (skin == null || skin.isEmpty()) SKINS.remove(player);
        else SKINS.put(player, new Entry(skin, slim));
    }

    /** Le skin à utiliser pour ce joueur, ou null pour garder celui de son compte (ou s'il charge encore). */
    public static PlayerSkin apply(UUID player, PlayerSkin original) {
        Entry entry = SKINS.get(player);
        if (entry == null) return null;
        if (SkinCache.status(entry.skin()) != null) return null;
        ResourceLocation texture = SkinCache.texture(entry.skin(), entry.slim());
        if (original != null && texture.equals(original.texture())) return null;
        return new PlayerSkin(texture, null,
                original != null ? original.capeTexture() : null,
                original != null ? original.elytraTexture() : null,
                entry.slim() ? PlayerSkin.Model.SLIM : PlayerSkin.Model.WIDE, false);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        SKINS.clear();
    }
}
