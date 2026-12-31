package fr.pandoramc.armes;

import java.util.List;

import fr.pandoramc.armes.Arbalete.Etat;
import fr.pandoramc.armes.Arc.Type;
import fr.pandoramc.coma.Coma;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** L'arbalète : maintenir le clic droit arme, pose un carreau puis vise ; le clic gauche tire. */
public final class ArbaleteItem extends Item {
    public final Arbalete.Sorte sorte;

    public ArbaleteItem(Properties props, Arbalete.Sorte sorte) {
        super(props.durability(sorte.tirs));
        this.sorte = sorte;
    }

    private static ItemStack carreau(Player player) {
        Item c = Type.CARREAU.item();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) if (player.getInventory().getItem(i).is(c)) return player.getInventory().getItem(i);
        return ItemStack.EMPTY;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack arme = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResultHolder.pass(arme);
        if (!Arbalete.deuxMains(player)) {
            ArcItem.dire(player, "Il faut les deux mains libres pour l’arbalète.");
            return InteractionResultHolder.fail(arme);
        }
        int phase = Arbalete.etat(arme).phase();
        if (Arc.cordeCassee(arme) && phase == Arbalete.DETENDUE) {
            ArcItem.reparer(level, player, arme);
            return InteractionResultHolder.fail(arme);
        }
        if (phase == Arbalete.ARMEE && !player.hasInfiniteMaterials() && carreau(player).isEmpty()) {
            ArcItem.dire(player, "Pas de carreau. Tirer à vide abîme la corde.");
            return InteractionResultHolder.fail(arme);
        }
        arme.set(Arbalete.ETAT.get(), new Etat(phase, 0));
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(arme);
    }

    /** Tout s'enchaîne tant qu'on garde le clic droit : armer, poser le carreau, viser. */
    @Override
    public void onUseTick(Level level, LivingEntity e, ItemStack arme, int reste) {
        if (level.isClientSide || !(e instanceof Player player)) return;
        Etat etat = Arbalete.etat(arme);
        int t = e.getTicksUsingItem() - etat.depuis();
        if (etat.phase() == Arbalete.DETENDUE) {
            int duree = sorte.v("armer");
            if (t == duree / 4) ArcItem.son(e, Arbalete.SON_ARMER.get(), 0.7F, Math.clamp(37F / duree, 0.6F, 1.6F));
            if (t < duree) return;
            ArcItem.son(e, Arbalete.SON_NOIX.get(), 0.8F, 1);
            arme.set(Arbalete.ETAT.get(), new Etat(Arbalete.ARMEE, e.getTicksUsingItem()));
        } else if (etat.phase() == Arbalete.ARMEE) {
            ItemStack c = carreau(player);
            if (c.isEmpty() && !player.hasInfiniteMaterials()) {
                player.stopUsingItem();
                player.displayClientMessage(Component.literal("Arbalète armée, mais tu n’as pas de carreau."), true);
                return;
            }
            if (t < sorte.v("charger")) return;
            if (!player.hasInfiniteMaterials()) c.shrink(1);
            ArcItem.son(e, Arc.SON_ENCOCHE.get(), 0.6F, 0.85F);
            arme.set(Arbalete.ETAT.get(), new Etat(Arbalete.CHARGEE, e.getTicksUsingItem()));
        }
    }

    /** Détente pressée, reçue du joueur. */
    static void tirer(Player player) {
        ItemStack arme = player.getMainHandItem();
        if (!Arbalete.deuxMains(player) || !player.isAlive() || player.isSpectator() || Coma.actif(player)) return;
        Etat etat = Arbalete.etat(arme);
        if (etat.phase() == Arbalete.DETENDUE) return;
        boolean vise = Arbalete.vise(player) && player.getTicksUsingItem() - etat.depuis() > 4;
        arme.set(Arbalete.ETAT.get(), Etat.REPOS);
        player.stopUsingItem();
        PacketDistributor.sendToPlayersTrackingEntity(player, new Arbalete.Tir(player.getId()));
        if (etat.phase() == Arbalete.ARMEE) {
            // Sans carreau, toute l'énergie reste dans l'arbalète.
            ArcItem.son(player, Arc.SON_VIDE.get(), 1, 0.85F);
            ArcItem.user(player, arme, Arbalete.Sorte.de(arme).v("vide"));
            return;
        }
        Arbalete.Sorte sorte = Arbalete.Sorte.de(arme);
        ServerLevel level = (ServerLevel) player.level();
        Fleche f = new Fleche(level, player, new ItemStack(Type.CARREAU.item()), Type.CARREAU);
        double ecart = (vise ? 0.0005 : 0.03 * sorte.v("hanche") / 100) + Math.min(0.02, player.getKnownMovement().horizontalDistance() * 0.05);
        // Le carreau touche là où on regarde à 20 m : l'arme pointe un peu plus haut que le regard.
        float haut = (float) Math.toDegrees(Arc.chute(sorte.genre, Type.CARREAU, Arc.POINTS[0]));
        Vec3 dir = Vec3.directionFromRotation(player.getXRot() - haut, player.getYRot()).add(level.random.triangle(0, ecart), level.random.triangle(0, ecart), level.random.triangle(0, ecart)).normalize();
        f.lancer(dir.scale(Arc.vitesse(sorte.genre, Type.CARREAU, 1)));
        f.pickup = player.hasInfiniteMaterials() ? AbstractArrow.Pickup.CREATIVE_ONLY : AbstractArrow.Pickup.ALLOWED;
        level.addFreshEntity(f);
        ArcItem.son(player, Arbalete.SON_TIR.get(), 1, (sorte == Arbalete.Sorte.FERRAILLE ? 0.8F : 0.96F) + level.random.nextFloat() * 0.08F);
        ArcItem.user(player, arme, 1);
        player.awardStat(Stats.ITEM_USED.get(arme.getItem()));
    }

    /** Carreaux montrés dans le carquois : ceux de l'inventaire, 3 au plus. */
    @Override
    public void inventoryTick(ItemStack arme, Level level, Entity e, int slot, boolean tenu) {
        if (level.isClientSide || !(e instanceof Player player) || level.getGameTime() % 10 != 0) return;
        int n = 0;
        Item c = Type.CARREAU.item();
        for (int i = 0; i < player.getInventory().getContainerSize() && n < 3; i++) if (player.getInventory().getItem(i).is(c)) n += player.getInventory().getItem(i).getCount();
        n = Math.min(3, n);
        if (arme.getOrDefault(Arc.CARQUOIS.get(), 0) != n) arme.set(Arc.CARQUOIS.get(), n);
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity e) {
        return 72000;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.NONE;
    }

    @Override
    public boolean canContinueUsing(ItemStack avant, ItemStack apres) {
        return Arbalete.est(avant) && Arbalete.est(apres);
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack avant, ItemStack apres, boolean autreCase) {
        return autreCase || !Arbalete.est(avant) || !Arbalete.est(apres);
    }

    @Override
    public boolean isEnchantable(ItemStack stack) {
        return false;
    }

    @Override
    public void appendHoverText(ItemStack arme, TooltipContext ctx, List<Component> lignes, TooltipFlag flag) {
        int phase = Arbalete.etat(arme).phase();
        lignes.add(Component.literal(phase == Arbalete.CHARGEE ? "Armée, carreau posé" : phase == Arbalete.ARMEE ? "Armée, sans carreau" : "Détendue")
                .withStyle(phase == Arbalete.CHARGEE ? ChatFormatting.GREEN : ChatFormatting.YELLOW));
        for (String s : new String[]{"Clic droit maintenu : armer, poser un carreau, viser", "Clic gauche : tirer", "Vise avec la pointe du carreau, un peu plus haut après 20 m"})
            lignes.add(Component.literal(s).withStyle(ChatFormatting.GRAY));
        if (Arc.cordeCassee(arme)) lignes.add(Component.literal("Corde cassée : clic droit avec une corde sur toi").withStyle(ChatFormatting.RED));
    }
}
