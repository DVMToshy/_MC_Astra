package fr.pandoramc.station.client;

import org.lwjgl.glfw.GLFW;

import fr.pandoramc.mob.Bandit;
import fr.pandoramc.station.MerchantNpc;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

/** Touche F6 : ouvre le menu admin (OP seulement). Modifiable dans Options › Commandes. */
public final class AdminKeys {
    public static final KeyMapping ADMIN = new KeyMapping("key.pandoramc.admin", GLFW.GLFW_KEY_F6, "key.categories.pandoramc");

    private AdminKeys() {}

    public static void register(RegisterKeyMappingsEvent event) {
        event.register(ADMIN);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        while (ADMIN.consumeClick()) {
            if (mc.player == null || mc.screen != null) continue;
            if (fr.pandoramc.staff.ClientStaff.grade == fr.pandoramc.staff.Grade.AUCUN) {
                mc.player.displayClientMessage(Component.literal("Le menu F6 est réservé au staff."), true);
                continue;
            }
            if (mc.crosshairPickEntity instanceof MerchantNpc npc) {
                mc.setScreen(new AdminScreen(npc.getId(), npc.getName().getString()));
            } else if (mc.crosshairPickEntity instanceof Bandit bandit) {
                mc.setScreen(new AdminScreen(bandit.getId(), bandit.getName().getString()));
            } else {
                mc.setScreen(new AdminScreen(-1, ""));
            }
        }
    }
}
