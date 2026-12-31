package fr.pandoramc.armes;

import java.util.List;
import java.util.function.BiConsumer;

import org.joml.Vector3f;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.agriculture.AgriReglages;
import fr.pandoramc.agriculture.AgriReglages.Fiche;
import fr.pandoramc.agriculture.AgriReglages.Param;
import fr.pandoramc.coma.Coma;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Javelot : clic gauche, il pique ; accroupi, on frappe avec le talon lesté (contondant, moins de dégâts mais il repousse) ;
 * clic droit maintenu, on arme le bras et on le lance. Il vole comme les flèches ({@link Fleche}), reste planté et se ramasse.
 * Réglages : F6 › Systèmes › Armes › Javelot.
 */
public final class Javelot {
    public static final String ID = "javelot", FICHE = "javelot";
    /** En dessous de cet élan, relâcher ne lance pas. */
    public static final float MINI = 0.35F;
    /** À plein élan, il touche là où on regarde à cette distance ; plus loin, il faut viser plus haut. */
    public static final int PORTEE = 10;
    /** Pour reprendre un javelot planté : le bras se tend pendant ce nombre de ticks. */
    public static final int TIRER = 5;
    /** Longueur de hampe qui dépasse de la cible, et endroit où on l'empoigne, depuis la pointe, en blocs. */
    public static final double HAMPE = 1.85, POIGNEE = 0.95;
    private static final double BRAS = 3.6;

    /** Côté client : cette personne vient de lancer, avec cet élan. */
    public static BiConsumer<Integer, Float> jete = (id, elan) -> {};
    /** Côté client : cette personne arrache un javelot planté. */
    public static java.util.function.Consumer<Reprise> repris = r -> {};

    /** Dernier corps frappé du talon, et le tick : son recul est augmenté. */
    private static LivingEntity repousse;
    private static long quand;

    private Javelot() {}

    public static void register(IEventBus bus) {
        bus.addListener(Javelot::reseau);
    }

    static Fiche fiche() {
        return new Fiche(FICHE, "Javelot", ID, List.of(
                new Param("vitesse", "Vitesse du lancer", 26, 10, 60, 2, " m/s"),
                new Param("degats", "Dégâts du lancer", 16, 2, 60, 1, ""),
                new Param("armer", "Temps pour armer le bras", 18, 6, 60, 2, " ticks"),
                new Param("talon", "Dégâts du talon (par rapport à la pointe)", 60, 0, 200, 5, " %"),
                new Param("recul", "Recul donné par le talon", 200, 0, 500, 25, " %"),
                new Param("usure", "Usure en tapant la pierre", 6, 0, 60, 1, " coups"),
                new Param("corps", "Reste planté dans le corps", 15, 0, 300, 5, " s"),
                new Param("reste", "Un javelot perdu reste", 30, 1, 120, 1, " min")));
    }

    public static int v(String param) {
        return AgriReglages.v(Impacts.PAGE, FICHE, param);
    }

    public static boolean est(ItemStack stack) {
        return stack.getItem() instanceof JavelotItem;
    }

    public static boolean utilise(LivingEntity e) {
        return e.isUsingItem() && est(e.getUseItem());
    }

    /** Élan du bras, 0 à 1, après ce temps. */
    public static float elan(float ticks) {
        return Mth.clamp(ticks / Math.max(1, v("armer")), 0, 1);
    }

    /** Ce coup est donné avec le talon : le joueur est accroupi, javelot en main. */
    public static boolean talon(LivingEntity e) {
        return e instanceof Player && e.isCrouching() && est(e.getMainHandItem());
    }

    /** Ce dégât est un coup de talon. */
    public static boolean talon(DamageSource source) {
        return source.is(net.minecraft.world.damagesource.DamageTypes.PLAYER_ATTACK) && source.getDirectEntity() instanceof Player p && talon(p);
    }

