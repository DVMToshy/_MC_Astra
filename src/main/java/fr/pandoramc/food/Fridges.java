package fr.pandoramc.food;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import fr.pandoramc.PandoraMC;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Frigos : clic droit sur un bloc compté comme frigo (réglé dans Systèmes › Nourriture) = un rangement de 27 cases.
 * Tant que le réglage « Frigo » est actif, la date de péremption des aliments rangés recule :
 * avec une réduction de 50 %, ils périment deux fois moins vite ; à 100 %, plus du tout.
 * Le contenu est gardé dans la sauvegarde du monde (par position), et tombe par terre si on casse le frigo.
 */
public final class Fridges {
    public static final int SIZE = 27;

    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, PandoraMC.MODID);
    /** Écran du frigo givré (FridgeScreen côté client). */
    public static final DeferredHolder<MenuType<?>, MenuType<FridgeMenu>> MENU =
            MENUS.register("frigo", () -> new MenuType<FridgeMenu>(FridgeMenu::new, FeatureFlags.DEFAULT_FLAGS));

    private Fridges() {}

    /** Le rangement d'un frigo : se ferme si on s'éloigne ou si le bloc n'est plus un frigo. */
    static final class Box extends SimpleContainer {
        final Data data;
        final String dim;
        final BlockPos pos;

        Box(Data data, String dim, BlockPos pos) {
            super(SIZE);
            this.data = data;
            this.dim = dim;
            this.pos = pos;
        }

        @Override
        public void setChanged() {
            super.setChanged();
            data.setDirty();
        }

        @Override
        public boolean stillValid(Player player) {
            Level level = player.level();
            return level.dimension().location().toString().equals(dim)
                    && player.position().distanceToSqr(Vec3.atCenterOf(pos)) <= 64
                    && FoodSettings.isFridge(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()));
        }
    }

    /** Tous les frigos du monde (dimension|position → rangement). */
    static final class Data extends SavedData {
        final Map<String, Box> boxes = new HashMap<>();

        static Data get(ServerLevel any) {
            return any.getServer().overworld().getDataStorage().computeIfAbsent(
                    new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_frigos");
        }

        Box box(String dim, BlockPos pos) {
            return boxes.computeIfAbsent(key(dim, pos), k -> new Box(this, dim, pos));
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data data = new Data();
            ListTag list = tag.getList("Frigos", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag t = list.getCompound(i);
                Box box = data.box(t.getString("Dim"), BlockPos.of(t.getLong("Pos")));
                NonNullList<ItemStack> items = NonNullList.withSize(SIZE, ItemStack.EMPTY);
                ContainerHelper.loadAllItems(t, items, registries);
                for (int s = 0; s < SIZE; s++) box.setItem(s, items.get(s));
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
            tag.put("Frigos", list);
            return tag;
        }
    }

    private static String key(String dim, BlockPos pos) {
        return dim + "|" + pos.asLong();
    }

    private static String dim(Level level) {
        return level.dimension().location().toString();
    }

    private static boolean isFridge(Level level, BlockPos pos) {
        return FoodSettings.isFridge(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()));
    }

    /** Clic droit sur un frigo : on ouvre son rangement (accroupi, on peut encore poser un bloc contre). */
    @SubscribeEvent
    public static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || event.isCanceled()) return;
        Player player = event.getEntity();
        if (player.isShiftKeyDown() || !isFridge(event.getLevel(), event.getPos())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (!(player instanceof ServerPlayer sp) || !(event.getLevel() instanceof ServerLevel level)) return;
        BlockPos pos = event.getPos().immutable();
        Box box = Data.get(level).box(dim(level), pos);
        level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.4F, 1.4F);
        Component title = level.getBlockState(pos).getBlock().getName();
        sp.openMenu(new SimpleMenuProvider((id, inv, p) -> new FridgeMenu(id, inv, box), title));
    }

    /** Frigo cassé : son contenu tombe par terre. */
    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Data data = Data.get(level);
        Box box = data.boxes.remove(key(dim(level), event.getPos()));
        if (box == null) return;
        Containers.dropContents(level, event.getPos(), box);
        data.setDirty();
    }

    /** Chaque seconde : la date de péremption des aliments au frais recule (selon la réduction réglée). */
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 20 != 0) return;
        FoodSettings.Settings s = FoodSettings.get();
        if (!s.fridge() || s.fridgePct() <= 0) return;
        Data data = Data.get(event.getServer().overworld());
        if (data.boxes.isEmpty()) return;
        long gained = 20L * s.fridgePct() / 100;
        boolean changed = false;
        for (Iterator<Box> it = data.boxes.values().iterator(); it.hasNext(); ) {
            Box box = it.next();
            for (int i = 0; i < SIZE; i++) {
                ItemStack stack = box.getItem(i);
                Long expires = stack.isEmpty() ? null : stack.get(Expiry.EXPIRES_AT.get());
                if (expires == null) continue;
                stack.set(Expiry.EXPIRES_AT.get(), expires + gained);
                changed = true;
            }
        }
        if (changed) data.setDirty();
    }
}
