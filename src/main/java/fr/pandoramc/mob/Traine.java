package fr.pandoramc.mob;

import java.util.List;

import fr.pandoramc.PandoraMC;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import io.netty.buffer.ByteBuf;

/**
 * La traînée du {@link Fossoyeur} : il saute sur les jambes du joueur, le fait tomber et le tire en reculant sur
 * plusieurs blocs. Le joueur se libère en donnant des coups de pied, une jambe après l'autre. Au bout du trajet, le
 * monstre le secoue, le mord et le lâche.
 */
public final class Traine {
    /** Ce que fait le monstre : rien, il saute sur les jambes, il traîne, il secoue sa proie au bout, il a reçu un coup de pied. */
    public static final int RIEN = 0, SAISIE = 1, TIRE = 2, SECOUE = 3, REPOUSSE = 4;
    /** Durée des étapes, en ticks, et moment où la gueule se referme sur les jambes. */
    static final int SAISIE_TICKS = 12, SAISIE_PRISE = 8, SECOUE_TICKS = 24, SECOUE_MORSURE = 14, REPOUSSE_TICKS = 26;
    /** Distance entre le milieu du monstre et la tête du joueur couché, en blocs. */
    static final double DISTANCE = 2.62;
    /** Temps que met le joueur à tomber, en ticks. */
    public static final int CHUTE = 7;
    /** Ce que perd l'effort du joueur chaque seconde, en coups de pied. */
    static final float RELACHE = 0.8F;

    /** Début des clés de ses réglages dans le système Mob. */
    public static final String CLE = "traine_";
    static final List<Mobs.Stat> REGLAGES = List.of(
            // 0 % = il ne traîne jamais.
            new Mobs.Stat(CLE + "chance", "Chance d'attraper", "%", 0, 100, 25, 1),
            new Mobs.Stat(CLE + "delai", "Délai entre deux", "s", 0, 600, 15, 1),
            new Mobs.Stat(CLE + "blocs", "Distance traînée", "blocs", 2, 60, 10, 1),
            new Mobs.Stat(CLE + "vitesse", "Vitesse", "blocs/s", 5, 50, 28, 10),
            new Mobs.Stat(CLE + "degats", "Dégâts en traînant", "PV/s", 0, 40, 1, 1),
            new Mobs.Stat(CLE + "coups", "Coups pour se libérer", "", 3, 60, 10, 1));

    private Traine() {}

    /** Client → serveur : le joueur traîné donne un coup de pied (jambe gauche ou droite) ; sous une {@link Maree}, il se débat. */
    public record CoupPayload(boolean droite) implements CustomPacketPayload {
        public static final Type<CoupPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "traine_coup"));
        public static final StreamCodec<ByteBuf, CoupPayload> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.BOOL, CoupPayload::droite, CoupPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(CoupPayload.TYPE, CoupPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player().getVehicle() instanceof Fossoyeur f) f.coupDePied(ctx.player(), p.droite());
            else if (ctx.player() instanceof net.minecraft.server.level.ServerPlayer joueur) Maree.geste(joueur, p.droite());
        }));
    }

    /** S'accroupir ne libère pas : il faut se débattre. */
    static void onMount(EntityMountEvent event) {
        if (event.isDismounting() && !event.getLevel().isClientSide()
                && event.getEntityBeingMounted() instanceof Fossoyeur f && f.tient(event.getEntityMounting())) event.setCanceled(true);
    }

    /** Se déconnecter ne sauve pas : le joueur reçoit la morsure de la fin. */
    static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        Player player = event.getEntity();
        if (player.getVehicle() instanceof Fossoyeur f && f.tient(player)) f.finir(true);
    }
}
