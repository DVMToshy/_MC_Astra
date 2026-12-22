package fr.pandoramc.content;

import com.google.gson.JsonObject;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * Type « Médical » (choisi en jeu dans Systèmes › Items) : clic droit avec l'item pour se soigner
 * de quelques cœurs. L'item est utilisé (sauf en créatif), puis un petit délai avant le suivant.
 */
public final class Medical {
    private Medical() {}

    /** Cœurs rendus (2 par défaut). */
    static double heal(JsonObject m) {
        JsonObject md = m.has("medical") ? m.getAsJsonObject("medical") : new JsonObject();
        return md.has("heal") ? md.get("heal").getAsDouble() : 2D;
    }

    /** Délai avant de pouvoir en reprendre un, en secondes (1 par défaut). */
    static double seconds(JsonObject m) {
        JsonObject md = m.has("medical") ? m.getAsJsonObject("medical") : new JsonObject();
        return md.has("seconds") ? md.get("seconds").getAsDouble() : 1D;
    }

    public static String format(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value).replace('.', ',');
    }

    @SubscribeEvent
    public static void onRightClick(PlayerInteractEvent.RightClickItem event) {
        ItemStack stack = event.getItemStack();
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!fr.pandoramc.PandoraMC.MODID.equals(key.getNamespace()) || !ItemEdits.isContent(key.getPath())) return;
        if (!"medical".equals(ItemEdits.typeOf(key.getPath()))) return;
        Player player = event.getEntity();
        Level level = player.level();
        event.setCanceled(true);
        if (player.getCooldowns().isOnCooldown(stack.getItem())) {
            event.setCancellationResult(InteractionResult.FAIL);
            return;
        }
        if (player.getHealth() >= player.getMaxHealth() && !fr.pandoramc.blessures.Blessures.blesse(player)) {
            if (!level.isClientSide) player.displayClientMessage(Component.literal("Tu es déjà en pleine santé."), true);
            event.setCancellationResult(InteractionResult.FAIL);
            return;
        }
        JsonObject m = ItemEdits.current(key.getPath());
        if (!level.isClientSide) {
            player.heal((float) (heal(m) * 2D));
            fr.pandoramc.blessures.Blessures.soigner(player, heal(m));
            if (!player.getAbilities().instabuild) stack.shrink(1);
            level.playSound(null, player.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 1F, 1.2F);
        }
        int ticks = (int) Math.round(seconds(m) * 20D);
        if (ticks > 0) player.getCooldowns().addCooldown(stack.getItem(), ticks);
        event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
    }
}
