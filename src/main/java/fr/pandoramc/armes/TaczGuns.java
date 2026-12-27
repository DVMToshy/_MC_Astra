package fr.pandoramc.armes;

import java.util.function.Supplier;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.entity.ShootResult;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.resource.index.CommonGunIndex;
import com.tacz.guns.util.HitboxHelper;

import net.minecraft.core.HolderLookup;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Pont vers TaCZ pour les mobs armés (bandits) : tenir une arme à feu, viser, tirer, recharger.
 * À n'appeler QUE si {@link Tacz#loaded()} : cette classe utilise directement les classes de TaCZ.
 * Les animations (bras qui tiennent l'arme, mise en joue) sont faites par TaCZ lui-même sur tout
 * modèle humanoïde, comme pour un joueur.
 */
public final class TaczGuns {
    private TaczGuns() {
    }

    /** Résultats de tir utiles au mob. */
    public enum Shot { OK, WAIT, EMPTY, BOLT, NOT_DRAWN, NO_GUN }

    public static boolean isGun(ItemStack stack) {
        return !stack.isEmpty() && IGun.getIGunOrNull(stack) != null;
    }

    /** Ce qui se voit de l'arme : son modèle, son habillage et ses accessoires, sans les balles. */
    public static String apparence(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null) return "";
        StringBuilder s = new StringBuilder().append(gun.getGunId(stack)).append(gun.getGunDisplayId(stack));
        for (AttachmentType type : AttachmentType.values()) {
            if (type != AttachmentType.NONE) s.append('|').append(gun.getAttachmentId(stack, type));
        }
        return s.toString();
    }

    /** Une arme de poing, qui se porte à la ceinture. */
    public static boolean estPoing(ItemStack stack) {
        CommonGunIndex index = index(stack);
        return index != null && "pistol".equals(index.getType());
    }

    /** Écart entre l'endroit où TaCZ a testé la balle (joueur vu par le tireur, avec le réseau) et le joueur maintenant. */
    public static Vec3 hitboxShift(LivingEntity target, @Nullable Entity shooter) {
        Vec3 tested = HitboxHelper.getFixedBoundingBox(target, shooter).getBottomCenter();
        return tested.subtract(target.getBoundingBox().getBottomCenter());
    }

    private static @Nullable CommonGunIndex index(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null) return null;
        return TimelessAPI.getCommonGunIndex(gun.getGunId(stack)).orElse(null);
    }

    /**
     * Sort l'arme tenue en main (il faut le faire avant de tirer). initialData() prépare aussi les propriétés
     * de l'arme (portée du son, dispersion…) : sans elle, le tir d'un mob échouait sans bruit.
     */
    public static void draw(LivingEntity shooter) {
        IGunOperator op = IGunOperator.fromLivingEntity(shooter);
        op.initialData();
        op.draw(shooter::getMainHandItem);
    }

    /** Met en joue (pose de visée, tir plus précis) ou baisse l'arme. */
    public static void aim(LivingEntity shooter, boolean aim) {
        IGunOperator op = IGunOperator.fromLivingEntity(shooter);
        if (op.getSynIsAiming() != aim) op.aim(aim);
    }

    /** Tire une fois vers l'angle donné (degrés Minecraft). */
    public static Shot shoot(LivingEntity shooter, float pitch, float yaw) {
        IGunOperator op = IGunOperator.fromLivingEntity(shooter);
        Supplier<Float> p = () -> pitch, y = () -> yaw;
        ShootResult result = op.shoot(p, y);
        return switch (result) {
            case SUCCESS -> Shot.OK;
            case NO_AMMO -> Shot.EMPTY;
            case NEED_BOLT -> Shot.BOLT;
            case NOT_DRAW -> Shot.NOT_DRAWN;
            case NOT_GUN, ID_NOT_EXIST -> Shot.NO_GUN;
            default -> Shot.WAIT;
        };
    }

    /** Arme à verrou (fusil à pompe, sniper) : réarme entre deux tirs. */
    public static void bolt(LivingEntity shooter) {
        IGunOperator.fromLivingEntity(shooter).bolt();
    }

    /** Balles dans le chargeur. */
    public static int ammo(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        return gun == null ? 0 : gun.getCurrentAmmoCount(stack);
    }

    /** Taille du chargeur de cette arme. */
    public static int magazine(ItemStack stack) {
        CommonGunIndex index = index(stack);
        return index == null ? 30 : Math.max(1, index.getGunData().getAmmoAmount());
    }

    /** Recharge le chargeur (le mob n'a pas de munitions sur lui : elles sont « fournies »). */
    public static void refill(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null) return;
        gun.setCurrentAmmoCount(stack, magazine(stack));
        gun.setBulletInBarrel(stack, true);
    }

    /** Arme vide (chargeur à zéro, pas de balle engagée) : une arme fabriquée sort de l'établi sans munitions. */
    public static void unload(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null) return;
        gun.setCurrentAmmoCount(stack, 0);
        gun.setBulletInBarrel(stack, false);
    }

    /** Type de l'arme (« pistol », « smg », « rifle », « sniper », « shotgun », « mg », « rpg »), vide si elle n'existe pas. */
    public static String type(String gunId) {
        ResourceLocation id = ResourceLocation.tryParse(gunId);
        CommonGunIndex index = id == null ? null : TimelessAPI.getCommonGunIndex(id).orElse(null);
        return index == null || index.getType() == null ? "" : index.getType();
    }

    /** Temps de rechargement de l'arme, en ticks (selon le pack d'armes). */
    public static int reloadTicks(ItemStack stack) {
        CommonGunIndex index = index(stack);
        if (index == null || index.getGunData().getReloadData() == null) return 50;
        try {
            float s = index.getGunData().getReloadData().getCooldown().getEmptyTime();
            return s > 0 ? Math.round(s * 20F) : 50;
        } catch (RuntimeException e) {
            return 50;
        }
    }

    /** Une arme à feu toute neuve, chargeur plein, d'après son identifiant TaCZ (ex. « tacz:ak47 »). */
    public static ItemStack build(String gunId, HolderLookup.Provider registries) {
        ResourceLocation id = ResourceLocation.tryParse(gunId);
        if (id == null) return ItemStack.EMPTY;
        CommonGunIndex index = TimelessAPI.getCommonGunIndex(id).orElse(null);
        if (index == null) return ItemStack.EMPTY;
        FireMode mode = index.getGunData().getFireModeSet().isEmpty() ? FireMode.SEMI
                : index.getGunData().getFireModeSet().contains(FireMode.AUTO) ? FireMode.AUTO
                : index.getGunData().getFireModeSet().get(0);
        return GunItemBuilder.create().setId(id).setFireMode(mode)
                .setAmmoCount(Math.max(1, index.getGunData().getAmmoAmount())).setAmmoInBarrel(true).build(registries);
    }
}
