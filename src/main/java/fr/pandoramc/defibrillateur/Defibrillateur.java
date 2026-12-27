package fr.pandoramc.defibrillateur;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.blessures.Actes;
import fr.pandoramc.blessures.Impact;
import fr.pandoramc.blessures.Soins;
import fr.pandoramc.coma.Coma;
import fr.pandoramc.mob.Mobs;
import fr.pandoramc.mob.Morts;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Réanimer un joueur dans le coma avec un défibrillateur posé. On prend ses électrodes main vide, on les relie au joueur
 * couché, et un mini-jeu commence (coller, charger, choquer) : réussi, il se relève tout de suite. Le mini-jeu se joue sur
 * l'écran du soignant ; le serveur vérifie les distances, compte les erreurs et le temps, et décide du réveil.
 */
public final class Defibrillateur {
    /**
     * Les trois appareils : plus il est gros, plus il est facile et efficace.
     *
     * @param portee   distance maximale entre l'appareil et le joueur couché, en blocs
     * @param chocs    chocs à réussir
     * @param zone     taille des zones du mini-jeu
     * @param vie      part de la vie rendue au réveil
     * @param recharge secondes d'attente après un échec
     */
    public enum Appareil {
        SIMPLE("defibrillateur_simple", 3, 3, 0.85F, 0.5F, 12),
        PORTABLE("defibrillateur_portable", 4, 2, 1F, 0.65F, 8),
        HOPITAL("defibrillateur_hopital", 5, 1, 1.25F, 0.8F, 5);

        public final String id;
        public final int portee, chocs, recharge;
        public final float zone, vie;

        Appareil(String id, int portee, int chocs, float zone, float vie, int recharge) {
            this.id = id;
            this.portee = portee;
            this.chocs = chocs;
            this.zone = zone;
            this.vie = vie;
            this.recharge = recharge;
        }

        /** Longueur des câbles : le soignant peut passer de l'autre côté du joueur couché. */
        public int cable() {
            return portee + 2;
        }

        public static Appareil de(int i) {
            return values()[Math.clamp(i, 0, values().length - 1)];
        }
    }

    /** Distance entre le soignant et le joueur couché. */
    private static final double PORTEE = 3;
    /** Il doit être collé au joueur couché : distance à plat jusqu'à sa poitrine, puis celle où il s'agenouille. */
    private static final double COLLE = 1.5, GENOUX = 0.56;
    /** Ticks laissés pour s'agenouiller à sa place. */
    private static final int INSTALLER = 25;
    /** Marge avant que les électrodes échappent des mains, en blocs (le joueur est déjà retenu avant). */
    private static final double MARGE = 2.5;
    /** Distance dont chacun peut bouger pendant le mini-jeu. */
    private static final double BOUGER = 0.8;
    /** Ticks laissés en plus au mini-jeu pour le trajet des messages, et le plus rapide crédible par choc. */
    private static final int RETARD = 60, JEU_MIN = 25;
    /** Ticks entre le dernier choc et le réveil : on voit la décharge avant que les électrodes repartent. */
    private static final int REVEIL = 13;
    /** Milieu de la poitrine. */
    private static final Impact.Point POITRINE = new Impact.Point(Impact.CORPS, Impact.DEVANT, 0.5F, 0.42F);

    /** Un soignant qui tient les électrodes d'un appareil. */
    private static final class Prise {
        final ServerLevel level;
        final BlockPos pos;
        final Appareil appareil;
        final ServerPlayer soignant;
        /** Relié à ce joueur : le mini-jeu est en cours. */
        @Nullable
        ServerPlayer cible;
        Vec3 departSoignant = Vec3.ZERO, departCible = Vec3.ZERO;
        int passe, etapes, erreurs, derniereErreur;
        /** Le dernier choc est donné : ticks avant que le joueur se relève, 0 sinon. */
        int reveil;

        Prise(ServerLevel level, BlockPos pos, Appareil appareil, ServerPlayer soignant) {
            this.level = level;
            this.pos = pos;
            this.appareil = appareil;
            this.soignant = soignant;
        }

        Lien lien() {
            return new Lien(pos, soignant.getId(), cible == null ? -1 : cible.getId(), appareil.ordinal(), cible == null ? new Vector3f() : departSoignant.toVector3f());
        }
    }

