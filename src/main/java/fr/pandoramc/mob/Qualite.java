package fr.pandoramc.mob;

import com.mojang.serialization.Codec;

import fr.pandoramc.content.ContentFoodItem;
import fr.pandoramc.food.Expiry;
import fr.pandoramc.outfit.Degat;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import org.jetbrains.annotations.Nullable;

/**
 * Qualité de la viande et de la peau : on part de 100 et on perd des points selon les coups reçus par l'animal (l'arme), les erreurs
 * du dépeçage ou de la découpe, et les outils. Une belle viande nourrit mieux, une peau parfaite en donne une de plus.
 */
public final class Qualite {
    public static final int ABIMEE = 0, CORRECTE = 1, BELLE = 2, PARFAITE = 3;
    private static final String[] NOMS = {"abîmée", "correcte", "belle", "parfaite"};
    private static final ChatFormatting[] COULEURS = {ChatFormatting.RED, ChatFormatting.GRAY, ChatFormatting.GREEN, ChatFormatting.GOLD};
    /** Ce que nourrit la viande, selon sa qualité. */
    private static final float[] NOURRIT = {0.6F, 1, 1.25F, 1.5F};

    /** Points perdus par erreur, et avec un couteau de cuisine au lieu d'un couteau de chasse. */
    static final float ERREUR = 15, CUISINE = 12;
    /** Points perdus à la hache : par coup dans la viande, et par os cassé (des esquilles partout). À la scie : si elle traversait toute la viande. */
    static final float HACHE_VIANDE = 3, HACHE_OS = 10, SCIE_VIANDE = 22;
    /** Les coups de l'arme ne peuvent pas tout gâcher à eux seuls. */
    private static final float MAX_ARME = 75;

    private static final String PEAU = "pandoramc_abime_peau", VIANDE = "pandoramc_abime_viande";

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> COMPONENT = Expiry.COMPONENTS.registerComponentType("qualite",
            b -> b.persistent(Codec.intRange(ABIMEE, PARFAITE)).networkSynchronized(ByteBufCodecs.VAR_INT));

    private Qualite() {}

    public static void init() {}

    // ---- l'arme ----

    /** Chaque coup reçu par l'animal abîme sa peau et sa viande. */
    @SubscribeEvent
    public static void onDegats(LivingDamageEvent.Post event) {
        LivingEntity e = event.getEntity();
        if (e.level().isClientSide() || event.getNewDamage() <= 0 || !Corps.handles(e)) return;
        float[] perte = perte(event.getSource());
        CompoundTag d = e.getPersistentData();
        d.putFloat(PEAU, Math.min(MAX_ARME, d.getFloat(PEAU) + perte[0]));
        d.putFloat(VIANDE, Math.min(MAX_ARME, d.getFloat(VIANDE) + perte[1]));
    }

    /** Ce que ce coup enlève à la peau, et à la viande. */
    private static float[] perte(DamageSource s) {
        if (s.is(DamageTypeTags.IS_EXPLOSION)) return new float[]{60, 45};
        // Le feu brûle plusieurs fois de suite.
        if (s.is(DamageTypeTags.IS_FIRE)) return new float[]{8, 4};
        // Une flèche ou un carreau : un petit trou net.
        if (s.is(DamageTypeTags.IS_PROJECTILE) && s.getDirectEntity() instanceof AbstractArrow && Degat.de(s) == Degat.TRANCHANT) return new float[]{5, 2};
        Degat type = Degat.de(s);
        if (type == null) return new float[]{2, 2};
        return switch (type) {
            case BALLE -> new float[]{12, 8};
            case TRANCHANT -> new float[]{9, 3};
            case CONTONDANT -> new float[]{2, 8};
            case MORSURE, GRIFFURE -> new float[]{11, 8};
            case CHUTE -> new float[]{2, 12};
        };
    }

    static float peau(LivingEntity body) {
        return 100 - body.getPersistentData().getFloat(PEAU);
    }

    static float viande(LivingEntity body) {
        return 100 - body.getPersistentData().getFloat(VIANDE);
    }

    // ---- la qualité ----

    static int niveau(float points) {
        return points >= 85 ? PARFAITE : points >= 60 ? BELLE : points >= 35 ? CORRECTE : ABIMEE;
    }

    /** Une peau, ou quelque chose qui se mange : le reste (os, dents…) n'a pas de qualité. */
    static boolean concerne(ItemStack stack) {
        return stack.has(DataComponents.FOOD) || Butin.peau(BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath());
    }

    public static @Nullable Integer de(ItemStack stack) {
        return stack.get(COMPONENT.get());
    }

    /** Donne sa qualité à cet item, s'il peut en avoir une. */
    public static ItemStack pose(ItemStack stack, int niveau) {
        if (stack.isEmpty() || !concerne(stack)) return stack;
        niveau = Math.clamp(niveau, ABIMEE, PARFAITE);
        stack.set(COMPONENT.get(), niveau);
        FoodProperties food = stack.getItem().components().get(DataComponents.FOOD);
        if (food != null && !(stack.getItem() instanceof ContentFoodItem)) stack.set(DataComponents.FOOD, nourrit(food, niveau));
        return stack;
    }

    /** La viande cuite garde la qualité de la crue. */
    public static ItemStack suit(ItemStack cru, ItemStack cuit) {
        Integer q = de(cru);
        return q == null || !cuit.has(DataComponents.FOOD) || BuiltInRegistries.ITEM.getKey(cuit.getItem()).equals(fr.pandoramc.cuisine.Cuisine.BURNT) ? cuit : pose(cuit, q);
    }

    public static FoodProperties nourrit(FoodProperties f, int niveau) {
        float k = NOURRIT[Math.clamp(niveau, ABIMEE, PARFAITE)];
        return new FoodProperties(Math.max(1, Math.round(f.nutrition() * k)), f.saturation() * k, f.canAlwaysEat(), f.eatSeconds(), f.usingConvertsTo(), f.effects());
    }

    public static String nom(int niveau) {
        return NOMS[Math.clamp(niveau, ABIMEE, PARFAITE)];
    }

    public static ChatFormatting couleur(int niveau) {
        return COULEURS[Math.clamp(niveau, ABIMEE, PARFAITE)];
    }

    public static String etoiles(int niveau) {
        return "★".repeat(niveau) + "☆".repeat(PARFAITE - niveau);
    }

    /** « 2 × Viande de sanglier (belle) ». */
    static String dit(ItemStack s) {
        Integer q = de(s);
        return s.getCount() + " × " + s.getHoverName().getString() + (q == null ? "" : " (" + nom(q) + ")");
    }

    /** Deux items à comparer pour un échange : si l'un des deux n'a pas de qualité, elle ne compte pas. */
    public static void ignore(ItemStack a, ItemStack b) {
        if (a.has(COMPONENT.get()) == b.has(COMPONENT.get())) return;
        for (ItemStack s : new ItemStack[]{a, b}) if (s.has(COMPONENT.get())) {
            s.remove(COMPONENT.get());
            if (!(s.getItem() instanceof ContentFoodItem) && s.getItem().components().has(DataComponents.FOOD)) s.set(DataComponents.FOOD, s.getItem().components().get(DataComponents.FOOD));
        }
    }
}
