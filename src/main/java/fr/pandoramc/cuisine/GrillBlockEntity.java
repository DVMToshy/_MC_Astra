package fr.pandoramc.cuisine;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Ce qui cuit sur un grill. Chaque place garde l'aliment cru, ce qu'il deviendra, et où en est la cuisson.
 * Le serveur décide (fin de cuisson) ; le client avance la cuisson de son côté pour une animation fluide,
 * et fait la fumée et le grésillement.
 */
public class GrillBlockEntity extends BlockEntity {
    public static final int MAX_PLACES = 6;

    private final ItemStack[] raw = new ItemStack[MAX_PLACES];
    private final ItemStack[] cooked = new ItemStack[MAX_PLACES];
    private final int[] progress = new int[MAX_PLACES];
    private final int[] total = new int[MAX_PLACES];

    public GrillBlockEntity(BlockPos pos, BlockState state) {
        super(Cuisine.GRILL.get(), pos, state);
        for (int i = 0; i < MAX_PLACES; i++) {
            raw[i] = ItemStack.EMPTY;
            cooked[i] = ItemStack.EMPTY;
        }
    }

    public GrillBlock.Spec spec() {
        return getBlockState().getBlock() instanceof GrillBlock grill ? grill.spec() : null;
    }

    public int places() {
        GrillBlock.Spec spec = spec();
        return spec == null ? 0 : Math.min(MAX_PLACES, spec.places());
    }

    public boolean used(int i) {
        return !cooked[i].isEmpty();
    }

    public boolean done(int i) {
        return used(i) && progress[i] >= total[i];
    }

    public ItemStack raw(int i) {
        return raw[i];
    }

    public ItemStack cooked(int i) {
        return cooked[i];
    }

    /** Avancement de la cuisson, de 0 à 1 (avec le temps entre deux ticks, pour l'animation). */
    public float progress(int i, float partialTick) {
        if (!used(i) || total[i] <= 0) return 0f;
        return Math.min(1f, (progress[i] + (done(i) ? 0f : partialTick)) / total[i]);
    }

    public boolean isEmpty() {
        for (int i = 0; i < MAX_PLACES; i++) if (used(i)) return false;
        return true;
    }

    /** Pourcentage de la cuisson la plus avancée qui n'est pas finie. */
    public int percent() {
        int best = 0;
        for (int i = 0; i < places(); i++) {
            if (used(i) && !done(i)) best = Math.max(best, Math.round(progress(i, 0f) * 100));
        }
        return best;
    }

    /** La place libre la plus proche du point visé (pixels, repère nord), ou -1. */
    int freePlace(float[] hit) {
        return nearest(hit, false);
    }

    /** La place cuite la plus proche du point visé, ou -1. */
    int cookedPlace(float[] hit) {
        return nearest(hit, true);
    }

    private int nearest(float[] hit, boolean wantDone) {
        GrillBlock.Spec spec = spec();
        if (spec == null) return -1;
        int best = -1;
        float bestDist = Float.MAX_VALUE;
        for (int i = 0; i < places(); i++) {
            if (wantDone ? !done(i) : used(i)) continue;
            float[] p = spec.place(i);
            float dx = p[0] - hit[0], dz = p[1] - hit[1], dist = dx * dx + dz * dz;
            if (dist < bestDist) {
                bestDist = dist;
                best = i;
            }
        }
        return best;
    }

    void put(int i, ItemStack input, Cuisine.Recipe recipe) {
        raw[i] = input;
        cooked[i] = fr.pandoramc.mob.Qualite.suit(input, recipe.result().copy());
        progress[i] = 0;
        total[i] = recipe.ticks();
        changed();
    }

    ItemStack take(int i) {
        ItemStack out = cooked[i].copy();
        raw[i] = ItemStack.EMPTY;
        cooked[i] = ItemStack.EMPTY;
        progress[i] = 0;
        total[i] = 0;
        changed();
        return out;
    }

