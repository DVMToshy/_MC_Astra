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

/** Sons de la marmite, de la poêle et du grill (fabriqués pour le mod) : cuisson, cuillère, saut, ingrédient posé, plat qui attache, service. */
public final class Sons {
    public static final DeferredRegister<SoundEvent> SONS = DeferredRegister.create(Registries.SOUND_EVENT, PandoraMC.MODID);
    public static final Supplier<SoundEvent> MIJOTE = son("marmite.mijote"), MIJOTE_EPAIS = son("marmite.mijote_epais"), TOUILLE = son("marmite.touille"),
            TOC = son("marmite.toc"), SERVIR = son("marmite.servir"), PLOUF = son("marmite.plouf"), ATTACHE = son("marmite.attache"),
            FRIT = son("poele.frit"), SAUT = son("poele.saut"), DEPOSE = son("poele.depose"), SERVIR_POELE = son("poele.servir"),
            BRAISES = son("grill.braises"), GRILL_POSE = son("grill.pose"), GRILL_RETOURNE = son("grill.retourne"), GRILL_FLAMBE = son("grill.flambe"),
            GRILL_PRET = son("grill.pret"), GRILL_PREND = son("grill.prend");

    /** Plats bien liquides : petites bulles rapides. Les autres sont épais : grosses bulles lentes. */
    private static final Set<String> LIQUIDES = Set.of("soupe_de_legumes", "soupe_de_tomate", "ramen", "civet_de_mulot", "bol_de_pate", "bol_de_riz",
            "soupe_d_orties", "soupe_de_champignons_des_bois", "bouillon_d_os", "veloute_de_mais", "soupe_du_pecheur", "riz_aux_pois_chiches",
            "poule_au_pot", "soupe_a_l_oignon", "pot_au_feu", "tisane_d_ortie", "tisane_de_coquelicot", "cafe_de_glands", "chocolat_chaud", "raisin_chaud_aux_epices");

    private Sons() {}

    private static Supplier<SoundEvent> son(String nom) {
        return SONS.register(nom, () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, nom)));
    }

    /** Le bruit de cuisson qui va avec ce plat : grésillement dans la poêle, mijotage dans la marmite. */
    public static SoundEvent mijote(ItemStack plat, boolean marmite) {
        if (!marmite) return FRIT.get();
        return (LIQUIDES.contains(BuiltInRegistries.ITEM.getKey(plat.getItem()).getPath()) ? MIJOTE : MIJOTE_EPAIS).get();
    }
}
