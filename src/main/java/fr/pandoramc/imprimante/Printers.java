package fr.pandoramc.imprimante;

import java.util.HashMap;
import java.util.Map;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Le contenu des imprimantes (papier vierge + impressions), gardé dans la sauvegarde du monde par position.
 * Pour l'instant rien ne s'imprime : la case des impressions reste vide. Casser l'imprimante fait tomber son contenu.
 */
public final class Printers {
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, PandoraMC.MODID);
    public static final DeferredHolder<MenuType<?>, MenuType<PrinterMenu>> MENU =
            MENUS.register("imprimante", () -> new MenuType<PrinterMenu>(PrinterMenu::client, FeatureFlags.DEFAULT_FLAGS));

    private Printers() {}

    /** Les deux cases d'une imprimante ; le bloc montre du papier tant que la case papier n'est pas vide. */
    static final class Box extends SimpleContainer {
        final Data data;
        final String dim;
        final BlockPos pos;
        /** Le monde de l'imprimante (connu une fois ouverte), pour changer son apparence. */
        ServerLevel level;

        Box(Data data, String dim, BlockPos pos) {
            super(PrinterMenu.SIZE);
            this.data = data;
            this.dim = dim;
            this.pos = pos;
        }

        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            return slot == PrinterMenu.PAPER && PrinterMenu.isBlankPaper(stack);
        }

        @Override
        public void setChanged() {
            super.setChanged();
            data.setDirty();
            if (level == null) return;
            BlockState state = level.getBlockState(pos);
            if (state.getBlock() instanceof PrinterBlock printer) {
                printer.showPaper(level, pos, state, !getItem(PrinterMenu.PAPER).isEmpty());
            }
        }

        @Override
        public boolean stillValid(Player player) {
            Level l = player.level();
            return dim(l).equals(dim)
                    && player.position().distanceToSqr(Vec3.atCenterOf(pos)) <= 64
                    && l.getBlockState(pos).getBlock() instanceof PrinterBlock;
        }
    }

    /** Toutes les imprimantes du monde (dimension|position → cases). */
    static final class Data extends SavedData {
        final Map<String, Box> boxes = new HashMap<>();

        static Data get(ServerLevel any) {
            return any.getServer().overworld().getDataStorage().computeIfAbsent(
                    new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_imprimantes");
        }

        Box box(String dim, BlockPos pos) {
            return boxes.computeIfAbsent(key(dim, pos), k -> new Box(this, dim, pos));
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data data = new Data();
            ListTag list = tag.getList("Imprimantes", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag t = list.getCompound(i);
                Box box = data.box(t.getString("Dim"), BlockPos.of(t.getLong("Pos")));
                NonNullList<ItemStack> items = NonNullList.withSize(PrinterMenu.SIZE, ItemStack.EMPTY);
                ContainerHelper.loadAllItems(t, items, registries);
                for (int s = 0; s < items.size(); s++) box.setItem(s, items.get(s));
            }
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag list = new ListTag();
            for (Box box : boxes.values()) {
                if (box.isEmpty()) continue;
                CompoundTag t = new CompoundTag();
                t.putString("Dim", box.dim);
                t.putLong("Pos", box.pos.asLong());
                ContainerHelper.saveAllItems(t, box.getItems(), registries);
                list.add(t);
            }
            tag.put("Imprimantes", list);
            return tag;
        }
    }

    private static String key(String dim, BlockPos pos) {
        return dim + "|" + pos.asLong();
    }

    private static String dim(Level level) {
        return level.dimension().location().toString();
    }

    /** Clic droit sur l'imprimante : ouvre son interface. */
    static void open(ServerPlayer player, ServerLevel level, BlockPos pos) {
        Box box = Data.get(level).box(dim(level), pos);
        box.level = level;
        level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.3F, 1.6F);
        Component title = level.getBlockState(pos).getBlock().getName();
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new PrinterMenu(id, inv, box), title));
    }

    /** Imprimante cassée : son papier et ses impressions tombent par terre. */
    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getState().getBlock() instanceof PrinterBlock)) return;
        Data data = Data.get(level);
        Box box = data.boxes.remove(key(dim(level), event.getPos()));
        if (box == null) return;
        box.level = null;
        Containers.dropContents(level, event.getPos(), box);
        data.setDirty();
    }
}
