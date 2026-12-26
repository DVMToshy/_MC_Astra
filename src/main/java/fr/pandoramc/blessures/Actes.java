package fr.pandoramc.blessures;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import org.joml.Vector3f;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEdits;
import fr.pandoramc.dependance.Dependance;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * Gestes de soin en cours sur le serveur. Un geste prend quelques secondes ; il s'arrête si le soignant ou le blessé
 * s'éloigne, prend un coup ou change d'objet. L'effet n'arrive qu'à la fin. Sur un autre joueur, le soignant réussit le
 * geste dans un mini-jeu ({@link Soins.Qte}) : il se joue sur son écran, et le serveur compte les erreurs et le temps.
 */
public final class Actes {
    static final double PORTEE = 3.5;
    /** Aspect d'une extraction : des éclats d'os au lieu d'une balle. */
    public static final int ECLATS = 8;
    private static final String[] MEMBRES = {"du bras droit", "du bras gauche", "de la jambe droite", "de la jambe gauche"};
    /** Objet reçu en retirant une balle. */
    private static final String BALLE_USAGEE = "balle_usagee";
    /** Distance dont chacun peut bouger sans interrompre le soin. */
    private static final double MARGE = 0.7;
    /** Ticks laissés en plus à un mini-jeu, pour le trajet des messages. */
    private static final int MARGE_JEU = 60;
    /** Un mini-jeu réussi plus vite que ça n'est pas crédible. */
    private static final int JEU_MIN = 12;

    private static final class Cours {
        final ServerPlayer soignant, cible;
        final InteractionHand main;
        final Item item;
        final Soins.Soin soin;
        final int graine;
        final Vec3 departSoignant, departCible;
        final Impact.Point point;
        /** Mini-jeu : le geste finit quand le soignant l'a réussi. */
        final boolean jeu;
        int reste, passe, erreurs, derniereErreur = -100;

        Cours(ServerPlayer soignant, ServerPlayer cible, InteractionHand main, Item item, Soins.Soin soin, int graine, int reste,
              Impact.Point point, boolean jeu) {
            this.soignant = soignant;
            this.cible = cible;
            this.main = main;
            this.item = item;
            this.soin = soin;
            this.graine = graine;
            this.reste = reste;
            this.point = point;
            this.jeu = jeu;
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
    /** Côté client : reçoit l'avancée des mini-jeux des autres. */
    public static Consumer<Suivi> suiveur = p -> {};

    private Actes() {}

    static boolean occupe(ServerPlayer soignant) {
        return EN_COURS.containsKey(soignant.getUUID());
    }

    static void commencer(ServerPlayer soignant, ServerPlayer cible, InteractionHand main, Item item, Soins.Soin soin, @Nullable Blessure visee, int membre) {
        for (Cours c : EN_COURS.values()) {
            if (c.cible == cible) {
                Soins.dire(soignant, soignant == cible ? "On te soigne déjà." : "Ce joueur est déjà en train d'être soigné.");
                return;
            }
        }
        boolean jeu = Soins.get().qte().pour(soin.acte(), soignant == cible);
        int ticks = jeu ? Soins.get().qte().temps() * 20 : Math.max(10, soin.geste() * 20 * Soins.get().gestes() / 100);
        Impact.Point p;
        if (visee != null) p = new Impact.Point(visee.partie(), visee.face(), visee.u(), visee.v());
        else if (soin.acte() == Soins.SERUM) p = Garrots.milieu(membre);
        else if (Soins.avale(soin.acte())) p = new Impact.Point(Impact.TETE, Impact.DEVANT, 0.5F, 0.8F);
        else if (soin.acte() == Soins.INJECTER) {
            // Dans le bras libre du soignant s'il se pique lui-même.
            boolean gauche = soignant.getMainArm() == HumanoidArm.RIGHT == (main == InteractionHand.MAIN_HAND);
            p = new Impact.Point(gauche ? Impact.BRAS_GAUCHE : Impact.BRAS_DROIT, Impact.DEVANT, 0.5F, 0.45F);
        } else p = new Impact.Point(Impact.CORPS, Impact.DEVANT, 0.5F, 0.35F);
        EN_COURS.put(soignant.getUUID(), new Cours(soignant, cible, main, item, soin, visee == null ? 0 : visee.graine(),
                jeu ? ticks + MARGE_JEU : ticks, p, jeu));
        envoyer(soignant, new Payload(soignant.getId(), cible.getId(), soin.acte(), ticks, main == InteractionHand.OFF_HAND, p,
                jeu, visee == null ? 2 : visee.taille(),
                soin.acte() == Soins.EXTRAIRE && visee != null && visee.type() == Blessure.FRACTURE ? ECLATS : soin.aspect(), soignant.getRandom().nextInt()));
    }

    private static void envoyer(ServerPlayer soignant, Payload p) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(soignant, p);
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        if (EN_COURS.isEmpty()) return;
        for (Iterator<Cours> it = EN_COURS.values().iterator(); it.hasNext();) {
            Cours c = it.next();
            c.passe++;
            if (!c.valide()) {
                it.remove();
                arreter(c, "Soin interrompu.");
            } else if (--c.reste <= 0) {
                it.remove();
                if (c.jeu) echouer(c, "Trop long : le soin est à refaire.");
                else finir(c);
            } else if (!c.jeu && c.reste % 20 == 10) {
                son(c, bruit(c.soin.acte()), 0.5F, 0.9F + 0.2F * c.soignant.getRandom().nextFloat());
            }
        }
    }

