package fr.pandoramc.outfit;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.blessures.Blessures;
import fr.pandoramc.blessures.Impact;
import fr.pandoramc.inventory.Equipment;
import fr.pandoramc.mob.Bandit;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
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
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * Ce que protègent les vêtements et les accessoires, sur les joueurs et les bandits (valeurs : {@link Tenues}).
 *
 * - Balle, tranchant, contondant, morsure, griffure, chute : chaque pièce en arrête un pourcentage, seulement là où elle
 *   couvre le corps. Plusieurs pièces au même endroit : chacune arrête sa part de ce que la précédente laisse passer.
 * - Le reste (explosion...) : points d'armure de Minecraft. Ils ne comptent pas en plus des pourcentages.
 */
public final class Protection {
    private static final EquipmentSlot[] VETEMENTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    /** Hauteur sur la jambe (0 = hanche, 1 = pied) où commencent les chaussures, et sur le bras où commencent les gants. */
    private static final float CHAUSSURE = 0.65F, GANT = 0.6F;

    private Protection() {}

    private static ResourceLocation id(String nom) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "protection_" + nom);
    }

    @Nullable
    private static Outfits.Piece piece(ItemStack stack) {
        return stack.getItem() instanceof OutfitPieceItem item ? item.piece() : null;
    }

    // --- Points d'armure --------------------------------------------------------------------------

    /** Points d'armure d'un vêtement, comptés par Minecraft quand il est porté. */
    static ItemAttributeModifiers attributs(Outfits.Piece piece) {
        double armure = points(piece);
        if (armure == 0) return ItemAttributeModifiers.EMPTY;
        return ItemAttributeModifiers.builder().add(Attributes.ARMOR, modif(piece.slot().getName(), armure),
                EquipmentSlotGroup.bySlot(piece.slot())).build().withTooltip(false);
    }

    private static double points(@Nullable Outfits.Piece piece) {
        return piece == null || !Tenues.actif() ? 0 : Tenues.stats(piece).armure();
    }

    private static AttributeModifier modif(String nom, double armure) {
        return new AttributeModifier(id(nom), armure, AttributeModifier.Operation.ADD_VALUE);
    }

    private static void poser(AttributeInstance armure, String nom, double points) {
        if (points == 0) armure.removeModifier(id(nom));
        else armure.addOrUpdateTransientModifier(modif(nom, points));
    }

    /** Points d'armure des accessoires portés ; appelé quand les cases d'équipement changent (voir EquipSync). */
    public static void actualiser(ServerPlayer player) {
        AttributeInstance armure = player.getAttribute(Attributes.ARMOR);
        if (armure == null) return;
        ItemStackHandler cases = Equipment.handler(player);
        for (Equipment.Kind kind : Equipment.Kind.values()) poser(armure, kind.id, points(piece(cases.getStackInSlot(kind.ordinal()))));
    }

    /** Les réglages ont changé : points d'armure recalculés pour ceux qui portent déjà des vêtements. */
    static void toutActualiser(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity e : level.getAllEntities()) {
                if (!(e instanceof LivingEntity porteur) || !(porteur instanceof Player || porteur instanceof Bandit)) continue;
                AttributeInstance armure = porteur.getAttribute(Attributes.ARMOR);
                if (armure == null) continue;
                for (EquipmentSlot slot : VETEMENTS) poser(armure, slot.getName(), points(piece(porteur.getItemBySlot(slot))));
                if (porteur instanceof ServerPlayer player) actualiser(player);
            }
        }
    }

    // --- Dégâts -----------------------------------------------------------------------------------

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onDegats(LivingIncomingDamageEvent event) {
        LivingEntity cible = event.getEntity();
        if (!Tenues.actif() || !(cible instanceof ServerPlayer || cible instanceof Bandit)) return;
        DamageSource source = event.getSource();
        Degat type = Degat.de(source);
        if (type == null || !habille(cible)) return;
        if (type == Degat.CHUTE) {
            event.setAmount(event.getAmount() * passe(cible, type, Impact.JAMBE_DROITE, 1));
        } else {
            Impact.Point point = Blessures.impact(cible, source);
            if (point != null) event.setAmount(event.getAmount() * passe(cible, type, point.partie(), point.v()));
        }
        // Les points d'armure des vêtements ne comptent pas une deuxième fois ; ceux d'une autre armure, si.
        event.addReductionModifier(DamageContainer.Reduction.ARMOR, (degats, reduction) -> {
            if (reduction <= 0) return reduction;
            float avant = degats.getNewDamage(), reste = (float) Math.max(0, cible.getArmorValue() - armureVetements(cible));
            return avant - CombatRules.getDamageAfterAbsorb(cible, avant, source, reste, (float) cible.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
        });
    }

    private static List<Outfits.Piece> portees(LivingEntity cible) {
        List<Outfits.Piece> liste = new ArrayList<>();
        for (EquipmentSlot slot : VETEMENTS) {
            Outfits.Piece p = piece(cible.getItemBySlot(slot));
            if (p != null) liste.add(p);
        }
        if (cible instanceof Player player) {
            ItemStackHandler cases = Equipment.handler(player);
            for (int i = 0; i < cases.getSlots(); i++) {
                Outfits.Piece p = piece(cases.getStackInSlot(i));
                if (p != null) liste.add(p);
            }
        }
        return liste;
    }

    private static boolean habille(LivingEntity cible) {
        return !portees(cible).isEmpty();
    }

    private static double armureVetements(LivingEntity cible) {
        return portees(cible).stream().mapToDouble(Protection::points).sum();
    }

    /**
     * Part des dégâts qui passe à travers ce que porte la cible (1 = tout).
     *
     * @param partie partie du corps touchée (voir {@link Impact})
     * @param v      hauteur du coup sur cette partie, de 0 (haut) à 1 (bas)
     */
    public static float passe(LivingEntity cible, Degat type, int partie, float v) {
        float reste = 1;
        for (Outfits.Piece p : portees(cible)) {
            if (couvre(p, type, partie, v)) reste *= 1 - Mth.clamp(Tenues.stats(p).arrete(type) * Tenues.force() / 10000F, 0, Tenues.MAX / 100F);
        }
        return reste;
    }

    private static boolean couvre(Outfits.Piece p, Degat type, int partie, float v) {
        boolean bras = partie == Impact.BRAS_DROIT || partie == Impact.BRAS_GAUCHE, jambe = partie == Impact.JAMBE_DROITE || partie == Impact.JAMBE_GAUCHE;
        if (p.equipement() != null) return switch (p.equipement()) {
            case "cagoule" -> partie == Impact.TETE;
            case "montre" -> bras && v >= GANT;
            default -> partie == Impact.CORPS;
        };
        return switch (p.slot()) {
            case HEAD -> partie == Impact.TETE;
            case CHEST -> partie == Impact.CORPS || bras;
            case LEGS -> jambe;
            default -> jambe && (v >= CHAUSSURE || type == Degat.CHUTE);
        };
    }

    // --- Bulle de l'item --------------------------------------------------------------------------

    static void bulle(Outfits.Piece piece, List<Component> lignes) {
        if (!Tenues.actif()) return;
        Tenues.Stats s = Tenues.stats(piece);
        List<Degat> types = new ArrayList<>();
        for (Degat d : Degat.values()) if (s.arrete(d) > 0) types.add(d);
        if (types.isEmpty()) return;
        lignes.add(Component.literal("Protection " + niveau(s) + " (" + ou(piece) + ")").withStyle(ChatFormatting.BLUE));
        for (int i = 0; i < types.size(); i += 2) {
            MutableComponent ligne = Component.literal(" ");
            for (int k = i; k < Math.min(types.size(), i + 2); k++) {
                Degat d = types.get(k);
                ligne.append(Component.literal((k > i ? "   " : "") + d.nom + " ").withStyle(ChatFormatting.GRAY))
                        .append(Component.literal(s.arrete(d) + " %").withStyle(style -> style.withColor(d.couleur)));
            }
            lignes.add(ligne);
        }
    }

    /** Partie du corps que la pièce protège. */
    public static String ou(Outfits.Piece piece) {
        if (piece.equipement() != null) return switch (piece.equipement()) {
            case "cagoule" -> "tête";
            case "montre" -> "mains";
            default -> "torse";
        };
        return switch (piece.slot()) {
            case HEAD -> "tête";
            case CHEST -> "torse et bras";
            case LEGS -> "jambes";
            default -> "pieds";
        };
    }

    public static String niveau(Tenues.Stats s) {
        double coups = 0;
        for (Degat d : Degat.COUPS) coups += s.arrete(d);
        double n = Math.max(s.arrete(Degat.BALLE), coups / Degat.COUPS.length);
        return n < 6 ? "très faible" : n < 15 ? "faible" : n < 32 ? "moyenne" : n < 46 ? "bonne" : "très bonne";
    }
}
