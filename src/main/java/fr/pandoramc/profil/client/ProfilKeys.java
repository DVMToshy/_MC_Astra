package fr.pandoramc.profil.client;

import org.lwjgl.glfw.GLFW;

import fr.pandoramc.profil.Profil;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Touche F7 : ouvre le profil du joueur. Modifiable dans Options › Commandes. */
public final class ProfilKeys {
    public static final KeyMapping PROFIL = new KeyMapping("key.pandoramc.profil", GLFW.GLFW_KEY_F7, "key.categories.pandoramc");

    private ProfilKeys() {}

    public static void register(RegisterKeyMappingsEvent event) {
        event.register(PROFIL);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        while (PROFIL.consumeClick()) {
            if (mc.player == null || mc.screen != null) continue;
            PacketDistributor.sendToServer(new Profil.DemandePayload());
            mc.setScreen(new ProfilScreen());
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ProfilScreen.fiche = new CompoundTag();
    }
}
