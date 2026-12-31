package fr.pandoramc.armes;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.agriculture.AgriReglages;
import fr.pandoramc.agriculture.AgriReglages.Fiche;
import fr.pandoramc.agriculture.AgriReglages.Page;
import fr.pandoramc.agriculture.AgriReglages.Param;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Impacts de balles qui restent sur les blocs (F6 › Systèmes › Armes). TaCZ les efface au bout de 20 secondes et chacun a les siens :
 * ici le serveur les garde avec le terrain, les mêmes pour tous, même après un redémarrage. Le temps compté est celui où le serveur tourne.
 */
public final class Impacts {
    /** Un impact : le bloc touché, sa face, l'endroit exact depuis le coin du bloc, et l'heure du monde. */
    public record Impact(BlockPos pos, Block bloc, Direction face, float x, float y, float z, long heure) {
        static final Codec<Impact> CODEC = RecordCodecBuilder.create(i -> i.group(
                BlockPos.CODEC.fieldOf("pos").forGetter(Impact::pos),
                BuiltInRegistries.BLOCK.byNameCodec().fieldOf("bloc").forGetter(Impact::bloc),
                Direction.CODEC.fieldOf("face").forGetter(Impact::face),
                Codec.FLOAT.fieldOf("x").forGetter(Impact::x),
                Codec.FLOAT.fieldOf("y").forGetter(Impact::y),
                Codec.FLOAT.fieldOf("z").forGetter(Impact::z),
                Codec.LONG.fieldOf("heure").forGetter(Impact::heure)).apply(i, Impact::new));

        static final StreamCodec<RegistryFriendlyByteBuf, Impact> STREAM_CODEC = StreamCodec.of((b, i) -> {
            b.writeBlockPos(i.pos);
            ByteBufCodecs.registry(Registries.BLOCK).encode(b, i.bloc);
            b.writeEnum(i.face);
            b.writeFloat(i.x);
            b.writeFloat(i.y);
            b.writeFloat(i.z);
            b.writeVarLong(i.heure);
        }, b -> new Impact(b.readBlockPos(), ByteBufCodecs.registry(Registries.BLOCK).decode(b), b.readEnum(Direction.class),
                b.readFloat(), b.readFloat(), b.readFloat(), b.readVarLong()));

        public boolean fini(long maintenant) {
            long d = duree();
            return d > 0 && maintenant - heure > d;
        }
    }