    private static void arreter(Cours c, String texte) {
        envoyer(c.soignant, new Payload(c.soignant.getId(), c.cible.getId(), c.soin.acte(), 0, false, new Impact.Point(0, 0, 0, 0), false, 1, 0, 0));
        Soins.dire(c.soignant, texte);
        if (c.cible != c.soignant) Soins.dire(c.cible, texte);
    }

    // --- Mini-jeu ---------------------------------------------------------------------------------

    /** Ce que raconte l'écran du soignant. */
    public static final int MOUVEMENT = 0, ETAPE = 1, ERREUR = 2, REUSSI = 3, ECHEC = 4, ABANDON = 5;

    static void jouer(ServerPlayer soignant, Jeu j) {
        Cours c = EN_COURS.get(soignant.getUUID());
        if (c == null) fr.pandoramc.defibrillateur.Defibrillateur.jouer(soignant, j);
        if (c == null || !c.jeu || j.etat < MOUVEMENT || j.etat > ABANDON) return;
        Soins.Qte r = Soins.get().qte();
        boolean fini = j.etat == REUSSI && c.passe >= JEU_MIN;
        if (j.etat == ERREUR && c.passe - c.derniereErreur < 5) return;
        PacketDistributor.sendToPlayersTrackingEntity(soignant, new Suivi(soignant.getId(), j));
        switch (j.etat) {
            case ETAPE -> son(c, bruit(c.soin.acte()), 0.5F, 0.9F + 0.2F * soignant.getRandom().nextFloat());
            case ERREUR -> {
                c.derniereErreur = c.passe;
                c.erreurs++;
                souffrir(c, r.douleur());
                if (r.erreurs() > 0 && c.erreurs >= r.erreurs()) echec(c);
            }
            case ECHEC -> echec(c);
            case ABANDON -> {
                EN_COURS.remove(soignant.getUUID());
                arreter(c, "Soin arrêté.");
            }
            default -> {
                if (!fini) return;
                EN_COURS.remove(soignant.getUUID());
                c.cible.serverLevel().sendParticles(ParticleTypes.HAPPY_VILLAGER, c.cible.getX(), c.cible.getY(0.6), c.cible.getZ(), 8, 0.35, 0.4, 0.35, 0);
                finir(c);
            }
        }
    }

    private static void echec(Cours c) {
        EN_COURS.remove(c.soignant.getUUID());
        echouer(c, "Soin raté : il faut recommencer.");
    }

    private static void echouer(Cours c, String texte) {
        if (Soins.get().qte().perdu() && c.soin.consomme() && !c.soignant.getAbilities().instabuild) c.soignant.getItemInHand(c.main).shrink(1);
        c.soignant.getCooldowns().addCooldown(c.item, 40);
        arreter(c, texte);
    }

    /** Une erreur du soignant fait mal, sans jamais tuer ni interrompre le soin. */
    private static void souffrir(Cours c, int douleur) {
        ServerPlayer cible = c.cible;
        if (douleur > 0 && !cible.getAbilities().invulnerable) cible.setHealth(Math.max(Math.min(1, cible.getHealth()), cible.getHealth() - douleur));
        son(c, SoundEvents.PLAYER_HURT, 0.45F, 1.05F + 0.1F * cible.getRandom().nextFloat());
        Vector3f p = Impact.placer(Blessures.pose(cible, cible.yBodyRot), c.point.partie()).transformPosition(Impact.local(c.point));
        cible.serverLevel().sendParticles(new DustParticleOptions(new Vector3f(0.5F, 0.03F, 0.03F), 0.6F),
                cible.getX() + p.x, cible.getY() + p.y, cible.getZ() + p.z, 7, 0.05, 0.05, 0.05, 0);
    }

    private static int ballesLogees(ServerPlayer cible) {
        return (int) Blessures.marques(cible).stream().filter(b -> b.type() == Blessure.BALLE && !b.a(Blessure.EXTRAITE)).count();
    }

