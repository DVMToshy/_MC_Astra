package fr.pandoramc.armes;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;

/** Armes lourdes : leur animation d'attaque dure plus longtemps que celle de Minecraft (6 ticks). */
public final class CoupLent {
    private static final ResourceLocation HACHE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "hache_d_incendie");
    /** Un peu moins que le temps de recharge de la hache (22 ticks) : le coup est fini avant de pouvoir refrapper. */
    private static final int DUREE_HACHE = 19, DUREE_JAVELOT = 10;

    private CoupLent() {}

    /** Durée du coup en ticks avec l'objet de la main principale, ou 0 pour garder celle de Minecraft. */
    public static int duree(LivingEntity entity) {
        Melee melee = Melee.de(entity.getMainHandItem());
        if (melee != null) return melee.duree;
        if (Javelot.est(entity.getMainHandItem())) return DUREE_JAVELOT;
        return BuiltInRegistries.ITEM.getKey(entity.getMainHandItem().getItem()).equals(HACHE) ? DUREE_HACHE : 0;
    }

    /** Un coup lent en cours n'est pas relancé (clics répétés, minage), sinon la hache repartirait du début à mi-course. */
    public static boolean enCours(LivingEntity entity, InteractionHand hand) {
        return hand == InteractionHand.MAIN_HAND && entity.swinging && entity.swingingArm == hand && duree(entity) > 0;
    }
}