    public static final String PAGE = "armes", FICHE = "impacts";
    private static final String[] DUREES = {"1 minute", "5 minutes", "15 minutes", "30 minutes", "1 heure", "2 heures", "3 heures", "6 heures",
            "12 heures", "24 heures", "3 jours", "7 jours", "toujours"};
    /** Les mêmes, en minutes (0 : toujours). */
    private static final int[] MINUTES = {1, 5, 15, 30, 60, 120, 180, 360, 720, 1440, 4320, 10080, 0};

    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, PandoraMC.MODID);
    /** Rangés dans le chunk du bloc touché, du plus vieux au plus récent. */
    private static final Supplier<AttachmentType<List<Impact>>> DATA = ATTACHMENTS.register("impacts",
            () -> AttachmentType.<List<Impact>>builder(() -> new ArrayList<>())
                    .serialize(Impact.CODEC.listOf().xmap(ArrayList::new, l -> l), l -> !l.isEmpty()).build());

    /** Chunks chargés qui ont des impacts, côté serveur. */
    private static final Set<LevelChunk> CHARGES = new HashSet<>();

    /** Côté client : tous les impacts d'un chunk, ou un de plus. */
    public static BiConsumer<ChunkPos, List<Impact>> recu = (c, l) -> {};
    public static Consumer<Impact> ajoute = i -> {};

    private Impacts() {}

    public static void register(IEventBus bus) {
        ATTACHMENTS.register(bus);
        bus.addListener(Impacts::reseau);
    }

    /** La page du menu. */
    public static Page page() {
        return new Page(PAGE, "Armes", "balle_usagee", List.of(new Fiche(FICHE, "Impacts de balles", "balle_usagee", List.of(
                new Param("actif", "Les impacts restent", 1, 0, 1, 1, ""),
                new Param("duree", "Un impact reste", 7, 0, DUREES.length - 1, 1, "", DUREES),
                new Param("max", "Impacts par zone de 16 blocs", 300, 50, 1000, 50, ""),
                new Param("distance", "Visibles jusqu’à", 64, 16, 128, 8, " blocs"))), Arc.fiche(), Arc.ficheBois(), Arc.ficheBrut(), Arc.ficheFerraille(), Arbalete.fiche(), Arbalete.ficheFerraille(), Javelot.fiche()));
    }

    private static int v(String param) {
        return AgriReglages.v(PAGE, FICHE, param);
    }

    public static boolean actif() {
        return v("actif") > 0;
    }

    public static int max() {
        return v("max");
    }

    public static int distance() {
        return v("distance");
    }

    /** En ticks ; 0 : toujours. */
    private static long duree() {
        return MINUTES[Math.clamp(v("duree"), 0, MINUTES.length - 1)] * 1200L;
    }

    /** Une balle vient de laisser un trou dans un bloc (appelé par TaczBalleMixin). */
    public static void touche(ServerLevel level, BlockHitResult hit) {
        if (!actif()) return;
        BlockPos pos = hit.getBlockPos();
        Block bloc = level.getBlockState(pos).getBlock();
        // La cible de tir de TaCZ se relève : TaCZ n'y laisse pas de trou.
        if (level.getBlockState(pos).isAir() || BuiltInRegistries.BLOCK.getKey(bloc).toString().equals("tacz:target")) return;
        Vec3 p = hit.getLocation();
        Impact i = new Impact(pos.immutable(), bloc, hit.getDirection(), (float) (p.x - pos.getX()), (float) (p.y - pos.getY()), (float) (p.z - pos.getZ()),
                level.getGameTime());
        LevelChunk chunk = level.getChunkAt(pos);
        List<Impact> l = chunk.getData(DATA.get());
        l.add(i);
        while (l.size() > max()) l.remove(0);
        chunk.setUnsaved(true);
        CHARGES.add(chunk);
        PacketDistributor.sendToPlayersTrackingChunk(level, chunk.getPos(), new Un(i));
    }

    /** Enlève ce qui est trop vieux (le client le fait aussi de son côté) et ce dont le bloc a été cassé ou remplacé. */
    private static void nettoyer(LevelChunk chunk) {
        List<Impact> l = chunk.getData(DATA.get());
        long t = chunk.getLevel().getGameTime();
        boolean change = l.removeIf(i -> i.fini(t));
        boolean casse = l.removeIf(i -> !chunk.getBlockState(i.pos).is(i.bloc));
        if (change || casse) chunk.setUnsaved(true);
        if (casse && chunk.getLevel() instanceof ServerLevel level) PacketDistributor.sendToPlayersTrackingChunk(level, chunk.getPos(), new Tous(chunk.getPos(), List.copyOf(l)));
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 20 != 0) return;
        for (Iterator<LevelChunk> it = CHARGES.iterator(); it.hasNext();) {
            LevelChunk c = it.next();
            nettoyer(c);
            if (c.getData(DATA.get()).isEmpty()) it.remove();
        }
    }

    @SubscribeEvent
    public static void onCharge(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel && event.getChunk() instanceof LevelChunk c && c.hasData(DATA.get())) CHARGES.add(c);
    }

    @SubscribeEvent
    public static void onDecharge(ChunkEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel && event.getChunk() instanceof LevelChunk c) CHARGES.remove(c);
    }

    /** Un joueur reçoit un bout de terrain : il reçoit aussi ses impacts. */
    @SubscribeEvent
    public static void onVu(ChunkWatchEvent.Sent event) {
        LevelChunk c = event.getChunk();
        if (c.hasData(DATA.get()) && !c.getData(DATA.get()).isEmpty()) PacketDistributor.sendToPlayer(event.getPlayer(), new Tous(c.getPos(), List.copyOf(c.getData(DATA.get()))));
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        CHARGES.clear();
    }

    // ---- réseau ----

    public record Un(Impact impact) implements CustomPacketPayload {
        public static final Type<Un> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "impact"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Un> STREAM_CODEC = StreamCodec.composite(Impact.STREAM_CODEC, Un::impact, Un::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record Tous(ChunkPos chunk, List<Impact> impacts) implements CustomPacketPayload {
        public static final Type<Tous> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "impacts"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Tous> STREAM_CODEC = StreamCodec.composite(
                StreamCodec.of((b, c) -> b.writeChunkPos(c), b -> b.readChunkPos()), Tous::chunk,
                Impact.STREAM_CODEC.apply(ByteBufCodecs.list()), Tous::impacts, Tous::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void reseau(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Un.TYPE, Un.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ajoute.accept(p.impact())))
                .playToClient(Tous.TYPE, Tous.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> recu.accept(p.chunk(), p.impacts())));
    }
}
