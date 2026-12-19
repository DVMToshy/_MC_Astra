package fr.pandoramc.imprimante;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import com.google.gson.JsonObject;

import fr.pandoramc.laptop.LaptopNetwork;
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
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Le contenu des imprimantes (papier vierge, impressions, cartouches d'encre), l'encre restante et le terminal relié
 * en Bluetooth, gardés dans la sauvegarde du monde par position. Une imprimante n'est reliée qu'à un terminal, et un
 * terminal qu'à une imprimante ; pour la relier ailleurs, il faut d'abord la déconnecter depuis son terminal.
 * Le terminal lance l'impression (appli Document) : une page toutes les 2 secondes, 1 feuille et 1 dose d'encre
 * par page. Casser l'imprimante fait tomber son contenu.
 */
public final class Printers {
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, PandoraMC.MODID);
    public static final DeferredHolder<MenuType<?>, MenuType<PrinterMenu>> MENU =
            MENUS.register("imprimante", () -> new MenuType<PrinterMenu>(PrinterMenu::client, FeatureFlags.DEFAULT_FLAGS));

    private Printers() {}

    /** Doses d'encre d'une cartouche (une dose = une page). */
    public static final int INK_PER_CARTRIDGE = 20;
    /** Portée du Bluetooth : terminaux à moins de 12 blocs. */
    static final int RANGE = 12;
    private static final int TICKS_PER_PAGE = 40;

    /** Les cases d'une imprimante ; le bloc montre du papier tant que la case papier n'est pas vide. */
    public static final class Box extends SimpleContainer {
        final Data data;
        final String dim;
        final BlockPos pos;
        /** Le monde de l'imprimante (connu une fois ouverte), pour changer son apparence. */
        ServerLevel level;
        /** Encre restante (doses) et terminal relié ("" = aucun). */
        int ink;
        String link = "";
        /** Terminaux proches proposés à l'ouverture (côté serveur). */
        List<BlockPos> near = new ArrayList<>();
        /** Impression en cours (null = aucune). */
        Job job;

        /** Ce que l'écran de l'imprimante affiche (synchronisé avec le menu). */
        final ContainerData shown = new ContainerData() {
            @Override
            public int get(int i) {
                if (i == 0) return ink;
                BlockPos l = linkPos();
                if (i == 1) return l == null ? 0 : 1;
                if (i >= 2 && i <= 4) {
                    if (l == null) return 0;
                    return i == 2 ? l.getX() - pos.getX() : i == 3 ? l.getY() - pos.getY() : l.getZ() - pos.getZ();
                }
                if (i == 5) return near.size();
                int k = (i - 6) / 3, c = (i - 6) % 3;
                if (k >= near.size()) return 0;
                BlockPos n = near.get(k);
                return c == 0 ? n.getX() - pos.getX() : c == 1 ? n.getY() - pos.getY() : n.getZ() - pos.getZ();
            }

            @Override
            public void set(int i, int value) {}

            @Override
            public int getCount() {
                return PrinterMenu.DATA;
            }
        };

        Box(Data data, String dim, BlockPos pos) {
            super(PrinterMenu.SIZE);
            this.data = data;
            this.dim = dim;
            this.pos = pos;
        }

        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            return slot == PrinterMenu.PAPER && PrinterMenu.isBlankPaper(stack) || slot == PrinterMenu.INK && PrinterMenu.isInk(stack);
        }

        /** Position du terminal relié (même dimension), ou null. */
        BlockPos linkPos() {
            if (link.isEmpty()) return null;
            int bar = link.indexOf('|');
            if (bar < 0 || !link.substring(0, bar).equals(dim)) return null;
            try {
                return BlockPos.of(Long.parseLong(link.substring(bar + 1)));
            } catch (NumberFormatException e) {
                return null;
            }
        }

        /** Encre disponible en tout : doses restantes + cartouches pleines. */
        int inkTotal() {
            ItemStack c = getItem(PrinterMenu.INK);
            return ink + (PrinterMenu.isInk(c) ? c.getCount() * INK_PER_CARTRIDGE : 0);
        }

        boolean useInk() {
            if (ink <= 0) {
                ItemStack c = getItem(PrinterMenu.INK);
                if (!PrinterMenu.isInk(c) || c.isEmpty()) return false;
                c.shrink(1);
                ink = INK_PER_CARTRIDGE;
            }
            ink--;
            return true;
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
                box.ink = t.getInt("Encre");
                box.link = t.getString("Lien");
            }
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag list = new ListTag();
            for (Box box : boxes.values()) {
                if (box.isEmpty() && box.ink == 0 && box.link.isEmpty()) continue;
                CompoundTag t = new CompoundTag();
                t.putString("Dim", box.dim);
                t.putLong("Pos", box.pos.asLong());
                t.putInt("Encre", box.ink);
                if (!box.link.isEmpty()) t.putString("Lien", box.link);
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
        Data data = Data.get(level);
        Box box = data.box(dim(level), pos);
        box.level = level;
        linkValid(level, box);
        // Terminaux à portée du Bluetooth qui n'ont pas déjà une imprimante.
        box.near = new ArrayList<>();
        if (box.link.isEmpty()) {
            for (BlockPos p : BlockPos.betweenClosed(pos.offset(-RANGE, -4, -RANGE), pos.offset(RANGE, 4, RANGE))) {
                if (!LaptopNetwork.isTerminal(level.getBlockState(p))) continue;
                Box other = printerOf(level, p);
                if (other == null) box.near.add(p.immutable());
                if (box.near.size() >= PrinterMenu.MAX_NEAR) break;
            }
        }
        level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.3F, 1.6F);
        Component title = level.getBlockState(pos).getBlock().getName();
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new PrinterMenu(id, inv, box, box.shown), title));
    }

    /** Relie l'imprimante au terminal proche n° {@code index} (seulement si elle n'est reliée à aucun). */
    static boolean connect(ServerPlayer player, Box box, int index) {
        ServerLevel level = box.level;
        if (level == null || index < 0 || index >= box.near.size()) return false;
        if (linkValid(level, box)) {
            player.displayClientMessage(Component.literal("Déjà reliée : déconnecte-la d'abord depuis son terminal."), true);
            return false;
        }
        BlockPos pc = box.near.get(index);
        if (!LaptopNetwork.isTerminal(level.getBlockState(pc)) || printerOf(level, pc) != null) {
            player.displayClientMessage(Component.literal("Ce terminal n'est plus disponible."), true);
            return false;
        }
        box.link = key(dim(level), pc);
        box.near = new ArrayList<>();
        box.data.setDirty();
        level.playSound(null, box.pos, SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.BLOCKS, 0.4F, 1.8F);
        player.displayClientMessage(Component.literal("Imprimante reliée en Bluetooth au terminal."), true);
        return true;
    }

    /** Le lien est-il encore bon ? (le terminal a pu être cassé : le lien saute alors). */
    private static boolean linkValid(ServerLevel level, Box box) {
        BlockPos pc = box.linkPos();
        if (pc == null) {
            if (!box.link.isEmpty()) {
                box.link = "";
                box.data.setDirty();
            }
            return false;
        }
        if (level.isLoaded(pc) && !LaptopNetwork.isTerminal(level.getBlockState(pc))) {
            box.link = "";
            box.data.setDirty();
            return false;
        }
        return true;
    }

    /** L'imprimante reliée à ce terminal, ou null. */
    public static Box printerOf(ServerLevel level, BlockPos pc) {
        String k = key(dim(level), pc);
        for (Box b : Data.get(level).boxes.values()) if (b.link.equals(k)) return b;
        return null;
    }

    /** Déconnecte l'imprimante de ce terminal (depuis l'appli Document). */
    public static boolean disconnect(ServerLevel level, BlockPos pc) {
        Box b = printerOf(level, pc);
        if (b == null) return false;
        b.link = "";
        b.data.setDirty();
        return true;
    }

    /** État de l'imprimante reliée, pour l'appli Document du terminal. */
    public static JsonObject status(ServerLevel level, BlockPos pc) {
        JsonObject o = new JsonObject();
        Box b = printerOf(level, pc);
        o.addProperty("linked", b != null);
        if (b == null) return o;
        o.addProperty("x", b.pos.getX());
        o.addProperty("y", b.pos.getY());
        o.addProperty("z", b.pos.getZ());
        boolean there = level.isLoaded(b.pos) && level.getBlockState(b.pos).getBlock() instanceof PrinterBlock;
        o.addProperty("reachable", there);
        o.addProperty("paper", b.getItem(PrinterMenu.PAPER).getCount());
        o.addProperty("ink", b.inkTotal());
        o.addProperty("busy", b.job != null);
        return o;
    }

    /** Une impression en cours : pages restantes, prochaine page, document. */
    static final class Job {
        int left;
        long next;
        ItemStack doc;
    }

    private static final List<Box> printing = new ArrayList<>();

    /**
     * Lance l'impression de {@code copies} pages de ce document sur l'imprimante reliée au terminal.
     * @return un message d'erreur, ou null si c'est parti
     */
    public static String print(ServerLevel level, BlockPos pc, ItemStack doc, int copies) {
        Box b = printerOf(level, pc);
        if (b == null) return "Aucune imprimante reliée à ce terminal.";
        if (!level.isLoaded(b.pos) || !(level.getBlockState(b.pos).getBlock() instanceof PrinterBlock)) return "L'imprimante ne répond pas.";
        b.level = level;
        if (b.job != null) return "Une impression est déjà en cours.";
        if (b.getItem(PrinterMenu.PAPER).isEmpty()) return "Plus de papier dans l'imprimante.";
        if (b.inkTotal() <= 0) return "Plus d'encre : ajoute une cartouche.";
        ItemStack out = b.getItem(PrinterMenu.OUT);
        if (!out.isEmpty() && !ItemStack.isSameItemSameComponents(out, doc)) return "Retire les pages du bac de sortie.";
        if (!out.isEmpty() && out.getCount() >= out.getMaxStackSize()) return "Le bac de sortie est plein.";
        Job job = new Job();
        job.left = Math.max(1, Math.min(copies, 8));
        job.next = level.getGameTime() + TICKS_PER_PAGE;
        job.doc = doc.copyWithCount(1);
        b.job = job;
        printing.add(b);
        setPrinting(level, b.pos, true);
        level.playSound(null, b.pos, SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.BLOCKS, 0.5F, 0.6F);
        return null;
    }

    private static void setPrinting(ServerLevel level, BlockPos pos, boolean on) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof PrinterBlock printer) {
            Box b = Data.get(level).boxes.get(key(dim(level), pos));
            boolean paper = b != null && !b.getItem(PrinterMenu.PAPER).isEmpty();
            printer.showPrinting(level, pos, state, on, paper);
        }
    }

    @SubscribeEvent
    public static void onStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        printing.clear();
    }

    /** Fait avancer les impressions : une page toutes les 2 secondes. */
    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        for (int i = printing.size() - 1; i >= 0; i--) {
            Box b = printing.get(i);
            Job job = b.job;
            ServerLevel level = b.level;
            if (job == null || level == null || !level.isLoaded(b.pos) || !(level.getBlockState(b.pos).getBlock() instanceof PrinterBlock)) {
                b.job = null;
                printing.remove(i);
                continue;
            }
            if (level.getGameTime() < job.next) continue;
            ItemStack out = b.getItem(PrinterMenu.OUT);
            boolean room = out.isEmpty() || ItemStack.isSameItemSameComponents(out, job.doc) && out.getCount() < out.getMaxStackSize();
            boolean ok = room && !b.getItem(PrinterMenu.PAPER).isEmpty() && b.inkTotal() > 0;
            if (ok) {
                b.getItem(PrinterMenu.PAPER).shrink(1);
                b.useInk();
                if (out.isEmpty()) b.setItem(PrinterMenu.OUT, job.doc.copy());
                else out.grow(1);
                level.playSound(null, b.pos, SoundEvents.UI_LOOM_TAKE_RESULT, SoundSource.BLOCKS, 0.6F, 1.3F);
                job.left--;
                job.next = level.getGameTime() + TICKS_PER_PAGE;
            }
            if (!ok || job.left <= 0) {
                b.job = null;
                printing.remove(i);
                setPrinting(level, b.pos, false);
                level.playSound(null, b.pos, SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.BLOCKS, 0.4F, ok ? 1.6F : 0.6F);
            }
            b.setChanged();
        }
    }

    /** Imprimante cassée : son papier et ses impressions tombent par terre. Terminal cassé : son imprimante est libérée. */
    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (LaptopNetwork.isTerminal(event.getState())) {
            disconnect(level, event.getPos());
            return;
        }
        if (!(event.getState().getBlock() instanceof PrinterBlock)) return;
        Data data = Data.get(level);
        Box box = data.boxes.remove(key(dim(level), event.getPos()));
        if (box == null) return;
        box.level = null;
        box.job = null;
        printing.remove(box);
        Containers.dropContents(level, event.getPos(), box);
        data.setDirty();
    }
}
