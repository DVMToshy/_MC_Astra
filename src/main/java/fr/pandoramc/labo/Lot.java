package fr.pandoramc.labo;

import java.util.List;
import java.util.function.Supplier;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Ce qu'un champignon récolté, puis le produit qu'on en tire, garde des étapes déjà faites.
 *
 * @param note      moyenne des notes (1 à 3) des étapes déjà faites
 * @param etapes    nombre d'étapes dans cette moyenne (la culture en vaut trois)
 * @param effets    hallucinations du mélange (voir {@link Effet#id()}) ; vide = Lueur
 * @param duree     durée de l'effet, 1 = normale (0,5 si le mélange a été arrêté trop tôt)
 * @param motif     motif pressé sur la pastille : « etoile », « oeil » ou « signe:Nom de la faction »
 * @param fin       heure du monde où l'item s'abîme (chapeau humide, sachet mal fermé) ; 0 = jamais
 * @param reprises  fois où le chapeau est déjà retourné au séchoir
 * @param malFerme  sachet mal fermé
 */
public record Lot(float note, int etapes, List<String> effets, float duree, String motif, long fin, int reprises, boolean malFerme) {
    /** Un item sans note (trouvé, donné, cueilli avant cette mise à jour) compte comme « réussi ». */
    public static final Lot DEFAUT = of(2, 1);

    public static final Codec<Lot> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.FLOAT.fieldOf("note").forGetter(Lot::note),
            Codec.INT.fieldOf("etapes").forGetter(Lot::etapes),
            Codec.STRING.listOf().optionalFieldOf("effets", List.of()).forGetter(Lot::effets),
            Codec.FLOAT.optionalFieldOf("duree", 1F).forGetter(Lot::duree),
            Codec.STRING.optionalFieldOf("motif", "").forGetter(Lot::motif),
            Codec.LONG.optionalFieldOf("fin", 0L).forGetter(Lot::fin),
            Codec.INT.optionalFieldOf("reprises", 0).forGetter(Lot::reprises),
            Codec.BOOL.optionalFieldOf("mal_ferme", false).forGetter(Lot::malFerme)).apply(i, Lot::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, Lot> STREAM_CODEC = ByteBufCodecs.fromCodecWithRegistries(CODEC);

    public static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, PandoraMC.MODID);
    public static final Supplier<DataComponentType<Lot>> TYPE = COMPONENTS.registerComponentType("lot",
            b -> b.persistent(CODEC).networkSynchronized(STREAM_CODEC));

    /** Une note (1 à 3) qui résume {@code etapes} étapes. */
    public static Lot of(float note, int etapes) {
        return new Lot(arrondi(Math.clamp(note, 1F, 3F)), Math.max(1, etapes), List.of(), 1F, "", 0, 0, false);
    }

    public static Lot de(ItemStack stack) {
        Lot l = stack.get(TYPE.get());
        return l == null ? DEFAUT : l;
    }

    private static float arrondi(float v) {
        return Math.round(v * 100) / 100F;
    }

    /** Une étape de plus dans la moyenne. */
    public Lot plus(float n) {
        return new Lot(arrondi((note * etapes + n) / (etapes + 1)), etapes + 1, effets, duree, motif, 0, 0, false);
    }

    /** Plusieurs items versés ensemble : la moyenne de leurs notes ; le reste vient du premier. */
    public static Lot fusion(List<ItemStack> stacks) {
        float note = 0, duree = 0;
        int n = 0, etapes = 1;
        Lot premier = null;
        for (ItemStack s : stacks) {
            if (s.isEmpty()) continue;
            Lot l = de(s);
            if (premier == null) premier = l;
            note += l.note * s.getCount();
            duree += l.duree * s.getCount();
            etapes = Math.max(etapes, l.etapes);
            n += s.getCount();
        }
        if (premier == null) return DEFAUT;
        return new Lot(arrondi(note / n), etapes, premier.effets, arrondi(duree / n), premier.motif, 0, 0, false);
    }

    public Lot avecNote(float n) {
        return new Lot(arrondi(n), etapes, effets, duree, motif, fin, reprises, malFerme);
    }

    public Lot avecEffets(List<String> e, float d) {
        return new Lot(note, etapes, List.copyOf(e), d, motif, fin, reprises, malFerme);
    }

    public Lot avecMotif(String m) {
        return new Lot(note, etapes, effets, duree, m, fin, reprises, malFerme);
    }

    /** L'item s'abîmera à cette heure du monde. */
    public Lot jusqua(long heure, int deja, boolean mal) {
        return new Lot(note, etapes, effets, duree, motif, heure, deja, mal);
    }

    public Qualite qualite() {
        return Qualite.de(note);
    }

    /** Pour les échanges avec un marchand : sans note d'un côté, tout convient ; sinon il faut la même qualité et le même mélange. */
    public static boolean memeOffre(ItemStack a, ItemStack b) {
        Lot x = a.get(TYPE.get()), y = b.get(TYPE.get());
        return x == null || y == null || x.qualite() == y.qualite() && (x.effets.isEmpty() || y.effets.isEmpty() || x.effets.equals(y.effets));
    }
}
