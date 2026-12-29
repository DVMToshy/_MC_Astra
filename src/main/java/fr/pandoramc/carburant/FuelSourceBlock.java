package fr.pandoramc.carburant;

import org.jetbrains.annotations.Nullable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BlockItem;
import fr.pandoramc.agriculture.TuyauBlock;
import com.google.gson.JsonObject;
import com.mojang.serialization.MapCodec;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ContentBlock;
import fr.pandoramc.loot.Loot;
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
 * - draisine : clic droit = ouvre / ferme la trappe du réservoir ; trappe ouverte + l'outil en main = remplissage ;
 * - cuve du dépôt : l'outil en main = remplissage ;
 * - jerrican posé : clic droit main vide = on le ramasse (l'item donné par "ramasser").
 * Quantité, outil, recharge et mini-jeu : F6 › Systèmes › Loot › Carburant (Pompage.rule) ; les valeurs du JSON
 * ne servent que de réglage de départ. Un bloc retiré de cette liste ne donne plus de carburant.
 */
public class FuelSourceBlock extends ContentBlock {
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

    public static FuelSourceBlock fromJson(Properties properties, double[][] boxes, String id, JsonObject c) {
        ResourceLocation ferme = c.has("ferme") ? rl(c.get("ferme").getAsString()) : null;
        ResourceLocation ouvert = c.has("ouvert") ? rl(c.get("ouvert").getAsString()) : null;
        boolean open = ouvert != null && ouvert.getPath().equals(id);
        if (c.has("ramasser") && fr.pandoramc.generateur.Carburant.CANS.containsValue(c.get("ramasser").getAsString())) return new BidonBlock(properties, boxes, rl(c.get("ramasser").getAsString()));
        return new FuelSourceBlock(properties, boxes, ferme, ouvert, open,
                c.has("outil") ? rl(c.get("outil").getAsString()) : null,
                c.has("ramasser") ? rl(c.get("ramasser").getAsString()) : null,
                c.has("reserve") ? c.get("reserve").getAsInt() : 40,
                c.has("recharge") ? c.get("recharge").getAsDouble() : 10);
    }

    /** Seul le bloc fermé est rangé dans l'inventaire créatif. Un jerrican vide se pose avec son objet. */
    public static boolean shownInTab(String id, JsonObject c) {
        if (c.has("ramasser") && fr.pandoramc.generateur.Carburant.CANS.containsValue(c.get("ramasser").getAsString())) return false;
        return !c.has("ouvert") || !c.get("ouvert").getAsString().equals(id);
    }

    static ResourceLocation rl(String id) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, id);
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    /** Réserve de départ (JSON), avant tout réglage dans F6. */
    public int reserveMax() {
        return reserve;
    }

    /** Recharge de départ (JSON), litres par heure. */
    public double recharge() {
        return recharge;
    }

    /** Une trappe à ouvrir avant de pomper (draisine) ? */
    public boolean hasHatch() {
        return ouvert != null;
    }

    /** Une cuve : les tuyaux de carburant s'y branchent. */
    public boolean raccordable() {
        return ouvert == null && ferme == null && ramasser == null;
    }

    public boolean isOpen() {
        return open;
    }

    /** Jerrican posé qu'on ramasse (pas une source qu'on vide) ? */
    public boolean pickup() {
        return ramasser != null;
    }

    /** Outil de départ = la pompe à main ? */
    public boolean pumpTool() {
        return outil != null && outil.getPath().equals("pompe_main");
    }

    /** Bloc fermé (draisine) : clé commune des deux états dans les réglages ; null sans trappe. */
    public ResourceLocation closedId() {
        return ferme;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (ramasser != null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        // Tuyau en main : on le pose contre la cuve.
        if (raccordable() && stack.getItem() instanceof BlockItem b && TuyauBlock.carburant(b.getBlock().defaultBlockState())) {
            return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        }
        Loot.Fuel rule = Pompage.rule(this);
        if (rule == null || hand != InteractionHand.MAIN_HAND) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        boolean pour = Pompage.canPour(stack, rule);
        if (!pour && !Pompage.holdsTool(stack, rule)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp) {
            if (hasHatch() && !open) {
                // Outil en main sur la trappe fermée : on l'ouvre d'abord.
                toggle(sl, pos, state, sp);
            } else if (pour) {
                Pompage.pour(sp, sl, pos, rule);
            } else {
                Pompage.start(sp, sl, pos, rule);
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
            Loot.Fuel rule = Pompage.rule(this);
            sp.displayClientMessage(Component.literal(rule == null ? "Plus de carburant ici"
                    : "Réserve : " + Pompage.liters(sl, pos, rule) + "/" + rule.litres() + " L"), true);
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
            Loot.Fuel rule = Pompage.rule(this);
            player.displayClientMessage(Component.literal(rule == null ? "Trappe ouverte · réservoir sec"
                    : "Trappe ouverte · " + Pompage.liters(level, pos, rule) + "/" + rule.litres() + " L"), true);
        }
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && raccordable()) TuyauBlock.brancher(level, pos);
        TuyauBlock.change();
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (level instanceof ServerLevel sl && !(now.getBlock() instanceof FuelSourceBlock)) Pompage.forget(sl, pos);
        super.onRemove(state, level, pos, now, moving);
        TuyauBlock.change();
    }
}
