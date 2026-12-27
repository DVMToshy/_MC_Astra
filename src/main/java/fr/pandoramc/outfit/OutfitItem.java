package fr.pandoramc.outfit;

import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.Level;

/**
 * Une pièce de tenue (couvre-chef, haut, bas ou chaussures). Elle se range dans l'emplacement d'armure
 * correspondant (clic droit, maj + clic, ou glisser) et protège selon ses réglages (voir Protection).
 * L'emplacement est synchronisé par Minecraft avec tous les joueurs ; le dessin est fait par OutfitLayer.
 */
public class OutfitItem extends OutfitPieceItem implements Equipable {
    public OutfitItem(Properties properties, Outfits.Piece piece) {
        super(properties, piece);
    }

    @Override
    public EquipmentSlot getEquipmentSlot() {
        return piece().slot();
    }

    /** Points d'armure : lus à chaque fois, car on peut les changer en jeu. */
    @Override
    public ItemAttributeModifiers getDefaultAttributeModifiers(ItemStack stack) {
        return Protection.attributs(piece());
    }

    @Override
    public Holder<SoundEvent> getEquipSound() {
        return SoundEvents.ARMOR_EQUIP_LEATHER;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        return swapWithEquipmentSlot(this, level, player, hand);
    }
}
