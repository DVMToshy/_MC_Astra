package fr.pandoramc.carte;

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;

import fr.pandoramc.PandoraMC;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ConfigurationTask;
import net.neoforged.neoforge.network.configuration.ICustomConfigurationTask;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * Le pack de textures avec lequel la carte a été construite (resourcepacks/harlan). Il change les blocs de Minecraft :
 * il n'est donc mis que sur les mondes de Harlan. Le serveur dit à chaque joueur, avant qu'il entre, s'il en faut, et
 * attend que ses textures soient prêtes.
 */
public final class PackHarlan {
    private static final ConfigurationTask.Type TACHE = new ConfigurationTask.Type(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "pack_harlan"));

    /** Côté client : met ou enlève le pack, terminé quand les textures sont prêtes. */
    public static Function<Boolean, CompletableFuture<?>> changer = voulu -> CompletableFuture.completedFuture(null);

    private PackHarlan() {}

    /** Du serveur : faut-il le pack ? Du joueur, avec la même valeur : c'est fait. */
    public record Voulu(boolean voulu) implements CustomPacketPayload {
        public static final Type<Voulu> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "pack_harlan"));
        public static final StreamCodec<ByteBuf, Voulu> STREAM_CODEC = ByteBufCodecs.BOOL.map(Voulu::new, Voulu::voulu);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private record Tache(boolean voulu) implements ICustomConfigurationTask {
        @Override
        public void run(Consumer<CustomPacketPayload> envoi) {
            envoi.accept(new Voulu(voulu));
        }

        @Override
        public Type type() {
            return TACHE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").configurationBidirectional(Voulu.TYPE, Voulu.STREAM_CODEC, (p, ctx) -> {
            if (ctx.flow().isServerbound()) {
                ctx.finishCurrentTask(TACHE);
                return;
            }
            // même si les textures ne se chargent pas, on entre dans le monde
            ctx.enqueueWork(() -> changer.apply(p.voulu()).whenComplete((v, e) -> ctx.reply(p)));
        });
    }

    public static void taches(RegisterConfigurationTasksEvent event) {
        MinecraftServer serveur = ServerLifecycleHooks.getCurrentServer();
        if (serveur == null || !event.getListener().hasChannel(Voulu.TYPE)) return;
        event.register(new Tache(Carte.estHarlan(serveur.overworld().getChunkSource().getGenerator())));
    }
}
