package fr.pandoramc.blessures;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * Gestes de soin en cours sur le serveur. Un geste prend quelques secondes ; il s'arrête si le soignant ou le blessé
 * s'éloigne, prend un coup ou change d'objet. L'effet n'arrive qu'à la fin.
 */
public final class Actes {
    private static final double PORTEE = 3.5;
    /** Distance dont chacun peut bouger sans interrompre le soin. */
    private static final double MARGE = 0.7;

    private static final class Cours {
        final ServerPlayer soignant, cible;
        final InteractionHand main;
        final Item item;
        final Soins.Soin soin;
        final int graine;
        final Vec3 departSoignant, departCible;
        int reste;

        Cours(ServerPlayer soignant, ServerPlayer cible, InteractionHand main, Item item, Soins.Soin soin, int graine, int reste) {
            this.soignant = soignant;
            this.cible = cible;
            this.main = main;
            this.item = item;
            this.soin = soin;
            this.graine = graine;
            this.reste = reste;
            departSoignant = soignant.position();
            departCible = cible.position();
        }

        boolean valide() {
            if (absent(soignant) || absent(cible) || soignant.level() != cible.level()) return false;
            if (!soignant.getItemInHand(main).is(item) || soignant.distanceToSqr(cible) > PORTEE * PORTEE) return false;
            return !Soins.get().bouger() || soignant.position().distanceToSqr(departSoignant) < MARGE * MARGE
                    && cible.position().distanceToSqr(departCible) < MARGE * MARGE;
        }

        private static boolean absent(ServerPlayer p) {
            return p.isRemoved() || p.hasDisconnected() || !p.isAlive();
        }
    }

    /** Par soignant. */
    private static final Map<UUID, Cours> EN_COURS = new HashMap<>();

    /** Côté client : reçoit les gestes à montrer. */
    public static Consumer<Payload> receveur = p -> {};

    private Actes() {}

    static boolean occupe(ServerPlayer soignant) {
        return EN_COURS.containsKey(soignant.getUUID());
    }

    static void commencer(ServerPlayer soignant, ServerPlayer cible, InteractionHand main, Item item, Soins.Soin soin, @Nullable Blessure visee) {
        for (Cours c : EN_COURS.values()) {
            if (c.cible == cible) {
                Soins.dire(soignant, soignant == cible ? "On te soigne déjà." : "Ce joueur est déjà en train d'être soigné.");
                return;
            }
        }
        int ticks = Math.max(10, soin.geste() * 20 * Soins.get().gestes() / 100);
        Impact.Point p;
        if (visee != null) p = new Impact.Point(visee.partie(), visee.face(), visee.u(), visee.v());
        else if (soin.acte() == Soins.AVALER) p = new Impact.Point(Impact.TETE, Impact.DEVANT, 0.5F, 0.8F);
        else if (soin.acte() == Soins.INJECTER) {
            // Dans le bras libre du soignant s'il se pique lui-même.
            boolean gauche = soignant.getMainArm() == HumanoidArm.RIGHT == (main == InteractionHand.MAIN_HAND);
            p = new Impact.Point(gauche ? Impact.BRAS_GAUCHE : Impact.BRAS_DROIT, Impact.DEVANT, 0.5F, 0.45F);
        } else p = new Impact.Point(Impact.CORPS, Impact.DEVANT, 0.5F, 0.35F);
        EN_COURS.put(soignant.getUUID(), new Cours(soignant, cible, main, item, soin, visee == null ? 0 : visee.graine(), ticks));
        envoyer(soignant, new Payload(soignant.getId(), cible.getId(), soin.acte(), ticks, main == InteractionHand.OFF_HAND, p));
    }

