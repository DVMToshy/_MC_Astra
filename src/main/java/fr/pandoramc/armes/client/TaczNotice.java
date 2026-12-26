package fr.pandoramc.armes.client;

import fr.pandoramc.armes.Tacz;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/** Prévient le joueur quand un mod en plus vient d'être téléchargé : il sera actif après un redémarrage. */
public final class TaczNotice {
    private TaczNotice() {
    }

    @SubscribeEvent
    public static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        if (!Tacz.justInstalled) return;
        event.getPlayer().displayClientMessage(Component.literal(
                "PandoraMC vient d'installer des mods en plus (armes ou rendu réaliste) : relance le jeu pour les avoir.")
                .withStyle(ChatFormatting.GOLD), false);
    }
}