    /** Ce qui tombe quand on casse le grill : l'aliment cuit s'il l'est, sinon l'aliment cru. */
    List<ItemStack> drops() {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < MAX_PLACES; i++) {
            if (!used(i)) continue;
            out.add(done(i) ? cooked[i].copy() : raw[i].copy());
        }
        return out;
    }

    private void changed() {
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, GrillBlockEntity grill) {
        for (int i = 0; i < MAX_PLACES; i++) {
            if (!grill.used(i) || grill.done(i)) continue;
            grill.progress[i]++;
            if (grill.done(i)) {
                // Cuit : petit « pschh » et tout le monde voit l'aliment fini.
                level.playSound(null, pos, Sons.GRILL_PRET.get(), SoundSource.BLOCKS, 0.7F, 1.0F);
                grill.changed();
            } else if (grill.progress[i] % 100 == 0) {
                grill.setChanged();
            }
        }
    }

    public static void clientTick(Level level, BlockPos pos, BlockState state, GrillBlockEntity grill) {
        GrillBlock.Spec spec = grill.spec();
        if (spec == null) return;
        RandomSource random = level.random;
        boolean cooking = false;
        for (int i = 0; i < grill.places(); i++) {
            if (!grill.used(i)) continue;
            float[] p = worldPlace(state, spec, i);
            double x = pos.getX() + p[0], y = pos.getY() + spec.height() / 16.0 + 0.08, z = pos.getZ() + p[1];
            if (grill.done(i)) {
                // Cuit : un peu de vapeur de temps en temps.
                if (random.nextInt(25) == 0) {
                    level.addParticle(ParticleTypes.WHITE_SMOKE, x + (random.nextDouble() - 0.5) * 0.15, y + 0.05,
                            z + (random.nextDouble() - 0.5) * 0.15, 0, 0.015, 0);
                }
                continue;
            }
            cooking = true;
            grill.progress[i] = Math.min(grill.progress[i] + 1, grill.total[i] - 1);
            // À mi-cuisson, l'aliment se retourne tout seul : le côté grillé passe au-dessus.
            if (grill.progress[i] == grill.total[i] / 2) {
                level.playLocalSound(x, y, z, Sons.GRILL_RETOURNE.get(), SoundSource.BLOCKS, 0.7F, 0.92F + random.nextFloat() * 0.16F, false);
            }
            if (grill.progress[i] == grill.total[i] / 2 + FLIP) {
                for (int k = 0; k < 3; k++) {
                    level.addParticle(ParticleTypes.WHITE_SMOKE, x + (random.nextDouble() - 0.5) * 0.35, y - 0.04,
                            z + (random.nextDouble() - 0.5) * 0.45, (random.nextDouble() - 0.5) * 0.02, 0.02, (random.nextDouble() - 0.5) * 0.02);
                }
            }
            boolean rate = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(grill.cooked[i].getItem()).equals(Cuisine.BURNT);
            boolean brule = rate && grill.progress[i] > grill.total[i] * 0.6f;
            // Vapeur claire qui monte des bords, fumée noire seulement si ça brûle.
            if (random.nextInt(brule ? 4 : 16) == 0) {
                level.addParticle(brule ? ParticleTypes.SMOKE : ParticleTypes.WHITE_SMOKE, x + (random.nextDouble() - 0.5) * 0.35, y,
                        z + (random.nextDouble() - 0.5) * 0.45, 0, 0.02 + random.nextDouble() * 0.015, 0);
            }
            // Une goutte de gras tombe sur les braises : petites flammes.
            if (random.nextInt(70) == 0) {
                double fx = x + (random.nextDouble() - 0.5) * 0.4, fz = z + (random.nextDouble() - 0.5) * 0.5;
                for (int k = 0; k < 3; k++) {
                    level.addParticle(ParticleTypes.SMALL_FLAME, fx + (random.nextDouble() - 0.5) * 0.08, y - 0.14, fz + (random.nextDouble() - 0.5) * 0.08, 0, 0.012 + 0.008 * k, 0);
                }
                level.playLocalSound(fx, y, fz, Sons.GRILL_FLAMBE.get(), SoundSource.BLOCKS, 0.35F, 0.9F + random.nextFloat() * 0.3F, false);
            }
        }
        grill.heatOld = grill.heat;
        grill.heat = cooking ? Math.min(1f, grill.heat + 0.04f) : Math.max(0f, grill.heat - 0.008f);
        if (cooking) {
            fr.pandoramc.cuisine.client.MijoteSon.suivre(grill, pos.getX() + 0.5, pos.getY() + spec.height() / 16.0, pos.getZ() + 0.5);
        }
    }

    /** Durée du retournement, en ticks. */
    public static final int FLIP = 12;
    /** Côté client : chaleur des braises (0 éteint, 1 rouge vif), qui monte vite et retombe doucement. */
    private float heat, heatOld;

    public float heat(float partialTick) {
        return heatOld + (heat - heatOld) * partialTick;
    }

    /** Où en est le retournement de mi-cuisson : 0 pas commencé, 1 fini. */
    public float flip(int i, float partialTick) {
        if (done(i)) return 1f;
        return Math.clamp((progress[i] + partialTick - total[i] / 2) / FLIP, 0f, 1f);
    }

    public boolean cooking() {
        for (int i = 0; i < places(); i++) if (used(i) && !done(i)) return true;
        return false;
    }

    /** Centre d'une place dans le bloc (0 à 1), tourné comme le bloc. */
    public static float[] worldPlace(BlockState state, GrillBlock.Spec spec, int i) {
        float[] p = spec.place(i);
        float x = p[0] / 16f, z = p[1] / 16f;
        return switch (state.getValue(GrillBlock.FACING)) {
            case EAST -> new float[] {1 - z, x};
            case SOUTH -> new float[] {1 - x, 1 - z};
            case WEST -> new float[] {z, 1 - x};
            default -> new float[] {x, z};
        };
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ListTag list = new ListTag();
        for (int i = 0; i < MAX_PLACES; i++) {
            if (!used(i)) continue;
            CompoundTag slot = new CompoundTag();
            slot.putInt("Place", i);
            if (!raw[i].isEmpty()) slot.put("Cru", raw[i].save(registries));
            slot.put("Cuit", cooked[i].save(registries));
            slot.putInt("Progres", progress[i]);
            slot.putInt("Duree", total[i]);
            list.add(slot);
        }
        tag.put("Grill", list);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        for (int i = 0; i < MAX_PLACES; i++) {
            raw[i] = ItemStack.EMPTY;
            cooked[i] = ItemStack.EMPTY;
            progress[i] = 0;
            total[i] = 0;
        }
        ListTag list = tag.getList("Grill", Tag.TAG_COMPOUND);
        for (int n = 0; n < list.size(); n++) {
            CompoundTag slot = list.getCompound(n);
            int i = slot.getInt("Place");
            if (i < 0 || i >= MAX_PLACES) continue;
            raw[i] = ItemStack.parseOptional(registries, slot.getCompound("Cru"));
            cooked[i] = ItemStack.parseOptional(registries, slot.getCompound("Cuit"));
            progress[i] = slot.getInt("Progres");
            total[i] = Math.max(1, slot.getInt("Duree"));
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
