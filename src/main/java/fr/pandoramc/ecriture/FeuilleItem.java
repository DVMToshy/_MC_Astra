package fr.pandoramc.ecriture;

import java.util.Comparator;
import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** Feuille : blanche au départ ; on l'ouvre pour la lire, ou pour y écrire si on a un crayon ou un stylo sur soi. */
public class FeuilleItem extends Item {
    public FeuilleItem(Properties properties) {
        super(properties);
    }

    @Override
    public Component getName(ItemStack stack) {
        Feuille f = stack.get(Ecriture.CONTENU.get());
        if (f == null || f.isEmpty()) return super.getName(stack);
        return Component.literal(f.notes().isEmpty() ? "Feuille dessinée" : "Feuille écrite");
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        Feuille f = stack.get(Ecriture.CONTENU.get());
        if (f == null || f.isEmpty()) {
            lines.add(Component.literal(f == null ? "Une feuille blanche." : "Une feuille qui a déjà servi.").withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
            return;
        }
        List<Feuille.Note> sorted = f.notes().stream()
                .sorted(Comparator.comparingInt(Feuille.Note::y).thenComparingInt(Feuille.Note::x)).toList();
        for (int i = 0; i < Math.min(3, sorted.size()); i++) {
            String t = sorted.get(i).text();
            if (t.length() > 34) t = t.substring(0, 33) + "…";
            lines.add(Component.literal(t).withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
        }
        if (sorted.size() > 3) lines.add(Component.literal("…").withStyle(ChatFormatting.DARK_GRAY));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) Ecriture.open.accept(hand);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }
}
