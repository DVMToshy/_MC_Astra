package fr.pandoramc.catalogue;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

/** Le catalogue en main : clic droit dans le vide pour l'ouvrir, sur un bloc pour le poser (il garde tout ce qu'il contient). */
public class CatalogueItem extends BlockItem {
    public CatalogueItem(Block block, Properties properties) {
        super(block, properties.stacksTo(1));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player instanceof ServerPlayer sp) {
            level.playSound(null, sp.getX(), sp.getY(), sp.getZ(), SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 1F, 1F);
            Catalogues.openHeld(sp, hand);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        CompoundTag data = Catalogues.data(stack);
        String title = data.getString("Titre");
        if (!title.isEmpty()) lines.add(Component.literal("« " + title + " »").withStyle(ChatFormatting.GOLD));
        int n = Catalogues.articles(data).size();
        lines.add(Component.literal(n == 0 ? "Aucun article" : n == 1 ? "1 article" : n + " articles").withStyle(ChatFormatting.GRAY));
        if (!data.getString("Nom").isEmpty()) {
            lines.add(Component.literal("Tenu par " + data.getString("Nom")).withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
        }
        super.appendHoverText(stack, context, lines, flag);
    }

    /** Écrire dedans ne relance pas l'animation « item sorti de la poche ». */
    @Override
    public boolean shouldCauseReequipAnimation(ItemStack before, ItemStack after, boolean slotChanged) {
        return slotChanged || before.getItem() != after.getItem();
    }
}
