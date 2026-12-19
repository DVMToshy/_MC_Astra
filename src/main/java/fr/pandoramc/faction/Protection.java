package fr.pandoramc.faction;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import fr.pandoramc.computer.ComputerBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * Applique les règles des factions dans le monde, côté serveur : poser, casser, et clic droit sur les blocs
 * utiles (coffres, fours, établis, portes, leviers, mécanismes…). Ce qui est refusé est annulé avant que le
 * jeu ne le fasse, et le joueur voit un petit message au-dessus de sa barre.
 */
public final class Protection {
    private static final Map<UUID, Long> lastMessage = new HashMap<>();

    private Protection() {}

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        String dim = dim(event.getLevel());
        if (dim == null || Factions.allowed(player, dim, event.getPos(), "casser")) return;
        event.setCanceled(true);
        refuse(player, dim, event.getPos(), "casser ici");
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        String dim = dim(event.getLevel());
        if (dim == null || Factions.allowed(player, dim, event.getPos(), "poser")) return;
        event.setCanceled(true);
        refuse(player, dim, event.getPos(), "construire ici");
        // Le client a déjà retiré l'objet de la main : on lui renvoie son inventaire.
        player.inventoryMenu.sendAllDataToRemote();
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().isClientSide || !(event.getEntity() instanceof ServerPlayer player)) return;
        // Accroupi avec un objet en main, le bloc n'est pas utilisé (on pose ou on utilise l'objet).
        if (player.isSecondaryUseActive() && !player.getItemInHand(event.getHand()).isEmpty()) return;
        Level level = event.getLevel();
        BlockPos pos = event.getPos();
        BlockState state = level.getBlockState(pos);
        String cat = category(level, pos, state);
        if (cat == null) return;
        String dim = level.dimension().location().toString();
        if (Factions.allowed(player, dim, pos, cat)) return;
        event.setUseBlock(TriState.FALSE);
        refuse(player, dim, pos, switch (cat) {
            case "coffres" -> "ouvrir ce rangement";
            case "fours" -> "utiliser ce four";
            case "etablis" -> "utiliser cet établi";
            case "portes" -> "ouvrir ceci";
            case "leviers" -> "actionner ceci";
            case "mecanismes" -> "toucher à ce mécanisme";
            default -> "utiliser ce bloc";
        });
    }

    /** Catégorie d'un bloc pour le clic droit (null = bloc sans usage, rien à vérifier). */
    public static String category(Level level, BlockPos pos, BlockState state) {
        Block b = state.getBlock();
        // Les terminaux de faction restent toujours utilisables : on s'y identifie.
        if (b instanceof ComputerBlock computer && computer.spec().terminal()) return null;
        if (b instanceof DoorBlock || b instanceof TrapDoorBlock || b instanceof FenceGateBlock) return "portes";
        if (b instanceof LeverBlock || b instanceof ButtonBlock) return "leviers";
        if (b instanceof AbstractFurnaceBlock) return "fours";
        if (b instanceof CraftingTableBlock || b instanceof StonecutterBlock || b instanceof LoomBlock || b instanceof GrindstoneBlock
                || b instanceof AnvilBlock || b instanceof EnchantingTableBlock) return "etablis";
        if (b instanceof DiodeBlock || b instanceof DispenserBlock || b instanceof HopperBlock || b instanceof NoteBlock
                || b instanceof DaylightDetectorBlock || b instanceof CrafterBlock || b instanceof RedStoneWireBlock) return "mecanismes";
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof Container || b instanceof ChestBlock || b instanceof BarrelBlock || b instanceof ShulkerBoxBlock
                || b instanceof EnderChestBlock) return "coffres";
        if (be != null) return "fonctionnels";
        if (b instanceof BedBlock || b instanceof BellBlock || b instanceof AbstractCauldronBlock || b instanceof ComposterBlock
                || b instanceof RespawnAnchorBlock || b instanceof CakeBlock || b instanceof FlowerPotBlock
                || b instanceof CartographyTableBlock || b instanceof SmithingTableBlock) return "fonctionnels";
        // Blocs du mod (meubles, cuisine…) : comptent comme blocs utiles.
        if (!BuiltInRegistries.BLOCK.getKey(b).getNamespace().equals("minecraft")) return "fonctionnels";
        return null;
    }

    private static String dim(LevelAccessor level) {
        return level instanceof Level l && !l.isClientSide ? l.dimension().location().toString() : null;
    }

    private static void refuse(ServerPlayer player, String dim, BlockPos pos, String what) {
        long now = System.currentTimeMillis();
        Long last = lastMessage.get(player.getUUID());
        if (last != null && now - last < 1200) return;
        lastMessage.put(player.getUUID(), now);
        String owner = Factions.ownerName(dim, pos);
        player.displayClientMessage(Component.literal(owner == null
                ? "Tu n'as pas le droit de " + what + "."
                : "Territoire de " + owner + " : tu n'as pas le droit de " + what + "."), true);
    }
}