    private static void finir(Cours c) {
        ServerPlayer soignant = c.soignant, cible = c.cible;
        boolean moi = soignant == cible;
        Blessure avant = Blessures.marques(cible).stream().filter(b -> b.graine() == c.graine).findFirst().orElse(null);
        int logees = ballesLogees(cible);
        Blessure b = Blessures.soigner(cible, c.soin, c.graine, moi, Soins.bonus(soignant));
        if (c.soin.pv() > 0) cible.heal(c.soin.pv());
        boolean infecte = c.soin.acte() == Soins.ANTIBIOTIQUE && Blessures.marques(cible).stream().anyMatch(m -> m.infection() > 0);
        if (infecte) Blessures.guerirInfection(cible);
        if (c.soin.acte() == Soins.SERUM) Garrots.injecter(cible, c.point.partie());
        String effet = Dependance.take(cible, c.item);
        if (c.soin.consomme() && !soignant.getAbilities().instabuild) soignant.getItemInHand(c.main).shrink(1);
        if (c.soin.secondes() > 0) soignant.getCooldowns().addCooldown(c.item, c.soin.secondes() * 20);
        son(c, SoundEvents.ARMOR_EQUIP_LEATHER.value(), 1F, 1.2F);

        // Les balles retirées vont au soignant (par terre s'il n'a plus de place).
        int balles = logees - ballesLogees(cible);
        Item usagee = ItemEdits.item(BALLE_USAGEE);
        if (balles > 0 && usagee != null && Soins.get().balle()) soignant.getInventory().placeItemBackInInventory(new ItemStack(usagee, balles));

        String texte;
        if (effet != null) texte = effet;
        else if (c.soin.acte() == Soins.SERUM) texte = "Le sérum agit : le membre reprend sa couleur." + (Garrots.serre(cible, c.point.partie()) ? " Retire vite le garrot." : "");
        else if (infecte) texte = "Les antibiotiques agissent : l'infection recule.";
        else if (avant == null) texte = "Ça va mieux.";
        else if (c.soin.acte() == Soins.RETIRER) texte = "C'est retiré : la blessure est guérie.";
        else {
            String suite = b == null ? null : Soins.suite(b);
            if (suite == null) {
                texte = "Blessure soignée." + (b == null ? "" : Soins.danger(b));
            } else {
                boolean garrot = c.soin.acte() == Soins.GARROT;
                texte = (garrot ? "Le sang ne coule plus " + MEMBRES[Math.clamp(avant.partie() - Impact.BRAS_DROIT, 0, 3)] + ". " : balles > 0 ? "La balle est retirée. " : "C'est fait. ")
                        + (garrot ? "Il faut maintenant " + suite + "." : Soins.conseille(b, suite));
            }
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
            case Soins.AVALER, Soins.ANTIBIOTIQUE -> SoundEvents.GENERIC_EAT;
            default -> SoundEvents.WOOL_PLACE;
        };
    }

    /**
     * Serveur → joueurs proches : un geste commence ({@code ticks} = sa durée) ou s'arrête (0).
     *
     * @param jeu    mini-jeu : {@code ticks} est alors le temps donné au soignant
     * @param taille gravité de la blessure
     * @param aspect pansement posé par l'objet
     * @param graine tirage du mini-jeu
     */
    public record Payload(int soignant, int cible, int acte, int ticks, boolean autreMain, Impact.Point point,
                          boolean jeu, int taille, int aspect, int graine) implements CustomPacketPayload {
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
            buf.writeBoolean(p.jeu);
            buf.writeByte(p.taille);
            buf.writeByte(p.aspect);
            buf.writeInt(p.graine);
        }, buf -> new Payload(buf.readVarInt(), buf.readVarInt(), buf.readByte(), buf.readVarInt(), buf.readBoolean(),
                new Impact.Point(buf.readByte(), buf.readByte(), buf.readFloat(), buf.readFloat()),
                buf.readBoolean(), buf.readByte(), buf.readByte(), buf.readInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Soignant → serveur : où en est son mini-jeu.
     *
     * @param etat   {@link #MOUVEMENT}…
     * @param avance de 0 à 1
     * @param x      main du soignant autour de la blessure (1 = bord du jeu, y vers le bas)
     */
    public record Jeu(int etat, float avance, float x, float y, boolean appuie) implements CustomPacketPayload {
        public static final Type<Jeu> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "medical_jeu"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Jeu> STREAM_CODEC = StreamCodec.of((buf, p) -> p.ecrire(buf), Jeu::lire);

        private void ecrire(RegistryFriendlyByteBuf buf) {
            buf.writeByte(etat);
            buf.writeByte(Math.round(avance * 100));
            buf.writeByte(Math.round(x * 50));
            buf.writeByte(Math.round(y * 50));
            buf.writeBoolean(appuie);
        }

        private static Jeu lire(RegistryFriendlyByteBuf buf) {
            return new Jeu(buf.readByte(), Math.clamp(buf.readByte() / 100F, 0F, 1F), buf.readByte() / 50F, buf.readByte() / 50F, buf.readBoolean());
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → joueurs proches : le mini-jeu d'un soignant. */
    public record Suivi(int soignant, Jeu jeu) implements CustomPacketPayload {
        public static final Type<Suivi> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "medical_suivi"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Suivi> STREAM_CODEC = StreamCodec.of((buf, p) -> {
            buf.writeVarInt(p.soignant);
            p.jeu.ecrire(buf);
        }, buf -> new Suivi(buf.readVarInt(), Jeu.lire(buf)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
