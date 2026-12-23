package fr.pandoramc.document;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** Document imprimé (quête ou annonce) : clic droit pour le lire. Se punaise aussi sur les tableaux. */
public class DocumentItem extends Item {
    public DocumentItem(Properties properties) {
        super(properties);
    }

    @Override
    public Component getName(ItemStack stack) {
        Documents.Doc d = stack.get(Documents.DOC.get());
        if (d == null) return super.getName(stack);
        String t = d.title().isBlank() ? "Sans titre" : d.title();
        if (d.expulsion()) return Component.literal("Avis d'expulsion : " + t);
        return Component.literal((d.quest() ? "Quête : " : "Annonce : ") + t);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) Documents.openDoc.accept(stack);
        else level.playSound(null, player.blockPosition(), SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 0.6F, 1.2F);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        Documents.Doc d = stack.get(Documents.DOC.get());
        if (d == null) {
            lines.add(Component.literal("Page blanche").withStyle(ChatFormatting.GRAY));
            return;
        }
        if (!d.faction().isEmpty()) lines.add(Component.literal(d.emblem() + " " + d.faction()).withColor(d.color()));
        if (!d.author().isEmpty()) lines.add(Component.literal("Rédigé par " + d.author()).withStyle(ChatFormatting.GRAY));
        if (d.expulsion()) lines.add(Component.literal("À coller sur la sonnette du logement").withStyle(ChatFormatting.GRAY));
        lines.add(Component.literal("Clic droit pour lire").withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
    }
}
