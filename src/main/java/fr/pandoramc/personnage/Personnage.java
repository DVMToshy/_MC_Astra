package fr.pandoramc.personnage;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.depart.Departs;
import io.netty.buffer.ByteBuf;
import fr.pandoramc.station.CharacterLook;
import fr.pandoramc.station.SkinBase;
import fr.pandoramc.station.SkinLibrary;
import fr.pandoramc.station.SkinPng;
import fr.pandoramc.profil.Joueurs;
import fr.pandoramc.staff.Staff;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Personnage RP de chaque joueur : identité (prénom, nom, âge, sexe, ville, caractère), choix d'apparence
 * et skin fabriqué avec le créateur. Le skin remplace celui du compte Minecraft, pour tout le monde.
 *
 * <p>Un joueur qui n'a pas de personnage le crée en arrivant : intro, créateur, puis questions sur son caractère (voir
 * {@link Questions}) et le choix de son départ (voir {@link Departs}). {@code /création [joueur]} (OP) efface le personnage et rejoue cette arrivée. {@code /creer personnage} (ou {@code /personnage}) ouvre le créateur ; un OP peut
 * l'ouvrir à un autre joueur avec {@code /creer personnage <joueur>}.
 */
public final class Personnage {
    public static final int MAX_NAME = 20;
    public static final int MAX_CITY = 24;
    public static final int MIN_AGE = 18;
    public static final int MAX_AGE = 80;

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, PandoraMC.MODID);

    /** Tout le personnage, gardé avec le joueur (vide = pas encore créé). */
    public static final Supplier<AttachmentType<CompoundTag>> DATA = ATTACHMENTS.register("personnage",
            () -> AttachmentType.builder(() -> new CompoundTag()).serialize(CompoundTag.CODEC).copyOnDeath().build());

    /** Joueurs en train de créer leur premier personnage : rien ne les attaque pendant ce temps. */
    private static final Set<UUID> ARRIVEES = new HashSet<>();

    private Personnage() {}

    public static void register(IEventBus modEventBus) {
        ATTACHMENTS.register(modEventBus);
        modEventBus.addListener(Personnage::registerPayloads);
    }

    private static CompoundTag orEmpty(CompoundTag tag) {
        return tag != null ? tag : new CompoundTag();
    }

    // --- Paquets -------------------------------------------------------------------------------

    /** Serveur → client : ouvre le créateur avec le personnage actuel. */
    public record OpenPayload(CompoundTag data) implements CustomPacketPayload {
        public static final Type<OpenPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "personnage_ouvrir"));
        public static final StreamCodec<FriendlyByteBuf, OpenPayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> buf.writeNbt(p.data()), buf -> new OpenPayload(orEmpty(buf.readNbt())));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : le personnage terminé et l'image de son skin. */
    public record SavePayload(CompoundTag data, byte[] png) implements CustomPacketPayload {
        public static final Type<SavePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "personnage_valider"));
        public static final StreamCodec<FriendlyByteBuf, SavePayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeNbt(p.data());
                    buf.writeByteArray(p.png());
                },
                buf -> new SavePayload(orEmpty(buf.readNbt()), buf.readByteArray(SkinLibrary.MAX_BYTES)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → clients : le skin de personnage d'un joueur (skin vide = celui de son compte). */
    public record SkinPayload(UUID player, String skin, boolean slim) implements CustomPacketPayload {
        public static final Type<SkinPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "personnage_skin"));
        public static final StreamCodec<ByteBuf, SkinPayload> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, SkinPayload::player,
                ByteBufCodecs.stringUtf8(64), SkinPayload::skin,
                ByteBufCodecs.BOOL, SkinPayload::slim,
                SkinPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un admin remet la création de son personnage à plus tard. */
    public record PlusTardPayload() implements CustomPacketPayload {
        public static final Type<PlusTardPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "personnage_plus_tard"));
        public static final StreamCodec<FriendlyByteBuf, PlusTardPayload> STREAM_CODEC = StreamCodec.unit(new PlusTardPayload());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(OpenPayload.TYPE, OpenPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(
                () -> fr.pandoramc.personnage.client.PersonnageScreen.open(p.data())));
        registrar.playToClient(SkinPayload.TYPE, SkinPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(
                () -> fr.pandoramc.personnage.client.PlayerSkins.set(p.player(), p.skin(), p.slim())));
        registrar.playToServer(SavePayload.TYPE, SavePayload.STREAM_CODEC, Personnage::handleSave);
        registrar.playToServer(PlusTardPayload.TYPE, PlusTardPayload.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> ARRIVEES.remove(ctx.player().getUUID())));
    }

    // --- Serveur -------------------------------------------------------------------------------

    /** Ouvre le créateur ; un joueur sans personnage a droit à toute l'arrivée (intro, puis création obligatoire). */
    public static void open(ServerPlayer player) {
        CompoundTag data = player.getData(DATA).copy();
        if (data.getString("prenom").isEmpty()) {
            ARRIVEES.add(player.getUUID());
            data.putBoolean("arrivee", true);
            data.putBoolean("admin", Staff.isOp(player));
            Departs.proposer(player, data);
        }
        if (aRepondu(player)) data.remove("tirage"); // sans tirage, le créateur ne pose pas de questions
        else data.putIntArray("tirage", tirage(player));
        PacketDistributor.sendToPlayer(player, new OpenPayload(data));
    }

    /** Les questions ne se posent qu'une fois : le caractère d'un personnage ne change plus. */
    private static boolean aRepondu(ServerPlayer player) {
        return player.getData(DATA).contains("reponses");
    }

    /** Questions de départ tirées au sort pour ce joueur ; les mêmes s'il se reconnecte avant d'avoir fini. */
    private static int[] tirage(ServerPlayer player) {
        int[] tirage = player.getData(DATA).getIntArray("tirage");
        if (tirage.length > 0 && Questions.valide(tirage)) return tirage;
        tirage = Questions.tirer(player.getRandom());
        CompoundTag data = player.getData(DATA).copy();
        data.putIntArray("tirage", tirage);
        player.setData(DATA, data);
        return tirage;
    }

    /** Efface le personnage (pas l'inventaire), puis rejoue l'arrivée d'un nouveau joueur. */
    public static void recommencer(ServerPlayer player) {
        player.closeContainer();
        player.setData(DATA, new CompoundTag());
        PacketDistributor.sendToAllPlayers(skinOf(player));
        Joueurs.noter(player);
        open(player);
    }

    private static SkinPayload skinOf(ServerPlayer player) {
        CompoundTag data = player.getData(DATA);
        return new SkinPayload(player.getUUID(), data.getString("skin"), data.getBoolean("slim"));
    }

    private static String clean(String text, int max) {
        StringBuilder out = new StringBuilder();
        for (char c : text.toCharArray()) {
            if (c == '\u00A7' || (Character.isISOControl(c) && c != '\n')) continue;
            out.append(c);
        }
        String s = out.toString().strip();
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static void handleSave(SavePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || player.getServer() == null) return;
            if (!SkinLibrary.looksLikePng(payload.png())) return;
            CompoundTag in = payload.data();
            String prenom = clean(in.getString("prenom").replace('\n', ' '), MAX_NAME);
            String nom = clean(in.getString("nom").replace('\n', ' '), MAX_NAME);
            if (prenom.isEmpty() || nom.isEmpty()) return;
            boolean femme = "femme".equals(in.getString("sexe"));
            boolean repondu = aRepondu(player);
            int[] tirage = repondu ? player.getData(DATA).getIntArray("tirage") : tirage(player);
            CompoundTag avant = player.getData(DATA);
            boolean arrivee = avant.getString("prenom").isEmpty();
            Departs.Depart depart = arrivee ? Departs.valider(in.getString("depart")) : null;
            int[] reponses = (repondu ? avant : in).getIntArray("reponses");
            if (!repondu && !Questions.completes(tirage, reponses)) return;
            String histoire = avant.getString("histoire"); // clé d'origine ; c'est maintenant son caractère
            if (histoire.isBlank()) histoire = Questions.caractere(tirage, reponses);
            CompoundTag data = new CompoundTag();
            data.putString("prenom", prenom);
            data.putString("nom", nom);
            data.putInt("age", Math.max(MIN_AGE, Math.min(MAX_AGE, in.getInt("age"))));
            data.putString("sexe", femme ? "femme" : "homme");
            data.putString("ville", clean(in.getString("ville").replace('\n', ' '), MAX_CITY));
            data.putString("histoire", histoire);
            // Gardées pour donner plus tard des compétences d'après ces réponses.
            data.putIntArray("tirage", tirage);
            data.putIntArray("reponses", reponses);
            data.putString("voie", repondu ? avant.getString("voie") : Questions.voie(tirage, reponses).id());
            data.putString("depart", arrivee ? depart.id : avant.getString("depart"));
            int[] look = in.getIntArray("look");
            int[] safe = new int[CharacterLook.FIELDS];
            for (int i = 0; i < safe.length; i++) {
                safe[i] = i < look.length ? Math.floorMod(look[i], CharacterLook.count(i)) : 0;
            }
            data.putIntArray("look", safe);
            data.putBoolean("slim", in.getBoolean("slim"));
            SkinBase base = SkinBase.unpack(in.getByteArray("base"));
            if (base != null) {
                data.putByteArray("base", base.pack());
                data.putInt("garde", in.getInt("garde") & SkinBase.ALL);
            }
            data.putString("skin", SkinLibrary.get(player.getServer()).add(payload.png()));
            data.putInt("rendu", CharacterLook.VERSION);
            player.setData(DATA, data);
            ARRIVEES.remove(player.getUUID());
            PacketDistributor.sendToAllPlayers(skinOf(player));
            Joueurs.noter(player);
            if (arrivee) Departs.partir(player, depart);
            PandoraMC.LOGGER.info("PandoraMC : {} a créé son personnage {} {}", player.getGameProfile().getName(), prenom, nom);
        });
    }

    /** Les choix d'apparence enregistrés, avec le skin Minecraft pris comme point de départ s'il y en a un. */
    public static CharacterLook look(CompoundTag data) {
        CharacterLook look = CharacterLook.of(data.getIntArray("look"), data.getBoolean("slim"));
        look.base(SkinBase.unpack(data.getByteArray("base")), data.getInt("garde"));
        return look;
    }

    /** Un personnage fait avec un ancien dessin est repeint avec les mêmes choix. */
    private static void repaint(ServerPlayer player) {
        CompoundTag data = player.getData(DATA);
        int[] values = data.getIntArray("look");
        if (data.getString("skin").isEmpty() || values.length == 0 || data.getInt("rendu") >= CharacterLook.VERSION) return;
        CharacterLook look = look(data);
        byte[] png = SkinPng.encode(look.paint(), CharacterLook.RES, CharacterLook.RES);
        if (!SkinLibrary.looksLikePng(png)) return;
        CompoundTag updated = data.copy();
        updated.putString("skin", SkinLibrary.get(player.getServer()).add(png));
        updated.putInt("rendu", CharacterLook.VERSION);
        player.setData(DATA, updated);
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.getServer() == null) return;
        repaint(player);
        // Le nouveau venu reçoit les skins de tout le monde, et tout le monde reçoit le sien.
        for (ServerPlayer other : player.getServer().getPlayerList().getPlayers()) {
            if (other != player && !other.getData(DATA).getString("skin").isEmpty()) {
                PacketDistributor.sendToPlayer(player, skinOf(other));
            }
        }
        if (!player.getData(DATA).getString("skin").isEmpty()) PacketDistributor.sendToAllPlayers(skinOf(player));
        if (player.getData(DATA).getString("prenom").isEmpty()) open(player);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        ARRIVEES.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onDamage(LivingIncomingDamageEvent event) {
        if (ARRIVEES.contains(event.getEntity().getUUID()) && !event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onTarget(LivingChangeTargetEvent event) {
        var cible = event.getNewAboutToBeSetTarget();
        if (cible != null && ARRIVEES.contains(cible.getUUID())) event.setCanceled(true);
    }

    /** En LAN, tout le monde a le niveau OP : on ne garde que les vrais OP (voir {@link Staff#isOp}). */
    private static boolean admin(CommandSourceStack source) {
        return source.hasPermission(2) && (!(source.getEntity() instanceof ServerPlayer player) || Staff.isOp(player));
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        var create = Commands.literal("personnage")
                .executes(ctx -> {
                    open(ctx.getSource().getPlayerOrException());
                    return 1;
                })
                .then(Commands.argument("joueur", EntityArgument.player())
                        .requires(source -> source.hasPermission(2))
                        .executes(ctx -> {
                            ServerPlayer target = EntityArgument.getPlayer(ctx, "joueur");
                            open(target);
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "Créateur de personnage ouvert pour " + target.getGameProfile().getName()), true);
                            return 1;
                        }));
        event.getDispatcher().register(Commands.literal("creer").then(create));
        for (String nom : new String[] {"création", "creation"}) {
            event.getDispatcher().register(Commands.literal(nom).requires(Personnage::admin)
                    .executes(ctx -> {
                        recommencer(ctx.getSource().getPlayerOrException());
                        return 1;
                    })
                    .then(Commands.argument("joueur", EntityArgument.player()).executes(ctx -> {
                        ServerPlayer target = EntityArgument.getPlayer(ctx, "joueur");
                        recommencer(target);
                        ctx.getSource().sendSuccess(() -> Component.literal(
                                target.getGameProfile().getName() + " recommence tout depuis son arrivée."), true);
                        return 1;
                    })));
        }
        event.getDispatcher().register(Commands.literal("personnage").executes(ctx -> {
            open(ctx.getSource().getPlayerOrException());
            return 1;
        }));
    }
}
