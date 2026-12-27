package fr.pandoramc.outfit;

import java.util.List;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.blessures.Blessures;
import fr.pandoramc.blessures.Impact;
import fr.pandoramc.inventory.Equipment;
import fr.pandoramc.mob.Bandit;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * Ce que protègent les vêtements et les accessoires ({@code armure} et {@code pare_balles} dans content/outfits).
 *
 * - {@code armure} : points d'armure de Minecraft, contre les coups et une partie des dégâts des balles. Un vêtement les
 *   donne comme une armure ; un accessoire (gilet, cagoule...) est hors des emplacements d'armure, on les ajoute au joueur.
 * - {@code pare_balles} : part des dégâts d'une balle qui est arrêtée, seulement si elle touche ce que la pièce couvre
 *   (gilet et haut : le torse, casque et cagoule : la tête, pantalon et chaussures : les jambes).
 */
public final class Protection {
    private Protection() {}

    private static ResourceLocation id(String nom) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "protection_" + nom);
    }

    /** Points d'armure d'un vêtement, comptés par Minecraft quand il est porté. */
    static ItemAttributeModifiers attributs(EquipmentSlot slot, double armure) {
        return ItemAttributeModifiers.builder().add(Attributes.ARMOR,
                new AttributeModifier(id(slot.getName()), armure, AttributeModifier.Operation.ADD_VALUE),
                EquipmentSlotGroup.bySlot(slot)).build().withTooltip(false);
    }

    /** Points d'armure des accessoires portés ; appelé quand les cases d'équipement changent (voir EquipSync). */
    public static void actualiser(ServerPlayer player) {
        AttributeInstance armure = player.getAttribute(Attributes.ARMOR);
        if (armure == null) return;
        ItemStackHandler cases = Equipment.handler(player);
        for (Equipment.Kind kind : Equipment.Kind.values()) {
            Outfits.Piece piece = piece(cases.getStackInSlot(kind.ordinal()));
            if (piece == null || piece.armure() == 0) armure.removeModifier(id(kind.id));
            else armure.addOrUpdateTransientModifier(new AttributeModifier(id(kind.id), piece.armure(), AttributeModifier.Operation.ADD_VALUE));
        }
    }

    @Nullable
    private static Outfits.Piece piece(ItemStack stack) {
        return stack.getItem() instanceof OutfitPieceItem item ? item.piece() : null;
    }

    /** Une balle qui touche un gilet pare-balles, un casque... perd une partie de ses dégâts. */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onBalle(LivingIncomingDamageEvent event) {
        LivingEntity cible = event.getEntity();
        if (!(cible instanceof ServerPlayer || cible instanceof Bandit) || !event.getSource().is(Blessures.BALLES)) return;
        if (!porte(cible)) return;
        Impact.Point point = Blessures.impact(cible, event.getSource());
        if (point != null) event.setAmount(event.getAmount() * passe(cible, point.partie()));
    }

    private static boolean porte(LivingEntity cible) {
        for (int partie : new int[] {Impact.TETE, Impact.CORPS, Impact.JAMBE_DROITE}) if (passe(cible, partie) < 1) return true;
        return false;
    }

    /** Part des dégâts d'une balle qui passe à travers ce que porte la cible sur cette partie du corps (1 = tout). */
    public static float passe(LivingEntity cible, int partie) {
        float reste = 1;
        for (EquipmentSlot slot : switch (partie) {
            case Impact.TETE -> List.of(EquipmentSlot.HEAD);
            case Impact.CORPS -> List.of(EquipmentSlot.CHEST);
            case Impact.JAMBE_DROITE, Impact.JAMBE_GAUCHE -> List.of(EquipmentSlot.LEGS, EquipmentSlot.FEET);
            default -> List.<EquipmentSlot>of();
        }) reste *= passe(cible.getItemBySlot(slot));
        if (cible instanceof Player player) {
            ItemStackHandler cases = Equipment.handler(player);
            if (partie == Impact.TETE) reste *= passe(cases.getStackInSlot(Equipment.Kind.CAGOULE.ordinal()));
            if (partie == Impact.CORPS) reste *= passe(cases.getStackInSlot(Equipment.Kind.GILET.ordinal()));
        }
        return reste;
    }

    private static float passe(ItemStack stack) {
        Outfits.Piece piece = piece(stack);
        return piece == null ? 1 : 1 - piece.pareBalles() / 100F;
    }

    // --- Bulle de l'item --------------------------------------------------------------------------

    static void bulle(Outfits.Piece piece, List<Component> lignes) {
        if (piece.armure() > 0) {
            lignes.add(Component.literal("Protection : " + niveau(piece) + " (" + nombre(piece.armure()) + ")").withStyle(ChatFormatting.BLUE));
        }
        if (piece.pareBalles() > 0) {
            String ou = "head".equals(piece.key()) || "cagoule".equals(piece.equipement()) ? "à la tête"
                    : "chest".equals(piece.key()) ? "au torse" : "aux jambes";
            lignes.add(Component.literal("Arrête " + piece.pareBalles() + " % des dégâts d'une balle " + ou).withStyle(ChatFormatting.BLUE));
        }
    }

    /** Un casque ou des bottes couvrent moins qu'une veste : à points égaux, ils sont de meilleure qualité. */
    private static String niveau(Outfits.Piece piece) {
        boolean petit = "head".equals(piece.key()) || "feet".equals(piece.key())
                || "cagoule".equals(piece.equipement()) || "montre".equals(piece.equipement());
        double n = piece.armure() * (petit ? 2 : "legs".equals(piece.key()) ? 1.3 : 1);
        return n < 0.7 ? "très faible" : n < 1.4 ? "faible" : n < 2.6 ? "moyenne" : n < 4.5 ? "bonne" : "très bonne";
    }

    private static String nombre(double n) {
        return n == Math.rint(n) ? String.valueOf((int) n) : String.valueOf(n).replace('.', ',');
    }
}
