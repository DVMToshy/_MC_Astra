package fr.pandoramc.immobilier;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

/** Le catalogue immobilier en main : clic droit pour le lire ; ceux qui travaillent pour une agence peuvent aussi le poser. */
public class ImmobilierItem extends BlockItem {
    public ImmobilierItem(Block block, Properties properties) {
        super(block, properties.stacksTo(1));
    }

    /** L'agence de ce livre, vide s'il est encore neuf. */
    static String agence(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getString("Agence");
    }

    static void lier(ItemStack stack, String cle, String nom) {
        CompoundTag t = new CompoundTag();
        t.putString("Agence", cle);
        t.putString("AgenceNom", nom);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(t));
    }

    /** Un joueur qui n'est pas agent ne pourrait plus le ramasser : il le lit seulement. */
    @Override
    public InteractionResult place(BlockPlaceContext context) {
        String cle = agence(context.getItemInHand());
        boolean peut = context.getPlayer() == null
                || (context.getPlayer() instanceof ServerPlayer sp ? ImmobilierNetwork.pourPoser(sp, cle) : ImmobilierNetwork.pourPoser(ImmobilierNetwork.metiers, cle)) != null;
        return peut ? super.place(context) : InteractionResult.PASS;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer sp) {
            level.playSound(null, sp.getX(), sp.getY(), sp.getZ(), SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 1F, 1F);
            ImmobilierNetwork.envoyer(sp, ImmobilierNetwork.LIVRE, 0, ImmobilierNetwork.pourLire(sp, agence(player.getItemInHand(hand))));
        }
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        String nom = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getString("AgenceNom");
        lines.add(Component.literal(nom.isEmpty() ? "Neuf : posé, il devient celui de ta faction" : "Agence de " + nom).withStyle(nom.isEmpty() ? ChatFormatting.DARK_GRAY : ChatFormatting.GOLD));
        lines.add(Component.literal("Toujours à jour, où qu'il soit").withStyle(ChatFormatting.GRAY));
        super.appendHoverText(stack, context, lines, flag);
    }
}
