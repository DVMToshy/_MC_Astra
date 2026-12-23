package fr.pandoramc.immobilier;

import java.util.List;

import fr.pandoramc.immobilier.Immobilier.Bien;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;

/** La sonnette d'un logement, liée à son bien ; seul un agent qui s'en occupe la pose, sur un mur près de l'entrée. */
public class SonnetteItem extends BlockItem {
    public SonnetteItem(Block block, Properties properties) {
        super(block, properties.stacksTo(1));
    }

    /** Le bien de cette sonnette, 0 si elle n'est liée à aucun. */
    static int bien(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getInt("Bien");
    }

    static void lier(ItemStack stack, Bien b) {
        CompoundTag t = new CompoundTag();
        t.putInt("Bien", b.id);
        t.putString("BienNom", b.nom);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(t));
    }

    @Override
    public InteractionResult place(BlockPlaceContext context) {
        if (context.getPlayer() instanceof ServerPlayer p) {
            String non = SonnetteBlock.refus(p, bien(context.getItemInHand()), context.getClickedPos());
            if (non == null && context.getClickedFace().getAxis().isVertical()) non = "Une sonnette se pose sur un mur.";
            if (non != null) {
                p.displayClientMessage(Component.literal(non), true);
                // Le client l'a déjà montrée posée : on lui rend la case et l'objet.
                p.connection.send(new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(context.getLevel(), context.getClickedPos()));
                p.inventoryMenu.sendAllDataToRemote();
                return InteractionResult.FAIL;
            }
        } else if (context.getClickedFace().getAxis().isVertical()) return InteractionResult.FAIL;
        return super.place(context);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        String nom = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getString("BienNom");
        lines.add(Component.literal(bien(stack) == 0 ? "Liée à aucun logement : mesure-le avec le mètre" : nom.isEmpty() ? "Pour le logement que tu viens de mesurer" : "Pour « " + nom + " »")
                .withStyle(bien(stack) == 0 ? ChatFormatting.DARK_GRAY : ChatFormatting.GOLD));
        super.appendHoverText(stack, context, lines, flag);
    }
}
