package fr.pandoramc.loot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Coffre fouillé : ses cases (3 à 18) puis l'inventaire du joueur (mêmes numéros que SafeMenu).
 * Chaque case du coffre est sous un voile : le joueur garde la souris dessus pendant {@link #reveal} ticks
 * pour la fouiller, et seulement alors il peut prendre ce qu'elle contient.
 * La graine {@link #seed} sert à l'écran pour éparpiller les cases au hasard.
 */
public class LootMenu extends AbstractContainerMenu {
    /** Bouton envoyé par l'écran : 0 = plus aucune case survolée, 1 + n = la souris est sur la case n. */
    public static final int HOVER_NONE = 0;

    public final int size;
    public final long seed;
    /** Ticks pour dévoiler une case. */
    public final int reveal;
    private final Container box;
    /** Cases dévoilées (bits), partagées avec le bloc fouillé côté serveur. */
    private final int[] revealed;
    private final ContainerData data;
    private final Player player;
    private int hovered = -1, progress = 0;

    /** Côté client : la taille, la graine et le temps arrivent avec l'ouverture. */
    public LootMenu(int id, Inventory inventory, RegistryFriendlyByteBuf buf) {
        this(id, inventory, new SimpleContainer(Math.max(1, Math.min(Loot.MAX_SLOTS, buf.readVarInt()))), buf.readLong(), buf.readVarInt(),
                new int[]{0}, null);
    }

    /** Bloc fouillé (serveur seulement) : on ferme le coffre si le joueur s'en éloigne. */
    private final @Nullable BlockPos pos;

    public LootMenu(int id, Inventory inventory, Container box, long seed, int reveal, int[] revealed, @Nullable BlockPos pos) {
        super(LootNetwork.MENU.get(), id);
        this.size = box.getContainerSize();
        this.seed = seed;
        this.reveal = Math.max(1, reveal);
        this.box = box;
        this.revealed = revealed;
        this.player = inventory.player;
        this.pos = pos;
        // Deux nombres de 9 bits (les données de menu voyagent sur 16 bits).
        this.data = new ContainerData() {
            @Override
            public int get(int index) {
                return index == 0 ? revealed[0] & 0x1FF : (revealed[0] >> 9) & 0x1FF;
            }

            @Override
            public void set(int index, int value) {
                if (index == 0) revealed[0] = (revealed[0] & ~0x1FF) | (value & 0x1FF);
                else revealed[0] = (revealed[0] & 0x1FF) | ((value & 0x1FF) << 9);
            }

            @Override
            public int getCount() {
                return 2;
            }
        };
        addDataSlots(data);
        box.startOpen(player);
        for (int i = 0; i < size; i++) {
            int n = i;
            addSlot(new Slot(box, i, 0, 0) {
                @Override
                public boolean mayPlace(ItemStack stack) {
                    return false; // on ne range rien dans un coffre fouillé
                }

                @Override
                public boolean mayPickup(Player p) {
                    return isRevealed(n);
                }
            });
        }
        for (int i = 9; i < 36; i++) addSlot(new Slot(inventory, i, 0, 0));
        for (int i = 0; i < 9; i++) addSlot(new Slot(inventory, i, 0, 0));
        addSlot(new fr.pandoramc.inventory.HandSlot(inventory, this));
    }

    public boolean isRevealed(int slot) {
        return (revealed[0] >> slot & 1) != 0;
    }

    @Override
    public ItemStack quickMoveStack(Player p, int index) {
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem() || index >= size || !isRevealed(index)) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        if (!moveItemStackTo(stack, size, slots.size(), true)) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return copy;
    }

    /** L'écran dit quelle case voilée est sous la souris. */
    @Override
    public boolean clickMenuButton(Player p, int button) {
        int slot = button - 1;
        if (slot >= size) return false;
        if (slot >= 0 && isRevealed(slot)) slot = -1;
        if (slot == hovered) return true;
        hovered = slot;
        progress = 0;
        if (p instanceof ServerPlayer sp) LootNetwork.anim(sp, slot >= 0 ? SearchAnim.RUMMAGE : SearchAnim.STOP, ItemStack.EMPTY);
        return true;
    }

    /** Appelé à chaque tick côté serveur : avance la fouille de la case survolée. */
    @Override
    public void broadcastChanges() {
        if (player instanceof ServerPlayer sp && hovered >= 0 && !isRevealed(hovered)) {
            progress++;
            if (progress % 16 == 6) LootNetwork.rummageSound(sp);
            if (progress >= reveal) {
                revealed[0] |= 1 << hovered;
                ItemStack found = box.getItem(hovered);
                sp.level().playSound(null, sp.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.4F, 1.3F);
                LootNetwork.anim(sp, SearchAnim.INSPECT, found.isEmpty() ? ItemStack.EMPTY : found.copyWithCount(1));
                hovered = -1;
                progress = 0;
            }
        }
        super.broadcastChanges();
    }

    @Override
    public boolean stillValid(Player p) {
        return pos == null || p.position().distanceToSqr(Vec3.atBottomCenterOf(pos)) <= LootNetwork.KEEP * LootNetwork.KEEP;
    }

    @Override
    public void removed(Player p) {
        super.removed(p);
        box.stopOpen(p);
        if (p instanceof ServerPlayer sp && hovered >= 0) LootNetwork.anim(sp, SearchAnim.STOP, ItemStack.EMPTY);
        if (p instanceof ServerPlayer sp && pos != null) fr.pandoramc.content.Enigmes.quitte(sp, pos);   // coffre énigme : la porte se referme
    }

    /** Bloc fouillé (serveur seulement, null côté client). */
    public @Nullable BlockPos pos() {
        return pos;
    }

    static boolean isDust(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(Loot.DUST);
    }
}