    @SubscribeEvent
    public static void onDegats(LivingIncomingDamageEvent event) {
        if (!talon(event.getSource())) return;
        event.setAmount(event.getAmount() * v("talon") / 100F);
        repousse = event.getEntity();
        quand = repousse.level().getGameTime();
    }

    @SubscribeEvent
    public static void onRecul(LivingKnockBackEvent event) {
        if (event.getEntity() == repousse && repousse.level().getGameTime() == quand) event.setStrength(event.getStrength() * v("recul") / 100F);
    }

    // ---------------------------------------------------------------- reprendre un javelot planté

    /** Main libre, ou un autre javelot en main (sauf planté dans un corps : on continue à se battre). */
    public static boolean peutReprendre(Player p, Fleche f) {
        ItemStack main = p.getMainHandItem();
        return f.aReprendre() && f.pickup == AbstractArrow.Pickup.ALLOWED && !p.isSpectator() && !p.isUsingItem() && !Coma.actif(p) && f.corps() != p
                && (main.isEmpty() || est(main) && !f.dansUnCorps());
    }

    /** Le point de la hampe le plus proche de ce regard, ou null si on ne la vise pas ou si elle est trop loin. */
    public static Vec3 vise(Player p, Fleche f, float partiel, double marge) {
        Vec3 oeil = p.getEyePosition(partiel), regard = p.getViewVector(partiel), axe = f.axe(), mieux = null;
        double min = marge;
        for (double d = 0; d <= HAMPE; d += 0.08) {
            Vec3 q = f.position().subtract(axe.scale(d)), v = q.subtract(oeil);
            double loin = v.dot(regard), ecart = v.subtract(regard.scale(loin)).length();
            if (loin > 0 && loin < BRAS && ecart < min) {
                min = ecart;
                mieux = q;
            }
        }
        return mieux;
    }

    private static void reprendre(Player p, int id) {
        // Le serveur accepte un peu plus large : le regard a pu bouger entre-temps.
        if (!(p.level().getEntity(id) instanceof Fleche f) || !p.isAlive() || !peutReprendre(p, f) || vise(p, f, 1, 1) == null) return;
        f.reprendre(p);
        Vec3 axe = f.axe();
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(p, new Reprise(p.getId(), f.position().subtract(axe.scale(POIGNEE)).toVector3f(), axe.toVector3f()));
    }

    // ---------------------------------------------------------------- réseau

    /** Un joueur a lancé son javelot : les autres voient son bras partir. */
    public record Jet(int joueur, float elan) implements CustomPacketPayload {
        public static final Type<Jet> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "javelot_jet"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Jet> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Jet::joueur, ByteBufCodecs.FLOAT, Jet::elan, Jet::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Le joueur baisse le bras sans lancer. */
    public record Baisser() implements CustomPacketPayload {
        public static final Type<Baisser> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "javelot_baisser"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Baisser> STREAM_CODEC = StreamCodec.unit(new Baisser());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Le joueur regarde ce javelot planté et veut le reprendre. */
    public record Reprendre(int javelot) implements CustomPacketPayload {
        public static final Type<Reprendre> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "javelot_reprendre"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Reprendre> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Reprendre::javelot, Reprendre::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Un joueur arrache un javelot : où il l'empoigne, et la direction de la pointe. */
    public record Reprise(int joueur, Vector3f lieu, Vector3f axe) implements CustomPacketPayload {
        public static final Type<Reprise> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "javelot_reprise"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Reprise> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Reprise::joueur, ByteBufCodecs.VECTOR3F, Reprise::lieu, ByteBufCodecs.VECTOR3F, Reprise::axe, Reprise::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void reseau(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Jet.TYPE, Jet.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> jete.accept(p.joueur(), p.elan())))
                .playToClient(Reprise.TYPE, Reprise.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> repris.accept(p)))
                .playToServer(Reprendre.TYPE, Reprendre.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> reprendre(ctx.player(), p.javelot())))
                .playToServer(Baisser.TYPE, Baisser.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
                    if (utilise(ctx.player())) ctx.player().stopUsingItem();
                }));
    }
}
