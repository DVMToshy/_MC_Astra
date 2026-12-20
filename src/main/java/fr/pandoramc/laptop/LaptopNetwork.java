package fr.pandoramc.laptop;

import fr.pandoramc.PandoraMC;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Échanges du PC portable : le serveur ouvre l'interface, le joueur envoie ce qu'il fait (premier démarrage,
 * connexion, icônes déplacées, notes, applis…), le serveur vérifie, enregistre et renvoie le bureau à tous
 * les joueurs proches (ce qui met aussi à jour l'écran 3D).
 */
public final class LaptopNetwork {
    public static final int VIEW_SETUP = 0, VIEW_LOGIN = 1, VIEW_DESKTOP = 2, VIEW_FACTION = 3;

    public static final int SETUP = 0, LOGIN = 1, POWER_OFF = 2, CREATE = 3, MOVE = 4, TRASH = 5, RESTORE = 6,
            RENAME = 7, WRITE = 8, INSTALL = 9, WALLPAPER = 10, PASSWORD = 11, DELETE = 12, FACTION_SETUP = 13;

    private LaptopNetwork() {}

    private static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, path);
    }

    /** Serveur → client : ouvre l'écran du PC. {@code boot} : il vient de s'allumer (animation de démarrage). */
    public record OpenPayload(BlockPos pos, boolean boot, int view) implements CustomPacketPayload {
        public static final Type<OpenPayload> TYPE = new Type<>(rl("pc_ouvrir"));
        public static final StreamCodec<ByteBuf, OpenPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, OpenPayload::pos,
                ByteBufCodecs.BOOL, OpenPayload::boot,
                ByteBufCodecs.VAR_INT, OpenPayload::view,
                OpenPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : une action sur le PC (voir les constantes). */
    public record ActionPayload(BlockPos pos, int action, int id, int a, int b, int c, String s1, String s2)
            implements CustomPacketPayload {
        public static final Type<ActionPayload> TYPE = new Type<>(rl("pc_action"));
        public static final StreamCodec<FriendlyByteBuf, ActionPayload> STREAM_CODEC =
                StreamCodec.ofMember(ActionPayload::write, ActionPayload::read);

        public ActionPayload(BlockPos pos, int action, int id, int a, int b, int c) {
            this(pos, action, id, a, b, c, "", "");
        }

        private void write(FriendlyByteBuf buf) {
            buf.writeBlockPos(pos);
            buf.writeVarInt(action);
            buf.writeVarInt(id);
            buf.writeVarInt(a);
            buf.writeVarInt(b);
            buf.writeVarInt(c);
            buf.writeUtf(s1, 2000);
            buf.writeUtf(s2, 64);
        }

        private static ActionPayload read(FriendlyByteBuf buf) {
            return new ActionPayload(buf.readBlockPos(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                    buf.readVarInt(), buf.readVarInt(), buf.readUtf(2000), buf.readUtf(64));
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : compte de faction connecté sur ce PC (pseudo, grade, droits) ; l'interface s'adapte. */
    public record AccountPayload(BlockPos pos, String json) implements CustomPacketPayload {
        public static final Type<AccountPayload> TYPE = new Type<>(rl("pc_compte"));
        public static final StreamCodec<ByteBuf, AccountPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, AccountPayload::pos,
                ByteBufCodecs.stringUtf8(8192), AccountPayload::json,
                AccountPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : réponse au premier démarrage ou à la connexion. */
    public record ResultPayload(BlockPos pos, boolean ok, String msg) implements CustomPacketPayload {
        public static final Type<ResultPayload> TYPE = new Type<>(rl("pc_resultat"));
        public static final StreamCodec<ByteBuf, ResultPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, ResultPayload::pos,
                ByteBufCodecs.BOOL, ResultPayload::ok,
                ByteBufCodecs.stringUtf8(256), ResultPayload::msg,
                ResultPayload::new);

        public ResultPayload(BlockPos pos, boolean ok) {
            this(pos, ok, "");
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(OpenPayload.TYPE, OpenPayload.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> fr.pandoramc.laptop.client.LaptopScreen.open(p.pos(), p.boot(), p.view())));
        registrar.playToClient(ResultPayload.TYPE, ResultPayload.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> fr.pandoramc.laptop.client.LaptopScreen.result(p.pos(), p.ok(), p.msg())));
        registrar.playToClient(AccountPayload.TYPE, AccountPayload.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> fr.pandoramc.laptop.client.LaptopScreen.account(p.pos(), p.json())));
        registrar.playToServer(ActionPayload.TYPE, ActionPayload.STREAM_CODEC, LaptopNetwork::handleAction);
    }

    /** Vrai si ce PC est un PC administration de faction. */
    public static boolean isAdminTerminal(BlockState state) {
        return state.getBlock() instanceof fr.pandoramc.computer.ComputerBlock c && c.spec().terminal() && c.spec().admin();
    }

    /** Envoie au joueur le compte connecté sur ce PC de faction. */
    public static void sendAccount(ServerPlayer player, BlockPos pos) {
        PacketDistributor.sendToPlayer(player, new AccountPayload(pos, fr.pandoramc.generateur.Comptes.info(player, pos).toString()));
    }

    /** Vrai si ce PC est un terminal (copie d'un vieux PC, relié à un générateur). */
    public static boolean isTerminal(BlockState state) {
        return state.getBlock() instanceof fr.pandoramc.computer.ComputerBlock c && c.spec().terminal();
    }

    /** Le joueur est-il connecté (session ouverte) sur ce terminal alimenté, à portée ? */
    public static boolean usingTerminal(ServerPlayer player, BlockPos pos) {
        Level level = player.level();
        if (player.isSpectator() || !level.isLoaded(pos) || player.distanceToSqr(Vec3.atCenterOf(pos)) > 8 * 8) return false;
        BlockState state = level.getBlockState(pos);
        if (!isTerminal(state) || state.getValue(LaptopBlock.ETAT) < LaptopBlock.BUREAU) return false;
        if (!(level.getBlockEntity(pos) instanceof LaptopBlockEntity pc) || !pc.inSession(player.getUUID())) return false;
        return fr.pandoramc.generateur.Bases.powered(player.serverLevel(), pos) && fr.pandoramc.generateur.Comptes.inSession(player, pos);
    }

    /** Terminal allumé dont le générateur s'est arrêté : il s'éteint (vérifié toutes les 2 secondes). */
    public static void checkPower(net.minecraft.server.level.ServerLevel level, BlockPos pos, BlockState state) {
        if (state.getValue(LaptopBlock.ETAT) < LaptopBlock.CONNEXION) return;
        if (!fr.pandoramc.generateur.Bases.powered(level, pos)) powerCut(level, pos, state);
    }

    /** Coupure de courant : la session se ferme et l'écran s'éteint. */
    public static void powerCut(net.minecraft.server.level.ServerLevel level, BlockPos pos, BlockState state) {
        if (level.getBlockEntity(pos) instanceof LaptopBlockEntity pc) pc.endSession();
        level.setBlock(pos, state.setValue(LaptopBlock.ETAT, LaptopBlock.FERME), Block.UPDATE_ALL);
        level.playSound(null, pos, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 0.4f, 1.6f);
    }

    /** Clic droit sur un PC allumé : ouvre son écran au joueur. */
    static void open(ServerPlayer player, LaptopBlockEntity pc, boolean boot) {
        LaptopData d = pc.data();
        int view;
        BlockState st = pc.getBlockState();
        if (isTerminal(st)) {
            // PC de faction : connexion par compte (pseudo + code). PC administration sans faction : la créer.
            BlockPos at = pc.getBlockPos();
            boolean logged = pc.inSession(player.getUUID()) && fr.pandoramc.generateur.Comptes.inSession(player, at);
            if (logged && st.getValue(LaptopBlock.ETAT) >= LaptopBlock.BUREAU) view = VIEW_DESKTOP;
            else if (isAdminTerminal(st) && !fr.pandoramc.generateur.Comptes.created(player.server,
                    fr.pandoramc.generateur.Bases.baseOf(player.serverLevel(), at))) view = VIEW_FACTION;
            else view = VIEW_LOGIN;
            sendAccount(player, at);
            PacketDistributor.sendToPlayer(player, new OpenPayload(at, boot, view));
            return;
        }
        if (!d.setup) view = VIEW_SETUP;
        else if (pc.getBlockState().getValue(LaptopBlock.ETAT) >= LaptopBlock.BUREAU) {
            // Session ouverte : le bureau est déjà affiché, comme un vrai PC resté allumé.
            pc.join(player.getUUID());
            view = VIEW_DESKTOP;
        } else view = VIEW_LOGIN;
        PacketDistributor.sendToPlayer(player, new OpenPayload(pc.getBlockPos(), boot, view));
    }

    private static void handleAction(ActionPayload p, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) return;
            Level level = player.level();
            BlockPos pos = p.pos();
            if (!level.isLoaded(pos) || player.distanceToSqr(Vec3.atCenterOf(pos)) > 8 * 8) return;
            BlockState state = level.getBlockState(pos);
            if (!(state.getBlock() instanceof LaptopBlock) || !(level.getBlockEntity(pos) instanceof LaptopBlockEntity pc)) return;
            if (state.getValue(LaptopBlock.ETAT) < LaptopBlock.CONNEXION) return;
            apply(player, level, pos, state, pc, p);
        });
    }

    private static void apply(ServerPlayer player, Level level, BlockPos pos, BlockState state, LaptopBlockEntity pc, ActionPayload p) {
        LaptopData d = pc.data();
        switch (p.action()) {
            case SETUP -> {
                String name = p.s1().strip();
                boolean ok = !d.setup && !name.isEmpty() && name.length() <= LaptopData.MAX_NAME && p.s2().length() <= 32
                        && p.id() >= 0 && p.id() <= 2;
                if (ok) {
                    d.setup = true;
                    d.avatar = p.id();
                    d.name = name;
                    d.owner = player.getUUID();
                    d.ownerName = player.getGameProfile().getName();
                    pc.setPassword(p.s2());
                    logIn(player, level, pos, state, pc);
                }
                PacketDistributor.sendToPlayer(player, new ResultPayload(pos, ok));
                return;
            }
            case FACTION_SETUP -> {
                // PC administration, 1re connexion : nom de la faction + compte du dirigeant (s1 = JSON).
                if (!isAdminTerminal(state)) return;
                String err;
                try {
                    com.google.gson.JsonObject o = com.google.gson.JsonParser.parseString(p.s1()).getAsJsonObject();
                    err = fr.pandoramc.generateur.Comptes.createFaction(player, pos, o.get("faction").getAsString(),
                            o.get("pseudo").getAsString(), o.get("code").getAsString());
                } catch (Exception e) {
                    err = "Formulaire invalide";
                }
                if (err == null) logIn(player, level, pos, state, pc);
                PacketDistributor.sendToPlayer(player, new ResultPayload(pos, err == null, err == null ? "" : err));
                return;
            }
            case LOGIN -> {
                if (isTerminal(state)) {
                    // PC de faction : s1 = identifiant du compte, s2 = code.
                    String err = level.getGameTime() < pc.lockedUntil ? "Patiente un instant"
                            : fr.pandoramc.generateur.Comptes.login(player, pos, p.s1(), p.s2(), isAdminTerminal(state));
                    if (err == null) logIn(player, level, pos, state, pc);
                    else pc.lockedUntil = level.getGameTime() + 10;
                    PacketDistributor.sendToPlayer(player, new ResultPayload(pos, err == null, err == null ? "" : err));
                    return;
                }
                boolean ok = d.setup && level.getGameTime() >= pc.lockedUntil && pc.checkPassword(p.s1());
                if (ok) logIn(player, level, pos, state, pc);
                else pc.lockedUntil = level.getGameTime() + 10;
                PacketDistributor.sendToPlayer(player, new ResultPayload(pos, ok));
                return;
            }
            case POWER_OFF -> {
                pc.endSession();
                // Éteint et refermé (un portable rabat son écran avec l'animation).
                level.setBlock(pos, state.setValue(LaptopBlock.ETAT, LaptopBlock.FERME), Block.UPDATE_ALL);
                level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.25f, 0.8f);
                if (state.getBlock() instanceof LaptopBlock block && block.hasLid()) {
                    level.playSound(null, pos, SoundEvents.BAMBOO_WOOD_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.7f, 1.4f);
                }
                return;
            }
            default -> {
            }
        }
        if (!pc.inSession(player.getUUID())) return;
        if (isTerminal(state) && !fr.pandoramc.generateur.Comptes.inSession(player, pos)) return;
        LaptopData.Item item = d.get(p.id());
        switch (p.action()) {
            case CREATE -> {
                if (!p.s1().equals("dossier") && !p.s1().equals("note")) return;
                if (d.items.size() >= LaptopData.MAX_ITEMS) return;
                int id = p.id() > 0 && d.get(p.id()) == null ? p.id() : d.nextId;
                d.nextId = Math.max(d.nextId, id + 1);
                String name = clean(p.s2(), p.s1().equals("dossier") ? "Nouveau dossier" : "Note");
                LaptopData.Item made = new LaptopData.Item(id, p.s1(), name, LaptopData.clampX(p.a()), LaptopData.clampY(p.b()));
                d.items.add(made);
            }
            case MOVE -> {
                if (item == null) return;
                int parent = p.c();
                if (parent >= 0 && !canHold(d, parent, item.id)) return;
                item.parent = parent;
                item.x = LaptopData.clampX(p.a());
                item.y = LaptopData.clampY(p.b());
            }
            case TRASH -> {
                if (item == null || !(item.userMade() || LaptopData.isStoreApp(item.kind))) return;
                item.trashed = true;
            }
            case RESTORE -> {
                if (item == null) return;
                item.trashed = false;
                LaptopData.Item parent = d.get(item.parent);
                if (parent == null || parent.trashed) item.parent = -1;
            }
            case RENAME -> {
                if (item == null || !item.userMade()) return;
                item.name = clean(p.s1(), item.name);
            }
            case WRITE -> {
                if (item == null || !item.kind.equals("note")) return;
                item.text = p.s1().length() > LaptopData.MAX_TEXT ? p.s1().substring(0, LaptopData.MAX_TEXT) : p.s1();
            }
            case DELETE -> {
                // Terminal (sans corbeille) : clic droit › Supprimer efface la note ou le dossier, et son contenu.
                if (item == null || !item.userMade()) return;
                java.util.Set<Integer> gone = new java.util.HashSet<>();
                gone.add(item.id);
                boolean grew = true;
                while (grew) {
                    grew = false;
                    for (LaptopData.Item i : d.items) if (!gone.contains(i.id) && gone.contains(i.parent)) grew = gone.add(i.id);
                }
                d.items.removeIf(i -> gone.contains(i.id));
            }
            case INSTALL -> {
                if (isTerminal(state)) return;   // pas de boutique sur les terminaux
                String[] app = LaptopData.storeApp(p.s1());
                if (app == null) return;
                LaptopData.Item have = d.find(app[0]);
                if (have != null && have.onDesk()) return;
                int[] at = d.freeSpot();
                if (have == null) {
                    if (d.items.size() >= LaptopData.MAX_ITEMS) return;
                    have = d.add(app[0], app[1], at[0], at[1]);
                } else {
                    have.trashed = false;
                    have.parent = -1;
                    have.x = at[0];
                    have.y = at[1];
                }
            }
            case WALLPAPER -> d.wallpaper = Math.clamp(p.a(), 0, 2);
            case PASSWORD -> {
                if (p.s1().length() > 32) return;
                if (isTerminal(state)) {
                    // PC de faction : change le code de son propre compte.
                    fr.pandoramc.generateur.Comptes.setOwnCode(player, pos, p.s1());
                    return;
                }
                pc.setPassword(p.s1());
            }
            default -> {
                return;
            }
        }
        pc.changed();
    }

    private static void logIn(ServerPlayer player, Level level, BlockPos pos, BlockState state, LaptopBlockEntity pc) {
        pc.join(player.getUUID());
        // PC de faction : l'interface s'adapte au compte connecté (grade, droits).
        if (isTerminal(state)) sendAccount(player, pos);
        if (state.getValue(LaptopBlock.ETAT) != LaptopBlock.BUREAU) {
            level.setBlock(pos, state.setValue(LaptopBlock.ETAT, LaptopBlock.BUREAU), Block.UPDATE_ALL);
        }
        pc.changed();
    }

    /** Un dossier peut recevoir l'élément s'il existe et n'est pas l'élément lui-même ni rangé dedans. */
    private static boolean canHold(LaptopData d, int folderId, int itemId) {
        LaptopData.Item folder = d.get(folderId);
        if (folder == null || !folder.kind.equals("dossier") || folder.trashed) return false;
        for (int guard = 0; folder != null && guard < 100; guard++) {
            if (folder.id == itemId) return false;
            folder = d.get(folder.parent);
        }
        return true;
    }

    private static String clean(String name, String fallback) {
        String s = name.strip();
        if (s.isEmpty()) return fallback;
        return s.length() > LaptopData.MAX_NAME ? s.substring(0, LaptopData.MAX_NAME) : s;
    }
}
