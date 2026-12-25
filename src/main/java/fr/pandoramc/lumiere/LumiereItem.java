package fr.pandoramc.lumiere;

import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Lumière portable (lampe torche, bâton lumineux, briquet…) : clic droit pour l'allumer ou l'éteindre.
 * L'état est écrit sur l'objet, Minecraft l'envoie donc à tous les joueurs qui voient le porteur ;
 * chaque client en déduit la lumière (voir {@code client.LumiereClient}).
 */
public class LumiereItem extends Item {
    private static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, PandoraMC.MODID);
    private static final DeferredHolder<DataComponentType<?>, DataComponentType<Boolean>> ALLUME =
            COMPONENTS.registerComponentType("allume", b -> b.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));

    /**
     * @param force    lumière à la source, de 1 à 15
     * @param rayon    blocs éclairés autour du porteur
     * @param faisceau portée de la lampe dans la direction du regard, en blocs (0 = éclaire seulement autour)
     * @param flamme   s'éteint sous l'eau
     */
    public record Reglages(int force, float rayon, float faisceau, boolean flamme, String son) {}

    public final Reglages reglages;

    public LumiereItem(Properties properties, Reglages reglages) {
        super(properties);
        this.reglages = reglages;
    }

    public static LumiereItem creer(Properties props, JsonObject l) {
        Reglages r = new Reglages(l.get("force").getAsInt(), l.get("rayon").getAsFloat(), l.get("faisceau").getAsFloat(),
                l.get("flamme").getAsBoolean(), l.get("son").getAsString());
        return l.get("tete").getAsBoolean() ? new Frontale(props, r) : new LumiereItem(props, r);
    }

    public static void register(IEventBus modEventBus) {
        COMPONENTS.register(modEventBus);
        modEventBus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1").playToServer(Bascule.TYPE, Bascule.CODEC, (p, context) -> {
            ItemStack porte = context.player().getItemBySlot(EquipmentSlot.HEAD);
            if (porte.getItem() instanceof Frontale lampe && !context.player().isSpectator()) lampe.basculer(porte, context.player());
        }));
    }

    public static boolean allume(ItemStack stack) {
        return stack.getItem() instanceof LumiereItem && stack.getOrDefault(ALLUME.get(), false);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!basculer(stack, player)) return InteractionResultHolder.fail(stack);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);   // le bras bouge, vu par tous
    }

    /** Allume ou éteint. Faux si c'est impossible (une flamme sous l'eau). */
    boolean basculer(ItemStack stack, Player player) {
        boolean on = !allume(stack);
        if (on && reglages.flamme() && player.isEyeInFluid(FluidTags.WATER)) return false;
        if (on) stack.set(ALLUME.get(), true);
        else stack.remove(ALLUME.get());
        son(player, on);
        return true;
    }

    private void son(Player player, boolean on) {
        SoundEvent son = switch (reglages.son()) {
            case "flamme" -> on ? SoundEvents.FLINTANDSTEEL_USE : SoundEvents.CANDLE_EXTINGUISH;
            case "fusee" -> on ? SoundEvents.FIRECHARGE_USE : SoundEvents.FIRE_EXTINGUISH;
            case "baton" -> on ? SoundEvents.TURTLE_EGG_CRACK : SoundEvents.UI_BUTTON_CLICK.value();
            case "bocal" -> on ? SoundEvents.AMETHYST_BLOCK_CHIME : SoundEvents.GLASS_HIT;
            default -> on ? SoundEvents.STONE_BUTTON_CLICK_ON : SoundEvents.STONE_BUTTON_CLICK_OFF;
        };
        // Joué chez le porteur par son propre client, et envoyé aux autres par le serveur.
        player.level().playSound(player, player.getX(), player.getEyeY(), player.getZ(), son, SoundSource.PLAYERS, 0.4F, on ? 1.4F : 1.1F);
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (level.isClientSide || !reglages.flamme() || !allume(stack) || !entity.isEyeInFluid(FluidTags.WATER)) return;
        stack.remove(ALLUME.get());
        level.playSound(null, entity.blockPosition(), SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.3F, 1.6F);
    }

    /** Pas d'animation de changement d'objet quand on allume ou éteint. */
    @Override
    public boolean shouldCauseReequipAnimation(ItemStack avant, ItemStack apres, boolean autreCase) {
        return autreCase || !avant.is(apres.getItem());
    }

    /** Lampe frontale : Maj + clic droit pour la mettre sur la tête, puis une touche pour l'allumer. */
    public static class Frontale extends LumiereItem implements Equipable {
        Frontale(Properties properties, Reglages reglages) {
            super(properties, reglages);
        }

        @Override
        public EquipmentSlot getEquipmentSlot() {
            return EquipmentSlot.HEAD;
        }

        @Override
        public Holder<SoundEvent> getEquipSound() {
            return SoundEvents.ARMOR_EQUIP_LEATHER;
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            return player.isSecondaryUseActive() ? swapWithEquipmentSlot(this, level, player, hand) : super.use(level, player, hand);
        }
    }

    /** Touche de la lampe frontale portée. */
    public record Bascule() implements CustomPacketPayload {
        public static final Type<Bascule> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "lampe_frontale"));
        static final StreamCodec<RegistryFriendlyByteBuf, Bascule> CODEC = StreamCodec.unit(new Bascule());

        @Override
        public Type<Bascule> type() {
            return TYPE;
        }
    }
}
