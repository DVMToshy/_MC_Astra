package fr.pandoramc.polaroid;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** L'appareil : clic droit pour viser. Une fois la photo prise, elle sort devant puis va dans l'inventaire. */
public class PolaroidItem extends Item {
    public PolaroidItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (stack.has(Polaroid.SORTIE.get())) return InteractionResultHolder.pass(stack);
        if (level.isClientSide && player.isLocalPlayer()) fr.pandoramc.polaroid.client.ViseurPolaroid.ouvrir();
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (!(entity instanceof ServerPlayer p)) return;
        if (stack.has(Polaroid.VISE.get()) && p.getMainHandItem() != stack && p.getOffhandItem() != stack) stack.remove(Polaroid.VISE.get());
        Long debut = stack.get(Polaroid.SORTIE.get());
        if (debut == null) return;
        long age = level.getGameTime() - debut;
        if (age == 12) level.playSound(null, p.getX(), p.getEyeY(), p.getZ(), SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, SoundSource.PLAYERS, 0.8F, 0.8F);
        if (age >= 0 && age < Polaroid.SORTIE_TICKS) return;
        Polaroid.Photo photo = stack.remove(Polaroid.PHOTO.get());
        stack.remove(Polaroid.SORTIE.get());
        if (photo == null) return;
        ItemStack tirage = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("pandoramc", "photo_polaroid")));
        tirage.set(Polaroid.PHOTO.get(), photo);
        if (!p.getInventory().add(tirage)) p.drop(tirage, false);
        level.playSound(null, p.getX(), p.getEyeY(), p.getZ(), SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 0.8F, 1.3F);
    }

    /** Pas d'animation de changement d'objet quand la photo sort. */
    @Override
    public boolean shouldCauseReequipAnimation(ItemStack avant, ItemStack apres, boolean autreCase) {
        return autreCase || !avant.is(apres.getItem());
    }
}
