package fr.pandoramc.assise;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Chaises et lits du décor ("siege" dans le JSON du bloc) : clic droit pour s'asseoir ou s'allonger, accroupi pour se lever. */
public final class Assises {
    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, PandoraMC.MODID);

    /** Entité invisible qui porte le joueur ; jamais enregistrée dans le monde. */
    public static final DeferredHolder<EntityType<?>, EntityType<Assise>> ASSISE = ENTITIES.register("assise",
            () -> EntityType.Builder.<Assise>of(Assise::new, MobCategory.MISC).sized(0.01F, 0.01F).noSave().noSummon().fireImmune()
                    .clientTrackingRange(8).updateInterval(20).build("assise"));

    private Assises() {}

    public static void register(IEventBus modBus) {
        ENTITIES.register(modBus);
        NeoForge.EVENT_BUS.register(Assises.class);
    }

    /**
     * Installe le joueur (côté serveur).
     * at = dessus de l'assise, ou haut de la tête sur le matelas ; yaw = direction de l'avant du bloc.
     */
    public static void installer(Level level, BlockPos pos, Player player, Vec3 at, float yaw, boolean allonge) {
        if (player.isPassenger() || player.isSpectator()) return;
        if (!libre(level, at)) {
            player.displayClientMessage(Component.literal("Déjà occupé"), true);
            return;
        }
        Assise assise = new Assise(ASSISE.get(), level);
        assise.preparer(pos, at, yaw, allonge, player.position());
        level.addFreshEntity(assise);
        if (!player.startRiding(assise)) {
            assise.discard();
            return;
        }
        player.displayClientMessage(Component.literal(allonge ? "Accroupis-toi pour te relever" : "Accroupis-toi pour te lever"), true);
    }

    /** Personne à cette place (les places d'un même meuble sont à au moins 0,65 bloc l'une de l'autre). */
    public static boolean libre(Level level, Vec3 at) {
        return level.getEntitiesOfClass(Assise.class, AABB.ofSize(at, 1.2, 1.2, 1.2), Assise::isVehicle).isEmpty();
    }

    /** Le meuble à cet endroit est repris : celui qui est dessus se lève. */
    public static void lever(Level level, Vec3 at) {
        level.getEntitiesOfClass(Assise.class, AABB.ofSize(at, 1.2, 1.2, 1.2)).forEach(net.minecraft.world.entity.Entity::ejectPassengers);
    }

    /** Un joueur qui se déconnecte se lève d'abord : il revient à côté du meuble, pas dedans. */
    @SubscribeEvent
    static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && player.getVehicle() instanceof Assise) player.stopRiding();
    }
}
