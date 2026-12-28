package fr.pandoramc.blessures;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.armes.Tacz;
import fr.pandoramc.armes.TaczGuns;
import fr.pandoramc.mob.Marques;
import fr.pandoramc.outfit.Degat;
import io.netty.buffer.ByteBuf;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Marques des coups sur le skin des joueurs : bleu pour un choc, plaie pour une lame ou des griffes, morsure, trou pour
 * une balle, à l'endroit touché. Le serveur décide de tout (type, gravité, endroit), garde les marques avec le joueur et
 * les envoie à ceux qui le voient. Elles guérissent avec le temps de jeu, plus vite une fois soignées, et partent à la mort.
 */
public final class Blessures {
    /** Au-delà, la plus ancienne marque disparaît. */
    private static final int MAX = 24;
    private static final int PERIODE = 100;
    /** Durée totale d'une marque, en ticks de jeu : par type, plus un supplément par niveau de gravité. */
    private static final int[] DUREE = {8 * 1200, 12 * 1200, 25 * 1200, 15 * 1200, 30 * 1200};
    private static final int[] DUREE_PAR_TAILLE = {2 * 1200, 5 * 1200, 5 * 1200, 5 * 1200, 5 * 1200};

    /** Balles des armes à feu (TaCZ). */
    public static final TagKey<DamageType> BALLES =
            TagKey.create(Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath("tacz", "bullets"));

    /** Avec des antibiotiques, une infection avancée disparaît en une minute. */
    private static final int GUERISON_INFECTION = 1200;

