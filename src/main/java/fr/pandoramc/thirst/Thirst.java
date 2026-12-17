package fr.pandoramc.thirst;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Supplier;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.serialization.Codec;

import fr.pandoramc.Config;
import fr.pandoramc.PandoraMC;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Soif : une barre de 20 points (10 gouttes) au-dessus de la faim.
 * Elle descend toute seule (plus vite en courant) et remonte en buvant.
 * À 0 : lenteur, plus de sprint, puis perte de vie comme quand on meurt de faim.
 */
public final class Thirst {
    public static final int MAX = 20;

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, PandoraMC.MODID);

    /** Points de soif du joueur. Pas copié à la mort : on réapparaît avec la barre pleine. */
    public static final Supplier<AttachmentType<Integer>> LEVEL = ATTACHMENTS.register("soif",
            () -> AttachmentType.builder(() -> MAX).serialize(Codec.INT).build());

    /** Soif rendue par les items de la plateforme (champ food.thirst). */
    private static final Map<String, Integer> CONTENT = new HashMap<>();
    /** Fraction de point déjà perdue, et dernier niveau envoyé au client. */
    private static final Map<Player, Double> DRAIN = new WeakHashMap<>();
    private static final Map<Player, Integer> SENT = new WeakHashMap<>();
    private static final Map<Player, Integer> STARVE = new WeakHashMap<>();

    /** Côté client : soif du joueur local. */
    public static int clientLevel = MAX;

    public record Payload(int level) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "soif"));
        public static final StreamCodec<FriendlyByteBuf, Payload> STREAM_CODEC =
                ByteBufCodecs.VAR_INT.map(Payload::new, Payload::level).cast();

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private Thirst() {}

    public static void register(IEventBus modEventBus) {
        ATTACHMENTS.register(modEventBus);
        modEventBus.addListener(Thirst::registerPayloads);
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Payload.TYPE, Payload.STREAM_CODEC, Thirst::handle);
    }

    private static void handle(Payload payload, IPayloadContext context) {
        context.enqueueWork(() -> clientLevel = payload.level());
    }

    /** Appelé par ContentItems pour chaque item de la plateforme qui rend de la soif. */
    public static void setContent(String itemId, int points) {
        CONTENT.put(itemId, points);
    }

    public static int get(Player player) {
        return player.getData(LEVEL);
    }

    public static void set(Player player, int level) {
        player.setData(LEVEL, Math.max(0, Math.min(MAX, level)));
    }

    /** Points de soif rendus quand on finit de boire/manger cet item. */
    public static int pointsFor(ItemStack stack) {
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (PandoraMC.MODID.equals(key.getNamespace())) return CONTENT.getOrDefault(key.getPath(), 0);
        if (stack.is(Items.POTION)) return 6;          // bouteille d'eau / potion de Minecraft
        if (stack.is(Items.MILK_BUCKET)) return 6;
        if (stack.is(Items.HONEY_BOTTLE)) return 2;
        if (stack.is(Items.MELON_SLICE)) return 1;
        if (stack.is(Items.MUSHROOM_STEW) || stack.is(Items.BEETROOT_SOUP)
                || stack.is(Items.RABBIT_STEW) || stack.is(Items.SUSPICIOUS_STEW)) return 2;
        return 0;
    }

    @SubscribeEvent
    public static void onDrink(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        int points = pointsFor(event.getItem());
        if (points > 0) set(player, get(player) + points);
    }

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!Config.THIRST_ENABLED.get() || !fr.pandoramc.food.FoodSettings.get().water()) {
            sync(player, MAX);
            return;
        }
        int level = get(player);
        if (player.isCreative() || player.isSpectator()) {
            sync(player, level);
            return;
        }
        if (player.level().getDifficulty() == Difficulty.PEACEFUL) {
            if (level < MAX && player.tickCount % 10 == 0) set(player, ++level);
        } else if (level > 0) {
            // Pleine → vide en X minutes (Systèmes › Nourriture › Eau, sinon la config), plus vite en courant.
            double perTick = MAX / (fr.pandoramc.food.FoodSettings.waterMinutes() * 1200.0);
            if (player.isSprinting()) perTick *= fr.pandoramc.food.FoodSettings.get().waterSprint();
            double drain = DRAIN.getOrDefault(player, 0.0) + perTick;
            if (drain >= 1) {
                drain -= 1;
                set(player, --level);
            }
            DRAIN.put(player, drain);
        }

        if (level == 0 && player.level().getDifficulty() != Difficulty.PEACEFUL) {
            if (player.tickCount % 40 == 0) {
                player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 0, false, false, true));
            }
            player.setSprinting(false);
            // Comme la faim : 1 dégât toutes les 4 s (facile : jusqu'à 5 cœurs, normal : jusqu'à ½ cœur, difficile : jusqu'à la mort).
            int timer = STARVE.getOrDefault(player, 0) + 1;
            if (timer >= 80) {
                timer = 0;
                Difficulty d = player.level().getDifficulty();
                if (player.getHealth() > 10.0F || d == Difficulty.HARD || (player.getHealth() > 1.0F && d == Difficulty.NORMAL)) {
                    player.hurt(player.damageSources().starve(), 1.0F);
                }
            }
            STARVE.put(player, timer);
        } else {
            STARVE.remove(player);
        }
        sync(player, level);
    }

    private static void sync(ServerPlayer player, int level) {
        Integer sent = SENT.get(player);
        if (sent != null && sent == level) return;
        SENT.put(player, level);
        PacketDistributor.sendToPlayer(player, new Payload(level));
    }

    @SubscribeEvent
    public static void onCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("soif")
                .requires(source -> source.hasPermission(2))
                .then(Commands.argument("valeur", IntegerArgumentType.integer(0, MAX))
                        .executes(ctx -> {
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            return setByCommand(ctx.getSource(), player, IntegerArgumentType.getInteger(ctx, "valeur"));
                        })
                        .then(Commands.argument("joueur", EntityArgument.player())
                                .executes(ctx -> setByCommand(ctx.getSource(), EntityArgument.getPlayer(ctx, "joueur"),
                                        IntegerArgumentType.getInteger(ctx, "valeur"))))));
    }

    private static int setByCommand(net.minecraft.commands.CommandSourceStack source, ServerPlayer player, int value) {
        set(player, value);
        source.sendSuccess(() -> Component.literal("Soif de " + player.getName().getString() + " : " + value + "/" + MAX), true);
        return 1;
    }
}
