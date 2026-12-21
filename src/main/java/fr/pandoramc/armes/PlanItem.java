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
 * Plan d'arme. Vierge (trouvé dans le loot) : plié, on le déplie pour découvrir l'arme (un plan « loot » au hasard).
 * Déplié (ou acheté à un PNJ) : on l'étudie pour apprendre le plan, qui apparaît alors à l'établi d'armes.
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
        lines.add(Component.literal(Armurerie.knowsClient(c) ? "Tu connais déjà ce plan." : "Étudie-le pour l'apprendre.")
                .withStyle(Armurerie.knowsClient(c) ? ChatFormatting.DARK_GRAY : ChatFormatting.GOLD));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!(player instanceof ServerPlayer sp)) return InteractionResultHolder.success(stack);
        String id = stack.get(Armurerie.PLAN.get());
        if (id == null) {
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
        Armurerie.Craft c = Armurerie.craft(id);
        if (c == null) {
            sp.displayClientMessage(Component.literal("Ce plan est devenu illisible."), true);
            return InteractionResultHolder.fail(stack);
        }
        if (!Armurerie.learn(sp, c)) {
            sp.displayClientMessage(Component.literal("Tu connais déjà ce plan."), true);
            return InteractionResultHolder.fail(stack);
        }
        if (!sp.getAbilities().instabuild) stack.shrink(1);
        level.playSound(null, sp.blockPosition(), SoundEvents.BOOK_PUT, SoundSource.PLAYERS, 0.8F, 1.0F);
        sp.displayClientMessage(Component.literal("Plan appris : " + c.nom() + ". Il t'attend à l'établi d'armes."), true);
        return InteractionResultHolder.consume(stack);
    }
}
