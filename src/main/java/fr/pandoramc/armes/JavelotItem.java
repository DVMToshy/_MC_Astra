package fr.pandoramc.armes;

import java.util.List;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.armes.Arc.Type;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.ItemAbility;
import net.neoforged.neoforge.network.PacketDistributor;

/** Le javelot : arme de main à longue portée, et arme de jet au clic droit maintenu puis relâché. */
public final class JavelotItem extends SwordItem {
    public JavelotItem(Tier tier, Properties props, ItemAttributeModifiers base) {
        // Il est long : il touche un peu plus loin que les autres armes.
        super(tier, props.attributes(base.withModifierAdded(Attributes.ENTITY_INTERACTION_RANGE, new AttributeModifier(
                ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "javelot_portee"), 0.75, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND)));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResultHolder.pass(stack);
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity e, int reste) {
        if (!(e instanceof Player player)) return;
        float elan = Javelot.elan(getUseDuration(stack, e) - reste);
        if (elan < Javelot.MINI) return;
        if (level.isClientSide) {
            Javelot.jete.accept(e.getId(), elan);
            return;
        }
        PacketDistributor.sendToPlayersTrackingEntity(e, new Javelot.Jet(e.getId(), elan));
        ItemStack parti = stack.copyWithCount(1);
        Fleche f = new Fleche((ServerLevel) level, player, parti, Type.JAVELOT);
        // Lancé trop tôt ou en marchant, il part un peu de travers.
        double ecart = 0.003 + (1 - elan) * 0.03 + Math.min(0.02, player.getKnownMovement().horizontalDistance() * 0.05);
        float haut = (float) Math.toDegrees(Arc.chute(Arc.Genre.POULIES, Type.JAVELOT, Javelot.PORTEE));
        Vec3 dir = Vec3.directionFromRotation(player.getXRot() - haut, player.getYRot())
                .add(level.random.triangle(0, ecart), level.random.triangle(0, ecart), level.random.triangle(0, ecart)).normalize();
        f.lancer(dir.scale(Arc.vitesse(Arc.Genre.POULIES, Type.JAVELOT, elan)));
        // En créatif aussi il quitte la main : on va le rechercher.
        f.pickup = AbstractArrow.Pickup.ALLOWED;
        level.addFreshEntity(f);
        ArcItem.son(player, SoundEvents.TRIDENT_THROW.value(), 0.8F, 0.85F + level.random.nextFloat() * 0.1F);
        player.awardStat(Stats.ITEM_USED.get(this));
        stack.shrink(1);
    }

    /** Un coup de pointe ne balaie pas les voisins. */
    @Override
    public boolean canPerformAction(ItemStack stack, ItemAbility action) {
        return action != ItemAbilities.SWORD_SWEEP && super.canPerformAction(stack, action);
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
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> lignes, TooltipFlag flag) {
        for (String s : new String[]{"Clic gauche : piquer", "Accroupi + clic gauche : frapper avec le talon, repousse",
                "Clic droit maintenu puis relâché : lancer", "Clic gauche en armant : baisser le bras",
                "Planté : marche dessus, ou regarde-le et clic droit"})
            lignes.add(Component.literal(s).withStyle(ChatFormatting.GRAY));
        lignes.add(Component.literal("Touche où tu regardes à " + Javelot.PORTEE + " m, vise plus haut au-delà").withStyle(ChatFormatting.DARK_GRAY));
    }
}
