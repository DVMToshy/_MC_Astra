package fr.pandoramc.lumiere;

import java.util.List;

import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;

import fr.pandoramc.PandoraMC;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Lumière portable (lampe torche, bâton lumineux, briquet…) : clic droit pour l'allumer ou l'éteindre.
 * L'état est écrit sur l'objet, Minecraft l'envoie donc à tous les joueurs qui voient le porteur ;
 * chaque client en déduit la lumière (voir {@code client.LumiereClient}).
 * Allumée, elle s'use tant qu'un joueur la porte ou qu'elle est au sol ; rangée dans un coffre ou un sac, elle ne s'use pas.
 */
public class LumiereItem extends Item {
    private static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, PandoraMC.MODID);
    private static final DeferredHolder<DataComponentType<?>, DataComponentType<Boolean>> ALLUME =
            COMPONENTS.registerComponentType("allume", b -> b.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));
    /** Temps d'éclairage restant, en ticks. Absent : pleine. */
    private static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> RESTE =
            COMPONENTS.registerComponentType("lumiere_reste", b -> b.persistent(Codec.INT).networkSynchronized(ByteBufCodecs.VAR_INT));
    private static final int SECONDE = 20, MINUTE = 60 * SECONDE;

    /**
     * @param force    lumière à la source, de 1 à 15
     * @param rayon    blocs éclairés autour du porteur
     * @param faisceau portée de la lampe dans la direction du regard, en blocs (0 = éclaire seulement autour)
     * @param flamme   s'éteint sous l'eau
     * @param duree    temps d'éclairage quand elle est pleine, en ticks (0 = sans fin)
     * @param recharge item qui la remplit ("" = aucun)
     * @param jetable  disparaît une fois épuisée
     * @param definitif ne s'éteint plus une fois allumée
     * @param manivelle se recharge à la main (Maj + clic droit)
     */
    public record Reglages(int force, float rayon, float faisceau, boolean flamme, String son,
                           int duree, String recharge, boolean jetable, boolean definitif, boolean manivelle) {}

    public final Reglages reglages;

    public LumiereItem(Properties properties, Reglages reglages) {
        super(properties);
        this.reglages = reglages;
    }

    public static LumiereItem creer(Properties props, JsonObject l) {
        Reglages r = new Reglages(l.get("force").getAsInt(), l.get("rayon").getAsFloat(), l.get("faisceau").getAsFloat(),
                l.get("flamme").getAsBoolean(), l.get("son").getAsString(),
                Math.round(l.get("duree").getAsFloat() * MINUTE), l.get("recharge").getAsString(), l.get("jetable").getAsBoolean(),
                l.get("definitif").getAsBoolean(), l.get("manivelle").getAsBoolean());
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
        if (reglages.manivelle() && player.isSecondaryUseActive()) return tourner(stack, level, player);
        if (!basculer(stack, player)) return InteractionResultHolder.fail(stack);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);   // le bras bouge, vu par tous
    }

    /** Un tour de manivelle : un dixième de la charge. */
    private InteractionResultHolder<ItemStack> tourner(ItemStack stack, Level level, Player player) {
        if (reste(stack) >= reglages.duree()) return InteractionResultHolder.fail(stack);
        remettre(stack, reste(stack) + reglages.duree() / 10);
        player.getCooldowns().addCooldown(this, 8);
        level.playSound(player, player.getX(), player.getEyeY(), player.getZ(), SoundEvents.SPYGLASS_USE, SoundSource.PLAYERS, 0.6F, 0.7F);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    /**
     * Allume ou éteint ; une lumière vide prend d'abord une recharge dans l'inventaire. Faux si c'est impossible :
     * flamme sous l'eau, plus rien pour la remplir, ou lumière qui ne s'éteint pas.
     */
    boolean basculer(ItemStack stack, Player player) {
        boolean on = !allume(stack);
        if (!on && reglages.definitif()) return false;
        if (on && reglages.flamme() && player.isEyeInFluid(FluidTags.WATER)) return false;
        if (on && reglages.duree() > 0 && reste(stack) <= 0 && !recharger(stack, player)) return false;
        if (on) stack.set(ALLUME.get(), true);
        else stack.remove(ALLUME.get());
        son(player, on);
        return true;
    }

    // ---------------------------------------------------------------- durée et recharge

    private int reste(ItemStack stack) {
        return Mth.clamp(stack.getOrDefault(RESTE.get(), reglages.duree()), 0, reglages.duree());
    }

    private void remettre(ItemStack stack, int reste) {
        if (reste >= reglages.duree()) stack.remove(RESTE.get());
        else stack.set(RESTE.get(), Math.max(0, reste));
    }

    /** Force de la lumière : elle faiblit quand il ne reste presque plus rien. */
    public float force(ItemStack stack) {
        return reglages.duree() > 0 && reste(stack) < reglages.duree() / 10 ? reglages.force() * 0.75F : reglages.force();
    }

    private Item itemRecharge() {
        if (reglages.recharge().isEmpty()) return null;
        String id = reglages.recharge();
        return BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id.contains(":") ? id : PandoraMC.MODID + ":" + id)).orElse(null);
    }

    /** Le nom des items de la plateforme est écrit sur l'objet, pas dans les fichiers de langue. */
    private static String nom(Item item) {
        return new ItemStack(item).getHoverName().getString();
    }

    /** Remplit avec une recharge prise dans l'inventaire du joueur (gratuit en créatif). */
    private boolean recharger(ItemStack stack, Player player) {
        Item recharge = itemRecharge();
        if (recharge == null) {
            dire(player, reglages.manivelle() ? "Vide : Maj + clic droit pour tourner la manivelle" : reglages.definitif() ? "Tout est consommé : impossible à rallumer" : "Il n'en reste plus rien");
            return false;
        }
        if (!player.hasInfiniteMaterials()) {
            ItemStack prise = ItemStack.EMPTY;
            for (int i = 0; i < player.getInventory().getContainerSize() && prise.isEmpty(); i++) {
                if (player.getInventory().getItem(i).is(recharge)) prise = player.getInventory().getItem(i);
            }
            if (prise.isEmpty()) {
                dire(player, "Vide. Pour la remplir : " + nom(recharge));
                return false;
            }
            prise.shrink(1);
        }
        remettre(stack, reglages.duree());
        dire(player, "Rechargée : " + nom(recharge));
        return true;
    }

    private static void dire(Player player, String texte) {
        if (!player.level().isClientSide) player.displayClientMessage(Component.literal(texte), true);
    }

    /** Clic avec la recharge tenue par la souris, dans l'inventaire : remplit avant que ce soit vide. */
    @Override
    public boolean overrideOtherStackedOnMe(ItemStack stack, ItemStack autre, Slot slot, ClickAction action, Player player, SlotAccess access) {
        if (reglages.duree() <= 0 || autre.isEmpty() || !autre.is(itemRecharge()) || !slot.allowModification(player)) return false;
        if (reste(stack) >= reglages.duree()) return false;
        autre.shrink(1);
        remettre(stack, reglages.duree());
        player.playSound(SoundEvents.STONE_BUTTON_CLICK_ON, 0.4F, 1.2F);
        return true;
    }

    /** Use la lumière. Vrai si elle vient de s'épuiser. */
    private boolean user(ItemStack stack, int ticks) {
        remettre(stack, reste(stack) - ticks);
        if (reste(stack) > 0) return false;
        stack.remove(ALLUME.get());
        return true;
    }

    @Override
    public boolean onEntityItemUpdate(ItemStack stack, ItemEntity sol) {
        if (sol.level().isClientSide || reglages.duree() <= 0 || !allume(stack) || sol.tickCount % (5 * SECONDE) != 0) return false;
        ItemStack apres = stack.copy();   // une nouvelle pile, sinon les joueurs ne reçoivent pas le changement
        if (user(apres, 5 * SECONDE) && reglages.jetable()) sol.discard();
        else sol.setItem(apres);
        return false;
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return reglages.duree() > 0 && reste(stack) < reglages.duree();
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return Mth.ceil(13F * reste(stack) / reglages.duree());
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return Mth.hsvToRgb(0.33F * reste(stack) / reglages.duree(), 0.85F, 0.95F);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lignes, TooltipFlag flag) {
        super.appendHoverText(stack, context, lignes, flag);
        if (reglages.duree() <= 0) return;
        int reste = reste(stack);
        if (reste <= 0 && reglages.definitif()) {
            lignes.add(Component.literal("Éclairage : consommé").withStyle(ChatFormatting.RED));
            return;
        }
        String temps = reste <= 0 ? "vide" : reste < MINUTE ? "moins d'une minute" : Math.round(reste / (float) MINUTE) + " min";
        lignes.add(Component.literal("Éclairage restant : " + temps).withStyle(reste < reglages.duree() / 10 ? ChatFormatting.RED : ChatFormatting.YELLOW));
        Item recharge = itemRecharge();
        if (recharge != null) lignes.add(Component.literal("Recharge : ").append(nom(recharge)).withStyle(ChatFormatting.GRAY));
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
        if (level.isClientSide || !allume(stack)) return;
        if (reglages.duree() > 0 && level.getGameTime() % SECONDE == 0 && user(stack, SECONDE)) {
            if (entity instanceof Player player) dire(player, stack.getHoverName().getString() + " : il n'en reste plus rien");
            level.playSound(null, entity.blockPosition(), SoundEvents.CANDLE_EXTINGUISH, SoundSource.PLAYERS, 0.5F, 0.8F);
            if (reglages.jetable()) stack.shrink(1);
            return;
        }
        if (!reglages.flamme() || !entity.isEyeInFluid(FluidTags.WATER)) return;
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
