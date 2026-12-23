package fr.pandoramc.labo;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.PandoraMC;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** Dégâts d'une étape ratée autour de la machine : flaque qui fait glisser, ou fumée toxique. */
public final class Nappes {
    public static final int FLAQUE = 0, FUMEE = 1;
    public static final double RAYON = 3;

    private record Nappe(ResourceKey<Level> monde, Vec3 centre, int sorte, long fin) {}

    private static final List<Nappe> NAPPES = new ArrayList<>();

    /** Serveur → client : une nappe apparaît, pour l'affichage et la glissade. */
    public record Pose(BlockPos pos, int sorte, int ticks) implements CustomPacketPayload {
        public static final Type<Pose> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "labo_nappe"));
        public static final StreamCodec<ByteBuf, Pose> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Pose::pos,
                ByteBufCodecs.VAR_INT, Pose::sorte, ByteBufCodecs.VAR_INT, Pose::ticks, Pose::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private Nappes() {}

    static void poser(ServerLevel level, BlockPos pos, int sorte, int secondes) {
        if (secondes <= 0) return;
        NAPPES.add(new Nappe(level.dimension(), Vec3.atCenterOf(pos), sorte, level.getGameTime() + secondes * 20L));
        PacketDistributor.sendToPlayersTrackingChunk(level, new net.minecraft.world.level.ChunkPos(pos), new Pose(pos, sorte, secondes * 20));
    }

    /** Une fois par seconde : la fumée empoisonne ceux qui restent dedans (sans tuer). */
    static void tick(ServerLevel level) {
        NAPPES.removeIf(n -> n.monde.equals(level.dimension()) && level.getGameTime() > n.fin);
        for (Nappe n : NAPPES) {
            if (n.sorte != FUMEE || !n.monde.equals(level.dimension())) continue;
            for (ServerPlayer p : level.players()) {
                if (p.isCreative() || p.isSpectator() || p.position().distanceToSqr(n.centre) > RAYON * RAYON) continue;
                p.addEffect(new MobEffectInstance(MobEffects.POISON, 60, 0, false, false, true));
                p.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 40, 0, false, false, false));
            }
        }
    }

    static void vider() {
        NAPPES.clear();
    }
}
