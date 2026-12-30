package fr.pandoramc.content;

import fr.pandoramc.PandoraMC;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Pavé numérique des blocs à code (coffre-fort, digicode) : le serveur ouvre l'écran, le joueur envoie le code tapé,
 * le serveur répond (bon ou mauvais) et ouvre la porte. Le code reste sur le serveur.
 */
public final class Keypad {
    private Keypad() {}

    /** Serveur → client : ouvre le pavé. {@code set} : le coffre n'a pas encore de code, le propriétaire le choisit. */
    public record OpenPayload(BlockPos pos, boolean set) implements CustomPacketPayload {
        public static final Type<OpenPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "keypad_open"));
        public static final StreamCodec<ByteBuf, OpenPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, OpenPayload::pos,
                ByteBufCodecs.BOOL, OpenPayload::set,
                OpenPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : code tapé ({@code set} = premier code choisi par le propriétaire). */
    public record CodePayload(BlockPos pos, boolean set, String code) implements CustomPacketPayload {
        public static final Type<CodePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "keypad_code"));
        public static final StreamCodec<ByteBuf, CodePayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, CodePayload::pos,
                ByteBufCodecs.BOOL, CodePayload::set,
                ByteBufCodecs.stringUtf8(8), CodePayload::code,
                CodePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : le code était bon (la porte s'ouvre) ou non. */
    public record ResultPayload(BlockPos pos, boolean ok) implements CustomPacketPayload {
        public static final Type<ResultPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "keypad_result"));
        public static final StreamCodec<ByteBuf, ResultPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, ResultPayload::pos,
                ByteBufCodecs.BOOL, ResultPayload::ok,
                ResultPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(OpenPayload.TYPE, OpenPayload.STREAM_CODEC, Keypad::handleOpen);
        registrar.playToServer(CodePayload.TYPE, CodePayload.STREAM_CODEC, Keypad::handleCode);
        registrar.playToClient(ResultPayload.TYPE, ResultPayload.STREAM_CODEC, Keypad::handleResult);
    }

    static void open(ServerPlayer player, BlockPos pos, boolean set) {
        PacketDistributor.sendToPlayer(player, new OpenPayload(pos, set));
    }

    private static void handleOpen(OpenPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> fr.pandoramc.content.client.KeypadScreen.open(payload.pos(), payload.set()));
    }

    private static void handleResult(ResultPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> fr.pandoramc.content.client.KeypadScreen.result(payload.pos(), payload.ok()));
    }

    private static void handleCode(CodePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) return;
            BlockPos pos = payload.pos();
            Level level = player.level();
            boolean ok = check(player, level, pos, payload.set(), payload.code());
            PacketDistributor.sendToPlayer(player, new ResultPayload(pos, ok));
        });
    }

    /** Vérifie (ou enregistre) le code et ouvre la porte s'il est bon. */
    private static boolean check(ServerPlayer player, Level level, BlockPos pos, boolean set, String code) {
        if (!level.isLoaded(pos) || player.distanceToSqr(Vec3.atCenterOf(pos)) > 8 * 8) return false;
        if (level.getBlockEntity(pos) instanceof DigicodeBlockEntity digicode) return Digicodes.saisie(player, player.serverLevel(), digicode, set, code);
        if (!(level.getBlockState(pos).getBlock() instanceof ContentDoorBlock block) || !block.door().code()) return false;
        if (!(level.getBlockEntity(pos) instanceof DoorBlockEntity entity) || !code.matches("[0-9]{4}")) return false;
        if (set) {
            // Le code se choisit une seule fois : ensuite, seul le staff peut le changer (menu F6).
            if (block.door().enigme() || entity.hasCode() || !entity.canManage(player)) return false;
            entity.setCode(code, player);
        } else {
            if (level.getGameTime() < entity.lockedUntil) return false;
            if (!entity.checkCode(code)) {
                entity.lockedUntil = level.getGameTime() + 20;   // 1 seconde avant le prochain essai
                return false;
            }
        }
        block.openFor(player, level, pos, level.getBlockState(pos));
        return true;
    }
}
