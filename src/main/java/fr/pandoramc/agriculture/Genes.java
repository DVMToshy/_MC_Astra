package fr.pandoramc.agriculture;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Les gènes d'une semence, d'un plant ou d'une récolte : ses traits, sa stabilité (0 à 100), le nom de sa variété et la signature de qui l'a créée. */
public record Genes(List<Trait> traits, int stabilite, String nom, String auteur) {
    public static final Codec<Genes> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.listOf().fieldOf("traits").forGetter(g -> g.traits.stream().map(Trait::id).toList()),
            Codec.INT.fieldOf("stabilite").forGetter(Genes::stabilite),
            Codec.STRING.optionalFieldOf("nom", "").forGetter(Genes::nom),
            Codec.STRING.optionalFieldOf("auteur", "").forGetter(Genes::auteur)).apply(i, Genes::lire));
    public static final StreamCodec<ByteBuf, Genes> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), g -> g.traits.stream().map(Trait::id).toList(),
            ByteBufCodecs.VAR_INT, Genes::stabilite, ByteBufCodecs.STRING_UTF8, Genes::nom, ByteBufCodecs.STRING_UTF8, Genes::auteur, Genes::lire);

    public Genes(List<Trait> traits, int stabilite, String nom) {
        this(traits, stabilite, nom, "");
    }

    private static Genes lire(List<String> traits, int stabilite, String nom, String auteur) {
        return new Genes(traits.stream().map(Trait::parId).filter(Objects::nonNull).toList(), Math.clamp(stabilite, 0, 100), nom, auteur);
    }

    @Nullable
    public static Genes de(ItemStack s) {
        Genes g = s.get(Agriculture.GENES.get());
        return g == null || g.traits.isEmpty() ? null : g;
    }

    /** Écrit ces gènes sur un item ; une variété nommée donne son nom. */
    static void mettre(ItemStack s, @Nullable Genes g) {
        if (g == null) return;
        s.set(Agriculture.GENES.get(), g);
        if (!g.nom.isEmpty()) s.set(DataComponents.CUSTOM_NAME, Component.literal(g.nom).withStyle(st -> st.withItalic(false)));
    }

    /** Gènes de cette semence une fois en terre : une lignée stable nommée à l'enclume transmet son nom. */
    @Nullable
    static Genes aSemer(ItemStack s) {
        Genes g = de(s);
        Component nom = s.get(DataComponents.CUSTOM_NAME);
        return g == null || g.stabilite < 100 || !g.nom.isEmpty() || nom == null ? g : new Genes(g.traits, 100, nom.getString());
    }

    /** Risque, en %, que chaque trait soit perdu au semis : le plus fort juste après la greffe, nul pour une lignée stable. */
    public int perte() {
        int depart = AgriReglages.v("ogm", "table", "stabilite");
        return stabilite >= 100 ? 0 : Math.clamp(Math.round(AgriReglages.v("ogm", "table", "perte") * (100 - stabilite) / (float) Math.max(1, 100 - depart)), 0, 100);
    }

    /** À la germination, une lignée instable peut perdre ses traits : le plant est alors ordinaire. */
    @Nullable
    Genes germer(RandomSource r) {
        int perte = perte();
        if (perte == 0) return this;
        List<Trait> l = traits.stream().filter(t -> r.nextInt(100) >= perte).toList();
        return l.isEmpty() ? null : l.size() == traits.size() ? this : new Genes(l, stabilite, nom, auteur);
    }

    /** La génération suivante est plus stable. */
    Genes suivante() {
        return new Genes(traits, Math.min(100, stabilite + AgriReglages.v("ogm", "table", "gain")), nom, auteur);
    }

    static Genes greffer(@Nullable Genes g, Trait t) {
        List<Trait> l = new ArrayList<>(g == null ? List.of() : g.traits);
        l.add(t);
        return new Genes(List.copyOf(l), AgriReglages.v("ogm", "table", "stabilite"), "");
    }

    /** Effet de ce trait, 0 s'il n'y est pas ou s'il est coupé. */
    static int effet(@Nullable Genes g, Trait t) {
        return g != null && g.traits.contains(t) && t.v("actif") > 0 ? t.v("effet") : 0;
    }

    public static boolean rapide(ItemStack s) {
        return effet(de(s), Trait.RAPIDE) > 0;
    }

    public String liste() {
        return traits.stream().map(t -> t.nom).collect(Collectors.joining(", "));
    }

    CompoundTag save() {
        return (CompoundTag) CODEC.encodeStart(NbtOps.INSTANCE, this).getOrThrow();
    }

    @Nullable
    static Genes load(CompoundTag t) {
        return CODEC.parse(NbtOps.INSTANCE, t).result().filter(g -> !g.traits.isEmpty()).orElse(null);
    }
}
