package fr.pandoramc.armes;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.agriculture.AgriReglages;
import fr.pandoramc.agriculture.AgriReglages.Fiche;
import fr.pandoramc.agriculture.AgriReglages.Param;
import fr.pandoramc.blessures.Blessures;
import fr.pandoramc.loot.SearchAnim;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Arc à poulies. La force à fournir monte vite, reste au maximum, puis les poulies basculent et on ne tient plus qu'une petite
 * partie du poids : on peut viser longtemps. L'énergie emmagasinée est la surface sous cette courbe, la vitesse de la flèche en
 * découle (masse, frottement de l'air, chute), et les points du viseur sont calculés avec le même vol.
 * L'arc de survivant, en bois, n'a rien de tout cela : la force monte jusqu'à la joue, il tire moins fort et les bras fatiguent vite.
 * L'arc rudimentaire est une branche et une ficelle : encore moins fort, moins précis, et sa ficelle s'use vite.
 * L'arc de ferraille, en lames de ressort, tire plus fort que ces deux-là, mais il est lent et dur à tenir.
 * Réglages : F6 › Systèmes › Armes, une fiche par arc.
 */
public final class Arc {
    public static final String ID = "arc_a_poulies", ID_BOIS = "arc_de_survivant", ID_BRUT = "arc_rudimentaire", ID_FERRAILLE = "arc_de_ferraille", FICHE = "arc";
    /** Pesanteur, en blocs par tick². */
    public static final double PESANTEUR = 9.81 / 400;
    /** En dessous de cette allonge, relâcher ne tire pas : on détend. */
    public static final float MINI = 0.35F;
    /** Distances des trois points du viseur, en blocs. */
    public static final int[] POINTS = {20, 40, 60};

    /** Les sortes d'arc. */
    public enum Genre {
        POULIES(FICHE, 0.51, 0.8, 14, 400, "arc_"), BOIS("arc_bois", 0.48, 0.68, 10, 200, "arc_survivant_"),
        BRUT("arc_brut", 0.44, 0.6, 12, 80, "arc_brut_"),
        FERRAILLE("arc_ferraille", 0.46, 0.58, 12, 350, "arc_ferraille_");

        final String fiche;
        final double course, rendement;
        /** Ticks pour sortir une flèche et l'encocher. */
        public final int encocher;
        /** Tirs avant que la corde casse, et début du nom des pièces. */
        final int tirs;
        final String pieces;

        Genre(String fiche, double course, double rendement, int encocher, int tirs, String pieces) {
            this.fiche = fiche;
            this.course = course;
            this.rendement = rendement;
            this.encocher = encocher;
            this.tirs = tirs;
            this.pieces = pieces;
        }

        /** Ni poulies, ni viseur, ni carquois. */
        public boolean simple() {
            return this != POULIES;
        }

        /** Réglage propre à cet arc. */
        public int v(String param) {
            return AgriReglages.v(Impacts.PAGE, fiche, param);
        }

        public static Genre de(ItemStack stack) {
            return stack.getItem() instanceof ArcItem a ? a.genre : POULIES;
        }
    }

    /** Les flèches, le carreau de l'arbalète ({@link Arbalete}) et le javelot ({@link Javelot}) : masse en kg, frein de l'air par bloc, dégâts par rapport au réglage. */
    public enum Type {
        CARBONE("fleche_carbone", 0.0259, 0.0021, 1F, false), CHASSE("fleche_de_chasse", 0.0302, 0.0027, 1.35F, true),
        CARREAU("carreau", 0.0272, 0.0024, 1F, false),
        ARTISANALE("fleche_artisanale", 0.0330, 0.0034, 1.1F, false),
        JAVELOT("javelot", 0.8, 0.004, 1F, true);

        public final String id;
        public final double masse, frein;
        public final float degats;
        public final boolean lames;

        Type(String id, double masse, double frein, float degats, boolean lames) {
            this.id = id;
            this.masse = masse;
            this.frein = frein;
            this.degats = degats;
            this.lames = lames;
        }

        public Item item() {
            return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, id));
        }

        /** La flèche d'arc que c'est, ou null. */
        public static Type de(ItemStack stack) {
            if (!stack.isEmpty()) for (Type t : values()) if (t != CARREAU && t != JAVELOT && stack.is(t.item())) return t;
            return null;
        }

        public static Type par(String id) {
            for (Type t : values()) if (t.id.equals(id)) return t;
            return null;
        }
    }

    /** Ce qui est sur la corde : la flèche ({@code ""} : rien, l'arc serait tiré à vide) et les ticks qu'il a fallu pour l'encocher cette fois. */
    public record Corde(String fleche, int attente) {
        static final Codec<Corde> CODEC = RecordCodecBuilder.create(i -> i.group(Codec.STRING.fieldOf("fleche").forGetter(Corde::fleche),
                Codec.INT.fieldOf("attente").forGetter(Corde::attente)).apply(i, Corde::new));
        static final StreamCodec<RegistryFriendlyByteBuf, Corde> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Corde::fleche, ByteBufCodecs.VAR_INT, Corde::attente, Corde::new);
    }

    private static final DeferredRegister<DataComponentType<?>> COMPOSANTS = DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, PandoraMC.MODID);
    public static final Supplier<DataComponentType<Corde>> CORDE = COMPOSANTS.register("arc_corde",
            () -> DataComponentType.<Corde>builder().persistent(Corde.CODEC).networkSynchronized(Corde.STREAM_CODEC).build());
    /** Flèches montrées dans le carquois de l'arc : celles de l'inventaire, 5 au plus. */
    public static final Supplier<DataComponentType<Integer>> CARQUOIS = COMPOSANTS.register("arc_carquois",
            () -> DataComponentType.<Integer>builder().persistent(Codec.INT).networkSynchronized(ByteBufCodecs.VAR_INT).build());

    private static final DeferredRegister<EntityType<?>> ENTITES = DeferredRegister.create(Registries.ENTITY_TYPE, PandoraMC.MODID);
    // Le vol est calculé des deux côtés avec la vraie vitesse : Minecraft plafonne celle qu'il envoie, on ne s'en sert pas.
    public static final DeferredHolder<EntityType<?>, EntityType<Fleche>> FLECHE = ENTITES.register("fleche_arc", () -> EntityType.Builder.<Fleche>of(Fleche::new, MobCategory.MISC)
            .sized(0.25F, 0.25F).eyeHeight(0.13F).clientTrackingRange(8).updateInterval(20).setShouldReceiveVelocityUpdates(false).build("fleche_arc"));

    private static final DeferredRegister<SoundEvent> SONS = DeferredRegister.create(Registries.SOUND_EVENT, PandoraMC.MODID);
    public static final Supplier<SoundEvent> SON_ENCOCHE = son("encoche"), SON_TENSION = son("tension"), SON_TIR = son("tir"), SON_VIDE = son("vide"),
            SON_DETENTE = son("detente"), SON_CASSE = son("casse"), SON_IMPACT = son("impact");

    private static Supplier<SoundEvent> son(String nom) {
        return SONS.register("arc." + nom, () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "arc." + nom)));
    }

    /** Côté client : cette personne vient de lâcher la corde, tendue à ce point. */
    public static BiConsumer<Integer, Float> lache = (id, d) -> {};

    private Arc() {}

    public static void register(IEventBus bus) {
        COMPOSANTS.register(bus);
        ENTITES.register(bus);
        SONS.register(bus);
        bus.addListener(Arc::reseau);
    }

    public static Fiche fiche() {
        return new Fiche(FICHE, "Arc à poulies", ID, java.util.List.of(
                new Param("puissance", "Puissance", 65, 30, 80, 5, " livres"),
                new Param("relache", "Poids retenu par les poulies", 80, 0, 90, 5, " %"),
                new Param("armer", "Temps pour tendre", 22, 10, 60, 2, " ticks"),
                new Param("degats", "Dégâts à pleine puissance", 14, 2, 60, 1, ""),
                new Param("tete", "Dégâts à la tête", 200, 100, 500, 10, " %"),
                new Param("tenue", "Bras stables pendant", 8, 2, 60, 1, " s"),
                new Param("tremble", "Tremblement", 100, 0, 300, 10, " %"),
                new Param("saigne", "Saignement (flèche de chasse)", 8, 0, 60, 1, " s"),
                new Param("casse", "Flèche brisée sur la pierre", 35, 0, 100, 5, " %"),
                new Param("vide", "Usure d’un tir à vide", 40, 0, 400, 10, " tirs"),
                new Param("reste", "Une flèche perdue reste", 10, 1, 60, 1, " min")));
    }

    static Fiche ficheBois() {
        return new Fiche(Genre.BOIS.fiche, "Arc de survivant", ID_BOIS, java.util.List.of(
                new Param("puissance", "Puissance", 45, 20, 80, 5, " livres"),
                new Param("armer", "Temps pour tendre", 16, 6, 60, 2, " ticks"),
                new Param("tenue", "Bras stables pendant", 2, 1, 30, 1, " s"),
                new Param("tremble", "Tremblement", 100, 0, 300, 10, " %"),
                new Param("vide", "Usure d’un tir à vide", 60, 0, 400, 10, " tirs")));
    }

    static Fiche ficheFerraille() {
        return new Fiche(Genre.FERRAILLE.fiche, "Arc de ferraille", ID_FERRAILLE, java.util.List.of(
                new Param("puissance", "Puissance", 70, 20, 100, 5, " livres"),
                new Param("armer", "Temps pour tendre", 26, 6, 60, 2, " ticks"),
                new Param("tenue", "Bras stables pendant", 1, 1, 30, 1, " s"),
                new Param("tremble", "Tremblement", 110, 0, 300, 10, " %"),
                new Param("vide", "Usure d’un tir à vide", 20, 0, 400, 10, " tirs")));
    }

    static Fiche ficheBrut() {
        return new Fiche(Genre.BRUT.fiche, "Arc rudimentaire", ID_BRUT, java.util.List.of(
                new Param("puissance", "Puissance", 30, 10, 80, 5, " livres"),
                new Param("armer", "Temps pour tendre", 14, 6, 60, 2, " ticks"),
                new Param("ecart", "Écart des flèches à 20 m", 25, 0, 200, 5, " cm"),
                new Param("tenue", "Bras stables pendant", 3, 1, 30, 1, " s"),
                new Param("tremble", "Tremblement", 100, 0, 300, 10, " %"),
                new Param("vide", "Usure d’un tir à vide", 40, 0, 400, 10, " tirs")));
    }

    public static int v(String param) {
        return AgriReglages.v(Impacts.PAGE, FICHE, param);
    }

    // ---------------------------------------------------------------- la courbe de force

    private static float doux(float t) {
        t = Mth.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** Force à fournir à cette allonge (0 : corde au repos, 1 : à la joue), 1 = le plus dur. */
    public static float force(Genre g, float d) {
        if (g.simple()) return (float) Math.pow(Mth.clamp(d, 0, 1), 0.85);
        float tenu = 1 - v("relache") / 100F;
        if (d < 0.22F) return doux(d / 0.22F);
        return d < 0.7F ? 1 : Mth.lerp(doux((d - 0.7F) / 0.3F), 1, tenu);
    }

    /** Vitesse au départ, en blocs par tick. */
    public static double vitesse(Genre g, Type type, float allonge) {
        if (type == Type.CARREAU) return (g == Genre.FERRAILLE ? Arbalete.Sorte.FERRAILLE : Arbalete.Sorte.POULIES).v("vitesse") / 20.0;
        if (type == Type.JAVELOT) return Javelot.v("vitesse") / 20.0 * (0.35 + 0.65 * allonge);
        double surface = 0;
        for (int i = 0; i < 64; i++) surface += force(g, (i + 0.5F) / 64 * allonge) * allonge / 64;
        double energie = g.v("puissance") * 4.448 * g.course * surface * g.rendement;
        return Math.sqrt(2 * energie / type.masse) / 20;
    }

    /** Dégâts au corps à cette vitesse : ils suivent l'élan de la flèche. */
    public static float degats(Type type, double vitesse) {
        if (type == Type.CARREAU) return (float) (Arbalete.v("degats") * Math.min(1.2, vitesse / vitesse(Genre.POULIES, type, 1)));
        if (type == Type.JAVELOT) return (float) (Javelot.v("degats") * Math.min(1.2, vitesse / vitesse(Genre.POULIES, type, 1)));
        return (float) (v("degats") * type.degats * Math.min(1.2, vitesse * type.masse / (vitesse(Genre.POULIES, Type.CARBONE, 1) * Type.CARBONE.masse)));
    }

    /** Allonge après ce temps passé à tirer la corde : plus lente là où c'est le plus dur. */
    public static float allonge(Genre g, float ticks) {
        float t = ticks / Math.max(1, g.v("armer"));
        if (t <= 0) return 0;
        if (t >= 1) return 1;
        float total = 0;
        for (int i = 0; i < 32; i++) total += 0.55F + force(g, (i + 0.5F) / 32);
        float cumul = 0;
        for (int i = 0; i < 32; i++) {
            float pas = (0.55F + force(g, (i + 0.5F) / 32)) / total;
            if (cumul + pas >= t) return (i + (t - cumul) / pas) / 32;
            cumul += pas;
        }
        return 1;
    }

    /** Angle, en radians, entre le regard et l'endroit que touche la flèche à cette distance (vers le bas). */
    public static double chute(Genre g, Type type, double distance) {
        double x = 0, y = -0.1, vx = vitesse(g, type, 1), vy = 0;
        for (int i = 0; i < 400; i++) {
            if (x + vx >= distance) {
                double k = (distance - x) / vx;
                return Math.atan(-(y + vy * k) / distance);
            }
            x += vx;
            y += vy;
            double frein = 1 - type.frein * Math.sqrt(vx * vx + vy * vy);
            vx *= frein;
            vy = vy * frein - PESANTEUR;
        }
        return Math.PI / 2;
    }

    // ---------------------------------------------------------------- qui tient l'arc, et où il en est

    public static boolean est(ItemStack stack) {
        return stack.getItem() instanceof ArcItem;
    }

    /** L'arc est tenu à deux mains : l'autre main doit être libre. */
    public static boolean deuxMains(LivingEntity e) {
        return e instanceof Player && est(e.getMainHandItem()) && e.getOffhandItem().isEmpty() && SearchAnim.get(e.getId()) == null;
    }

    public static boolean utilise(LivingEntity e) {
        return e.isUsingItem() && est(e.getUseItem());
    }

    /** Ticks passés à tirer la corde ; négatif tant que la flèche n'est pas encochée. */
    public static int tire(LivingEntity e) {
        Corde c = e.getUseItem().get(CORDE.get());
        return e.getTicksUsingItem() - (c == null ? 0 : c.attente());
    }

    public static boolean cordeCassee(ItemStack stack) {
        return stack.getDamageValue() >= stack.getMaxDamage() - 1;
    }

    // ---------------------------------------------------------------- saignement du gibier

    private static final Map<LivingEntity, Integer> SAIGNE = new WeakHashMap<>();

    static void saigner(LivingEntity cible) {
        int s = v("saigne");
        // Les joueurs ont leurs vraies blessures (F6 › Médical).
        if (s > 0 && !(cible instanceof Player)) SAIGNE.put(cible, s * 20);
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        if (SAIGNE.isEmpty()) return;
        Map<LivingEntity, Integer> suite = new HashMap<>();
        for (Iterator<Map.Entry<LivingEntity, Integer>> it = SAIGNE.entrySet().iterator(); it.hasNext();) {
            var s = it.next();
            LivingEntity e = s.getKey();
            int reste = s.getValue() - 1;
            it.remove();
            if (e == null || !e.isAlive() || e.isRemoved() || !(e.level() instanceof ServerLevel level)) continue;
            // Des gouttes tombent et tachent le sol : on peut pister la bête.
            if (reste % 6 == 0) level.sendParticles(Blessures.SANG.get(), e.getX(), e.getY(0.45), e.getZ(), 1, e.getBbWidth() * 0.2, 0.05, e.getBbWidth() * 0.2, 0);
            if (reste > 0) suite.put(e, reste);
            if (reste % 20 == 0) e.hurt(e.damageSources().generic(), 1);
        }
        SAIGNE.putAll(suite);
    }

    @SubscribeEvent
    public static void onArret(ServerStoppedEvent event) {
        SAIGNE.clear();
    }

    // ---------------------------------------------------------------- réseau

    /** Le joueur ramène la corde sans tirer. */
    public record Detendre() implements CustomPacketPayload {
        public static final Type<Detendre> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "arc_detendre"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Detendre> STREAM_CODEC = StreamCodec.unit(new Detendre());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Un joueur a lâché la corde : les autres voient l'arc claquer. */
    public record Lache(int joueur, float allonge) implements CustomPacketPayload {
        public static final Type<Lache> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "arc_lache"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Lache> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Lache::joueur, ByteBufCodecs.FLOAT, Lache::allonge, Lache::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void reseau(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(Detendre.TYPE, Detendre.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ArcItem.detendre(ctx.player())))
                .playToClient(Lache.TYPE, Lache.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> lache.accept(p.joueur(), p.allonge())));
    }
}