    /**
     * Une marque, son âge en ticks de jeu, et si un soin a arrêté son saignement.
     *
     * @param sale    ticks passés sans désinfectant, ou -1 quand le sort de la plaie est joué
     * @param infecte ticks d'infection (0 = aucune), négatifs quand les antibiotiques agissent
     */
    private record Suivi(Blessure b, int age, boolean arrete, int sale, int infecte) {
        static final Codec<Suivi> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.fieldOf("type").forGetter(s -> s.b.type()),
                Codec.INT.fieldOf("taille").forGetter(s -> s.b.taille()),
                Codec.INT.fieldOf("partie").forGetter(s -> s.b.partie()),
                Codec.INT.fieldOf("face").forGetter(s -> s.b.face()),
                Codec.FLOAT.fieldOf("u").forGetter(s -> s.b.u()),
                Codec.FLOAT.fieldOf("v").forGetter(s -> s.b.v()),
                Codec.INT.fieldOf("graine").forGetter(s -> s.b.graine()),
                Codec.INT.fieldOf("age").forGetter(Suivi::age),
                Codec.BOOL.optionalFieldOf("arrete", false).forGetter(Suivi::arrete),
                Codec.INT.optionalFieldOf("soins", 0).forGetter(s -> s.b.soins()),
                Codec.INT.optionalFieldOf("sale", 0).forGetter(Suivi::sale),
                Codec.INT.optionalFieldOf("infecte", 0).forGetter(Suivi::infecte)
        ).apply(i, (type, taille, partie, face, u, v, graine, age, arrete, soins, sale, infecte) ->
                new Suivi(new Blessure(Mth.clamp(type, 0, Blessure.TYPES - 1), Mth.clamp(taille, 1, 4), partie, face, u, v, graine, 0, false, soins & 63), age, arrete, sale, infecte).vieilli(0)));

        int duree() {
            return (DUREE[b.type()] + DUREE_PAR_TAILLE[b.type()] * b.taille()) / 100 * Soins.get().guerison();
        }

        Suivi vieilli(int ticks) {
            int a = age + ticks;
            int stade = (int) Math.min(Blessure.STADES - 1, (long) a * Blessure.STADES / duree());
            Soins.Settings r = Soins.get();
            // Un bleu ou une égratignure ne saigne pas ; une plaie qui cicatrise non plus.
            boolean saigne = r.saignement() && !arrete && !b.a(Blessure.RECOUSUE) && b.pansement() == 0 && stade < 2 && a < r.duree() * 1200
                    && b.type() != Blessure.BLEU && (b.type() != Blessure.COUPURE || b.taille() > 1)
                    && (b.type() != Blessure.FRACTURE || b.ouverte());
            return new Suivi(new Blessure(b.type(), b.taille(), b.partie(), b.face(), b.u(), b.v(), b.graine(), stade, saigne,
                    Blessure.infecter(b.soins(), niveau())), a, arrete, sale, infecte);
        }

        /** Gravité de l'infection, de 0 à 3 (voir {@link Blessure#infection()}). */
        private int niveau() {
            if (infecte == 0 || !Soins.get().infection().actif()) return 0;
            int malade = Soins.get().infection().maladie() * 1200;
            return infecte >= malade ? 3 : Math.abs(infecte) >= malade / 2 ? 2 : 1;
        }

        private Suivi avec(int sale, int infecte) {
            return new Suivi(b, age, arrete, sale, infecte).vieilli(0);
        }

        /** L'infection avance, ou recule avec les antibiotiques ; une plaie restée sale trop longtemps tente sa chance. */
        Suivi infecter(RandomSource hasard) {
            Soins.Infection r = Soins.get().infection();
            if (!r.actif()) return infecte == 0 ? this : avec(sale, 0);
            int malade = r.maladie() * 1200;
            if (infecte > 0) return avec(sale, Math.min(malade, infecte + PERIODE));
            if (infecte < 0) {
                int reste = Math.min(0, Math.max(infecte, -malade) + Math.max(1, malade * PERIODE / GUERISON_INFECTION));
                return reste < 0 ? avec(sale, reste) : avec(-1, 0).avec(b.soins() | Blessure.DESINFECTEE);
            }
            if (sale < 0 || r.risque(b) == 0) return this;
            return sale + PERIODE < r.attente() * 1200 ? new Suivi(b, age, arrete, sale + PERIODE, 0) : tirer(hasard);
        }

        /** La plaie s'infecte, ou s'en sort pour de bon. Infectée, elle ne cicatrise plus. */
        Suivi tirer(RandomSource hasard) {
            return hasard.nextInt(100) < Soins.get().infection().risque(b) ? infectee(1) : avec(-1, 0);
        }

        Suivi infectee(int ticks) {
            return new Suivi(b, Math.min(age, duree() / 3), arrete, -1, ticks).vieilli(0);
        }

        /** Une blessure entièrement soignée guérit plus vite. */
        int vitesse() {
            int minutes = Soins.get().soignee();
            return minutes == 0 || Soins.etape(b) >= 0 ? 1 : Math.max(1, duree() / (minutes * 1200));
        }

        Suivi avec(int soins) {
            return new Suivi(new Blessure(b.type(), b.taille(), b.partie(), b.face(), b.u(), b.v(), b.graine(), b.stade(), b.saigne(),
                    soins), age, arrete, sale, infecte).vieilli(0);
        }

        Suivi arreter() {
            return new Suivi(b, age, true, sale, infecte).vieilli(0);
        }
    }

    private static final DeferredRegister<ParticleType<?>> PARTICULES = DeferredRegister.create(Registries.PARTICLE_TYPE, PandoraMC.MODID);
    /** Goutte de sang des blessures graves. */
    public static final Supplier<SimpleParticleType> SANG = PARTICULES.register("sang", () -> new SimpleParticleType(false));

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, PandoraMC.MODID);

    /** Marques du joueur, de la plus ancienne à la plus récente (pas gardées après la mort). */
    private static final Supplier<AttachmentType<List<Suivi>>> DATA = ATTACHMENTS.register("blessures",
            () -> AttachmentType.<List<Suivi>>builder(() -> List.of()).serialize(Suivi.CODEC.listOf()).build());

    /** Côté client : marques des joueurs, reçues du serveur. */
    public static final Map<UUID, List<Blessure>> CLIENT = new ConcurrentHashMap<>();

    /** Dernière balle reçue : TaCZ compte ses dégâts en deux fois, pour un seul trou. */
    private record Balle(int id, float degats) {}

    private static final Map<Player, Balle> DERNIERE = new WeakHashMap<>();

    /**
     * Où était un joueur ces derniers instants, et vers où son corps était vraiment tourné. Le serveur ne tourne pas le
     * corps d'un joueur qui marche comme le font les écrans : on refait ici leur calcul avec ses vrais déplacements.
     */
    private static final class Trace {
        static final int TICKS = 24;
        final Vec3[] lieux = new Vec3[TICKS];
        final float[] corps = new float[TICKS];
        int n = 0;

        void ajouter(Player p) {
            Vec3 ici = p.position();
            if (n == 0) {
                lieux[0] = ici;
                corps[0] = p.yBodyRot;
                n = 1;
                return;
            }
            float angle = corps[(n - 1) % TICKS];
            Vec3 pas = ici.subtract(lieux[(n - 1) % TICKS]);
            float but = angle, regard = p.getYRot();
            if (pas.x * pas.x + pas.z * pas.z > 0.0025) {
                float vers = (float) (Mth.atan2(pas.z, pas.x) * Mth.RAD_TO_DEG) - 90F, ecart = Mth.abs(Mth.wrapDegrees(regard) - vers);
                but = ecart > 95F && ecart < 265F ? vers - 180F : vers;   // à reculons
            }
            if (p.attackAnim > 0) but = regard;
            angle += Mth.wrapDegrees(but - angle) * 0.3F;
            float reste = Mth.wrapDegrees(regard - angle);
            if (Math.abs(reste) > 50F) angle += reste - Math.signum(reste) * 50F;
            lieux[n % TICKS] = ici;
            corps[n % TICKS] = p.isPassenger() ? p.yBodyRot : angle;
            n++;
        }

        private int index(int retard) {
            return (n - 1 - Mth.clamp(retard, 0, Math.min(n, TICKS) - 1)) % TICKS;
        }
    }

    private static final Map<Player, Trace> TRACES = new WeakHashMap<>();

    /** Endroit touché, vu par celui qui frappe ; il arrive juste avant son coup. */
    private record Vise(int cible, Impact.Point point, int tick) {}

    private static final Map<Player, Vise> VISES = new WeakHashMap<>();

    private static Trace trace(Player player) {
        Trace t = TRACES.computeIfAbsent(player, p -> new Trace());
        if (t.n == 0) t.ajouter(player);
        return t;
    }

    /** Retard, en ticks, avec lequel un attaquant voit les autres joueurs : le réseau, et l'écran qui lisse leurs pas. */
    private static int retard(@Nullable Entity attaquant) {
        return attaquant instanceof ServerPlayer p ? 2 + Math.min(p.connection.latency(), 800) / 50 : 0;
    }

    private Blessures() {}

    public static void register(IEventBus modEventBus) {
        Garrots.init();
        ATTACHMENTS.register(modEventBus);
        PARTICULES.register(modEventBus);
        modEventBus.addListener(Blessures::registerPayloads);
        modEventBus.addListener(Garrots::registerPayloads);
    }

    // --- Réseau -----------------------------------------------------------------------------------

    public record Payload(UUID joueur, List<Blessure> marques) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "blessures"));
        private static final StreamCodec<ByteBuf, Blessure> MARQUE = StreamCodec.of((buf, b) -> {
            buf.writeByte(b.type() | b.taille() << 3 | b.stade() << 6);
            buf.writeByte(b.partie() | b.face() << 4 | (b.saigne() ? 128 : 0));
            buf.writeByte(Math.round(b.u() * 255));
            buf.writeByte(Math.round(b.v() * 255));
            buf.writeInt(b.graine());
            buf.writeByte(b.soins());
        }, buf -> {
            int a = buf.readUnsignedByte(), c = buf.readUnsignedByte();
            float u = buf.readUnsignedByte() / 255F, v = buf.readUnsignedByte() / 255F;
            return new Blessure(a & 7, a >> 3 & 7, c & 15, c >> 4 & 7, u, v, buf.readInt(), a >> 6, c > 127, buf.readUnsignedByte());
        });
        public static final StreamCodec<ByteBuf, Payload> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Payload::joueur,
                MARQUE.apply(ByteBufCodecs.list(MAX)), Payload::marques,
                Payload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Payload.TYPE, Payload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (p.marques().isEmpty()) CLIENT.remove(p.joueur());
            else CLIENT.put(p.joueur(), p.marques());
        })).playToServer(VisePayload.TYPE, VisePayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() ->
                VISES.put(ctx.player(), new Vise(p.cible(), p.point(), ctx.player().tickCount))));
    }

    /** Client → serveur : l'endroit exact que le joueur frappe, calculé sur ce qu'il voit. En dépendent la marque et le vêtement qui protège, pas les dégâts de départ. */
    public record VisePayload(int cible, Impact.Point point) implements CustomPacketPayload {
        public static final Type<VisePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "blessures_vise"));
        public static final StreamCodec<ByteBuf, VisePayload> STREAM_CODEC = StreamCodec.of((buf, p) -> {
            buf.writeInt(p.cible);
            buf.writeByte(p.point.partie());
            buf.writeByte(p.point.face());
            buf.writeByte(Math.round(p.point.u() * 255));
            buf.writeByte(Math.round(p.point.v() * 255));
        }, buf -> new VisePayload(buf.readInt(), new Impact.Point(Math.min(buf.readUnsignedByte(), Impact.JAMBE_GAUCHE),
                Math.min(buf.readUnsignedByte(), Impact.BAS), buf.readUnsignedByte() / 255F, buf.readUnsignedByte() / 255F)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static Payload payload(Player player) {
        return new Payload(player.getUUID(), marques(player));
    }

    /** Les marques visibles du joueur, des deux côtés (client et serveur) ; aucune si elles sont coupées dans le menu. */
    public static List<Blessure> marques(Player player) {
        if (player.level().isClientSide) return CLIENT.getOrDefault(player.getUUID(), List.of());
        return Soins.get().marques() ? player.getData(DATA).stream().map(Suivi::b).toList() : List.of();
    }

    /** Après un changement de réglages : durées et saignement recalculés pour tout le monde. */
    static void actualiser(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            changer(player, player.getData(DATA).stream().map(s -> s.vieilli(0)).toList());
        }
    }

    private static void changer(ServerPlayer player, List<Suivi> marques) {
        player.setData(DATA, List.copyOf(marques));
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, payload(player));
        boiter(player);
    }

    private static final ResourceLocation BOITE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "fracture");

    /** Une jambe cassée ralentit ; avec une attelle, il n'en reste qu'un tiers. Une infection qui rend malade ralentit aussi. */
    private static void boiter(ServerPlayer player) {
        AttributeInstance vitesse = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (vitesse == null) return;
        double frein = 0;
        for (Blessure b : marques(player)) {
            if (b.type() == Blessure.FRACTURE && b.partie() >= Impact.JAMBE_DROITE) {
                frein = Math.max(frein, Soins.get().etats().boite() / 100D / (b.pansement() == Blessure.ATTELLE ? 3 : 1));
            }
        }
        if (malade(player)) frein = 1 - (1 - frein) * (1 - Soins.get().infection().ralentit() / 100D);
        if (frein == 0) vitesse.removeModifier(BOITE);
        else vitesse.addOrUpdateTransientModifier(new AttributeModifier(BOITE, -frein, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer target && event.getEntity() instanceof ServerPlayer viewer) {
            PacketDistributor.sendToPlayer(viewer, payload(target));
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        PacketDistributor.sendToPlayer(player, payload(player));
        boiter(player);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, payload(player));
            boiter(player);
        }
    }

    // --- Guérison ---------------------------------------------------------------------------------

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        trace(player).ajouter(player);
        if (player.tickCount % PERIODE != 0) return;
        List<Suivi> avant = player.getData(DATA);
        if (avant.isEmpty() || fr.pandoramc.coma.Coma.actif(player)) return;
        List<Suivi> apres = new ArrayList<>();
        boolean visible = false;
        for (Suivi s : avant) {
            Suivi v = s.infecter(player.getRandom());
            if (v.infecte() == 0) v = v.vieilli(PERIODE * v.vitesse());
            // Guérie avant la fin de l'attente : son sort se joue maintenant.
            if (v.age() >= v.duree() && v.sale() >= 0 && Soins.get().infection().actif()) v = v.tirer(player.getRandom());
            boolean finie = v.age() >= v.duree();
            if (finie && v.b().aCouper() && Soins.get().etats().ciseaux()) {
                // Guérie, mais le pansement tient jusqu'à ce qu'on le coupe.
                v = new Suivi(v.b(), v.duree() - 1, v.arrete(), v.sale(), v.infecte()).vieilli(0);
                finie = false;
            }
            if (!finie) apres.add(v);
            visible |= finie || v.b().stade() != s.b().stade() || v.b().soins() != s.b().soins() || v.b().saigne() != s.b().saigne();
        }
        saigner(player, apres);
        souffrir(player, apres);
        if (visible) changer(player, apres);
        else player.setData(DATA, List.copyOf(apres));
    }

    /** Ce joueur est-il malade d'une plaie infectée ? Des deux côtés (client et serveur). */
    public static boolean malade(Player player) {
        return marques(player).stream().anyMatch(b -> b.infection() == 3);
    }

    /** Un malade perd peu à peu sa vie, jusqu'aux antibiotiques. */
    private static void souffrir(ServerPlayer player, List<Suivi> marques) {
        Soins.Infection r = Soins.get().infection();
        int t = player.tickCount, pv = (int) ((long) r.perte() * t / 1200 - (long) r.perte() * (t - PERIODE) / 1200);
        if (pv <= 0 || !Soins.get().marques() || player.isCreative() || player.isSpectator() || !player.isAlive()) return;
        if (marques.stream().noneMatch(s -> s.b().infection() == 3)) return;
        if (player.getHealth() > pv) player.setHealth(Math.max(r.mortel() ? 0.5F : 1, player.getHealth() - pv));
        else if (r.mortel()) player.hurt(player.damageSources().genericKill(), Float.MAX_VALUE);
        else if (player.getHealth() > 1) player.setHealth(1);
    }

    /** Malade, le corps ne récupère plus tout seul (sinon un joueur bien nourri ne sentirait rien) ; les soins marchent toujours. */
    @SubscribeEvent
    public static void onHeal(LivingHealEvent event) {
        if (event.getAmount() <= 1 && event.getEntity() instanceof ServerPlayer player && Soins.get().infection().perte() > 0 && malade(player)) {
            event.setCanceled(true);
        }
    }

    /** Antibiotiques : toutes les infections reculent, et la maladie s'arrête aussitôt. */
    static void guerirInfection(ServerPlayer player) {
        changer(player, player.getData(DATA).stream().map(s -> s.infecte() > 0
                ? s.avec(s.sale(), -Math.min(s.infecte(), Soins.get().infection().maladie() * 1200)) : s).toList());
    }

    /**
     * Un monstre malade infecte la dernière plaie qu'il vient de faire (un bleu ne s'infecte pas).
     *
     * @param force 1 = l'infection commence, 2 = elle est avancée, 3 = le joueur est tout de suite malade
     */
    public static void contaminer(ServerPlayer player, int force) {
        if (!Soins.get().infection().actif()) return;
        List<Suivi> marques = new ArrayList<>(player.getData(DATA));
        for (int i = marques.size() - 1; i >= 0; i--) {
            Suivi s = marques.get(i);
            if (!s.b().plaie()) continue;
            int malade = Soins.get().infection().maladie() * 1200, ticks = force <= 1 ? 1 : force == 2 ? malade / 2 : malade;
            if (s.infecte() >= ticks) return;
            marques.set(i, s.infectee(Math.max(1, ticks)));
            changer(player, marques);
            return;
        }
    }

    /** Il se relève du coma : ses blessures et ses garrots sont partis, comme après une mort. */
    public static void repartir(ServerPlayer player) {
        changer(player, List.of());
        Garrots.effacer(player);
    }

    /** Perte de vie d'un joueur qui saigne, si elle est réglée ; elle ne tue pas. */
    private static void saigner(ServerPlayer player, List<Suivi> marques) {
        int perte = Soins.get().perte(), t = player.tickCount;
        if (perte == 0 || !Soins.get().marques() || player.isCreative() || player.isSpectator() || !player.isAlive()) return;
        if (marques.stream().noneMatch(s -> s.b().saigne())) return;
        int pv = (int) ((long) perte * t / 1200 - (long) perte * (t - PERIODE) / 1200);
        if (pv > 0 && player.getHealth() > 1) player.setHealth(Math.max(1, player.getHealth() - pv));
    }

    /**
     * Fin d'un geste de soin : l'étape est faite sur la blessure visée, puis sur les plus graves qui l'attendent aussi.
     *
     * @param graine blessure visée ({@link Blessure#graine})
     * @param moi    le blessé se soigne lui-même
     * @param bonus  blessures de plus
     * @return la blessure visée après le soin, ou null si elle n'a rien reçu ou est partie
     */
    @Nullable
    static Blessure soigner(ServerPlayer player, Soins.Soin soin, int graine, boolean moi, int bonus) {
        List<Suivi> marques = new ArrayList<>(player.getData(DATA));
        Blessure visee = null;
        List<Integer> faites = new ArrayList<>();
        // Un garrot ne serre qu'un seul membre, même avec des gants.
        for (int n = soin.acte() == Soins.GARROT ? 1 : Math.max(1, soin.marques()) + bonus; n > 0; n--) {
            int pire = -1;
            for (int i = 0; i < marques.size(); i++) {
                Blessure b = marques.get(i).b();
                if (faites.contains(b.graine()) || !Soins.peut(soin, b) || moi && Soins.tropGrave(soin, b)) continue;
                if (b.graine() == graine) {
                    pire = i;
                    break;
                }
                if (pire < 0 || gravite(b) > gravite(marques.get(pire).b())) pire = i;
            }
            if (pire < 0) break;
            Suivi s = marques.get(pire);
            faites.add(s.b().graine());
            if (soin.acte() == Soins.RETIRER) {
                marques.remove(pire);
                continue;
            }
            if (soin.acte() == Soins.GARROT) {
                // Le garrot serre tout le membre : plus rien n'y saigne.
                int membre = s.b().partie();
                Garrots.poser(player, membre);
                marques.replaceAll(m -> m.b().partie() == membre ? m.arreter() : m);
            } else {
                int apres = Soins.apres(soin, s.b());
                Suivi fait = s.avec(apres);
                marques.set(pire, soin.sang() ? fait.arreter() : fait);
            }
            if (s.b().graine() == graine) visee = marques.get(pire).b();
        }
        if (!faites.isEmpty()) changer(player, marques);
        return visee;
    }

    /** Garrot retiré : les plaies de ce membre qui ne sont ni recousues ni pansées saignent à nouveau. */
    static void reprendre(ServerPlayer player, int partie) {
        changer(player, player.getData(DATA).stream().map(s -> s.b().partie() == partie && s.b().pansement() == 0 && !s.b().a(Blessure.RECOUSUE)
                ? new Suivi(s.b(), s.age(), false, s.sale(), s.infecte()).vieilli(0) : s).toList());
    }

    /** Menu Médical : pose une blessure d'essai sur le devant du corps, ou les enlève toutes (type -1). */
    static void essayer(ServerPlayer player, int type) {
        if (type < 0) {
            changer(player, List.of());
            Garrots.effacer(player);
        } else if (type >= 64 && type < 68) {
            Garrots.essayer(player, type - 64);
        } else if (type == 72 || type == 73) {
            // Une plaie infectée sur le bras, depuis peu ou assez pour rendre malade.
            ajouter(player, Blessure.MORSURE, 3, new Impact.Point(Impact.BRAS_GAUCHE, Impact.DEVANT, 0.5F, 0.45F));
            List<Suivi> marques = new ArrayList<>(player.getData(DATA));
            marques.add(marques.remove(marques.size() - 1).infectee(type == 72 ? 1 : Soins.get().infection().maladie() * 1200));
            changer(player, marques);
        } else if (type == 74) {
            guerirInfection(player);
        } else if ((type & 7) < Blessure.TYPES && type >> 3 <= 4) {
            RandomSource r = player.getRandom();
            int taille = type >> 3 == 0 ? 2 + r.nextInt(3) : type >> 3;
            boolean os = (type & 7) == Blessure.FRACTURE;
            ajouter(player, type & 7, taille, new Impact.Point(os ? Impact.JAMBE_DROITE + r.nextInt(2) : r.nextInt(6), Impact.DEVANT,
                    0.2F + 0.6F * r.nextFloat(), 0.15F + 0.5F * r.nextFloat()));
        }
    }

    /** Départ hardcore : il arrive avec seulement ces blessures-là, sur des parties du corps différentes. */
    public static void depart(ServerPlayer player, int nombre, int gravite, boolean jambeCassee) {
        repartir(player);
        RandomSource r = player.getRandom();
        int[] types = {Blessure.COUPURE, Blessure.BLEU, Blessure.MORSURE};
        int partie = r.nextInt(6);
        for (int i = 0; i < nombre; i++) {
            // La première est toujours une coupure : il y a au moins une plaie à soigner.
            ajouter(player, i == 0 ? Blessure.COUPURE : types[r.nextInt(types.length)], Mth.clamp(gravite - (i == 0 ? 0 : r.nextInt(2)), 1, 4),
                    new Impact.Point((partie + i) % 6, r.nextInt(4), 0.2F + 0.6F * r.nextFloat(), 0.15F + 0.5F * r.nextFloat()));
        }
        if (jambeCassee) ajouter(player, Blessure.FRACTURE, 2, new Impact.Point(Impact.JAMBE_DROITE + r.nextInt(2), Impact.DEVANT, 0.5F, 0.55F));
    }

    static int gravite(Blessure b) {
        return (b.saigne() ? 8 : 0) + b.type() * 4 + b.taille() - b.stade() * 4;
    }

    // --- Dégâts -----------------------------------------------------------------------------------

    @SubscribeEvent
    public static void onDamage(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getNewDamage() <= 0 || !Soins.get().marques()) return;
        DamageSource source = event.getSource();
        Entity direct = source.getDirectEntity();
        float degats = event.getNewDamage();
        RandomSource hasard = player.getRandom();

        if (source.is(DamageTypeTags.IS_EXPLOSION)) {
            Vec3 centre = source.getSourcePosition();
            int eclats = Mth.clamp(Math.round(degats / 3F), 1, 5);
            for (int i = 0; i < eclats; i++) {
                int type = hasard.nextFloat() < 0.6F ? Blessure.COUPURE : Blessure.BLEU;
                atteindre(player, type, taille(type, degats / eclats * 1.5F), centre == null ? null : player.position().subtract(centre), 0.1, 0.95);
            }
        } else if (source.is(BALLES)) {
            if (direct == null) return;
            Balle avant = DERNIERE.get(player);
            boolean memeBalle = avant != null && avant.id() == direct.getId();
            float total = memeBalle ? avant.degats() + degats : degats;
            DERNIERE.put(player, new Balle(direct.getId(), total));
            int taille = taille(Blessure.BALLE, total);
            if (memeBalle) {
                grossir(player, taille);
                return;
            }
            ajouter(player, Blessure.BALLE, taille, impact(player, source));
        } else if (source.is(DamageTypeTags.IS_PROJECTILE) && direct != null) {
            boolean pointe = direct instanceof net.minecraft.world.entity.projectile.AbstractArrow;
            int type = pointe ? Blessure.BALLE : Blessure.BLEU;
            ajouter(player, type, pointe ? 1 : taille(type, degats), impact(player, source));
        } else if (source.is(DamageTypeTags.IS_FALL) && !source.is(DamageTypes.STALAGMITE)) {
            int jambe = hasard.nextInt(2);
            // Hauteur ressentie : du foin ou des bottes qui amortissent protègent aussi les os (3 blocs de chute ne blessent pas).
            int casse = Soins.get().etats().casse(degats + 3);
            if (casse > 0) {
                ajouter(player, Blessure.BLEU, taille(Blessure.BLEU, degats / 2), new Impact.Point(Impact.JAMBE_DROITE + 1 - jambe, Impact.DEVANT,
                        0.2F + 0.6F * hasard.nextFloat(), 0.3F + 0.5F * hasard.nextFloat()));
                ajouter(player, Blessure.FRACTURE, casse, new Impact.Point(Impact.JAMBE_DROITE + jambe, Impact.DEVANT, 0.5F, 0.5F + 0.12F * hasard.nextFloat()));
                player.level().playSound(null, player.blockPosition(), SoundEvents.BONE_BLOCK_BREAK, SoundSource.PLAYERS, 1F, 0.8F);
                return;
            }
            for (int i = 0; i < (degats >= 6 ? 2 : 1); i++) {
                ajouter(player, Blessure.BLEU, taille(Blessure.BLEU, degats), new Impact.Point(
                        Impact.JAMBE_DROITE + (jambe + i) % 2, hasard.nextInt(4), 0.2F + 0.6F * hasard.nextFloat(),
                        0.45F + 0.5F * hasard.nextFloat()));
            }
        } else if (source.is(DamageTypes.FLY_INTO_WALL)) {
            ajouter(player, Blessure.BLEU, taille(Blessure.BLEU, degats), new Impact.Point(
                    Impact.TETE, Impact.DEVANT, 0.2F + 0.6F * hasard.nextFloat(), 0.2F + 0.6F * hasard.nextFloat()));
        } else if (source.is(DamageTypeTags.DAMAGES_HELMET)) {
            ajouter(player, Blessure.BLEU, taille(Blessure.BLEU, degats), new Impact.Point(
                    Impact.TETE, hasard.nextInt(4), hasard.nextFloat(), 0.15F + 0.3F * hasard.nextFloat()));
        } else if (source.is(DamageTypes.CACTUS) || source.is(DamageTypes.SWEET_BERRY_BUSH) || source.is(DamageTypes.THORNS)
                || source.is(DamageTypes.STALAGMITE)) {
            ajouter(player, Blessure.COUPURE, taille(Blessure.COUPURE, degats), impact(player, source));
        } else if (Degat.coup(source)) {
            int type = marque((LivingEntity) direct);
            if (type != Marques.AUCUNE) ajouter(player, type, taille(type, degats), impact(player, source));
        }
    }

    /** Marque laissée par le coup de cet attaquant : celle de son arme, sinon celle de ses poings, de ses dents ou de ses griffes. */
    private static int marque(LivingEntity attaquant) {
        Degat arme = Degat.arme(attaquant.getMainHandItem());
        return arme != null ? arme.marque() : attaquant instanceof Player ? Blessure.BLEU : Marques.de(attaquant);
    }

    /** Gravité de 1 à 4 selon les dégâts vraiment reçus (armure déduite). */
    private static int taille(int type, float degats) {
        return Soins.get().etats().taille(type == Blessure.BALLE, degats);
    }

    /**
     * Marque un endroit au hasard du côté d'où vient le coup, entre deux hauteurs (0 = pieds, 1 = tête). Le rayon reste
     * à plat et doit vraiment toucher le corps : un coup de face ne peut pas marquer le dos.
     *
     * @param vers direction du coup, vers le joueur ; null = de n'importe où
     */
    private static void atteindre(ServerPlayer player, int type, int taille, @Nullable Vec3 vers, double bas, double haut) {
        ajouter(player, type, taille, auHasard(player, vers, bas, haut));
    }

    /** Endroit au hasard, comme {@link #atteindre}. */
    private static Impact.Point auHasard(ServerPlayer player, @Nullable Vec3 vers, double bas, double haut) {
        RandomSource r = player.getRandom();
        double angle = vers != null && vers.horizontalDistanceSqr() > 1.0E-4 ? Mth.atan2(vers.z, vers.x) : r.nextDouble() * Math.PI * 2;
        float dx = (float) Math.cos(angle), dz = (float) Math.sin(angle);
        // Tête droite : celui qui baisse les yeux vers un monstre serait sinon marqué sur le crâne, pas au visage.
        Impact.Pose pose = pose(player, trace(player).corps[trace(player).index(0)], player.getYHeadRot(), 0, false, 0, 0);
        return Impact.auHasard(pose, dx, dz, (float) (player.getBbHeight() * bas), (float) (player.getBbHeight() * haut), r::nextFloat);
    }

    /** Coup d'un joueur dont l'écran n'a rien dit : on cherche ce qu'il visait, là où il voyait sa cible à cet instant. */
    private static Impact.Point viser(ServerPlayer player, Player frappeur) {
        Trace t = trace(player);
        Vector3f direction = frappeur.getLookAngle().toVector3f();
        int retard = retard(frappeur);
        Impact.Point point = null;
        for (int i = 0; i < 9 && point == null; i++) {
            // Le retard probable d'abord, puis un tick de plus, un de moins, deux de plus…
            int r = retard + (i % 2 == 0 ? -i / 2 : i / 2 + 1), k = t.index(r);
            if (r >= 0) point = Impact.toucher(pose(player, t.corps[k]), frappeur.getEyePosition().subtract(t.lieux[k]).toVector3f(), direction);
        }
        int k = t.index(retard);
        return point != null ? point
                : Impact.chercher(pose(player, t.corps[k]), frappeur.getEyePosition().subtract(t.lieux[k]).toVector3f(), direction);
    }

    /** Endroit du dernier coup : le même pour calculer la protection des vêtements, puis pour dessiner la marque. */
    private record Lieu(DamageSource source, int tick, @Nullable Impact.Point point) {}

    private static final Map<Player, Lieu> LIEUX = new WeakHashMap<>();

    /** Endroit du corps touché par une balle, un projectile ou un coup, sur un joueur ou un bandit ; null si on ne peut pas le savoir. */
    @Nullable
    public static Impact.Point impact(LivingEntity cible, DamageSource source) {
        if (!(cible instanceof ServerPlayer player)) return impactBandit(cible, source);
        Lieu lieu = LIEUX.get(player);
        if (lieu == null || lieu.source() != source || lieu.tick() != player.tickCount) {
            LIEUX.put(player, lieu = new Lieu(source, player.tickCount, calculer(player, source)));
        }
        return lieu.point();
    }

    @Nullable
    private static Impact.Point impactBandit(LivingEntity cible, DamageSource source) {
        Entity direct = source.getDirectEntity();
        if (direct == null) return null;
        Impact.Pose pose = new Impact.Pose(cible.yBodyRot, cible.getYHeadRot(), cible.getXRot(), cible.getScale(), cible.isCrouching(),
                cible.isPassenger(), false, Tacz.loaded() && TaczGuns.isGun(cible.getMainHandItem()));
        return direct instanceof LivingEntity frappeur ? chercher(pose, cible, frappeur.getEyePosition(), frappeur.getLookAngle())
                : chercher(pose, cible, direct.position(), direct.getDeltaMovement());
    }

    @Nullable
    private static Impact.Point calculer(ServerPlayer player, DamageSource source) {
        Entity direct = source.getDirectEntity();
        Trace t = trace(player);
        if (source.is(BALLES)) {
            if (direct == null) return null;
            // TaCZ compare la balle à l'endroit où le tireur voyait le joueur (décalage du réseau).
            Vec3 depart = Tacz.loaded() ? direct.position().subtract(TaczGuns.hitboxShift(player, source.getEntity())) : direct.position();
            return chercher(pose(player, t.corps[t.index(retard(source.getEntity()))]), player, depart, direct.getDeltaMovement());
        }
        if (source.is(DamageTypeTags.IS_PROJECTILE) && direct != null) {
            return chercher(pose(player, t.corps[t.index(0)]), player, direct.position(), direct.getDeltaMovement());
        }
        if (source.is(DamageTypes.FLY_INTO_WALL) || source.is(DamageTypeTags.DAMAGES_HELMET)) return new Impact.Point(Impact.TETE, Impact.DEVANT, 0.5F, 0.3F);
        if (direct instanceof Player frappeur && Degat.coup(source)) {
            Vise vise = VISES.remove(frappeur);
            return vise != null && vise.cible() == player.getId() && Math.abs(frappeur.tickCount - vise.tick()) < 10 ? vise.point() : viser(player, frappeur);
        }
        if (direct instanceof LivingEntity attaquant && Degat.coup(source)) {
            // Le fossoyeur qui traîne sa proie la tient par les jambes.
            if (attaquant instanceof fr.pandoramc.mob.Fossoyeur f && f.traine() != fr.pandoramc.mob.Traine.RIEN) {
                RandomSource r = player.getRandom();
                return new Impact.Point(Impact.JAMBE_DROITE + r.nextInt(2), r.nextInt(4), 0.2F + 0.6F * r.nextFloat(), 0.5F + 0.35F * r.nextFloat());
            }
            // Sous une marée de rats, les coups viennent de partout.
            if (attaquant instanceof fr.pandoramc.mob.RatMutant r && r.dechire()) return auHasard(player, null, 0.05, 0.97);
            // Un mob frappe à sa hauteur : un rat aux jambes, un grand monstre plus haut ; toujours du côté où il se trouve.
            double portee = (attaquant.getEyeY() + 0.5 - player.getY()) / player.getBbHeight();
            Vec3 vers = player.position().subtract(attaquant.position());
            // Collés l'un à l'autre, leurs centres ne disent plus d'où vient le coup : c'est de là où il regarde.
            if (vers.horizontalDistanceSqr() < 0.64) vers = Vec3.directionFromRotation(0, attaquant.yBodyRot);
            return auHasard(player, vers, Mth.clamp(portee - 0.6, 0.05, 0.6), Mth.clamp(portee, 0.2, 0.97));
        }
        // Épines, cactus, stalagmite : en bas du corps.
        return auHasard(player, null, 0.05, source.is(DamageTypes.STALAGMITE) ? 0.3 : 0.6);
    }

    @Nullable
    private static Impact.Point chercher(Impact.Pose pose, LivingEntity cible, Vec3 depart, Vec3 direction) {
        if (direction.lengthSqr() < 1.0E-6) direction = cible.getBoundingBox().getCenter().subtract(depart);
        if (direction.lengthSqr() < 1.0E-6) return null;
        return Impact.chercher(pose, depart.subtract(cible.position()).toVector3f(), direction.normalize().toVector3f());
    }

    /** Position actuelle d'un joueur, le corps tourné à {@code corps} degrés. */
    public static Impact.Pose pose(Player player, float corps) {
        return pose(player, corps, player.getYHeadRot(), player.getXRot(), false, 0, 0);
    }

    /** La même, avec ce que seul un écran connaît : skin à bras fins, avancée et force de la marche. */
    public static Impact.Pose pose(Player player, float corps, float tete, float regard, boolean fin, float marche, float elan) {
        boolean droitier = player.getMainArm() == HumanoidArm.RIGHT, main = !player.getMainHandItem().isEmpty(), autre = !player.getOffhandItem().isEmpty();
        return new Impact.Pose(corps, tete, regard, player.getScale(),
                player.isCrouching(), player.isPassenger(),
                player.isVisuallySwimming() || player.isFallFlying() || player.getPose() == Pose.SLEEPING,
                Tacz.loaded() && TaczGuns.isGun(player.getMainHandItem()), droitier ? main : autre, droitier ? autre : main, fin, marche, elan);
    }

    private static void ajouter(ServerPlayer player, int type, int taille, @Nullable Impact.Point p) {
        if (p == null) return;
        List<Suivi> marques = new ArrayList<>(player.getData(DATA));
        while (marques.size() >= MAX) marques.remove(0);
        marques.add(new Suivi(new Blessure(type, taille, p.partie(), p.face(), p.u(), p.v(), player.getRandom().nextInt(), 0, false, 0),
                0, Garrots.serre(player, p.partie()), 0, 0).vieilli(0));
        changer(player, marques);
    }

    /** Seconde partie des dégâts d'une même balle : le trou déjà posé prend la gravité totale. */
    private static void grossir(ServerPlayer player, int taille) {
        List<Suivi> marques = new ArrayList<>(player.getData(DATA));
        if (marques.isEmpty()) return;
        Suivi s = marques.get(marques.size() - 1);
        Blessure b = s.b();
        if (b.type() != Blessure.BALLE || b.taille() == taille) return;
        marques.set(marques.size() - 1, new Suivi(new Blessure(b.type(), taille, b.partie(), b.face(), b.u(), b.v(),
                b.graine(), b.stade(), b.saigne(), b.soins()), s.age(), s.arrete(), s.sale(), s.infecte()).vieilli(0));
        changer(player, marques);
    }

    // --- Commande ---------------------------------------------------------------------------------

    /** /blessures effacer [joueur], pour les admins. */
    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("blessures").requires(source -> source.hasPermission(2))
                .then(Commands.literal("effacer")
                        .executes(ctx -> effacer(ctx.getSource(), ctx.getSource().getPlayerOrException()))
                        .then(Commands.argument("joueur", EntityArgument.player())
                                .executes(ctx -> effacer(ctx.getSource(), EntityArgument.getPlayer(ctx, "joueur"))))));
    }

    private static int effacer(net.minecraft.commands.CommandSourceStack source, @Nullable ServerPlayer player) {
        if (player == null) return 0;
        changer(player, List.of());
        source.sendSuccess(() -> Component.literal("Blessures effacées pour " + player.getGameProfile().getName()), true);
        return 1;
    }
}