    /** Par soignant. */
    private static final Map<UUID, Prise> PRISES = new HashMap<>();
    /** Appareils qui se rechargent après un échec → tick du serveur où ils sont prêts. */
    private static final Map<GlobalPos, Integer> RECHARGES = new HashMap<>();

    /** Côté client : reçoit les câbles à dessiner, et les chocs. */
    public static Consumer<Lien> receveur = p -> {};
    public static Consumer<Choc> choqueur = p -> {};

    private Defibrillateur() {}

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(Defibrillateur::payloads);
    }

    /** L'appareil posé ici, ou null. */
    @Nullable
    public static Appareil appareil(Level level, BlockPos pos) {
        ResourceLocation nom = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
        if (!nom.getNamespace().equals(PandoraMC.MODID)) return null;
        for (Appareil a : Appareil.values()) if (a.id.equals(nom.getPath())) return a;
        return null;
    }

    private static void dire(ServerPlayer p, String texte) {
        p.displayClientMessage(Component.literal(texte), true);
    }

    private static void son(ServerLevel level, Vec3 lieu, SoundEvent son, float volume, float ton) {
        level.playSound(null, lieu.x, lieu.y, lieu.z, son, SoundSource.PLAYERS, volume, ton);
    }

    // --- Prendre et ranger les électrodes ---------------------------------------------------------

    @SubscribeEvent
    public static void onBloc(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        if (event.getHand() != InteractionHand.MAIN_HAND || player.isSpectator()) return;
        Appareil a = appareil(event.getLevel(), event.getPos());
        if (a == null) return;
        if (!player.getMainHandItem().isEmpty()) {
            if (player instanceof ServerPlayer p && !(p.getMainHandItem().getItem() instanceof BlockItem)) dire(p, "Libère ta main pour prendre les électrodes");
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (player instanceof ServerPlayer p) prendre(p, event.getPos().immutable(), a);
    }

    private static void prendre(ServerPlayer p, BlockPos pos, Appareil a) {
        if (PRISES.containsKey(p.getUUID())) {
            ranger(p, "Électrodes rangées");
            return;
        }
        ServerLevel level = p.serverLevel();
        for (Prise x : PRISES.values()) {
            if (x.level == level && x.pos.equals(pos)) {
                dire(p, "Quelqu'un utilise déjà ce défibrillateur");
                return;
            }
        }
        Prise prise = new Prise(level, pos, a, p);
        PRISES.put(p.getUUID(), prise);
        annoncer(prise);
        son(level, Vec3.atCenterOf(pos), SoundEvents.ARMOR_EQUIP_LEATHER.value(), 0.9F, 1.3F);
        boolean proche = false, loin = false;
        for (ServerPlayer c : level.players()) {
            if (c == p || !Coma.actif(c)) continue;
            if (aPortee(prise, c)) proche = true;
            else if (c.distanceToSqr(Vec3.atBottomCenterOf(pos)) < 24 * 24) loin = true;
        }
        dire(p, loin && !proche ? tropLoin(a) : "Approche-toi du joueur dans le coma et fais clic droit pour le relier");
    }

    /** L'appareil est posé assez près du joueur couché. */
    private static boolean aPortee(Prise prise, ServerPlayer cible) {
        return cible.distanceToSqr(Vec3.atBottomCenterOf(prise.pos)) <= prise.appareil.portee * prise.appareil.portee;
    }

    private static String tropLoin(Appareil a) {
        return "Trop loin : pose le défibrillateur à moins de " + a.portee + " blocs du joueur dans le coma";
    }

    private static void ranger(ServerPlayer p, @Nullable String texte) {
        Prise prise = PRISES.remove(p.getUUID());
        if (prise == null) return;
        if (prise.cible != null) arreter(prise);
        PacketDistributor.sendToPlayersInDimension(prise.level, new Lien(prise.pos, -1, -1, 0, new Vector3f()));
        son(prise.level, Vec3.atCenterOf(prise.pos), SoundEvents.ARMOR_EQUIP_LEATHER.value(), 0.9F, 0.8F);
        if (texte != null) dire(p, texte);
    }

    private static void annoncer(Prise prise) {
        PacketDistributor.sendToPlayersInDimension(prise.level, prise.lien());
    }

    // --- Relier -----------------------------------------------------------------------------------

    /** Clic droit, électrodes en main : sur l'appareil on les range, sinon on relie le joueur couché devant soi. */
    private static void cliquer(ServerPlayer p, boolean ranger) {
        Prise prise = PRISES.get(p.getUUID());
        if (prise == null || prise.cible != null) return;
        if (ranger) {
            ranger(p, "Électrodes rangées");
            return;
        }
        ServerPlayer cible = devant(p);
        if (cible == null) {
            dire(p, "Vise de près un joueur dans le coma");
            return;
        }
        if (!aPortee(prise, cible)) {
            dire(p, tropLoin(prise.appareil));
            return;
        }
        for (Prise x : PRISES.values()) {
            if (x.cible == cible) {
                dire(p, "On le réanime déjà");
                return;
            }
        }
        int attente = RECHARGES.getOrDefault(GlobalPos.of(prise.level.dimension(), prise.pos), 0) - p.server.getTickCount();
        if (attente > 0) {
            dire(p, "Le défibrillateur se recharge : encore " + (attente + 19) / 20 + " s");
            return;
        }
        Vec3 poitrine = poitrine(cible);
        if (p.position().subtract(poitrine).horizontalDistance() > COLLE) {
            dire(p, "Colle-toi au joueur dans le coma pour poser les électrodes");
            return;
        }
        Vec3 place = place(p, cible, poitrine);
        if (place == null) {
            dire(p, "Pas assez de place pour s'agenouiller à côté de lui");
            return;
        }
        prise.cible = cible;
        prise.departSoignant = place;
        prise.departCible = cible.position();
        prise.passe = prise.etapes = prise.erreurs = 0;
        prise.derniereErreur = -100;
        annoncer(prise);
        geste(prise, Soins.get().qte().temps() * 20);
        son(prise.level, cible.position(), SoundEvents.NOTE_BLOCK_BIT.value(), 0.7F, 1.6F);
        dire(cible, "On te réanime");
    }

    /** Milieu de la poitrine du joueur couché. */
    private static Vec3 poitrine(ServerPlayer c) {
        Quaternionf pose = Coma.pose(c);
        if (pose == null) return c.position();
        Morts.Corpse corps = Morts.solve(c.level(), c.position(), pose);
        return c.position().add(new Vec3(corps.torso.transform(new Vector3f(0, 0.36F, 0)).add(corps.pelvis)));
    }

    /** Où s'agenouiller contre lui : du côté du soignant si possible, sinon de l'autre ; null s'il n'y a de place nulle part. */
    @Nullable
    private static Vec3 place(ServerPlayer p, ServerPlayer c, Vec3 poitrine) {
        Vec3 axe = poitrine.subtract(c.position()).multiply(1, 0, 1);
        Quaternionf pose = Coma.pose(c);
        if (pose != null) axe = new Vec3(Morts.solve(c.level(), c.position(), pose).torso.transform(new Vector3f(0, 1, 0))).multiply(1, 0, 1);
        axe = axe.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : axe.normalize();
        Vec3 cote = new Vec3(-axe.z, 0, axe.x);
        if (p.position().subtract(poitrine).dot(cote) < 0) cote = cote.reverse();
        for (Vec3 sens : new Vec3[] {cote, cote.reverse()}) {
            for (double glisse : new double[] {0, 0.2, -0.2}) {
                for (double haut : new double[] {0, 0.5, -0.5, 1, -1}) {
                    Vec3 v = new Vec3(poitrine.x, c.getY() + haut, poitrine.z).add(sens.scale(GENOUX)).add(axe.scale(glisse));
                    AABB boite = p.getDimensions(Pose.STANDING).makeBoundingBox(v).deflate(0.02);
                    if (p.level().noCollision(p, boite) && !p.level().noCollision(p, boite.move(0, -0.12, 0))) return v;
                }
            }
        }
        return null;
    }

    /** Le joueur dans le coma, à portée, le plus proche du viseur. */
    @Nullable
    private static ServerPlayer devant(ServerPlayer p) {
        ServerPlayer proche = null;
        double mieux = Math.cos(Math.toRadians(50));
        for (ServerPlayer c : p.serverLevel().players()) {
            if (c == p || !Coma.actif(c) || c.distanceToSqr(p) > PORTEE * PORTEE || !p.hasLineOfSight(c)) continue;
            double d = c.position().add(0, 0.2, 0).subtract(p.getEyePosition()).normalize().dot(p.getLookAngle());
            if (d > mieux) {
                mieux = d;
                proche = c;
            }
        }
        return proche;
    }

    /** Montre le geste aux joueurs proches et lance le mini-jeu ({@code ticks} = 0 : c'est fini). */
    private static void geste(Prise prise, int ticks) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(prise.soignant, message(prise, ticks));
    }

    private static Actes.Payload message(Prise prise, int ticks) {
        return new Actes.Payload(prise.soignant.getId(), prise.cible.getId(), Soins.DEFIBRILLER, ticks, false, POITRINE, true, prise.appareil.chocs,
                prise.appareil.ordinal(), prise.soignant.getRandom().nextInt());
    }

    /** Celui qui arrive pendant une réanimation la voit aussi. */
    @SubscribeEvent
    public static void onSuivi(PlayerEvent.StartTracking event) {
        if (PRISES.isEmpty() || !(event.getEntity() instanceof ServerPlayer p)) return;
        Prise prise = PRISES.get(event.getTarget().getUUID());
        int reste = prise == null || prise.cible == null ? 0 : Soins.get().qte().temps() * 20 - prise.passe;
        if (reste > 0) PacketDistributor.sendToPlayer(p, message(prise, reste));
    }

    // --- Mini-jeu ---------------------------------------------------------------------------------

    /** Ce que raconte l'écran du soignant (voir {@link Actes}). */
    public static void jouer(ServerPlayer soignant, Actes.Jeu j) {
        Prise prise = PRISES.get(soignant.getUUID());
        if (prise == null || prise.cible == null || prise.reveil > 0) return;
        if (j.etat() == Actes.ERREUR && prise.passe - prise.derniereErreur < 5) return;
        PacketDistributor.sendToPlayersTrackingEntity(soignant, new Actes.Suivi(soignant.getId(), j));
        int fin = 2 + 2 * prise.appareil.chocs;
        switch (j.etat()) {
            case Actes.ETAPE -> {
                // Les deux électrodes, puis une charge et un choc à chaque fois ; le dernier choc arrive avec REUSSI.
                if (++prise.etapes >= fin) return;
                if (prise.etapes <= 2) son(prise.level, prise.cible.position(), SoundEvents.WOOL_PLACE, 0.8F, 1.3F);
                else if (prise.etapes % 2 == 1) son(prise.level, Vec3.atCenterOf(prise.pos), SoundEvents.NOTE_BLOCK_BIT.value(), 0.8F, 2F);
                else choquer(prise);
            }
            case Actes.ERREUR -> {
                prise.derniereErreur = prise.passe;
                prise.erreurs++;
                son(prise.level, prise.cible.position(), SoundEvents.NOTE_BLOCK_BIT.value(), 0.7F, 0.6F);
                int max = Soins.get().qte().erreurs();
                if (max > 0 && prise.erreurs >= max) echouer(prise);
            }
            case Actes.ECHEC -> echouer(prise);
            case Actes.ABANDON -> lacher(prise, "Réanimation arrêtée");
            case Actes.REUSSI -> {
                if (prise.etapes < fin - 1 || prise.passe < JEU_MIN * prise.appareil.chocs) return;
                choquer(prise);
                prise.reveil = REVEIL;
            }
            default -> {}
        }
    }

    private static void choquer(Prise prise) {
        ServerPlayer c = prise.cible;
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(c, new Choc(c.getId()));
        son(prise.level, c.position(), Mobs.DEFIBRILLATEUR_DECHARGE.get(), 1F, 0.97F + 0.06F * c.getRandom().nextFloat());
    }

    /** Son cœur est reparti : il se relève, et les électrodes retournent à l'appareil. */
    private static void reveiller(Prise prise) {
        ServerPlayer cible = prise.cible;
        ranger(prise.soignant, "Son cœur repart !");
        if (cible == null || cible.hasDisconnected() || !Coma.actif(cible)) return;
        Coma.reanimer(cible, prise.appareil.vie);
        dire(cible, "Ton cœur repart : tu te relèves");
    }

    private static void echouer(Prise prise) {
        RECHARGES.put(GlobalPos.of(prise.level.dimension(), prise.pos), prise.soignant.server.getTickCount() + prise.appareil.recharge * 20);
        lacher(prise, "Son cœur ne repart pas : réessaie dans " + prise.appareil.recharge + " s");
    }

    /** Le mini-jeu s'arrête, le soignant garde les électrodes en main. */
    private static void lacher(Prise prise, String texte) {
        arreter(prise);
        annoncer(prise);
        dire(prise.soignant, texte);
    }

    private static void arreter(Prise prise) {
        geste(prise, 0);
        prise.cible = null;
        prise.reveil = 0;
    }

    // --- Vérifications ----------------------------------------------------------------------------

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        if (PRISES.isEmpty()) return;
        for (Prise prise : new ArrayList<>(PRISES.values())) {
            ServerPlayer p = prise.soignant, c = prise.cible;
            if (prise.reveil > 0) {
                if (--prise.reveil == 0) reveiller(prise);
            } else if (p.isRemoved() || p.hasDisconnected() || !p.isAlive() || p.level() != prise.level || p.isSpectator() || Coma.actif(p)) {
                ranger(p, null);
            } else if (prise.level.isLoaded(prise.pos) && appareil(prise.level, prise.pos) != prise.appareil) {
                ranger(p, "Le défibrillateur n'est plus là");
            } else if (!p.getMainHandItem().isEmpty()) {
                ranger(p, "Il faut avoir la main libre pour tenir les électrodes");
            } else if (p.position().distanceTo(Vec3.atBottomCenterOf(prise.pos)) > prise.appareil.cable() + MARGE) {
                ranger(p, "Trop loin : les électrodes t'ont échappé");
            } else if (c != null) {
                prise.passe++;
                if (c.isRemoved() || c.hasDisconnected() || !Coma.actif(c)) lacher(prise, "Il n'est plus dans le coma");
                else if (prise.passe > INSTALLER && p.position().distanceToSqr(prise.departSoignant) > BOUGER * BOUGER || c.position().distanceToSqr(prise.departCible) > BOUGER * BOUGER)
                    lacher(prise, "Réanimation interrompue");
                else if (prise.passe > Soins.get().qte().temps() * 20 + RETARD) echouer(prise);
            }
        }
    }

    /** Un coup reçu interrompt la réanimation. */
    @SubscribeEvent
    public static void onDamage(LivingDamageEvent.Post event) {
        if (PRISES.isEmpty() || !(event.getEntity() instanceof ServerPlayer p) || event.getNewDamage() <= 0) return;
        Prise prise = PRISES.get(p.getUUID());
        if (prise != null && prise.cible != null && prise.reveil == 0) lacher(prise, "Réanimation interrompue");
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        Prise sienne = PRISES.get(p.getUUID());
        if (sienne != null && sienne.reveil > 0) reveiller(sienne);
        else ranger(p, null);
        for (Prise prise : List.copyOf(PRISES.values())) if (prise.cible == p) lacher(prise, "Il s'est déconnecté");
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        PRISES.clear();
        RECHARGES.clear();
    }

    // --- Réseau -----------------------------------------------------------------------------------

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        montrer(event.getEntity());
    }

    @SubscribeEvent
    public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        montrer(event.getEntity());
    }

    /** Les câbles déjà tendus dans le monde où il arrive. */
    private static void montrer(Player player) {
        if (!(player instanceof ServerPlayer p)) return;
        for (Prise prise : PRISES.values()) if (prise.level == p.level()) PacketDistributor.sendToPlayer(p, prise.lien());
    }

    private static void payloads(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToClient(Lien.TYPE, Lien.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> receveur.accept(p)));
        registrar.playToClient(Choc.TYPE, Choc.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> choqueur.accept(p)));
        registrar.playToServer(Clic.TYPE, Clic.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer s) cliquer(s, p.ranger);
        }));
    }

    /**
     * Serveur → clients : qui tient les électrodes de cet appareil, et à qui elles sont reliées (-1 : personne).
     *
     * @param place où le soignant s'agenouille
     */
    public record Lien(BlockPos pos, int soignant, int cible, int appareil, Vector3f place) implements CustomPacketPayload {
        public static final Type<Lien> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "defib_lien"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Lien> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Lien::pos,
                ByteBufCodecs.VAR_INT, Lien::soignant, ByteBufCodecs.VAR_INT, Lien::cible, ByteBufCodecs.VAR_INT, Lien::appareil,
                ByteBufCodecs.VECTOR3F, Lien::place, Lien::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → clients : ce joueur reçoit un choc. */
    public record Choc(int cible) implements CustomPacketPayload {
        public static final Type<Choc> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "defib_choc"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Choc> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Choc::cible, Choc::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Soignant → serveur : clic droit, électrodes en main ({@code ranger} : il vise l'appareil). */
    public record Clic(boolean ranger) implements CustomPacketPayload {
        public static final Type<Clic> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "defib_clic"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Clic> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.BOOL, Clic::ranger, Clic::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
