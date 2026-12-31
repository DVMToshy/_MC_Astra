package fr.pandoramc.trappe;

import java.util.Arrays;
import java.util.UUID;
import java.util.function.Consumer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** La trappe : le sol qui la cache, son propriétaire, et où en est son mouvement (le même calcul chez tous les joueurs). */
public class TrappeBlockEntity extends BlockEntity {
    public static final int REPOS = 0, TOURNE = 1, LEVE = 2, BAISSE = 3;
    /** Durées en ticks. Le volant se tourne en quatre gestes. */
    static final int GESTE = 14, GESTES = 4, TOUR = GESTE * GESTES, LEVEE = 26, DESCENTE = 20;
    /** Ce que le volant tourne à chaque geste, et la part du geste où les mains le tiennent. */
    private static final float ANGLE = 115, TIENT = 0.7F;
    private static final int RETOUR = 12;

    /** Client : quelqu'un vient de prendre le volant. */
    public static Consumer<TrappeBlockEntity> surTour = be -> {};

    /** Le sol de chaque case, dessiné sur le couvercle. */
    private final BlockState[] sol = new BlockState[4];
    @Nullable
    private UUID owner;
    int phase, qui = -1;
    long debut = Long.MIN_VALUE / 2;
    /** Volant lâché en route : il revient de cet angle. */
    private float lache;

    public TrappeBlockEntity(BlockPos pos, BlockState state) {
        super(Trappes.TYPE.get(), pos, state);
        Arrays.fill(sol, Blocks.DIRT.defaultBlockState());
    }

    // ---------------------------------------------------------------- état

    public BlockState sol(int partie) {
        return sol[partie];
    }

    void pose(@Nullable UUID owner, BlockState[] sol) {
        this.owner = owner;
        System.arraycopy(sol, 0, this.sol, 0, 4);
        change();
    }

    boolean canManage(Player player) {
        return owner == null || owner.equals(player.getUUID()) || fr.pandoramc.staff.Staff.isOp(player);
    }

    void phase(int phase, int qui) {
        lache = phase == REPOS && this.phase == TOURNE ? volant(0) : 0;
        this.phase = phase;
        this.qui = qui;
        debut = level.getGameTime();
        change();
    }

    private void change() {
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    public int phase() {
        return phase;
    }

    public int qui() {
        return qui;
    }

    public boolean ouverte() {
        return getBlockState().getValue(TrappeBlock.OPEN);
    }

    // ---------------------------------------------------------------- mouvement

    /** Ticks depuis le début du mouvement. */
    public float temps(float partiel) {
        return level == null ? 0 : Math.max(0, level.getGameTime() - debut + partiel);
    }

    private static float doux(float t) {
        t = Mth.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** De combien le volant a tourné, en degrés. */
    public float volant(float partiel) {
        float t = temps(partiel), fin = ANGLE * GESTES;
        return switch (phase) {
            case TOURNE -> {
                int n = Math.min((int) (t / GESTE), GESTES - 1);
                yield ANGLE * (n + doux((t - n * GESTE) / GESTE / TIENT));
            }
            case LEVE -> fin;
            case BAISSE -> fin * (1 - doux((t - DESCENTE * 0.5F) / (DESCENTE * 0.5F)));
            default -> ouverte() ? fin : lache * (1 - doux(t / RETOUR));
        };
    }

    /** Les mains : angle depuis les côtés du volant, et 0 à 1 quand elles le lâchent pour le reprendre plus loin. */
    public float[] mains(float partiel) {
        float t = Math.min(temps(partiel), TOUR - 0.01F), u = phase == TOURNE ? t % GESTE / GESTE : TIENT;
        if (u <= TIENT) return new float[] {ANGLE * (doux(u / TIENT) - 0.5F), 0};
        float r = (u - TIENT) / (1 - TIENT);
        return new float[] {ANGLE * (0.5F - doux(r)), Mth.sin(r * Mth.PI)};
    }

    /** 0 : verrous sortis, 1 : rentrés. Ils rentrent pendant les deux derniers gestes. */
    public float verrous(float partiel) {
        return doux((volant(partiel) / ANGLE - GESTES / 2F) / (GESTES / 2F));
    }

    /** 0 : fermée, 1 : couvercle debout. */
    public float ouverture(float partiel) {
        float t = temps(partiel);
        return switch (phase) {
            case TOURNE -> 0;
            case LEVE -> {
                // Lourd : il se décolle, monte, puis s'arrête sur ses vérins.
                float u = Mth.clamp(t / LEVEE, 0, 1);
                yield u < 0.18F ? 0.03F * doux(u / 0.18F) : 0.03F + 0.97F * doux((u - 0.18F) / 0.82F);
            }
            case BAISSE -> {
                float u = Mth.clamp(t / DESCENTE, 0, 1);
                yield 1 - u * u * (0.4F + 0.6F * u);
            }
            default -> ouverte() ? 1 : 0;
        };
    }

    /** Le milieu du volant du dessus ou du dessous, dans le monde. */
    public Vec3 centre(boolean dessous) {
        double[] c = TrappeBlock.tourne(getBlockState().getValue(TrappeBlock.FACING), 16, 19);
        return Vec3.atLowerCornerOf(worldPosition).add(c[0], (dessous ? 9.3 : 16.9) / 16, c[1]);
    }

    // ---------------------------------------------------------------- sauvegarde et envoi

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ListTag l = new ListTag();
        for (BlockState s : sol) l.add(NbtUtils.writeBlockState(s));
        tag.put("sol", l);
        if (owner != null) tag.putUUID("owner", owner);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        ListTag l = tag.getList("sol", Tag.TAG_COMPOUND);
        for (int i = 0; i < 4 && i < l.size(); i++) sol[i] = NbtUtils.readBlockState(registries.lookupOrThrow(Registries.BLOCK), l.getCompound(i));
        owner = tag.hasUUID("owner") ? tag.getUUID("owner") : null;
        // Seulement envoyé aux joueurs, jamais sauvegardé : rechargée, elle est ouverte ou fermée.
        if (!tag.contains("phase")) return;
        phase = tag.getInt("phase");
        qui = tag.getInt("qui");
        debut = tag.getLong("debut");
        lache = tag.getFloat("lache");
        if (phase == TOURNE) surTour.accept(this);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = saveCustomOnly(registries);
        tag.remove("owner");
        tag.putInt("phase", phase);
        tag.putInt("qui", qui);
        tag.putLong("debut", debut);
        tag.putFloat("lache", lache);
        return tag;
    }

    @Override
    @Nullable
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
