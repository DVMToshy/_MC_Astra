package fr.pandoramc.armes;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/**
 * Plan d'arme. Vierge (trouvé dans le loot) : roulé, on le déroule pour découvrir l'arme (un plan « loot » au hasard).
 * Déroulé : on l'ouvre devant soi pour le lire et l'apprendre ; le plan disparaît et l'arme apparaît à l'établi d'armes.
 */
public class PlanItem extends Item {
    public PlanItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        String id = stack.get(Armurerie.PLAN.get());
        if (id == null) {
            lines.add(Component.literal("Un plan d'arme roulé et taché.").withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
            lines.add(Component.literal("Déroule-le pour voir l'arme.").withStyle(ChatFormatting.GOLD));
            return;
        }
        Armurerie.Craft c = Armurerie.craft(id);
        if (c == null) {
            lines.add(Component.literal("Ce plan est devenu illisible.").withStyle(ChatFormatting.RED));
            return;
        }
        lines.add(Component.literal(c.parts().size() + " pièces · base " + c.base() + " %").withStyle(ChatFormatting.GRAY));
        if (c.source().equals("loot"))
            lines.add(Component.literal("Rareté : " + Armurerie.rarete(c).nom()).withStyle(st -> st.withColor(Armurerie.rareteCouleur(c) & 0xFFFFFF)));
        lines.add(Component.literal("Ouvre-le pour l'étudier.").withStyle(ChatFormatting.GOLD));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (stack.get(Armurerie.PLAN.get()) != null) {
            if (level.isClientSide) Armurerie.openPlan.accept(hand);
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        if (!(player instanceof ServerPlayer sp)) return InteractionResultHolder.success(stack);
        Armurerie.Craft c = Armurerie.drawLootPlan(sp);
        if (c == null) {
            sp.displayClientMessage(Component.literal("Ce plan est trop abîmé pour être lu."), true);
            return InteractionResultHolder.fail(stack);
        }
        Armurerie.name(stack, c);
        level.playSound(null, sp.blockPosition(), SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 0.8F, 0.9F);
        sp.displayClientMessage(Component.literal("Un plan de « " + c.nom() + " »"), true);
        return InteractionResultHolder.consume(stack);
    }
}
