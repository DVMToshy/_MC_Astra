package fr.pandoramc.armes;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.ItemAbility;

/** Une arme de {@link Melee}. */
public final class MeleeItem extends SwordItem {
    public final Melee arme;

    public MeleeItem(Melee arme, Tier tier, Properties props, ItemAttributeModifiers base) {
        super(tier, props.attributes(plus(plus(base, arme, "portee", Attributes.ENTITY_INTERACTION_RANGE, arme.portee), arme, "recul", Attributes.ATTACK_KNOCKBACK, arme.recul)),
                arme.creuse == null ? SwordItem.createToolProperties() : tier.createToolProperties(arme.creuse));
        this.arme = arme;
    }

    private static ItemAttributeModifiers plus(ItemAttributeModifiers a, Melee arme, String nom, Holder<Attribute> attribut, double valeur) {
        return valeur == 0 ? a : a.withModifierAdded(attribut, new AttributeModifier(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, arme.id + "_" + nom),
                valeur, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND);
    }

    /** Chaque coup vise une seule cible : pas de balayage d'épée. */
    @Override
    public boolean canPerformAction(ItemStack stack, ItemAbility action) {
        return action != ItemAbilities.SWORD_SWEEP && super.canPerformAction(stack, action);
    }
}
