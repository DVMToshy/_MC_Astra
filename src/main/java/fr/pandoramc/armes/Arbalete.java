package fr.pandoramc.armes;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.agriculture.AgriReglages;
import fr.pandoramc.agriculture.AgriReglages.Fiche;
import fr.pandoramc.agriculture.AgriReglages.Param;
import fr.pandoramc.loot.SearchAnim;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Arbalète à poulies : longue à armer (un pied dans l'étrier, les deux mains sur la corde), puis elle reste armée sans effort.
 * On pose un carreau, on vise à la lunette et on tire au clic gauche. Le carreau vole comme les flèches de l'arc ({@link Fleche}).
 * Réglages : F6 › Systèmes › Armes › Arbalète.
 */
public final class Arbalete {
    public static final String ID = "arbalete", FICHE = "arbalete";
    /** Corde au repos, corde retenue par la noix, carreau posé. */
    public static final int DETENDUE = 0, ARMEE = 1, CHARGEE = 2;

    /** Où en est l'arbalète, et le tick d'utilisation où cette étape a commencé. */
    public record Etat(int phase, int depuis) {
        static final Codec<Etat> CODEC = RecordCodecBuilder.create(i -> i.group(Codec.INT.fieldOf("phase").forGetter(Etat::phase),
                Codec.INT.fieldOf("depuis").forGetter(Etat::depuis)).apply(i, Etat::new));
        static final StreamCodec<RegistryFriendlyByteBuf, Etat> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Etat::phase, ByteBufCodecs.VAR_INT, Etat::depuis, Etat::new);
        static final Etat REPOS = new Etat(DETENDUE, 0);
    }

    private static final DeferredRegister<DataComponentType<?>> COMPOSANTS = DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, PandoraMC.MODID);
    public static final Supplier<DataComponentType<Etat>> ETAT = COMPOSANTS.register("arbalete_etat",
            () -> DataComponentType.<Etat>builder().persistent(Etat.CODEC).networkSynchronized(Etat.STREAM_CODEC).build());

    private static final DeferredRegister<SoundEvent> SONS = DeferredRegister.create(Registries.SOUND_EVENT, PandoraMC.MODID);
    public static final Supplier<SoundEvent> SON_ARMER = son("armer"), SON_NOIX = son("noix"), SON_TIR = son("tir");

    private static Supplier<SoundEvent> son(String nom) {
        return SONS.register("arbalete." + nom, () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "arbalete." + nom)));
    }

    /** Côté client : cette personne vient de tirer. */
    public static Consumer<Integer> tire = id -> {};

    private Arbalete() {}

    public static void register(IEventBus bus) {
        COMPOSANTS.register(bus);
        SONS.register(bus);
        bus.addListener(Arbalete::reseau);
    }

    static Fiche fiche() {
        return new Fiche(FICHE, "Arbalète", ID, List.of(
                new Param("vitesse", "Vitesse du carreau", 110, 50, 160, 5, " m/s"),
                new Param("degats", "Dégâts", 18, 2, 80, 1, ""),
                new Param("armer", "Temps pour armer", 50, 10, 160, 5, " ticks"),
                new Param("charger", "Temps pour poser un carreau", 24, 6, 80, 2, " ticks"),
                new Param("zoom", "Grossissement de la lunette", 35, 10, 60, 5, " / 10"),
                new Param("hanche", "Imprécision sans viser", 100, 0, 300, 10, " %"),
                new Param("tremble", "Tremblement à la lunette", 100, 0, 300, 10, " %"),
                new Param("vide", "Usure d’un tir à vide", 50, 0, 400, 10, " tirs")));
    }

    public static int v(String param) {
        return AgriReglages.v(Impacts.PAGE, FICHE, param);
    }

    public static boolean est(ItemStack stack) {
        return stack.getItem() instanceof ArbaleteItem;
    }

    /** L'arbalète se tient à deux mains : l'autre main doit être libre. */
    public static boolean deuxMains(LivingEntity e) {
        return e instanceof Player && est(e.getMainHandItem()) && e.getOffhandItem().isEmpty() && SearchAnim.get(e.getId()) == null;
    }

    public static boolean utilise(LivingEntity e) {
        return e.isUsingItem() && est(e.getUseItem());
    }

    public static Etat etat(ItemStack stack) {
        return stack.getOrDefault(ETAT.get(), Etat.REPOS);
    }

    /** On a l'œil à la lunette : clic droit maintenu, carreau posé. */
    public static boolean vise(LivingEntity e) {
        return utilise(e) && etat(e.getUseItem()).phase() == CHARGEE;
    }

    // ---------------------------------------------------------------- réseau

    /** Le joueur presse la détente. */
    public record Detente() implements CustomPacketPayload {
        public static final Type<Detente> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "arbalete_detente"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Detente> STREAM_CODEC = StreamCodec.unit(new Detente());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Un joueur a tiré : les autres voient la corde partir. */
    public record Tir(int joueur) implements CustomPacketPayload {
        public static final Type<Tir> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "arbalete_tir"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Tir> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Tir::joueur, Tir::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void reseau(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(Detente.TYPE, Detente.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ArbaleteItem.tirer(ctx.player())))
                .playToClient(Tir.TYPE, Tir.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> tire.accept(p.joueur())));
    }
}
