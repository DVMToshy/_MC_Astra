package fr.pandoramc.blason;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.generateur.Bases;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Drapeaux de faction. Un drapeau posé ne garde que le numéro de sa faction ; le nom, la couleur et le blason de chaque
 * faction sont envoyés à tous les joueurs, donc tous ses drapeaux changent dès que le chef change son blason.
 */
public final class Drapeaux {
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);
    private static final List<DeferredBlock<? extends Block>> BLOCKS = new ArrayList<>();

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DrapeauBlockEntity>> TYPE = BLOCK_ENTITIES.register("drapeau",
            () -> BlockEntityType.Builder.of(DrapeauBlockEntity::new, BLOCKS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    /** Ce que les joueurs savent d'une faction. L'identifiant est tiré au hasard : il ne dit pas où est son générateur. */
    public record Fiche(String nom, int couleur, Blason blason) {}

    /** Côté client : les factions reçues du serveur, par identifiant. */
    public static volatile Map<String, Fiche> recues = Map.of();

    private static final Gson GSON = new Gson();
    /** Dernier envoi à tous les joueurs. */
    private static String envoye = "";

    private Drapeaux() {}

    public static void add(DeferredBlock<? extends Block> block) {
        BLOCKS.add(block);
    }

    public static void register(IEventBus modEventBus) {
        BLOCK_ENTITIES.register(modEventBus);
        modEventBus.addListener(Drapeaux::registerPayloads);
    }

    /** Serveur → client : toutes les factions (identifiant → fiche, en JSON). */
    public record Liste(String json) implements CustomPacketPayload {
        public static final Type<Liste> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "blasons"));
        public static final StreamCodec<ByteBuf, Liste> STREAM_CODEC = ByteBufCodecs.stringUtf8(1 << 20).map(Liste::new, Liste::json);

        @Override
        public Type<Liste> type() {
            return TYPE;
        }
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Liste.TYPE, Liste.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            Map<String, Fiche> lues = GSON.fromJson(p.json(), new TypeToken<HashMap<String, Fiche>>() {}.getType());
            recues = lues == null ? Map.of() : lues;
        }));
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) PacketDistributor.sendToPlayer(p, new Liste(GSON.toJson(Bases.fiches(p.server))));
    }

    /** Une faction a changé (nom, couleur, blason, suppression...) : tout le monde le voit dans la demi-seconde. */
    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 10 != 0 || !Bases.aChange()) return;
        String json = GSON.toJson(Bases.fiches(event.getServer()));
        if (json.equals(envoye)) return;
        envoye = json;
        PacketDistributor.sendToAllPlayers(new Liste(json));
    }
}
