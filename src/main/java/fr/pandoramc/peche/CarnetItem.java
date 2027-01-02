package fr.pandoramc.peche;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

/** Le carnet de pêche : mes prises, mes records, ceux du serveur, et ce qu'on sait de chaque espèce. */
public class CarnetItem extends Item {
    public static final String ID = "carnet_de_peche";

    public CarnetItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player p, InteractionHand hand) {
        if (p instanceof ServerPlayer sp) {
            PacketDistributor.sendToPlayer(sp, Peche.Pages.de(sp));
            Peche.son(p, SoundEvents.BOOK_PAGE_TURN, 0.8F, 1);
        }
        return InteractionResultHolder.sidedSuccess(p.getItemInHand(hand), level.isClientSide);
    }
}
