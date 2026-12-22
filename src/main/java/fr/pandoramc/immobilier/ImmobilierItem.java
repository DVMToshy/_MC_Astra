package fr.pandoramc.immobilier;

import java.util.List;

import net.minecraft.ChatFormatting;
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
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

/** Le catalogue immobilier en main : clic droit pour le lire ; un agent ou un administrateur peut aussi le poser. */
public class ImmobilierItem extends BlockItem {
    public ImmobilierItem(Block block, Properties properties) {
        super(block, properties.stacksTo(1));
    }

    /** Un joueur qui n'est pas agent ne pourrait plus le ramasser : il le lit seulement. */
    @Override
    public InteractionResult place(BlockPlaceContext context) {
        return context.getPlayer() == null || ImmobilierBlock.metier(context.getPlayer()) ? super.place(context) : InteractionResult.PASS;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer sp) {
            level.playSound(null, sp.getX(), sp.getY(), sp.getZ(), SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 1F, 1F);
            ImmobilierNetwork.envoyer(sp, ImmobilierNetwork.LIVRE, 0);
        }
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.literal("Toujours à jour, où qu'il soit").withStyle(ChatFormatting.GRAY));
        super.appendHoverText(stack, context, lines, flag);
    }
}
