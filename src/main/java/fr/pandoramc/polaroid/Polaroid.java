package fr.pandoramc.polaroid;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import fr.pandoramc.PandoraMC;
import net.minecraft.Util;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import io.netty.buffer.ByteBuf;

/**
 * Appareil photo instantané : le joueur vise (client.ViseurPolaroid), son client envoie l'image vue, le serveur la vérifie, la range
 * dans le dossier du monde (pandoramc/polaroid) et la photo sort de l'appareil. L'objet « photo » ne porte que le numéro de l'image :
 * chaque client demande l'image au serveur la première fois qu'il la voit (client.Images).
 */
public final class Polaroid {
    /** Côté de l'image, en pixels, et son poids maximal : elle tient dans un seul paquet (limite de Minecraft : 32 767 octets). */
    public static final int COTE = 192, MAX_OCTETS = 30_000;
    /** Durée de sortie de la photo, puis temps qu'elle met à apparaître, en ticks. */
    public static final int SORTIE_TICKS = 60, REVELATION = 200;
    /** Images qu'un joueur peut demander par seconde. */
    private static final int DEMANDES = 40;

    /**
     * @param image numéro de l'image (16 chiffres hexadécimaux)
     * @param prise temps du monde au moment de la photo : elle apparaît peu à peu ensuite
     */
    public record Photo(String image, String auteur, long prise) {
        public static final Codec<Photo> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("image").forGetter(Photo::image), Codec.STRING.optionalFieldOf("auteur", "").forGetter(Photo::auteur),
                Codec.LONG.optionalFieldOf("prise", 0L).forGetter(Photo::prise)).apply(i, Photo::new));
        public static final StreamCodec<ByteBuf, Photo> RESEAU = StreamCodec.composite(ByteBufCodecs.stringUtf8(32), Photo::image,
                ByteBufCodecs.stringUtf8(64), Photo::auteur, ByteBufCodecs.VAR_LONG, Photo::prise, Photo::new);

        /** De 0 (toute sombre) à 1 (révélée). */
        public float revelee(long temps, float partiel) {
            return Math.clamp((temps - prise + partiel) / REVELATION, 0F, 1F);
        }
    }

    private static final DeferredRegister.DataComponents COMPONENTS = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, PandoraMC.MODID);
    /** La photo de cet objet ; sur l'appareil, celle qui est en train de sortir. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Photo>> PHOTO =
            COMPONENTS.registerComponentType("photo_instantanee", b -> b.persistent(Photo.CODEC).networkSynchronized(Photo.RESEAU));
    /** L'appareil est à l'œil (les autres joueurs voient la pose). */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Boolean>> VISE =
            COMPONENTS.registerComponentType("vise", b -> b.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));
    /** Une photo sort de l'appareil depuis ce moment (temps du monde). */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Long>> SORTIE =
            COMPONENTS.registerComponentType("sortie_photo", b -> b.persistent(Codec.LONG).networkSynchronized(ByteBufCodecs.VAR_LONG));

    private Polaroid() {}

    // ---------------------------------------------------------------- réseau

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String nom) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "polaroid_" + nom));
    }

    /** Client → serveur : je porte l'appareil à l'œil, ou je le baisse. */
    public record ViserPayload(boolean vise) implements CustomPacketPayload {
        public static final Type<ViserPayload> TYPE = Polaroid.type("viser");
        public static final StreamCodec<ByteBuf, ViserPayload> CODEC = ByteBufCodecs.BOOL.map(ViserPayload::new, ViserPayload::vise);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : la photo que je viens de prendre. */
    public record PrendrePayload(byte[] jpeg) implements CustomPacketPayload {
        public static final Type<PrendrePayload> TYPE = Polaroid.type("prendre");
        public static final StreamCodec<ByteBuf, PrendrePayload> CODEC = ByteBufCodecs.byteArray(MAX_OCTETS).map(PrendrePayload::new, PrendrePayload::jpeg);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : envoie-moi cette image. */
    public record DemandePayload(String image) implements CustomPacketPayload {
        public static final Type<DemandePayload> TYPE = Polaroid.type("demande");
        public static final StreamCodec<ByteBuf, DemandePayload> CODEC = ByteBufCodecs.stringUtf8(32).map(DemandePayload::new, DemandePayload::image);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : une image (vide : elle n'existe plus). */
    public record ImagePayload(String image, byte[] jpeg) implements CustomPacketPayload {
        public static final Type<ImagePayload> TYPE = Polaroid.type("image");
        public static final StreamCodec<ByteBuf, ImagePayload> CODEC = StreamCodec.composite(ByteBufCodecs.stringUtf8(32), ImagePayload::image,
                ByteBufCodecs.byteArray(MAX_OCTETS), ImagePayload::jpeg, ImagePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(IEventBus modEventBus) {
        COMPONENTS.register(modEventBus);
        modEventBus.addListener((RegisterPayloadHandlersEvent event) -> {
            PayloadRegistrar r = event.registrar("1");
            r.playToServer(ViserPayload.TYPE, ViserPayload.CODEC, (p, c) -> c.enqueueWork(() -> viser(c, p.vise())));
            r.playToServer(PrendrePayload.TYPE, PrendrePayload.CODEC, (p, c) -> c.enqueueWork(() -> prendre(c, p.jpeg())));
            r.playToServer(DemandePayload.TYPE, DemandePayload.CODEC, (p, c) -> c.enqueueWork(() -> demander(c, p.image())));
            r.playToClient(ImagePayload.TYPE, ImagePayload.CODEC, (p, c) -> c.enqueueWork(() -> fr.pandoramc.polaroid.client.Images.recue(p)));
        });
    }

    // ---------------------------------------------------------------- serveur

    /** L'appareil que ce joueur tient (main principale d'abord), ou vide. */
    public static ItemStack appareil(net.minecraft.world.entity.LivingEntity joueur) {
        for (InteractionHand h : InteractionHand.values()) if (joueur.getItemInHand(h).getItem() instanceof PolaroidItem) return joueur.getItemInHand(h);
        return ItemStack.EMPTY;
    }

    private static void viser(IPayloadContext c, boolean vise) {
        ItemStack a = appareil(c.player());
        if (a.isEmpty() || c.player().isSpectator()) return;
        if (vise && !a.has(SORTIE.get())) a.set(VISE.get(), true);
        else a.remove(VISE.get());
    }

    private static void prendre(IPayloadContext c, byte[] jpeg) {
        if (!(c.player() instanceof ServerPlayer p) || p.isSpectator() || !p.isAlive()) return;
        ItemStack a = appareil(p);
        // Une photo à la fois : tant que la précédente sort, le déclencheur est bloqué.
        if (a.isEmpty() || a.has(SORTIE.get()) || !a.has(VISE.get())) return;
        ServerLevel level = p.serverLevel();
        String id = String.format("%016x", UUID.randomUUID().getMostSignificantBits());
        a.remove(VISE.get());
        a.set(SORTIE.get(), level.getGameTime());
        a.set(PHOTO.get(), new Photo(id, fr.pandoramc.carnet.Carnet.rpName(p), level.getGameTime() + SORTIE_TICKS / 2));
        Vec3 o = p.getEyePosition().add(p.getLookAngle().scale(0.6));
        level.sendParticles(ParticleTypes.FLASH, o.x, o.y + 0.1, o.z, 1, 0, 0, 0, 0);
        level.playSound(null, o.x, o.y, o.z, SoundEvents.SPYGLASS_USE, SoundSource.PLAYERS, 1F, 1.5F);
        level.playSound(null, o.x, o.y, o.z, SoundEvents.CROSSBOW_LOADING_MIDDLE.value(), SoundSource.PLAYERS, 0.7F, 0.7F);
        MinecraftServer server = p.server;
        Util.ioPool().execute(() -> {
            if (!estPhoto(jpeg)) {
                PandoraMC.LOGGER.warn("PandoraMC : photo instantanée refusée ({} octets)", jpeg.length);
                return;
            }
            try {
                Path f = fichier(server, id);
                Files.createDirectories(f.getParent());
                Files.write(f, jpeg);
            } catch (IOException e) {
                PandoraMC.LOGGER.error("PandoraMC : photo instantanée impossible à enregistrer", e);
            }
        });
    }

    /** Vérifie que c'est bien une image JPEG de la bonne taille (lue dans l'en-tête avant de décoder). */
    private static boolean estPhoto(byte[] jpeg) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(jpeg))) {
            Iterator<ImageReader> lecteurs = ImageIO.getImageReadersByFormatName("jpeg");
            if (!lecteurs.hasNext()) return false;
            ImageReader r = lecteurs.next();
            try {
                r.setInput(in, true, true);
                if (r.getWidth(0) != COTE || r.getHeight(0) != COTE) return false;
                BufferedImage image = r.read(0);
                return image != null;
            } finally {
                r.dispose();
            }
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    @Nullable
    private static Path fichier(MinecraftServer server, String id) {
        return id.matches("[0-9a-f]{16}") ? server.getWorldPath(LevelResource.ROOT).resolve("pandoramc").resolve("polaroid").resolve(id + ".jpg") : null;
    }

    /** Joueur → { seconde en cours, demandes faites dans cette seconde }. */
    private static final Map<UUID, long[]> COMPTE = new HashMap<>();

    private static void demander(IPayloadContext c, String id) {
        if (!(c.player() instanceof ServerPlayer p)) return;
        Path f = fichier(p.server, id);
        if (f == null) return;
        long s = Util.getMillis() / 1000;
        long[] n = COMPTE.computeIfAbsent(p.getUUID(), u -> new long[2]);
        if (n[0] != s) {
            n[0] = s;
            n[1] = 0;
        }
        if (n[1]++ >= DEMANDES) return;   // le client redemandera
        Util.ioPool().execute(() -> {
            byte[] jpeg = new byte[0];
            try {
                if (Files.isRegularFile(f) && Files.size(f) <= MAX_OCTETS) jpeg = Files.readAllBytes(f);
            } catch (IOException e) {
                PandoraMC.LOGGER.warn("PandoraMC : photo instantanée {} illisible", id, e);
            }
            PacketDistributor.sendToPlayer(p, new ImagePayload(id, jpeg));
        });
    }

    @SubscribeEvent
    public static void surDepart(PlayerEvent.PlayerLoggedOutEvent event) {
        COMPTE.remove(event.getEntity().getUUID());
        ItemStack a = appareil(event.getEntity());
        if (!a.isEmpty()) a.remove(VISE.get());
    }

    @SubscribeEvent
    public static void surArret(ServerStoppedEvent event) {
        COMPTE.clear();
    }
}
