package fr.pandoramc.labo;

import java.util.List;
import java.util.Set;

import fr.pandoramc.dependance.ProduitItem;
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
import org.jetbrains.annotations.Nullable;

/** Chapeau, poudre, mélange et produits finis du labo : ils portent leur {@link Lot} (qualité, effets) et s'abîment parfois. */
public class LaboItem extends ProduitItem {
    public static final Set<String> IDS = Set.of(Labo.HUMIDE, Labo.SECHE, Labo.POUDRE, Labo.MELANGE, Labo.PASTILLE, Labo.FIOLE, Labo.SACHET_PLEIN, Labo.FRAIS);

    private final String id;

    public LaboItem(Properties properties, String id) {
        super(properties);
        this.id = id;
    }

    /** Produit fini : ne se prend jamais autrement que comme une drogue. */
    private boolean fini() {
        return id.equals(Labo.SACHET_PLEIN) || id.equals(Labo.PASTILLE) || id.equals(Labo.FIOLE);
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return LaboReglages.drogue(this) != null ? 32 : super.getUseDuration(stack, entity);
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return LaboReglages.drogue(this) == null ? super.getUseAnimation(stack) : id.equals(Labo.FIOLE) ? UseAnim.DRINK : UseAnim.EAT;
    }

    @Override
    public SoundEvent getEatingSound() {
        return SoundEvents.GENERIC_EAT;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (LaboReglages.drogue(this) == null) return fini() ? InteractionResultHolder.pass(player.getItemInHand(hand)) : super.use(level, player, hand);
        ItemStack stack = player.getItemInHand(hand);
        Lot l = Lot.de(stack);
        if (l.malFerme()) {
            // Mal fermé : le premier clic referme le sachet.
            if (!level.isClientSide) refermer(stack, player);
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    static void refermer(ItemStack stack, Player player) {
        stack.set(Lot.TYPE.get(), Lot.de(stack).jusqua(0, 0, false));
        player.level().playSound(null, player.blockPosition(), SoundEvents.UI_STONECUTTER_TAKE_RESULT, SoundSource.PLAYERS, 0.6F, 1.8F);
        player.displayClientMessage(Component.literal("Sachet refermé."), true);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (LaboReglages.drogue(this) == null) return super.finishUsingItem(stack, level, entity);
        if (!level.isClientSide) stack.consume(1, entity);   // l'effet : voir Drogues
        return stack;
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (!level.isClientSide && (level.getGameTime() + slot) % 40 == 0) vieillir(stack, level, entity);
    }

    /** Un sachet mal fermé perd une qualité, un chapeau humide moisit. */
    static void vieillir(ItemStack stack, Level level, Entity entity) {
        Lot l = stack.get(Lot.TYPE.get());
        if (l == null || l.fin() == 0 || level.getGameTime() < l.fin()) return;
        if (l.malFerme()) {
            // L'air est entré : une qualité de moins.
            stack.set(Lot.TYPE.get(), l.avecNote(Math.min(l.note(), l.qualite().pire().note())).jusqua(0, 0, false));
        } else {
            int n = stack.getCount();
            Component nom = stack.getHoverName();
            stack.setCount(0);
            if (entity instanceof ServerPlayer p) {
                p.displayClientMessage(Component.literal("Moisi, perdu : " + n + " x ").append(nom), true);
            }
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lignes, TooltipFlag flag) {
        decrire(stack, context.level(), lignes);
    }

    /** Qualité, effet et durée, pour tout objet qui sort du labo. */
    public static void decrire(ItemStack stack, @Nullable Level level, List<Component> lignes) {
        Lot l = stack.get(Lot.TYPE.get());
        if (l == null) return;
        Qualite q = l.qualite();
        lignes.add(ligne("Qualité : ").append(Component.literal(q.nom()).withColor(q.couleur())));
        LaboReglages.Drogue d = LaboReglages.drogue(stack.getItem());
        if (LaboReglages.Objet.CUVE_SORTIE.est(stack) || d != null) {
            List<String> effets = d == null ? l.effets() : Drogues.effets(stack, d);
            lignes.add(ligne("Effet : ").append(Component.literal(Effet.noms(effets)).withColor(Effet.couleur(effets))));
        }
        if (d != null) {
            int s = Drogues.ticks(stack, d) / 20;
            lignes.add(ligne("Durée : " + s / 60 + " min" + (s % 60 > 0 ? " " + s % 60 : "")));
        }
        if (!l.motif().isEmpty()) {
            lignes.add(ligne("Motif : " + (l.motif().equals("oeil") ? "œil" : l.motif().startsWith("signe:") ? "signe de " + l.motif().substring(6) : "étoile")));
        }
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
