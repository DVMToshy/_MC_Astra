package fr.pandoramc.peche;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

/** Canne à pêche : maintenir et relâcher pour lancer, cliquer pour ferrer, maintenir pour mouliner. */
public final class CanneItem extends Item {
    public static final int ELAN = 22;
    public final Canne sorte;

    public CanneItem(Properties props, Canne sorte) {
        super(props.durability(sorte.usure));
        this.sorte = sorte;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player p, InteractionHand hand) {
        ItemStack canne = p.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResultHolder.pass(canne);
        Ligne l = Ligne.de(p);
        if (l != null) {
            if (!l.clic(p)) return InteractionResultHolder.consume(canne);
        } else {
            if (canne.has(Peche.FIL_CASSE.get())) {
                if (!level.isClientSide) refaire(p, canne);
                return InteractionResultHolder.consume(canne);
            }
            if (!p.hasInfiniteMaterials() && !Appat.choisi(p).leurre() && !Peche.a(p, "hamecon")) {
                if (!level.isClientSide) p.displayClientMessage(Component.literal("Il te faut un hameçon ou un leurre"), true);
                return InteractionResultHolder.fail(canne);
            }
            Peche.arme(p, true);
        }
        p.startUsingItem(hand);
        return InteractionResultHolder.consume(canne);
    }

    private static void refaire(Player p, ItemStack canne) {
        if (!p.hasInfiniteMaterials() && !Peche.enlever(p, "fil_de_peche")) {
            p.displayClientMessage(Component.literal("Le fil est cassé : il te faut du fil de pêche"), true);
            return;
        }
        canne.remove(Peche.FIL_CASSE.get());
        Peche.son(p, Peche.SON_CLIC.get(), 0.8F, 0.8F);
        p.displayClientMessage(Component.literal("Fil remplacé"), true);
    }

    public static float elan(int ticks) {
        return Math.clamp(ticks / (float) ELAN, 0, 1);
    }

    @Override
    public void releaseUsing(ItemStack canne, Level level, LivingEntity e, int reste) {
        if (!(e instanceof Player p) || Ligne.de(p) != null || !Peche.arme(p)) return;
        Peche.arme(p, false);
        float elan = elan(getUseDuration(canne, e) - reste);
        if (elan < 0.15F || !(level instanceof ServerLevel monde)) return;
        Ligne.lancer(monde, p, canne, sorte, elan);
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity e) {
        return 72000;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.NONE;
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack avant, ItemStack apres, boolean change) {
        return change || avant.getItem() != apres.getItem();
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> lignes, TooltipFlag flag) {
        if (stack.has(Peche.FIL_CASSE.get())) lignes.add(Component.literal("Fil cassé : clic droit avec du fil de pêche").withStyle(ChatFormatting.RED));
        lignes.add(Component.literal("Lance à " + sorte.v("portee") + " m, tient " + sorte.v("kilos") + " kg").withStyle(ChatFormatting.GRAY));
        for (String s : new String[]{"Clic droit maintenu puis relâché : lancer", "Le flotteur coule : clic droit pour ferrer", "Clic droit maintenu : mouliner",
                "Accroupi + clic droit : tout ramener"}) lignes.add(Component.literal(s).withStyle(ChatFormatting.DARK_GRAY));
    }
}
