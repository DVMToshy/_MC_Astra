package fr.pandoramc.station;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.comptes.LedgerBlock;
import fr.pandoramc.comptes.LedgerBlockEntity;
import fr.pandoramc.comptes.Ledgers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Le marchand tient ses comptes : quelques secondes après qu'un joueur a fini d'acheter ou de vendre, s'il a un livre de
 * comptes à portée de main (un bloc juste à côté de lui), il prend son crayon et écrit une ligne par vente (jour, ce qui
 * a été vendu, montant ou troc). Si la double page est pleine, il tourne d'abord la page.
 * Une nouvelle vente pendant qu'il écrit l'interrompt ; il reprendra quelques secondes après la dernière vente.
 * Les bras sont posés par le client ({@link #arms}) pour viser le livre.
 */
public final class LedgerRoutine {
    /**
     * Le livre doit être à portée de main : dans un bloc juste à côté du marchand (diagonales comprises), au même niveau,
     * un bloc plus haut (sur un comptoir) ou plus bas. Plus loin, il n'écrit pas.
     */
    private static final int REACH = 1;
    /** Distance maximale (à l'horizontale) entre le marchand et le centre du livre, en blocs. */
    private static final double MAX_DISTANCE = 1.75;
    /** Attente après la dernière vente (2,5 s). */
    private static final int WAIT = 50;
    // Étapes (ticks) : les mains vont au livre, la page tourne (si pleine), la main va au début de la ligne, il écrit, il range.
    static final int GO = 8, MOVE = 4, BACK = 10;

    private final MerchantNpc npc;
    private long lastSale = -1;
    /** Ventes pas encore écrites, la plus ancienne d'abord. */
    private final java.util.List<Ledgers.Entry> pending = new java.util.ArrayList<>();
    /** Au plus autant de ventes en attente (au-delà, les plus anciennes sont oubliées). */
    private static final int MAX_PENDING = 12;
    private int tick = -1;
    private BlockPos book;
    private boolean turn;

    LedgerRoutine(MerchantNpc npc) {
        this.npc = npc;
    }

    boolean busy() {
        return tick >= 0;
    }

    static int writeAt(boolean turn) {
        return GO + (turn ? Ledgers.FLIP : 0) + MOVE;
    }

    static int end(boolean turn) {
        return writeAt(turn) + Ledgers.WRITE + BACK;
    }

    /** Une vente vient d'avoir lieu : il l'écrira quand le joueur aura fini (une ligne par vente). */
    void sale(Ledgers.Entry entry) {
        lastSale = npc.level().getGameTime();
        pending.add(entry);
        while (pending.size() > MAX_PENDING) pending.remove(0);
        if (tick >= 0) stop();
    }

    /**
     * La ligne à écrire pour un troc : date et heure réelles, prénom et nom RP de l'acheteur (sinon son pseudo), ce que le
     * marchand donne (« 3 Pain ») et ce qu'il reçoit (« 6 Terre »).
     * @param given items donnés par le joueur pour un seul achat
     * @param cents ignoré (monde sans argent) ; gardé pour ne pas changer l'appel
     */
    public static Ledgers.Entry entry(net.minecraft.server.level.ServerPlayer buyer, StationRecipe recipe, int bought, long cents,
                                      java.util.List<ItemStack> given) {
        int day = (int) (buyer.serverLevel().getDayTime() / 24000L) + 1;
        String text = describe(recipe.outputs, bought);
        return new Ledgers.Entry(day, System.currentTimeMillis(), rpName(buyer), text.isEmpty() ? "Troc" : text, describe(given, bought));
    }

    /** « Prénom Nom » du personnage RP, ou le pseudo s'il n'a pas encore créé son personnage. */
    private static String rpName(net.minecraft.server.level.ServerPlayer player) {
        net.minecraft.nbt.CompoundTag p = player.getData(fr.pandoramc.personnage.Personnage.DATA);
        String name = (p.getString("prenom") + " " + p.getString("nom")).trim();
        return name.isEmpty() ? player.getGameProfile().getName() : name;
    }

    /** « 3 Pain », ou « 3 Pain + 6 Bois » quand il y a plusieurs sortes d'items. */
    private static String describe(java.util.List<ItemStack> items, int times) {
        // Tous les items, chacun une fois (« 2 Terre + 1 Bûche de chêne ») : le livre doit montrer tout ce qui a changé de main.
        java.util.Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        for (ItemStack it : items) {
            if (!it.isEmpty()) counts.merge(it.getHoverName().getString(), it.getCount() * times, Integer::sum);
        }
        java.util.List<String> parts = new java.util.ArrayList<>();
        counts.forEach((name, n) -> parts.add(n + " " + name));
        return String.join(Ledgers.SEP, parts);
    }
        if (first.isEmpty()) return "";
        String s = first.getCount() * times + " " + first.getHoverName().getString();
        return kinds > 1 ? s + " +" + (kinds - 1) : s;
    }

    /** Appelé à chaque tick du PNJ, côté serveur ; {@code otherBusy} = il encaisse en ce moment. */
    void tick(boolean otherBusy) {
        if (!(npc.level() instanceof ServerLevel level)) return;
        if (tick < 0) {
            if (!pending.isEmpty() && !otherBusy && level.getGameTime() - lastSale >= WAIT) start(level);
            return;
        }
        LedgerBlockEntity ledger = ledger(level, book);
        if (ledger == null) {
            stop();
            return;
        }
        int w = writeAt(turn);
        Vec3[] t = targets(book, level.getBlockState(book), ledger.lines(), turn, tick);
        npc.getLookControl().setLookAt(t[0].x, t[0].y - 0.05, t[0].z, 30F, 40F);
        if (turn && tick == GO) {
            ledger.flip(level.getGameTime());
            level.playSound(null, book, SoundEvents.BOOK_PAGE_TURN, SoundSource.NEUTRAL, 1F, 1F);
        }
        if (tick == w - MOVE) hold(pencil());
        if (tick == w && !pending.isEmpty()) ledger.write(level.getGameTime(), pending.remove(0));
        if (tick == w + 4 || tick == w + 26) {
            level.playSound(null, book, SoundEvents.VILLAGER_WORK_CARTOGRAPHER, SoundSource.NEUTRAL, 0.5F, 1.1F + level.random.nextFloat() * 0.2F);
        }
        if (tick == w + Ledgers.WRITE + 2) hold(ItemStack.EMPTY);
        if (++tick > end(turn)) {
            stop();
            if (!pending.isEmpty()) start(level);   // d'autres ventes à écrire : ligne suivante
        }
    }

    private void start(ServerLevel level) {
        book = findBook(level);
        if (book == null) {           // pas de livre à portée de main : ces ventes ne sont pas notées
            pending.clear();
            return;
        }
        LedgerBlockEntity ledger = ledger(level, book);
        turn = ledger != null && ledger.full();
        tick = 0;
        npc.setLedger((int) (level.getGameTime() & 0x3FFFFFFF), book, turn);
    }

    void stop() {
        tick = -1;
        hold(ItemStack.EMPTY);
        npc.setLedger(-1, null, false);
    }

    private void hold(ItemStack stack) {
        npc.setItemSlot(EquipmentSlot.MAINHAND, stack);
        npc.setDropChance(EquipmentSlot.MAINHAND, 0F);
    }

    /** Le crayon du mod (ou une plume s'il n'existe pas). */
    private static ItemStack pencil() {
        Item item = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "crayon"));
        return new ItemStack(item == Items.AIR ? Items.FEATHER : item);
    }

    @Nullable
    private static LedgerBlockEntity ledger(ServerLevel level, BlockPos pos) {
        return pos != null && level.getBlockEntity(pos) instanceof LedgerBlockEntity l ? l : null;
    }

    @Nullable
    private BlockPos findBook(ServerLevel level) {
        BlockPos me = npc.blockPosition();
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(me.offset(-REACH, -1, -REACH), me.offset(REACH, 1, REACH))) {
            if (!(level.getBlockState(pos).getBlock() instanceof LedgerBlock)) continue;
            double dx = pos.getX() + 0.5 - npc.getX(), dz = pos.getZ() + 0.5 - npc.getZ();
            if (dx * dx + dz * dz > MAX_DISTANCE * MAX_DISTANCE) continue;
            double d = pos.distToCenterSqr(npc.getX(), npc.getEyeY() - 0.5, npc.getZ());
            if (d < bestDistance) {
                bestDistance = d;
                best = pos.immutable();
            }
        }
        return best;
    }

    // ---- Où vont les mains (serveur : regard ; client : bras) ----------------------------------

    private static float smooth(float k) {
        k = Mth.clamp(k, 0F, 1F);
        return k * k * (3 - 2 * k);
    }

    /**
     * Points visés à l'instant t (ticks depuis le début) : {pointe du crayon / main droite, main gauche}, dans le monde.
     * @param lines lignes de la double page (après le début de la ligne, elle est comptée)
     */
    static Vec3[] targets(BlockPos pos, BlockState state, int lines, boolean turn, float t) {
        int w = writeAt(turn);
        int idx = t < w ? (turn || lines >= 2 * Ledgers.LINES ? 0 : lines) : Math.max(0, lines - 1);
        int p = Math.min(1, idx / Ledgers.LINES), i = idx % Ledgers.LINES;
        float k = Mth.clamp((t - w) / Ledgers.WRITE, 0F, 1F), u = 0.1F + k * 4.6F;
        float tx = Ledgers.pageX(p, u) + 0.25F * Mth.sin(t * 2.3F);
        float ty = 1.2F + 0.5F * Math.max(0F, Mth.sin(t * 0.7F + 1));
        float tz = Ledgers.Z1 - (Ledgers.LINE0 + i * Ledgers.LINE_H + 0.3F) + 0.2F * Mth.cos(t * 2.3F);
        if (turn && t < w) {
            // La main droite prend le bord de la page de droite et la fait passer par-dessus le pli.
            float a = smooth((t - GO) / Ledgers.FLIP) * Mth.PI, r = 4.4F;
            float ex = Ledgers.GX - r * Mth.cos(a), ey = 1.3F + r * Mth.sin(a), ez = 6.5F;
            float m = smooth((t - GO - Ledgers.FLIP) / MOVE);
            tx = Mth.lerp(m, ex, tx);
            ty = Mth.lerp(m, ey, ty);
            tz = Mth.lerp(m, ez, tz);
        }
        // La main gauche tient le livre par le bord de la couverture, côté page de gauche.
        return new Vec3[] {Ledgers.toWorld(pos, state, tx, ty, tz), Ledgers.toWorld(pos, state, 13.4, 0.6, 7)};
    }

    /**
     * Client : angles des bras {droit xRot, droit yRot, gauche xRot, gauche yRot} pour viser le livre, à t ticks du début.
     * Les bras partent du repos et y reviennent à la fin.
     */
    public static float[] arms(MerchantNpc npc, float t, BlockPos pos, BlockState state, int lines, boolean turn) {
        float[] out = new float[4];
        int w = writeAt(turn);
        float a = smooth(t / GO) * (1 - smooth((t - w - Ledgers.WRITE) / BACK));
        if (a <= 0) return out;
        Vec3[] tg = targets(pos, state, lines, turn, t);
        double b = Math.toRadians(npc.yBodyRot);
        double fx = -Math.sin(b), fz = Math.cos(b), rx = -Math.cos(b), rz = -Math.sin(b);
        for (int arm = 0; arm < 2; arm++) {
            Vec3 d = tg[arm].subtract(npc.getX(), npc.getY(), npc.getZ());
            double f = (d.x * fx + d.z * fz) * 16, r = (d.x * rx + d.z * rz) * 16 - (arm == 0 ? 5 : -5), dn = 22 - d.y * 16;
            float xRot = (float) -Math.atan2(Math.sqrt(f * f + r * r), dn), yRot = (float) Math.atan2(r, f);
            out[arm * 2] = xRot * a;
            out[arm * 2 + 1] = yRot * a;
        }
        return out;
    }
}
