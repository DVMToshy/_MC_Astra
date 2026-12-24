package fr.pandoramc.personnage.client;

import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import fr.pandoramc.PandoraMC;

/**
 * Arrivée d'un joueur qui n'a pas encore de personnage : l'intro, puis le créateur. Tant que le personnage n'est pas
 * créé, l'écran revient (après le menu Échap, une mort…) là où le joueur en était.
 */
@EventBusSubscriber(modid = PandoraMC.MODID, value = Dist.CLIENT)
public final class Arrivee {
    private static PersonnageScreen ecran;
    private static boolean introVue;

    private Arrivee() {}

    static void demarrer(CompoundTag data) {
        ecran = new PersonnageScreen(data);
        introVue = false;
    }

    static void finir() {
        ecran = null;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        // Un autre écran ouvert, par exemple le chargement du monde : on attend qu'il se ferme.
        if (ecran == null || mc.player == null || mc.screen != null || mc.getOverlay() != null) return;
        mc.setScreen(introVue ? ecran : new IntroScreen(() -> {
            introVue = true;
            ecran.apparaitre();
            mc.setScreen(ecran);
        }));
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        finir();
    }
}
