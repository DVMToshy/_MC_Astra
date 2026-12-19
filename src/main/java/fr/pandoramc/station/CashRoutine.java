package fr.pandoramc.station;

import java.util.UUID;

import fr.pandoramc.content.ContentDoorBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Le marchand encaisse : après chaque vente, s'il a une caisse enregistreuse intacte près de lui
 * (bloc avec un tiroir, voir {@link ContentDoorBlock.Door#drawer()}), il se tourne vers elle, l'ouvre,
 * regarde dedans, range le billet, compte la monnaie, referme le tiroir et se retourne vers le client.
 * Les gestes des bras sont joués par le client ({@link #arms}), à partir du début synchronisé de la scène.
 * Tout se passe côté serveur ; rien n'est enregistré (un redémarrage arrête simplement la scène).
 */
public final class CashRoutine {
    /** Distance de recherche de la caisse autour du PNJ (en blocs, à l'horizontale). */
    private static final int REACH = 3;

    // Étapes de la scène, en ticks (20 ticks = 1 seconde).
    private static final int OPEN = 6;          // il appuie sur une touche : le tiroir sort
    private static final int BILL_IN = 12;      // il tient le billet du client
    private static final int BILL_AWAY = 22;    // le billet est rangé
    private static final int COINS_1 = 28;      // il compte la monnaie
    private static final int COINS_2 = 36;
    private static final int CHANGE = 42;       // il ramasse la monnaie
    private static final int CLOSE = 48;        // il repousse le tiroir
    static final int END = 62;                  // les bras sont revenus le long du corps

    private final MerchantNpc npc;
    private int tick = -1;
    private BlockPos register;
    private UUID customer;
    /** Une autre vente pendant qu'il referme : il recommence juste après. */
    private boolean again;

    CashRoutine(MerchantNpc npc) {
        this.npc = npc;
    }

    /** Vrai pendant la scène : le PNJ ne regarde plus autour de lui. */
    boolean busy() {
        return tick >= 0;
    }

    /** Une vente vient d'avoir lieu avec ce joueur. */
    void sale(Player player) {
        if (!(npc.level() instanceof ServerLevel)) return;
        customer = player.getUUID();
        if (tick < 0) {
            start();
        } else if (tick > BILL_IN && tick < CLOSE) {
            // Tiroir encore ouvert : il range le nouveau billet (la scène repart de cette étape, bras compris).
            npc.setCashStart((int) (npc.level().getGameTime() & 0x3FFFFFFF) - (BILL_IN - 2));
            tick = BILL_IN - 2;
            hold(ItemStack.EMPTY);
        } else if (tick >= CLOSE) {
            again = true;
        }
    }

    private void start() {
        register = findRegister();
        tick = register == null ? -1 : 0;
        again = false;
        if (tick == 0) npc.setCashStart((int) (npc.level().getGameTime() & 0x3FFFFFFF));
    }

    /** Appelé à chaque tick du PNJ, côté serveur. */
    void tick() {
        if (tick < 0 || !(npc.level() instanceof ServerLevel level)) return;
        BlockState state = level.getBlockState(register);
        if (!isRegister(state) && tick < CLOSE) {   // caisse cassée ou retirée entre-temps
            stop();
            return;
        }
        // Il regarde dans le tiroir, puis le client quand il lui rend la monnaie.
        Player client = customer == null ? null : level.getPlayerByUUID(customer);
        if (tick < CLOSE + 4 || client == null) lookIntoDrawer(state);
        else npc.getLookControl().setLookAt(client, 30F, 30F);

        switch (tick) {
            case OPEN -> ContentDoorBlock.openAuto(level, register);
            case BILL_IN -> hold(new ItemStack(Items.PAPER));
            case BILL_AWAY -> {
                hold(ItemStack.EMPTY);
                level.playSound(null, register, SoundEvents.BOOK_PAGE_TURN, SoundSource.NEUTRAL, 0.8F, 1.3F);
            }
            case COINS_1, COINS_2, CHANGE -> coins(level, tick == COINS_1 ? 1.5F : tick == COINS_2 ? 1.7F : 1.4F);
            case CLOSE -> ContentDoorBlock.closeAuto(level, register);
            default -> {}
        }
        if (++tick > END) {
            stop();
            if (again) start();
        }
    }

    /** Arrête la scène (fin, PNJ retiré, caisse cassée) : mains vides, tiroir refermé. */
    void stop() {
        if (tick >= OPEN && tick < CLOSE && register != null && npc.level() instanceof ServerLevel level) {
            ContentDoorBlock.closeAuto(level, register);
        }
        tick = -1;
        hold(ItemStack.EMPTY);
        npc.setCashStart(-1);
    }

    private void hold(ItemStack stack) {
        npc.setItemSlot(EquipmentSlot.MAINHAND, stack);
        npc.setDropChance(EquipmentSlot.MAINHAND, 0F);
    }

    private void coins(ServerLevel level, float pitch) {
        level.playSound(null, register, SoundEvents.CHAIN_STEP, SoundSource.NEUTRAL, 0.6F, pitch);
        level.playSound(null, register, SoundEvents.AMETHYST_BLOCK_HIT, SoundSource.NEUTRAL, 0.35F, pitch + 0.3F);
    }

    /** Il regarde le fond du tiroir : un peu devant la caisse, côté tiroir, et en bas. */
    private void lookIntoDrawer(BlockState state) {
        Direction front = state.hasProperty(HorizontalDirectionalBlock.FACING)
                ? state.getValue(HorizontalDirectionalBlock.FACING) : Direction.NORTH;
        double x = register.getX() + 0.5 + front.getStepX() * 0.55;
        double z = register.getZ() + 0.5 + front.getStepZ() * 0.55;
        npc.getLookControl().setLookAt(x, register.getY() + 0.1, z, 30F, 40F);
    }

    /** Caisse intacte : un bloc avec un tiroir qui s'ouvre (la caisse cassée est un bloc simple). */
    private static boolean isRegister(BlockState state) {
        return state.getBlock() instanceof ContentDoorBlock block && block.door().drawer() && !block.door().locked();
    }

    @Nullable
    private BlockPos findRegister() {
        BlockPos me = npc.blockPosition();
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(me.offset(-REACH, -2, -REACH), me.offset(REACH, 2, REACH))) {
            if (!isRegister(npc.level().getBlockState(pos))) continue;
            double d = pos.distToCenterSqr(npc.getX(), npc.getEyeY() - 0.5, npc.getZ());
            if (d < bestDistance) {
                bestDistance = d;
                best = pos.immutable();
            }
        }
        return best;
    }

    // ---- Gestes des bras (client) -----------------------------------------------------------
    // Clés : tick, bras droit (levé vers l'avant, rentré vers le milieu), bras gauche (idem), en radians.
    // Premier angle négatif = bras tendu vers l'avant ; second angle = la main va vers le milieu, au-dessus du tiroir.
    private static final float[][] KEYS = {
            {0, 0, 0, 0, 0},
            {4, -1.05F, 0.10F, -0.35F, 0},          // il tape sur le clavier
            {6, -0.85F, 0.12F, -0.40F, 0},
            {10, -0.95F, 0.25F, -0.95F, 0.25F},    // les deux mains au-dessus du tiroir
            {14, -1.10F, 0.15F, -0.90F, 0.25F},    // billet tenu au-dessus du casier
            {18, -0.80F, 0.30F, -0.90F, 0.25F},    // il le glisse sous la pince
            {22, -0.90F, 0.25F, -0.85F, 0.20F},
            {26, -0.75F, 0.30F, -1.00F, 0.30F},    // il compte : une main puis l'autre
            {30, -1.00F, 0.25F, -0.75F, 0.30F},
            {34, -0.75F, 0.30F, -1.00F, 0.30F},
            {38, -1.00F, 0.25F, -0.75F, 0.30F},
            {42, -0.80F, 0.35F, -0.95F, 0.25F},    // il ramasse la monnaie
            {46, -0.60F, 0.20F, -1.15F, 0.15F},    // main gauche contre le tiroir
            {50, -0.40F, 0.10F, -1.35F, 0.10F},    // il le repousse
            {54, -0.20F, 0.05F, -0.50F, 0},
            {END, 0, 0, 0, 0}};

    /**
     * Angles des bras à l'instant t (ticks depuis le début) : {droit en avant, droit vers le milieu, gauche en avant, gauche vers le milieu},
     * ajoutés à la pose normale du modèle. Mouvement doux entre deux clés.
     */
    public static float[] arms(float t) {
        float[] out = new float[4];
        if (t < 0 || t > END) return out;
        for (int i = 1; i < KEYS.length; i++) {
            float[] a = KEYS[i - 1], b = KEYS[i];
            if (t > b[0]) continue;
            float k = (t - a[0]) / (b[0] - a[0]);
            k = k * k * (3 - 2 * k);
            for (int j = 0; j < 4; j++) out[j] = a[j + 1] + (b[j + 1] - a[j + 1]) * k;
            // petits gestes des doigts pendant qu'il compte
            if (t > 24 && t < 44) out[0] += 0.05F * (float) Math.sin(t * 1.9);
            return out;
        }
        return out;
    }
}
