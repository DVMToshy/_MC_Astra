package fr.pandoramc.armes.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

/** Lances en 1re personne : le coup part droit devant (estoc) au lieu du mouvement d'épée. */
public final class LanceClient {
    private static final String[] LANCES = {"lance_couteau", "lance_tournevis"};

    private LanceClient() {}

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(LanceClient::clientExtensions);
    }

    private static void clientExtensions(RegisterClientExtensionsEvent event) {
        IClientItemExtensions estoc = new IClientItemExtensions() {
            @Override
            public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm, ItemStack stack,
                                                   float partialTick, float equipProcess, float swingProcess) {
                int side = arm == HumanoidArm.RIGHT ? 1 : -1;
                float thrust = Mth.sin(Mth.sqrt(swingProcess) * Mth.PI);
                pose.translate(side * (0.56F - 0.22F * thrust), -0.52F + 0.12F * thrust - 0.6F * equipProcess, -0.72F - 0.6F * thrust);
                pose.mulPose(Axis.XP.rotationDegrees(-14F * thrust));
                return true;
            }
        };
        for (String id : LANCES) {
            BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, id))
                    .ifPresent((Item item) -> event.registerItem(estoc, item));
        }
    }
}
