package fr.pandoramc.station.client;

import java.util.function.Consumer;

import com.mojang.blaze3d.platform.NativeImage;

import fr.pandoramc.mob.Bandit;
import fr.pandoramc.mob.BanditAdmin;
import fr.pandoramc.station.MerchantNpc;
import fr.pandoramc.station.StationNetwork;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * À qui va le skin fabriqué dans le créateur de personnage quand il s'ouvre pour un PNJ ou un bandit.
 *
 * @param title  nom affiché au-dessus du personnage
 * @param label  précision sous le nom
 * @param source skin actuel, pour reprendre ses choix (vide = aucun)
 * @param slim   bras fins du skin actuel
 * @param save   envoie le skin au serveur, ou null si aucun PNJ n'est visé
 */
public record SkinTarget(String title, String label, String source, boolean slim, Consumer<Result> save) {
    /** Un skin terminé. */
    public record Result(byte[] png, boolean slim) {}

    public boolean available() {
        return save != null;
    }

    /** Affiche le skin tout de suite, puis l'envoie. L'image est gardée par {@link SkinCache}. */
    public void apply(byte[] png, NativeImage image, boolean slim) {
        SkinCache.put(png, image);
        save.accept(new Result(png, slim));
    }

    /** Le PNJ dont le menu de configuration est ouvert. */
    static SkinTarget npcMenu(String name, String source, boolean slim) {
        return new SkinTarget(name.isBlank() ? "PNJ" : name, "Apparence du PNJ", source, slim,
                r -> PacketDistributor.sendToServer(new StationNetwork.SkinUploadPayload(r.png(), r.slim())));
    }

    /** Un bandit posé dans le monde. */
    static SkinTarget bandit(int entityId, String name, String source, boolean slim) {
        return new SkinTarget(name.isBlank() ? "Bandit" : name, "Apparence du bandit", source, slim,
                r -> PacketDistributor.sendToServer(new BanditAdmin.EditPayload(entityId, "skin", 0, "", r.png(), r.slim())));
    }

    /** Le PNJ ou le bandit visé avant d'ouvrir le menu admin (F6) ; {@code entityId} &lt; 0 = aucun. */
    static SkinTarget entity(int entityId, String name) {
        Minecraft mc = Minecraft.getInstance();
        var entity = entityId >= 0 && mc.level != null ? mc.level.getEntity(entityId) : null;
        if (entity instanceof Bandit bandit) return bandit(entityId, name, bandit.skinSource(), bandit.slimArms());
        if (entity instanceof MerchantNpc npc) {
            return new SkinTarget(name, "Apparence du PNJ", npc.skinSource(), npc.slimArms(),
                    r -> PacketDistributor.sendToServer(new StationNetwork.ApplySkinPayload(entityId, r.png(), r.slim())));
        }
        return new SkinTarget("Personnage", "Vise un PNJ ou un bandit, puis F6, pour lui donner ce skin", "", false, null);
    }
}
