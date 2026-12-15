package fr.pandoraedit;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;

/**
 * PandoraEdit : mode éditeur du serveur PandoraMC.
 * Un OP en créatif sélectionne un bloc posé et le décale au pixel près (flèches du clavier).
 * Le décalage est enregistré avec le chunk, envoyé à tous les joueurs, et déplace aussi la hitbox.
 */
@Mod(PandoraEdit.MODID)
public class PandoraEdit {
    public static final String MODID = "pandoraedit";
    /** Décalage maximum sur chaque axe, en blocs : on peut enfoncer un bloc jusqu'à un bloc entier dans ses voisins. */
    public static final float MAX_OFFSET = 1.0f;

    public PandoraEdit(IEventBus modEventBus) {
        Offsets.ATTACHMENTS.register(modEventBus);
        modEventBus.addListener(EditNetwork::register);
        NeoForge.EVENT_BUS.register(Offsets.class);
        NeoForge.EVENT_BUS.register(Hitboxes.class);
    }
}
