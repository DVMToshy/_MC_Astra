package fr.pandoramc.peche;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** Une nasse ou un casier : clic droit sur l'eau pour la couler, sa bouée reste en surface ({@link Nasse}). */
public class NasseItem extends Item {
    private final Nasse.Sorte sorte;

    public NasseItem(Properties properties, Nasse.Sorte sorte) {
        super(properties);
        this.sorte = sorte;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player p, InteractionHand hand) {
        ItemStack s = p.getItemInHand(hand);
        BlockHitResult hit = getPlayerPOVHitResult(level, p, ClipContext.Fluid.ANY);
        if (hit.getType() != HitResult.Type.BLOCK || !level.getFluidState(hit.getBlockPos()).is(FluidTags.WATER)) return InteractionResultHolder.pass(s);
        if (!(level instanceof ServerLevel monde)) return InteractionResultHolder.success(s);
        BlockPos.MutableBlockPos q = hit.getBlockPos().mutable();
        for (int i = 0; i < 24 && level.getFluidState(q.above()).is(FluidTags.WATER); i++) q.move(0, 1, 0);
        BlockPos haut = q.immutable();
        String non = !level.mayInteract(p, haut) || !p.mayUseItemAt(haut, hit.getDirection(), s) ? "Tu ne peux pas poser ça ici"
                : Eau.regarder(monde, haut).fond() < 2 ? "Il faut au moins deux blocs d'eau"
                : !level.getEntitiesOfClass(Nasse.class, new net.minecraft.world.phys.AABB(haut).inflate(2.5)).isEmpty() ? "Il y a déjà une nasse ici" : null;
        if (non != null) {
            p.displayClientMessage(Component.literal(non), true);
            return InteractionResultHolder.fail(s);
        }
        Nasse n = new Nasse(Peche.NASSE.get(), level);
        n.poser(monde, sorte, haut.getX() + 0.5, haut.getY() + level.getFluidState(haut).getHeight(level, haut), haut.getZ() + 0.5, p.getYRot());
        level.addFreshEntity(n);
        Peche.son(p, SoundEvents.FISHING_BOBBER_THROW, 0.6F, 0.6F);
        p.displayClientMessage(Component.literal("Ajoute un appât : clic droit sur la bouée"), true);
        s.consume(1, p);
        return InteractionResultHolder.consume(s);
    }
}
