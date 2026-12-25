package fr.pandoramc.personnage.client;

import fr.pandoramc.personnage.Questions;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Après la création, dit au joueur (à lui seul, dans le chat) dans quelles compétences son caractère l'aurait avantagé.
 * Ce n'est qu'un message : rien n'est donné.
 */
final class Avantages {
    private Avantages() {}

    static void annoncer(Questions.Voie voie) {
        Minecraft mc = Minecraft.getInstance();
        if (voie == null || mc.player == null) return;
        MutableComponent message = Component.literal("Avec ce caractère, tu aurais eu des avantages dans ces compétences :")
                .withStyle(ChatFormatting.GOLD);
        for (Questions.Avantage a : voie.avantages()) {
            message.append(Component.literal("\n" + a.competence()).withStyle(ChatFormatting.WHITE)
                    .append(Component.literal(" (" + a.domaine() + ") : " + a.effet()).withStyle(ChatFormatting.GRAY)));
        }
        mc.player.displayClientMessage(message, false);
    }
}
