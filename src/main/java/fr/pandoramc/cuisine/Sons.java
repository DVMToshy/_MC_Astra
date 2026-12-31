package fr.pandoramc.cuisine;

import java.util.Set;
import java.util.function.Supplier;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Sons de la marmite (fabriqués pour le mod) : mijotage, cuillère, ingrédient qui tombe, plat qui attache, service. */
public final class Sons {
    public static final DeferredRegister<SoundEvent> SONS = DeferredRegister.create(Registries.SOUND_EVENT, PandoraMC.MODID);
    public static final Supplier<SoundEvent> MIJOTE = son("marmite.mijote"), MIJOTE_EPAIS = son("marmite.mijote_epais"), TOUILLE = son("marmite.touille"),
            TOC = son("marmite.toc"), SERVIR = son("marmite.servir"), PLOUF = son("marmite.plouf"), ATTACHE = son("marmite.attache");

    /** Plats bien liquides : petites bulles rapides. Les autres sont épais : grosses bulles lentes. */
    private static final Set<String> LIQUIDES = Set.of("soupe_de_legumes", "soupe_de_tomate", "ramen", "civet_de_mulot", "bol_de_pate", "bol_de_riz");

    private Sons() {}

    private static Supplier<SoundEvent> son(String nom) {
        return SONS.register(nom, () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, nom)));
    }

    /** Le bruit de mijotage qui va avec ce plat. */
    public static SoundEvent mijote(ItemStack plat) {
        return (LIQUIDES.contains(BuiltInRegistries.ITEM.getKey(plat.getItem()).getPath()) ? MIJOTE : MIJOTE_EPAIS).get();
    }
}
