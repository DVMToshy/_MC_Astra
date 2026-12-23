package fr.pandoramc.guide;

import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Livre tutoriel ({@code guide_<nom>}) : clic droit pour le lire. Il ne garde rien, tout se passe chez le joueur. */
public class GuideItem extends Item {
    public static final String PREFIXE = "guide_";
    private final String nom;

    public GuideItem(Properties properties, String id) {
        super(properties);
        this.nom = id.substring(PREFIXE.length());
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (level.isClientSide) {
            player.playSound(SoundEvents.BOOK_PAGE_TURN, 1F, 1F);
            Guides.ouvreur.accept(nom);
        }
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
    }
}
