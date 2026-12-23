package fr.pandoramc.labo;

import java.util.List;
import java.util.Set;

import fr.pandoramc.dependance.ProduitItem;
import fr.pandoramc.labo.LaboReglages.Cle;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

/** Chapeau, poudre, mélange et produits finis du labo : ils portent leur {@link Lot} (qualité, effets) et s'abîment parfois. */
public class LaboItem extends ProduitItem {
    public static final Set<String> IDS = Set.of(Labo.HUMIDE, Labo.SECHE, Labo.POUDRE, Labo.MELANGE, Labo.PASTILLE, Labo.FIOLE, Labo.SACHET_PLEIN, Labo.FRAIS);

    private final String id;

    public LaboItem(Properties properties, String id) {
        super(properties);
        this.id = id;
    }

    /** Durée de l'effet en minutes ; 0 = ne se consomme pas. */
    private int minutes() {
        return switch (id) {
            case Labo.SACHET_PLEIN -> Cle.SACHET_EFFET.val();
            case Labo.PASTILLE -> Cle.PASTILLE_EFFET.val();
            case Labo.FIOLE -> Cle.FIOLE_EFFET.val();
            default -> 0;
        };
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return minutes() > 0 ? 32 : super.getUseDuration(stack, entity);
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return minutes() == 0 ? super.getUseAnimation(stack) : id.equals(Labo.FIOLE) ? UseAnim.DRINK : UseAnim.EAT;
    }

    @Override
    public SoundEvent getEatingSound() {
        return SoundEvents.GENERIC_EAT;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (minutes() == 0) return super.use(level, player, hand);
        ItemStack stack = player.getItemInHand(hand);
        Lot l = Lot.de(stack);
        if (l.malFerme()) {
            // Mal fermé : le premier clic referme le sachet.
            if (!level.isClientSide) {
                stack.set(Lot.TYPE.get(), l.jusqua(0, 0, false));
                level.playSound(null, player.blockPosition(), SoundEvents.UI_STONECUTTER_TAKE_RESULT, SoundSource.PLAYERS, 0.6F, 1.8F);
                player.displayClientMessage(Component.literal("Sachet refermé."), true);
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (minutes() == 0) return super.finishUsingItem(stack, level, entity);
        if (entity instanceof ServerPlayer p) {
            Lot l = Lot.de(stack);
            Trip.commencer(p, l.effets(), Math.round(minutes() * 1200 * l.duree() * l.qualite().duree));
            stack.consume(1, entity);
        }
        return stack;
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (level.isClientSide || (level.getGameTime() + slot) % 40 != 0) return;
        Lot l = stack.get(Lot.TYPE.get());
        if (l == null || l.fin() == 0 || level.getGameTime() < l.fin()) return;
        if (l.malFerme()) {
            // L'air est entré : une qualité de moins.
            stack.set(Lot.TYPE.get(), l.avecNote(Math.min(l.note(), l.qualite().pire().note())).jusqua(0, 0, false));
        } else {
            int n = stack.getCount();
            stack.setCount(0);
            if (entity instanceof ServerPlayer p) {
                p.displayClientMessage(Component.literal(n > 1 ? n + " chapeaux humides ont moisi." : "Un chapeau humide a moisi."), true);
            }
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lignes, TooltipFlag flag) {
        Lot l = stack.get(Lot.TYPE.get());
        if (l == null) return;
        Qualite q = l.qualite();
        lignes.add(ligne("Qualité : ").append(Component.literal(q.nom).withColor(q.couleur)));
        if (id.equals(Labo.MELANGE) || minutes() > 0) {
            lignes.add(ligne("Effet : ").append(Component.literal(Effet.noms(l.effets())).withColor(Effet.couleur(l.effets()))));
        }
        if (minutes() > 0) {
            int s = Math.round(minutes() * 60 * l.duree() * q.duree);
            lignes.add(ligne("Durée : " + s / 60 + " min" + (s % 60 > 0 ? " " + s % 60 : "")));
        }
        if (!l.motif().isEmpty()) {
            lignes.add(ligne("Motif : " + (l.motif().equals("oeil") ? "œil" : l.motif().startsWith("signe:") ? "signe de " + l.motif().substring(6) : "étoile")));
        }
        Level level = context.level();
        if (l.fin() > 0 && level != null) {
            long min = Math.max(0, (l.fin() - level.getGameTime()) / 1200);
            lignes.add(Component.literal(l.malFerme() ? "Mal fermé : clic droit pour le refermer (" + min + " min)" : "Moisit dans " + min + " min").withColor(0xF0A0A4));
        }
    }

    private static net.minecraft.network.chat.MutableComponent ligne(String t) {
        return Component.literal(t).withStyle(ChatFormatting.GRAY);
    }

    /** Couleur des parties teintées du modèle. */
    public static int teinte(ItemStack stack, int index) {
        return index == 0 ? 0xFF000000 | Effet.couleur(Lot.de(stack).effets()) : -1;
    }
}
