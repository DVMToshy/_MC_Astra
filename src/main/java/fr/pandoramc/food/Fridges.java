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
import fr.pandoramc.generateur.Bases;
import fr.pandoramc.generateur.GeneratorBlock;
import net.minecraft.ChatFormatting;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Frigos et congélateurs : clic droit sur un bloc compté comme frigo (réglé dans Systèmes › Nourriture) = un rangement de 27 cases.
 * Tant que le réglage « Frigo » est actif, la date de péremption des aliments rangés recule :
 * avec une réduction de 50 %, ils périment deux fois moins vite ; à 100 %, plus du tout.
 * Le contenu est gardé dans la sauvegarde du monde (par position), et tombe par terre si on casse le frigo.
 * Il faut du courant : un générateur allumé à portée (le plus proche, comme pour les PC). Sans courant, le frigo
 * reste un simple rangement (rien ne se conserve mieux) et le congélateur laisse dégeler ce qu'il contient.
 */
public final class Fridges {
    public static final int SIZE = 27;
    /** Le congélateur : une seule ligne. */
    public static final int FREEZER_SIZE = 9;
    /** Le double frigo (réglé dans Systèmes › Nourriture) : 6 rangées. */
    public static final int DOUBLE_SIZE = 54;

    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, PandoraMC.MODID);
    /** Écran du frigo givré (FridgeScreen côté client). */
    public static final DeferredHolder<MenuType<?>, MenuType<FridgeMenu>> MENU =
            MENUS.register("frigo", () -> new MenuType<FridgeMenu>(FridgeMenu::fridge, FeatureFlags.DEFAULT_FLAGS));
    /** Écran du coffre congélateur (FreezerScreen côté client). */
    public static final DeferredHolder<MenuType<?>, MenuType<FridgeMenu>> FREEZER_MENU =
            MENUS.register("congelateur", () -> new MenuType<FridgeMenu>(FridgeMenu::freezer, FeatureFlags.DEFAULT_FLAGS));

    /** Écran du double frigo (même ColdScreen, 6 rangées). */
    public static final DeferredHolder<MenuType<?>, MenuType<FridgeMenu>> DOUBLE_MENU =
            MENUS.register("frigo_double", () -> new MenuType<FridgeMenu>(FridgeMenu::bigFridge, FeatureFlags.DEFAULT_FLAGS));

    private Fridges() {}

    /** Le rangement d'un frigo : se ferme si on s'éloigne ou si le bloc n'est plus un frigo. */
    static final class Box extends SimpleContainer {
        final Data data;
        final String dim;
        final BlockPos pos;
        final boolean freezer;
        /** Dernier état connu du courant (gardé si le générateur est dans un endroit non chargé). */
        boolean powered;
        /** Heure de jeu de la dernière vérification du courant. */
        long checkedAt = Long.MIN_VALUE;
        /** Le générateur qui l'alimente (clé de base), ou null sans courant. */
        String gen;

        Box(Data data, String dim, BlockPos pos, boolean freezer, int size) {
            super(size);
            this.data = data;
            this.dim = dim;
            this.pos = pos;
            this.freezer = freezer;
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
                    && kind(level, pos) == (freezer ? Kind.FREEZER : Kind.FRIDGE)
                    && size(level, pos, freezer) == getContainerSize();
        }
    }

    /** Tous les frigos du monde (dimension|position → rangement). */
    static final class Data extends SavedData {
        final Map<String, Box> boxes = new HashMap<>();

        static Data get(ServerLevel any) {
            return any.getServer().overworld().getDataStorage().computeIfAbsent(
                    new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_frigos");
        }

        /** Le rangement à cette place ; s'il était d'une autre sorte ou taille (frigo ↔ congélateur, simple ↔ double), on garde ce qui rentre. */
        Box box(String dim, BlockPos pos, boolean freezer, int size) {
            String key = key(dim, pos);
            Box old = boxes.get(key);
            if (old != null && old.freezer == freezer && old.getContainerSize() == size) return old;
            Box box = new Box(this, dim, pos, freezer, size);
            if (old != null) {
                box.powered = old.powered;
                box.gen = old.gen;
            }
            if (old != null) {
                for (int i = 0; i < old.getContainerSize(); i++) {
                    ItemStack rest = box.addItem(old.getItem(i));
                    if (!rest.isEmpty()) extra.add(rest);
                }
            }
            boxes.put(key, box);
            setDirty();
            return box;
        }

        /** Ce qui ne rentrait plus après un changement de sorte : rendu au prochain joueur qui ouvre. */
        final java.util.List<ItemStack> extra = new java.util.ArrayList<>();

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data data = new Data();
            ListTag list = tag.getList("Frigos", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag t = list.getCompound(i);
                boolean congel = t.getBoolean("Congel");
                int size = t.contains("Taille") ? Math.clamp(t.getInt("Taille"), 1, DOUBLE_SIZE) : congel ? FREEZER_SIZE : SIZE;
                Box box = data.box(t.getString("Dim"), BlockPos.of(t.getLong("Pos")), congel, size);
                box.powered = t.getBoolean("Courant");
                if (t.contains("Generateur")) box.gen = t.getString("Generateur");
                NonNullList<ItemStack> items = NonNullList.withSize(box.getContainerSize(), ItemStack.EMPTY);
                ContainerHelper.loadAllItems(t, items, registries);
                for (int s = 0; s < items.size(); s++) box.setItem(s, items.get(s));
            }
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag list = new ListTag();
            for (Box box : boxes.values()) {
                if (box.isEmpty() && !box.powered) continue;
                CompoundTag t = new CompoundTag();
                t.putString("Dim", box.dim);
                t.putLong("Pos", box.pos.asLong());
                if (box.freezer) t.putBoolean("Congel", true);
                t.putInt("Taille", box.getContainerSize());
                if (box.powered) t.putBoolean("Courant", true);
                if (box.powered && box.gen != null) t.putString("Generateur", box.gen);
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

    /**
     * Le frigo a-t-il du courant ? Vérifié au plus toutes les 5 secondes (ou tout de suite si force).
     * Si le frigo ou son générateur est dans un endroit non chargé, on garde le dernier état connu.
     */
    static boolean powered(MinecraftServer server, Box box, boolean force) {
        long now = server.overworld().getGameTime();
        if (!force && now - box.checkedAt < 100 && now >= box.checkedAt) return box.powered;
        box.checkedAt = now;
        ResourceLocation id = ResourceLocation.tryParse(box.dim);
        ServerLevel level = id == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
        if (level == null || !level.isLoaded(box.pos)) return box.powered;
        BlockPos gen = Bases.nearest(level, box.pos);
        GeneratorBlock.Etat etat = Bases.etat(level, gen);
        if (gen != null && etat == null) return box.powered;
        boolean now2 = etat == GeneratorBlock.Etat.ALLUME;
        String key = now2 ? Bases.key(level, gen) : null;
        if (now2 != box.powered || !java.util.Objects.equals(key, box.gen)) {
            box.powered = now2;
            box.gen = key;
            box.data.setDirty();
        }
        return now2;
    }

    /**
     * Litres par heure que les frigos et congélateurs en marche ajoutent à ce générateur
     * (réglé dans Systèmes › Nourriture ; un frigo désactivé dans les réglages ne consomme rien).
     */
    public static double load(MinecraftServer server, String genKey) {
        FoodSettings.Settings s = FoodSettings.get();
        int fridge = s.fridge() ? s.fridgeLoad() : 0, freezer = s.freezer() ? s.freezerLoad() : 0;
        if (fridge <= 0 && freezer <= 0) return 0;
        Data data = Data.get(server.overworld());
        int tenths = 0;
        for (Box box : data.boxes.values()) {
            if (box.powered && genKey.equals(box.gen)) tenths += box.freezer ? freezer : fridge;
        }
        return tenths / 10.0;
    }

    /**
     * Détail pour l'appli Générateur : chaque frigo / congélateur en marche sur ce générateur
     * (id du bloc, position, litres par heure).
     */
    public static void consumers(MinecraftServer server, String genKey, BlockPos genPos, com.google.gson.JsonArray out) {
        FoodSettings.Settings s = FoodSettings.get();
        int fridge = s.fridge() ? s.fridgeLoad() : 0, freezer = s.freezer() ? s.freezerLoad() : 0;
        Data data = Data.get(server.overworld());
        for (Box box : data.boxes.values()) {
            if (!box.powered || !genKey.equals(box.gen)) continue;
            int tenths = box.freezer ? freezer : fridge;
            if (tenths <= 0) continue;
            com.google.gson.JsonObject e = new com.google.gson.JsonObject();
            ResourceLocation dimId = ResourceLocation.tryParse(box.dim);
            ServerLevel level = dimId == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, dimId));
            String block = level != null && level.isLoaded(box.pos)
                    ? BuiltInRegistries.BLOCK.getKey(level.getBlockState(box.pos).getBlock()).toString() : "";
            e.addProperty("type", box.freezer ? "congelateur" : box.getContainerSize() == DOUBLE_SIZE ? "frigo_double" : "frigo");
            e.addProperty("bloc", block);
            e.addProperty("pos", box.pos.getX() + " " + box.pos.getY() + " " + box.pos.getZ());
            e.addProperty("distance", (int) Math.round(Math.sqrt(box.pos.distSqr(genPos))));
            e.addProperty("lh", tenths / 10.0);
            out.add(e);
        }
    }

    /** Nombre de cases : congélateur 9, frigo 27, double frigo 54. */
    static int size(Level level, BlockPos pos, boolean freezer) {
        if (freezer) return FREEZER_SIZE;
        var id = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
        return FoodSettings.isDoubleFridge(id) ? DOUBLE_SIZE : SIZE;
    }

    enum Kind { NONE, FRIDGE, FREEZER }

    /** Ce bloc est-il un frigo ou un congélateur ? */
    public static boolean estFroid(Level level, BlockPos pos) {
        return kind(level, pos) != Kind.NONE;
    }

    /** Frigo, congélateur ou rien (un bloc dans les deux listes compte comme congélateur). */
    static Kind kind(Level level, BlockPos pos) {
        var id = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
        if (FoodSettings.isFreezer(id)) return Kind.FREEZER;
        if (FoodSettings.isFridge(id)) return Kind.FRIDGE;
        return Kind.NONE;
    }

    /** Clic droit sur un frigo : on ouvre son rangement (accroupi, on peut encore poser un bloc contre). */
    @SubscribeEvent
    public static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || event.isCanceled()) return;
        Player player = event.getEntity();
        Kind kind = kind(event.getLevel(), event.getPos());
        if (player.isShiftKeyDown() || kind == Kind.NONE) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (!(player instanceof ServerPlayer sp) || !(event.getLevel() instanceof ServerLevel level)) return;
        BlockPos pos = event.getPos().immutable();
        boolean freezer = kind == Kind.FREEZER;
        Data data = Data.get(level);
        int size = size(level, pos, freezer);
        Box box = data.box(dim(level), pos, freezer, size);
        if (!data.extra.isEmpty()) {
            data.extra.forEach(sp.getInventory()::placeItemBackInInventory);
            data.extra.clear();
        }
        level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.4F, 1.4F);
        if (!powered(level.getServer(), box, true)) {
            String why = Bases.noPower(level, pos);
            sp.displayClientMessage(Component.literal((why == null ? "Pas de courant." : why)
                    + (freezer ? " Le congélateur ne gèle plus." : " Le frigo ne refroidit plus.")).withStyle(ChatFormatting.RED), true);
        }
        Component title = level.getBlockState(pos).getBlock().getName();
        MinecraftServer server = level.getServer();
        sp.openMenu(new SimpleMenuProvider((id, inv, p) -> new FridgeMenu(freezer ? FREEZER_MENU.get() : size == DOUBLE_SIZE ? DOUBLE_MENU.get() : MENU.get(), id, inv, box,
                () -> powered(server, box, false)), title));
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
        long fridgeGain = s.fridge() ? 20L * s.fridgePct() / 100 : 0, freezerGain = s.freezer() ? 20L : 0;
        Data data = Data.get(event.getServer().overworld());
        if (data.boxes.isEmpty()) return;
        boolean changed = false;
        long now = event.getServer().overworld().getGameTime();
        for (Iterator<Box> it = data.boxes.values().iterator(); it.hasNext(); ) {
            Box box = it.next();
            // Sans générateur allumé à portée : ni froid ni gel (ce qui est gelé dégèle tout seul).
            if (!powered(event.getServer(), box, false)) continue;
            // Congélateur : les aliments y sont gelés (bleus), et dégèleront une fois sortis.
            if (box.freezer && freezerGain > 0) {
                for (int i = 0; i < box.getContainerSize(); i++) if (Frozen.freeze(box.getItem(i), now)) changed = true;
            }
            long gained = box.freezer ? freezerGain : fridgeGain;
            if (gained <= 0) continue;
            for (int i = 0; i < box.getContainerSize(); i++) {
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
