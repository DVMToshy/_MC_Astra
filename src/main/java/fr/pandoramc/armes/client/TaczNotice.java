package fr.pandoramc.armes.client;

import fr.pandoramc.armes.Tacz;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/** Prévient le joueur quand TaCZ vient d'être téléchargé : il sera actif après un redémarrage. */
public final class TaczNotice {
    private TaczNotice() {
    }

    @SubscribeEvent
    public static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        if (!Tacz.justInstalled) return;
        event.getPlayer().displayClientMessage(Component.literal(
                "Les armes (TaCZ et ses chargeurs) viennent d'être installées : relance le jeu pour les avoir.")
                .withStyle(ChatFormatting.GOLD), false);
    }
}
