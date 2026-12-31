package fr.pandoramc.armes;

import java.util.List;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.armes.Arc.Corde;
import fr.pandoramc.armes.Arc.Genre;
import fr.pandoramc.armes.Arc.Type;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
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

/** Les arcs : maintenir le clic droit encoche puis tend, relâcher tire, le clic gauche détend sans tirer. */
public final class ArcItem extends Item {
    /** Début du nom des pièces peintes dans le style de cet arc : « arc_ », « arc_foret_ »… */
    public final String pieces;
    public final Genre genre;

    /** @param style « _foret », « _neige »…, ou vide pour l'arc d'origine */
    public ArcItem(Properties props, String style) {
        super(props.durability(Genre.POULIES.tirs));
        pieces = "arc" + style + "_";
        genre = Genre.POULIES;
    }

    /** Un arc d'une autre sorte, avec ses propres pièces. */
    public ArcItem(Properties props, Genre genre) {
        super(props.durability(genre.tirs));
        pieces = genre.pieces;
        this.genre = genre;
    }

    /** La flèche qui partira : la première trouvée dans l'inventaire. */
    private static ItemStack premiere(Player player, @Nullable Type type) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            Type t = Type.de(s);
            if (t != null && (type == null || t == type)) return s;
        }
        return ItemStack.EMPTY;
    }

    static void dire(Player player, String texte) {
        if (player.level().isClientSide) player.displayClientMessage(Component.literal(texte), true);
    }

    static void son(LivingEntity e, SoundEvent son, float volume, float ton) {
        if (!e.level().isClientSide) e.level().playSound(null, e.getX(), e.getEyeY(), e.getZ(), son, SoundSource.PLAYERS, volume, ton);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack arc = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResultHolder.pass(arc);
        if (!Arc.deuxMains(player)) {
            dire(player, "Il faut les deux mains libres pour tirer à l’arc.");
            return InteractionResultHolder.fail(arc);
        }
        if (Arc.cordeCassee(arc)) {
            reparer(level, player, arc);
            return InteractionResultHolder.fail(arc);
        }
        Corde avant = arc.get(Arc.CORDE.get());
        Type encochee = avant == null ? null : Type.par(avant.fleche());
        if (encochee != null && (player.hasInfiniteMaterials() || !premiere(player, encochee).isEmpty())) {
            arc.set(Arc.CORDE.get(), new Corde(encochee.id, 0));
        } else {
            Type t = Type.de(premiere(player, null));
            if (t == null && player.hasInfiniteMaterials()) t = genre.simple() ? Type.ARTISANALE : Type.CARBONE;
            if (t == null) dire(player, "Pas de flèche : tirer à vide abîme l’arc. Clic gauche pour détendre.");
            arc.set(Arc.CORDE.get(), new Corde(t == null ? "" : t.id, t == null ? 0 : genre.encocher));
        }
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(arc);
    }

    /** Corde cassée : une corde de l'inventaire la remplace. */
    static void reparer(Level level, Player player, ItemStack arc) {
        Item corde = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "corde"));
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (s.isEmpty() || !s.is(corde)) continue;
            if (!level.isClientSide) {
                if (!player.hasInfiniteMaterials()) s.shrink(1);
                arc.setDamageValue(0);
                son(player, Arc.SON_DETENTE.get(), 0.8F, 0.8F);
            }
            dire(player, "Corde remplacée.");
            return;
        }
        dire(player, "La corde est cassée : il faut une corde pour la remplacer.");
    }

    @Override
    public void onUseTick(Level level, LivingEntity e, ItemStack arc, int reste) {
        if (level.isClientSide) return;
        Corde c = arc.get(Arc.CORDE.get());
        int t = Arc.tire(e);
        if (c != null && c.attente() > 0 && t == -4) son(e, Arc.SON_ENCOCHE.get(), 0.5F, 0.95F + level.random.nextFloat() * 0.1F);
        if (t == 1) son(e, Arc.SON_TENSION.get(), 0.6F, (genre.simple() ? 14F : 22F) / Math.max(8, genre.v("armer")));
        // Même avec les poulies, on ne tient pas indéfiniment : les bras lâchent, la corde revient doucement.
        if (t > genre.v("armer") + genre.v("tenue") * 20 * 2.5F && e instanceof Player p) {
            detendre(p);
            p.displayClientMessage(Component.literal("Tes bras fatiguent, tu détends l’arc."), true);
        }
    }

    /** Ramène la corde sans tirer ; la flèche reste encochée. */
    public static void detendre(Player player) {
        if (!Arc.utilise(player)) return;
        if (Arc.allonge(Genre.de(player.getUseItem()), Arc.tire(player)) > 0.1F) son(player, Arc.SON_DETENTE.get(), 0.5F, 1);
        if (Arc.tire(player) < 0) player.getUseItem().remove(Arc.CORDE.get());
        player.stopUsingItem();
    }

    @Override
    public void releaseUsing(ItemStack arc, Level level, LivingEntity e, int reste) {
        if (!(e instanceof Player player)) return;
        Corde c = arc.get(Arc.CORDE.get());
        float allonge = Arc.allonge(genre, Arc.tire(e));
        if (c == null) return;
        if (Arc.tire(e) < 0) {   // la flèche n'a pas eu le temps d'être encochée
            arc.remove(Arc.CORDE.get());
            return;
        }
        if (allonge < Arc.MINI) {
            if (allonge > 0.1F) son(e, Arc.SON_DETENTE.get(), 0.4F, 1.1F);
            return;
        }
        Type type = Type.par(c.fleche());
        ItemStack fleche = type == null ? ItemStack.EMPTY : premiere(player, type);
        if (type != null && fleche.isEmpty() && !player.hasInfiniteMaterials()) {   // jetée entre-temps
            arc.remove(Arc.CORDE.get());
            return;
        }
        if (level.isClientSide) {
            Arc.lache.accept(e.getId(), allonge);
            arc.remove(Arc.CORDE.get());
            return;
        }
        arc.remove(Arc.CORDE.get());
        PacketDistributor.sendToPlayersTrackingEntity(e, new Arc.Lache(e.getId(), allonge));
        if (type == null) {
            // Sans flèche, toute l'énergie reste dans l'arc.
            son(e, Arc.SON_VIDE.get(), 1, 1);
            user(player, arc, Math.round(genre.v("vide") * allonge));
            return;
        }
        ItemStack partie = fleche.isEmpty() ? new ItemStack(type.item()) : fleche.copyWithCount(1);
        Fleche f = new Fleche((ServerLevel) level, player, partie, type);
        double vitesse = Arc.vitesse(genre, type, allonge);
        // Corde lâchée trop tôt ou en marchant : la flèche part un peu de travers.
        double ecart = 0.0006 + (1 - allonge) * 0.03 + Math.min(0.02, player.getKnownMovement().horizontalDistance() * 0.05) + (genre == Genre.BRUT ? genre.v("ecart") / 2000.0 : 0);
        Vec3 dir = player.getLookAngle().add(level.random.triangle(0, ecart), level.random.triangle(0, ecart), level.random.triangle(0, ecart)).normalize();
        f.lancer(dir.scale(vitesse));
        if (player.hasInfiniteMaterials()) f.pickup = AbstractArrow.Pickup.CREATIVE_ONLY;
        else {
            f.pickup = AbstractArrow.Pickup.ALLOWED;
            fleche.shrink(1);
        }
        level.addFreshEntity(f);
        son(e, Arc.SON_TIR.get(), genre == Genre.FERRAILLE ? 1.2F : genre.simple() ? 0.55F : 0.9F, (genre == Genre.FERRAILLE ? 1.15F : genre.simple() ? 0.8F : 0.96F) + level.random.nextFloat() * 0.08F);
        user(player, arc, 1);
        player.awardStat(Stats.ITEM_USED.get(this));
    }

    static void user(Player player, ItemStack arc, int de) {
        if (player.hasInfiniteMaterials() || de <= 0) return;
        arc.setDamageValue(Math.min(arc.getMaxDamage() - 1, arc.getDamageValue() + de));
        if (Arc.cordeCassee(arc)) {
            son(player, Arc.SON_CASSE.get(), 1, 1);
            if (player instanceof ServerPlayer p) p.displayClientMessage(Component.literal("La corde a cassé."), true);
        }
    }

    @Override
    public void inventoryTick(ItemStack arc, Level level, Entity e, int slot, boolean tenu) {
        if (level.isClientSide || !(e instanceof Player player)) return;
        if (!(tenu && player.getMainHandItem() == arc) && arc.has(Arc.CORDE.get())) arc.remove(Arc.CORDE.get());   // la flèche retourne avec les autres
        if (level.getGameTime() % 10 != 0) return;
        int n = 0;
        for (int i = 0; i < player.getInventory().getContainerSize() && n < 6; i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (Type.de(s) != null) n += s.getCount();
        }
        Corde c = arc.get(Arc.CORDE.get());
        if (c != null && !c.fleche().isEmpty()) n--;
        n = Math.clamp(n, 0, 5);
        if (arc.getOrDefault(Arc.CARQUOIS.get(), 0) != n) arc.set(Arc.CARQUOIS.get(), n);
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
        return Arc.est(avant) && Arc.est(apres);
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack avant, ItemStack apres, boolean autreCase) {
        return autreCase || !Arc.est(avant) || !Arc.est(apres);
    }

    @Override
    public boolean isEnchantable(ItemStack stack) {
        return false;
    }

    @Override
    public void appendHoverText(ItemStack arc, TooltipContext ctx, List<Component> lignes, TooltipFlag flag) {
        for (String s : new String[]{"Clic droit maintenu : encocher puis tendre", "Relâcher : tirer", "Clic gauche : détendre sans tirer",
                genre.simple() ? "Pas de viseur : la pointe de la flèche touche à 20 m" : "Viseur : vert 20 m, jaune 40 m, rouge 60 m"}) lignes.add(Component.literal(s).withStyle(ChatFormatting.GRAY));
        lignes.add(Component.literal("Part en premier : la première flèche de l’inventaire").withStyle(ChatFormatting.DARK_GRAY));
        if (Arc.cordeCassee(arc)) lignes.add(Component.literal("Corde cassée : clic droit avec une corde sur toi").withStyle(ChatFormatting.RED));
    }
}
