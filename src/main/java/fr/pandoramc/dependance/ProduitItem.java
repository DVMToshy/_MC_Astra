package fr.pandoramc.dependance;

import fr.pandoramc.labo.LaboReglages;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Item simple de la plateforme. S'il est dans la liste d'une dépendance (cigarette, drogue… ou médicament de la cure) ou des drogues,
 * on le prend en gardant le clic droit enfoncé ; sinon il ne fait rien.
 */
public class ProduitItem extends Item {
    private static final int TICKS = 40;

    public ProduitItem(Properties properties) {
        super(properties);
    }

    /** Produit ou cure d'une dépendance, ou drogue choisie dans F6 › Systèmes › Drogue. */
    private boolean sePrend() {
        return Dependance.listed(this) || LaboReglages.drogue(this) != null;
    }

    /** Se fume : de la fumée au lieu du bruit de boisson. */
    private boolean smoked() {
        return BuiltInRegistries.ITEM.getKey(this).getPath().contains("cigar");
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return sePrend() ? TICKS : super.getUseDuration(stack, entity);
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return sePrend() ? UseAnim.DRINK : super.getUseAnimation(stack);
    }

    @Override
    public SoundEvent getDrinkingSound() {
        return smoked() ? SoundEvents.CANDLE_AMBIENT : super.getDrinkingSound();
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (!sePrend()) return super.use(level, player, hand);
        ItemStack stack = player.getItemInHand(hand);
        // Seul le serveur sait si ça sert à quelque chose : c'est lui qui lance le geste, le client suit.
        if (player instanceof ServerPlayer p) {
            String refusal = LaboReglages.drogue(this) != null ? null : Dependance.refusal(p, this);
            if (refusal != null) {
                p.displayClientMessage(Component.literal(refusal), true);
                return InteractionResultHolder.fail(stack);
            }
            p.startUsingItem(hand);
        }
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remaining) {
        if (level instanceof ServerLevel server && smoked() && remaining % 8 == 0) smoke(server, entity, 1);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (level instanceof ServerLevel server) {
            if (smoked()) smoke(server, entity, 8);
            stack.consume(1, entity);
        }
        return stack;
    }

    private static void smoke(ServerLevel level, LivingEntity entity, int count) {
        Vec3 p = entity.getEyePosition().add(entity.getLookAngle().scale(0.45)).add(0, -0.12, 0);
        level.sendParticles(ParticleTypes.SMOKE, p.x, p.y, p.z, count, 0.05, 0.04, 0.05, 0.01);
    }
}