    private static void envoyer(ServerPlayer soignant, Payload p) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(soignant, p);
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        if (EN_COURS.isEmpty()) return;
        for (Iterator<Cours> it = EN_COURS.values().iterator(); it.hasNext();) {
            Cours c = it.next();
            if (!c.valide()) {
                it.remove();
                arreter(c, "Soin interrompu.");
            } else if (--c.reste <= 0) {
                it.remove();
                finir(c);
            } else if (c.reste % 20 == 10) {
                son(c, bruit(c.soin.acte()), 0.5F, 0.9F + 0.2F * c.soignant.getRandom().nextFloat());
            }
        }
    }

    private static void arreter(Cours c, String texte) {
        envoyer(c.soignant, new Payload(c.soignant.getId(), c.cible.getId(), c.soin.acte(), 0, false, new Impact.Point(0, 0, 0, 0)));
        Soins.dire(c.soignant, texte);
        if (c.cible != c.soignant) Soins.dire(c.cible, texte);
    }

    private static void finir(Cours c) {
        ServerPlayer soignant = c.soignant, cible = c.cible;
        boolean moi = soignant == cible;
        Blessure avant = Blessures.marques(cible).stream().filter(b -> b.graine() == c.graine).findFirst().orElse(null);
        Blessure b = Blessures.soigner(cible, c.soin, c.graine, moi, Soins.bonus(soignant));
        if (c.soin.pv() > 0) cible.heal(c.soin.pv());
        if (c.soin.consomme() && !soignant.getAbilities().instabuild) soignant.getItemInHand(c.main).shrink(1);
        if (c.soin.secondes() > 0) soignant.getCooldowns().addCooldown(c.item, c.soin.secondes() * 20);
        son(c, SoundEvents.ARMOR_EQUIP_LEATHER.value(), 1F, 1.2F);

        String texte;
        if (avant == null) texte = "Ça va mieux.";
        else if (c.soin.acte() == Soins.RETIRER) texte = "Pansement retiré : la blessure est guérie.";
        else {
            String suite = b == null ? null : Soins.suite(b);
            texte = suite == null ? "Blessure soignée." : (c.soin.acte() == Soins.GARROT ? "Le sang ne coule plus. " : "C'est fait. ")
                    + "Il faut maintenant " + suite + ".";
        }
        arreter(c, texte);
    }

    /** Un coup reçu interrompt le soin. */
    @SubscribeEvent
    public static void onDamage(LivingDamageEvent.Post event) {
        if (EN_COURS.isEmpty() || !(event.getEntity() instanceof ServerPlayer p) || event.getNewDamage() <= 0) return;
        for (Iterator<Cours> it = EN_COURS.values().iterator(); it.hasNext();) {
            Cours c = it.next();
            if (c.soignant != p && c.cible != p) continue;
            it.remove();
            arreter(c, "Soin interrompu.");
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        EN_COURS.clear();
    }

    private static void son(Cours c, SoundEvent son, float volume, float ton) {
        c.soignant.level().playSound(null, c.cible.blockPosition(), son, SoundSource.PLAYERS, volume, ton);
    }

    private static SoundEvent bruit(int acte) {
        return switch (acte) {
            case Soins.DESINFECTER -> SoundEvents.BOTTLE_EMPTY;
            case Soins.EXTRAIRE, Soins.APAISER -> SoundEvents.HONEY_BLOCK_PLACE;
            case Soins.RETIRER -> SoundEvents.SHEEP_SHEAR;
            case Soins.AVALER -> SoundEvents.GENERIC_EAT;
            default -> SoundEvents.WOOL_PLACE;
        };
    }

    /** Serveur → joueurs proches : un geste commence ({@code ticks} = sa durée) ou s'arrête (0). */
    public record Payload(int soignant, int cible, int acte, int ticks, boolean autreMain, Impact.Point point) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "medical_acte"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Payload> STREAM_CODEC = StreamCodec.of((buf, p) -> {
            buf.writeVarInt(p.soignant);
            buf.writeVarInt(p.cible);
            buf.writeByte(p.acte);
            buf.writeVarInt(p.ticks);
            buf.writeBoolean(p.autreMain);
            buf.writeByte(p.point.partie());
            buf.writeByte(p.point.face());
            buf.writeFloat(p.point.u());
            buf.writeFloat(p.point.v());
        }, buf -> new Payload(buf.readVarInt(), buf.readVarInt(), buf.readByte(), buf.readVarInt(), buf.readBoolean(),
                new Impact.Point(buf.readByte(), buf.readByte(), buf.readFloat(), buf.readFloat())));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
