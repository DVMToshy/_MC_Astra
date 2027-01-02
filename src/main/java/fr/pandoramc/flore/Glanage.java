package fr.pandoramc.flore;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockDropsEvent;

/**
 * Glaner dans la nature de Minecraft, sans les plantes du mod : des glands sous les feuilles de chêne,
 * des noisettes sous celles de bouleau, et de l'ail des ours parmi les fougères. Seulement à la main d'un joueur.
 */
@EventBusSubscriber(modid = PandoraMC.MODID)
public final class Glanage {
    private Glanage() {}

    /** Un animal l'a mangée : elle repousse comme après une cueillette, selon les réglages de la plante. */
    public static void broute(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos pos, BlockState state) {
        if (FloreReglages.get().plante(state).repousse()) Repousse.start(level, pos, state);
        else level.removeBlock(pos, false);
    }

    @SubscribeEvent
    public static void casse(BlockDropsEvent event) {
        if (!(event.getBreaker() instanceof Player player) || player.isCreative()) return;
        BlockState state = event.getState();
        String item;
        float chance;
        if (state.is(Blocks.OAK_LEAVES) || state.is(Blocks.DARK_OAK_LEAVES)) {
            item = "glands";
            chance = 0.15f;
        } else if (state.is(Blocks.BIRCH_LEAVES)) {
            item = "noisettes";
            chance = 0.12f;
        } else if (state.is(Blocks.FERN) || state.is(Blocks.LARGE_FERN)) {
            item = "ail_des_ours";
            chance = 0.25f;
        } else {
            return;
        }
        // Aux ciseaux, on prend le feuillage entier : rien ne tombe en plus.
        if (event.getTool().is(Items.SHEARS) || event.getLevel().random.nextFloat() >= chance) return;
        Item found = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, item));
        if (found == Items.AIR) return;
        var c = event.getPos().getCenter();
        event.getDrops().add(new ItemEntity(event.getLevel(), c.x, c.y, c.z, new ItemStack(found, 1 + event.getLevel().random.nextInt(2))));
    }
}
