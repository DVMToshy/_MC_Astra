package fr.pandoramc.staff;

import java.util.function.Supplier;

import com.mojang.serialization.Codec;

import fr.pandoramc.PandoraMC;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Grade du staff de chaque joueur (gardé avec le joueur), envoyé à son client pour le menu F6.
 * Un OP sans grade est vu comme administrateur.
 */
public final class Staff {
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, PandoraMC.MODID);

    public static final Supplier<AttachmentType<String>> GRADE = ATTACHMENTS.register("grade",
            () -> AttachmentType.builder(() -> Grade.AUCUN.id()).serialize(Codec.STRING).copyOnDeath().build());

    private Staff() {}

    public static void register(IEventBus modEventBus) {
        ATTACHMENTS.register(modEventBus);
    }

    public static Grade get(ServerPlayer player) {
        return Grade.byId(player.getData(GRADE));
    }

    public static void set(ServerPlayer player, Grade grade) {
        player.setData(GRADE, grade.id());
        sync(player);
    }

    /** Grade affiché : celui du joueur, ou administrateur pour un OP sans grade. */
    public static Grade shown(ServerPlayer player) {
        Grade grade = get(player);
        return grade == Grade.AUCUN && player.hasPermissions(2) ? Grade.ADMINISTRATEUR : grade;
    }

    public static void sync(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new GradePayload(shown(player).id()));
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sync(player);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sync(player);
    }
}
