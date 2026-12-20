package fr.pandoramc.carburant;

import com.google.gson.JsonObject;
import com.mojang.serialization.MapCodec;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Source de carburant du métro (content/blocks/*.json, champ "carburant") :
 * - draisine : clic droit = ouvre / ferme la trappe du réservoir ; trappe ouverte + pompe à main en main
 *   + un jerrican vide sur soi = mini-jeu de pompage, le jerrican vide devient un jerrican plein (20 L) ;
 * - cuve du dépôt : jerrican vide en main = mini-jeu de la vanne ;
 * - jerrican posé : clic droit main vide = on le ramasse (l'item donné par "ramasser").
 * La réserve de chaque bloc baisse de 20 L par jerrican et remonte lentement (voir Pompage.Reserves).
 */
public class FuelSourceBlock extends ContentBlock implements FuelSource {
    private final ResourceLocation ferme, ouvert, outil, ramasser;
    private final boolean open;
    private final int reserve;
    private final double recharge;
    private final MapCodec<FuelSourceBlock> codec;

    public FuelSourceBlock(Properties properties, double[][] boxes, ResourceLocation ferme, ResourceLocation ouvert, boolean open,
                           ResourceLocation outil, ResourceLocation ramasser, int reserve, double recharge) {
        super(properties, boxes);
        this.ferme = ferme;
        this.ouvert = ouvert;
        this.open = open;
        this.outil = outil;
        this.ramasser = ramasser;
        this.reserve = reserve;
        this.recharge = recharge;
        this.codec = simpleCodec(p -> new FuelSourceBlock(p, boxes, ferme, ouvert, open, outil, ramasser, reserve, recharge));
    }

    /** Cuve de deux blocs de haut ("tall" dans le JSON généré) : pas de trappe ni de ramassage, seulement la vanne. */
    public static ContentBlock fromJson(Properties properties, double[][] boxes, double[][] boxesHaut, String id, JsonObject c) {
        if (boxesHaut != null && !c.has("ouvert") && !c.has("ramasser")) {
            return new TallFuelSourceBlock(properties, boxes, boxesHaut, c.has("outil") ? rl(c.get("outil").getAsString()) : null,
                    c.has("reserve") ? c.get("reserve").getAsInt() : 40, c.has("recharge") ? c.get("recharge").getAsDouble() : 10);
        }
        return fromJson(properties, boxes, id, c);
    }

    public static FuelSourceBlock fromJson(Properties properties, double[][] boxes, String id, JsonObject c) {
        ResourceLocation ferme = c.has("ferme") ? rl(c.get("ferme").getAsString()) : null;
        ResourceLocation ouvert = c.has("ouvert") ? rl(c.get("ouvert").getAsString()) : null;
        boolean open = ouvert != null && ouvert.getPath().equals(id);
        return new FuelSourceBlock(properties, boxes, ferme, ouvert, open,
                c.has("outil") ? rl(c.get("outil").getAsString()) : null,
                c.has("ramasser") ? rl(c.get("ramasser").getAsString()) : null,
                c.has("reserve") ? c.get("reserve").getAsInt() : 40,
                c.has("recharge") ? c.get("recharge").getAsDouble() : 10);
    }

    /** Seul le bloc fermé est rangé dans l'inventaire créatif. */
    public static boolean shownInTab(String id, JsonObject c) {
        return !c.has("ouvert") || !c.get("ouvert").getAsString().equals(id);
    }

    static ResourceLocation rl(String id) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, id);
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    public int reserveMax() {
        return reserve;
    }

    @Override
    public double recharge() {
        return recharge;
    }

    /** Une trappe à ouvrir avant de pomper (draisine) ? */
    @Override
    public boolean hasHatch() {
        return ouvert != null;
    }

    boolean isOpen() {
        return open;
    }

    private boolean isTool(ItemStack stack) {
        return outil != null && outil.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (ramasser != null || !isTool(stack)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp) {
            if (hasHatch() && !open) {
                // Pompe en main sur la trappe fermée : on l'ouvre d'abord.
                toggle(sl, pos, state, sp);
            } else {
                Pompage.start(sp, sl, pos, this);
            }
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;
        if (ramasser != null) {
            // Jerrican posé : on le ramasse.
            ItemStack item = new ItemStack(BuiltInRegistries.ITEM.get(ramasser));
            if (!player.getInventory().add(item)) player.drop(item, false);
            level.removeBlock(pos, false);
            level.playSound(null, pos, SoundEvents.ARMOR_EQUIP_IRON.value(), SoundSource.BLOCKS, 0.7F, 0.8F);
            return InteractionResult.CONSUME;
        }
        if (hasHatch()) {
            toggle(sl, pos, state, sp);
        } else {
            int l = Pompage.liters(sl, pos, this);
            sp.displayClientMessage(Component.literal("Réserve : " + l + "/" + reserve + " L"), true);
        }
        return InteractionResult.CONSUME;
    }

    /** Ouvre / ferme la trappe (le bloc devient l'autre en gardant son orientation) et annonce la réserve. */
    private void toggle(ServerLevel level, BlockPos pos, BlockState state, ServerPlayer player) {
        Block target = BuiltInRegistries.BLOCK.get(open ? ferme : ouvert);
        if (!(target instanceof FuelSourceBlock)) return;
        level.setBlock(pos, target.defaultBlockState().setValue(FACING, state.getValue(FACING)), Block.UPDATE_ALL);
        level.playSound(null, pos, open ? SoundEvents.IRON_TRAPDOOR_CLOSE : SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.8F, 0.8F);
        if (!open) {
            int l = Pompage.liters(level, pos, this);
            player.displayClientMessage(Component.literal("Trappe ouverte · " + l + "/" + reserve + " L"), true);
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (level instanceof ServerLevel sl && !(now.getBlock() instanceof FuelSourceBlock)) Pompage.forget(sl, pos);
        super.onRemove(state, level, pos, now, moving);
    }
}
