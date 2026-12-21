package fr.pandoramc.comptes;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Livres de comptes (champ "comptes" des blocs) : posés devant un marchand, il y écrit une ligne après chaque série de trocs
 * et tourne la page quand la double page est pleine. Géométrie du modèle livre_comptes (pixels, modèle tourné vers le nord,
 * texte lisible depuis le nord) : voir aussi encre.py (texture d'encre) dans les fichiers du projet.
 */
public final class Ledgers {
    /** Sépare les items d'une même colonne (« 2 Terre + 1 Bûche de chêne ») ; l'écran met chacun sur sa ligne. */
    public static final String SEP = " + ";

    /** Ouvre l'écran de lecture du livre avec ses anciennes pages (côté client ; branché par PandoraMCClient). */
    public static java.util.function.BiConsumer<BlockPos, List<List<Entry>>> opener = (pos, archive) -> {};

    /** Serveur → client : ouvre le livre en grand, avec toutes ses doubles pages déjà remplies. */
    public record OpenPayload(BlockPos pos, net.minecraft.nbt.CompoundTag data)
            implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {
        public static final Type<OpenPayload> TYPE = new Type<>(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "livre_comptes_ouvrir"));
        public static final net.minecraft.network.codec.StreamCodec<io.netty.buffer.ByteBuf, OpenPayload> STREAM_CODEC =
                net.minecraft.network.codec.StreamCodec.composite(BlockPos.STREAM_CODEC, OpenPayload::pos,
                        net.minecraft.network.codec.ByteBufCodecs.COMPOUND_TAG, OpenPayload::data, OpenPayload::new);

        @Override
        public Type<? extends net.minecraft.network.protocol.common.custom.CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void registerPayloads(net.neoforged.neoforge.network.registration.PayloadRegistrar registrar) {
        registrar.playToClient(OpenPayload.TYPE, OpenPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() ->
                opener.accept(p.pos(), LedgerBlockEntity.loadArchive(p.data().getList("Archives", net.minecraft.nbt.Tag.TAG_LIST)))));
    }

    /** Envoie au joueur le livre à ouvrir. */
    public static void open(net.minecraft.server.level.ServerPlayer player, LedgerBlockEntity ledger) {
        net.minecraft.nbt.CompoundTag data = new net.minecraft.nbt.CompoundTag();
        data.put("Archives", LedgerBlockEntity.saveArchive(ledger.archive()));
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, new OpenPayload(ledger.getBlockPos(), data));
    }

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);

    private static final List<DeferredBlock<? extends Block>> BLOCKS = new ArrayList<>();

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LedgerBlockEntity>> LEDGER =
            BLOCK_ENTITIES.register("livre_comptes", () -> BlockEntityType.Builder.of(LedgerBlockEntity::new,
                    BLOCKS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    public static void add(DeferredBlock<? extends Block> block) {
        BLOCKS.add(block);
    }

    // ---- Géométrie des pages (pixels du modèle) ----
    /** Lignes par page ; une double page = 2 x LINES. */
    public static final int LINES = 12;
    /** Pli central (x), bords des pages. */
    public static final float GX = 8F, X1 = 13F, Z1 = 11.5F;
    /** Largeur d'une page (u de 0 à W, de gauche à droite vu par le marchand) et hauteur (v de 0 à H, de haut en bas). */
    public static final float W = 4.85F, H = 7F;
    /** Colonnes (u) : date | donné par le marchand | reçu en échange (troc). */
    public static final float COL_DATE = 0.8F, COL_RECU = 2.85F;
    /** Réglure : haut de la ligne i = LINE0 + i * LINE_H ; en-tête de 0 à LINE0. */
    public static final float LINE0 = 1.15F, LINE_H = 0.4375F;
    /** Marches de la page bombée : distance au pli où commence la marche, hauteur du dessus. */
    public static final float[] STEP_D = {0F, 0.45F, 1.2F, 2.6F, 3.9F};
    public static final float[] STEP_Y = {0.82F, 0.92F, 0.97F, 0.92F, 0.84F};

    // ---- Minutage (ticks) ----
    /** La page tourne en FLIP ticks ; une ligne s'écrit en WRITE ticks. */
    public static final int FLIP = 16, WRITE = 52;

    /** Point du modèle (pixels, page p : 0 = gauche, 1 = droite) -> x du modèle. */
    public static float pageX(int p, float u) {
        return p == 0 ? X1 - u : GX - 0.15F - u;
    }

    /** Hauteur du dessus de la page à cette distance du pli. */
    public static float topAt(float d) {
        float y = STEP_Y[0];
        for (int i = 0; i < STEP_D.length; i++) if (d >= STEP_D[i]) y = STEP_Y[i];
        return y;
    }

    /** Angle (degrés) dont on tourne le modèle pour cette orientation, comme pour le modèle du bloc. */
    public static float yRot(BlockState state) {
        if (!state.hasProperty(HorizontalDirectionalBlock.FACING)) return 0F;
        return switch (state.getValue(HorizontalDirectionalBlock.FACING)) {
            case EAST -> 90F;
            case SOUTH -> 180F;
            case WEST -> 270F;
            default -> 0F;
        };
    }

    /** Point du modèle (pixels) -> position dans le monde, en tenant compte de l'orientation du bloc. */
    public static Vec3 toWorld(BlockPos pos, BlockState state, double mx, double my, double mz) {
        double a = Math.toRadians(-yRot(state));
        double x = mx / 16 - 0.5, z = mz / 16 - 0.5;
        // Même rotation que PoseStack.mulPose(Axis.YP.rotationDegrees(-yRot)) autour du centre du bloc.
        double rx = x * Math.cos(a) + z * Math.sin(a), rz = -x * Math.sin(a) + z * Math.cos(a);
        return new Vec3(pos.getX() + 0.5 + rx, pos.getY() + my / 16, pos.getZ() + 0.5 + rz);
    }

    /**
     * Une ligne du livre (un troc) : jour du monde, date et heure réelles (ms, 0 = ancienne ligne sans heure), nom RP de
     * l'acheteur, ce que le marchand a donné (« 3 Pain »), ce qu'il a reçu (« 6 Bois »). Monde sans argent : rien en dollars.
     */
    public record Entry(int day, long time, String who, String text, String received) {
        public net.minecraft.nbt.CompoundTag save() {
            net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
            t.putInt("Jour", day);
            t.putLong("Heure", time);
            t.putString("Client", who);
            t.putString("Texte", text);
            t.putString("Recu", received);
            return t;
        }

        public static Entry load(net.minecraft.nbt.CompoundTag t) {
            int day = t.getInt("Jour");
            long time = t.getLong("Heure");
            String who = t.getString("Client"), text = t.getString("Texte");
            if (t.contains("Recu")) return new Entry(day, time, who, text, t.getString("Recu"));
            // Anciennes lignes : « 1 Beurre contre 1 Terre » + « troc », ou un montant en argent (« +10 ») qu'on n'affiche plus.
            int i = text.indexOf(" contre ");
            if (i >= 0) return new Entry(day, time, who, text.substring(0, i), text.substring(i + 8));
            return new Entry(day, time, who, text, "");
        }

        private static final java.time.format.DateTimeFormatter SHORT = java.time.format.DateTimeFormatter.ofPattern("dd/MM");
        private static final java.time.format.DateTimeFormatter HOUR = java.time.format.DateTimeFormatter.ofPattern("HH:mm");
        private static final java.time.format.DateTimeFormatter FULL = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy 'à' HH:mm");

        private java.time.LocalDateTime local() {
            return java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(time), java.time.ZoneId.systemDefault());
        }

        /** « 20/12 » (ou « J3 » pour une ancienne ligne sans heure). */
        public String date() {
            return time > 0 ? SHORT.format(local()) : "J" + day;
        }

        /** « 21:37 », vide pour une ancienne ligne. */
        public String hour() {
            return time > 0 ? HOUR.format(local()) : "";
        }

        /** « 20/12/2026 à 21:37 » (ou « Jour 3 »). */
        public String full() {
            return time > 0 ? FULL.format(local()) : "Jour " + day;
        }
    }

    private Ledgers() {}
}
