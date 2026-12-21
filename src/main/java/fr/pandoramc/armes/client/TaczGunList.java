package fr.pandoramc.armes.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.client.resource.index.ClientGunIndex;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Côté client : la liste des armes à feu de TaCZ (packs d'armes installés), pour les choisir dans un menu.
 * À n'appeler QUE si {@link fr.pandoramc.armes.Tacz#loaded()}.
 */
public final class TaczGunList {
    private TaczGunList() {
    }

    /** Une arme : son identifiant TaCZ et son nom affiché. */
    public record Gun(String id, String name, String type) {
    }

    public static List<Gun> all() {
        List<Gun> list = new ArrayList<>();
        for (Map.Entry<ResourceLocation, ClientGunIndex> e : TimelessAPI.getAllClientGunIndex()) {
            String key = e.getValue().getName();
            String name = key == null || key.isBlank() ? e.getKey().getPath() : Component.translatable(key).getString();
            String type = e.getValue().getType();
            list.add(new Gun(e.getKey().toString(), name, type == null ? "" : type));
        }
        list.sort((a, b) -> a.type().equals(b.type()) ? a.name().compareToIgnoreCase(b.name()) : a.type().compareTo(b.type()));
        return list;
    }
}
