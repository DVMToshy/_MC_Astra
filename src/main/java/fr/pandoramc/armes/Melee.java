package fr.pandoramc.armes;

import java.util.HashMap;
import java.util.Map;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

/** Armes de corps à corps de survivants, chacune avec ses gestes (voir armes.client.MeleeRendu). Une nouvelle arme = une ligne ici, sa fiche et ses coups. */
public enum Melee {
    BATTE("batte_barbelee", 14, true, 0.3, 0.6, null, SoundEvents.WOOD_BREAK, 0.8F),
    MASSE("masse_de_chantier", 20, true, 0.3, 1.2, null, SoundEvents.MACE_SMASH_GROUND, 0.8F),
    MACHETTE("machette", 10, false, 0, 0, null, null, 1),
    PIED_DE_BICHE("pied_de_biche", 12, true, 0, 0.3, null, SoundEvents.NETHERITE_BLOCK_HIT, 1.5F),
    ENGRENAGE("masse_a_engrenage", 14, true, 0, 0.6, null, SoundEvents.MACE_SMASH_AIR, 1),
    HACHE("hache_a_lame_de_scie", 17, false, 0.3, 0.4, BlockTags.MINEABLE_WITH_AXE, SoundEvents.AXE_STRIP, 0.8F),
    PELLE("pelle_affutee", 15, false, 0.6, 0.3, BlockTags.MINEABLE_WITH_SHOVEL, SoundEvents.NETHERITE_BLOCK_HIT, 1.8F),
    POINGS("poings_cloutes", 7, true, -0.5, 0, null, SoundEvents.PLAYER_ATTACK_STRONG, 0.8F),
    FAUCILLE("faucille", 9, false, -0.2, 0, null, null, 1),
    FLEAU("fleau_a_cadenas", 17, true, 0.3, 0.8, null, SoundEvents.CHAIN_BREAK, 0.8F);

    private static final Map<String, Melee> PAR_ID = new HashMap<>();
    static {
        for (Melee m : values()) PAR_ID.put(m.id, m);
    }

    public final String id;
    /** Durée du geste, en ticks : toujours moins que la recharge de l'arme. */
    public final int duree;
    /** Dégâts contondants, sinon tranchants. */
    public final boolean contondant;
    /** Ajouts à la portée et au recul. */
    final double portee, recul;
    /** Blocs que l'outil creuse comme une vraie hache ou une vraie pelle. */
    final @Nullable TagKey<Block> creuse;
    private final @Nullable Object son;
    private final float ton;

    Melee(String id, int duree, boolean contondant, double portee, double recul, @Nullable TagKey<Block> creuse, @Nullable Object son, float ton) {
        this.id = id;
        this.duree = duree;
        this.contondant = contondant;
        this.portee = portee;
        this.recul = recul;
        this.creuse = creuse;
        this.son = son;
        this.ton = ton;
    }

    public static @Nullable Melee par(String id) {
        return PAR_ID.get(id);
    }

    public static @Nullable Melee de(ItemStack stack) {
        return stack.getItem() instanceof MeleeItem i ? i.arme : null;
    }

    /** Le bruit de l'arme sur sa cible, en plus de celui de Minecraft. */
    @SubscribeEvent
    public static void onTouche(LivingDamageEvent.Post event) {
        if (!(event.getSource().getDirectEntity() instanceof Player p) || event.getNewDamage() <= 0) return;
        Melee m = de(p.getMainHandItem());
        if (m == null || m.son == null) return;
        SoundEvent son = m.son instanceof Holder<?> h ? (SoundEvent) h.value() : (SoundEvent) m.son;
        var cible = event.getEntity();
        cible.level().playSound(null, cible.getX(), cible.getY(), cible.getZ(), son, SoundSource.PLAYERS, 0.6F, m.ton * (0.92F + p.getRandom().nextFloat() * 0.16F));
    }
}
