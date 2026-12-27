package fr.pandoramc.content;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import fr.pandoramc.cadre.CadreBlock;
import fr.pandoramc.cadre.CadreBlockEntity;
import fr.pandoramc.loot.Loot;
import fr.pandoramc.loot.LootMenu;
import fr.pandoramc.loot.LootNetwork;
import fr.pandoramc.staff.ClientStaff;
import fr.pandoramc.staff.Grade;
import fr.pandoramc.staff.Staff;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * Coffres énigmes (blocs avec "enigme": true) : leur code est écrit sur un indice posé dans le monde (cadre photo, post-it, note,
 * ardoise, graffiti). Le staff (ou un joueur en créatif) les relie : accroupi + clic droit sur le coffre, puis clic droit sur l'indice.
 * Le serveur tire un code, l'écrit sur l'indice, et le coffre ne s'ouvre plus qu'avec ce code. Un clic sur un 2e indice juste après
 * coupe le code en deux : les 2 premiers chiffres sur l'un, les 2 derniers sur l'autre. Dedans : le loot réglé dans Systèmes › Loot.
 * Quand le loot réapparaît, un nouveau code peut remplacer l'ancien, sur le coffre et sur ses indices.
 */
public final class Enigmes {
    /** Temps pour cliquer sur l'indice après avoir choisi le coffre, puis sur un 2e indice. */
    private static final int DELAI = 20 * 120, DELAI_2 = 20 * 45;
    /** Il faut être tout contre le coffre pour l'ouvrir (la fouille se ferme quand on s'éloigne). */
    private static final double PRES = 2.5;

    /** @param premier l'indice qui vient d'être relié à ce coffre (null : pas encore) */
    private record Choix(GlobalPos coffre, long fin, BlockPos premier) {}

    /** Serveur : coffre choisi par chaque membre du staff, en attente de ses indices. */
    private static final Map<UUID, Choix> CHOIX = new HashMap<>();

    private Enigmes() {}

    public static boolean est(Block block) {
        return block instanceof ContentDoorBlock b && b.door().enigme();
    }

    /** Coffre énigme fermé (celui qu'on pose) : la version ouverte n'apparaît que pendant la fouille. */
    public static boolean estFerme(Block block) {
        return block instanceof ContentDoorBlock b && b.door().enigme() && !b.door().open();
    }

    private static boolean peutRelier(Player player) {
        if (player.isCreative()) return true;
        return player instanceof ServerPlayer sp ? Staff.shown(sp) != Grade.AUCUN : player.level().isClientSide && ClientStaff.grade != Grade.AUCUN;
    }

    private static void dire(Player player, String texte) {
        player.displayClientMessage(Component.literal(texte), true);
    }

    // ---------------------------------------------------------------- relier un coffre à ses indices

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void surClic(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        if (event.getHand() != InteractionHand.MAIN_HAND || player.isSpectator() || !peutRelier(player)) return;
        Level level = event.getLevel();
        BlockPos pos = event.getPos();
        if (level.getBlockState(pos).is(ContentDoors.TOP.get())) pos = pos.below();
        Block block = level.getBlockState(pos).getBlock();
        if (est(block)) {
            // Un autre bloc en main : on le pose contre le coffre, comme d'habitude.
            if (!player.isShiftKeyDown() || construit(event.getItemStack())) return;
            fini(event);
            if (player instanceof ServerPlayer sp && level instanceof ServerLevel sl) choisir(sp, sl, pos.immutable());
        } else if (block instanceof CadreBlock c && c.vide() == null) {
            if (level.isClientSide) {
                if (player.isShiftKeyDown() && !construit(event.getItemStack())) fini(event);
                return;
            }
            if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel sl) || !(level.getBlockEntity(pos) instanceof CadreBlockEntity cadre)) return;
            Choix choix = CHOIX.remove(player.getUUID());
            if (choix != null && sl.getServer().overworld().getGameTime() <= choix.fin()) {
                fini(event);
                if (!choix.coffre().dimension().equals(level.dimension())) dire(sp, "Le coffre énigme et l'indice doivent être dans le même monde.");
                else relier(sp, sl, choix, cadre);
            } else if (player.isShiftKeyDown() && !construit(event.getItemStack())) {
                fini(event);
                BlockPos lie = cadre.coffre();
                dire(sp, lie == null ? "Choisis d'abord un coffre énigme : accroupi + clic droit dessus."
                        : "Cet indice donne " + (cadre.code().contains("_") ? "la moitié du" : "le") + " code du coffre énigme en " + lie.getX() + " " + lie.getY() + " " + lie.getZ() + ".");
            }
        }
    }

    /** Un bloc à poser en main (sauf un coffre ou un indice, qu'on a souvent encore en main juste après les avoir posés). */
    private static boolean construit(ItemStack stack) {
        return stack.getItem() instanceof BlockItem b && !(b.getBlock() instanceof ContentDoorBlock) && !(b.getBlock() instanceof CadreBlock);
    }

    private static void fini(PlayerInteractEvent.RightClickBlock event) {
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    private static void choisir(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof DoorBlockEntity coffre)) return;
        CHOIX.put(player.getUUID(), new Choix(GlobalPos.of(level.dimension(), pos), player.server.overworld().getGameTime() + DELAI, null));
        signe(player, level, pos);
        level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.5F, 1.4F);
        dire(player, (coffre.hasCode() ? "Coffre énigme choisi (code actuel : " + coffre.code() + ")." : "Coffre énigme choisi.")
                + " Maintenant, clic droit sur un indice posé (photo, post-it...).");
    }

    private static void relier(ServerPlayer player, ServerLevel level, Choix choix, CadreBlockEntity cadre) {
        BlockPos pos = choix.coffre().pos(), indice = cadre.getBlockPos().immutable(), premier = choix.premier();
        if (!est(level.getBlockState(pos).getBlock()) || !(level.getBlockEntity(pos) instanceof DoorBlockEntity coffre)) {
            dire(player, "Ce coffre énigme n'existe plus.");
            return;
        }
        if (indice.equals(premier)) {   // encore le même : on attend toujours un autre indice
            CHOIX.put(player.getUUID(), choix);
            dire(player, "Déjà relié. Clique sur un autre indice pour couper le code en deux.");
            return;
        }
        boolean deux = premier != null && premier.equals(coffre.cadre) && coffre.cadre2 == null && relie(level, premier, pos);
        // Un indice ne sert qu'à un seul coffre : l'ancien coffre de celui-ci n'a plus de code, et son autre moitié s'efface.
        BlockPos autre = cadre.coffre();
        if (autre != null && !autre.equals(pos) && level.getBlockEntity(autre) instanceof DoorBlockEntity ancien && (indice.equals(ancien.cadre) || indice.equals(ancien.cadre2))) {
            if (ancien.cadre != null) effacer(level, ancien.cadre, autre);
            if (ancien.cadre2 != null) effacer(level, ancien.cadre2, autre);
            ancien.relier("", null, null);
        }
        if (!deux) {   // on repart de zéro : les anciens indices de ce coffre s'effacent
            if (coffre.cadre != null) effacer(level, coffre.cadre, pos);
            if (coffre.cadre2 != null) effacer(level, coffre.cadre2, pos);
        }
        String code = deux ? coffre.code() : tirer(level, coffre);
        ecrire(level, pos, coffre, code, deux ? premier : indice, deux ? indice : null);
        signe(player, level, indice);
        signe(player, level, pos);
        level.playSound(null, indice, SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, SoundSource.BLOCKS, 0.8F, 1.1F);
        if (deux) dire(player, "Code coupé en deux : " + code.substring(0, 2) + " sur le premier indice, " + code.substring(2) + " sur celui-ci.");
        else {
            CHOIX.put(player.getUUID(), new Choix(choix.coffre(), player.server.overworld().getGameTime() + DELAI_2, indice));
            dire(player, "Relié ! Code : " + code + ". Pour le couper en deux, clique sur un 2e indice.");
        }
    }

    private static String tirer(ServerLevel level, DoorBlockEntity coffre) {
        String code;
        do code = String.format("%04d", level.random.nextInt(10000)); while (code.equals(coffre.code()));
        return code;
    }

    private static boolean relie(ServerLevel level, BlockPos indice, BlockPos coffre) {
        return level.getBlockEntity(indice) instanceof CadreBlockEntity cadre && coffre.equals(cadre.coffre());
    }

    /** Écrit ce code sur l'indice, ou une moitié sur chacun des deux ; le tiret garde la place des chiffres qui sont sur l'autre. */
    private static void ecrire(ServerLevel level, BlockPos pos, DoorBlockEntity coffre, String code, BlockPos un, BlockPos deux) {
        coffre.relier(code, un, deux);
        if (level.getBlockEntity(un) instanceof CadreBlockEntity c) c.ecrire(deux == null ? code : code.substring(0, 2) + "__", pos.immutable());
        if (deux != null && level.getBlockEntity(deux) instanceof CadreBlockEntity c) c.ecrire("__" + code.substring(2), pos.immutable());
    }

    /** Efface le code de l'indice, s'il est bien relié à ce coffre. */
    private static void effacer(ServerLevel level, BlockPos photo, BlockPos coffre) {
        if (level.getBlockEntity(photo) instanceof CadreBlockEntity cadre && coffre.equals(cadre.coffre())) cadre.ecrire("", null);
    }

    /** Petites étincelles, vues seulement par celui qui relie. */
    private static void signe(ServerPlayer player, ServerLevel level, BlockPos pos) {
        Vec3 c = Vec3.atCenterOf(pos);
        level.sendParticles(player, ParticleTypes.WAX_ON, true, c.x, c.y, c.z, 14, 0.4, 0.4, 0.4, 0.5);
    }

    // ---------------------------------------------------------------- ouvrir

    /** Clic droit normal : le pavé numérique, ou la porte si elle est restée ouverte. */
    static void clic(ServerPlayer player, ServerLevel level, BlockPos pos, ContentDoorBlock block, DoorBlockEntity coffre) {
        if (player.position().distanceToSqr(Vec3.atBottomCenterOf(pos)) > PRES * PRES) {
            dire(player, "Approche-toi du coffre");
        } else if (block.door().open()) {
            if (regarde(level, pos, null)) montrer(player, level, pos, coffre);
            else block.closeDoor(level, pos, coffre);
        } else if (coffre.hasCode()) {
            Keypad.open(player, pos, false);
        } else {
            level.playSound(null, pos, SoundEvents.CHEST_LOCKED, SoundSource.BLOCKS, 0.7F, 1.2F);
            dire(player, peutRelier(player) ? "Coffre énigme sans indice : accroupi + clic droit dessus, puis clic droit sur une photo, un post-it..." : "Verrouillé");
        }
    }

    /** La porte vient de s'ouvrir : le loot, ou rien s'il a déjà été pris (la porte se referme alors toute seule). */
    static void montrer(ServerPlayer player, ServerLevel level, BlockPos pos, DoorBlockEntity coffre) {
        Loot.Category loot = Loot.forBlock(level.getBlockState(pos).getBlock());
        long fin = loot == null ? 0 : LootNetwork.fouiller(player, level, pos, loot, coffre.renouveler);
        if (fin != coffre.renouveler) {
            coffre.renouveler = fin;
            coffre.setChanged();
        }
        if (!regarde(level, pos, null)) {
            coffre.refermer = true;
            coffre.busyUntil = level.getGameTime() + 20;
            level.scheduleTick(pos, level.getBlockState(pos).getBlock(), 20);
        }
    }

    /** Quelqu'un (à part ce joueur) fouille-t-il ce coffre ? */
    static boolean regarde(ServerLevel level, BlockPos pos, Player sauf) {
        for (ServerPlayer p : level.players()) if (p != sauf && p.containerMenu instanceof LootMenu m && pos.equals(m.pos())) return true;
        return false;
    }

    /** Un joueur ferme la fouille : le dernier referme la porte. */
    public static void quitte(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        if (level.isLoaded(pos) && level.getBlockState(pos).getBlock() instanceof ContentDoorBlock block && block.door().enigme() && block.door().open()
                && level.getBlockEntity(pos) instanceof DoorBlockEntity coffre && !regarde(level, pos, player)) block.closeDoor(level, pos, coffre);
    }

    // ---------------------------------------------------------------- réapparition

    /** Coffre refermé : on se réveille quand son loot réapparaît. */
    static void programmer(ServerLevel level, BlockPos pos, DoorBlockEntity coffre) {
        if (coffre.renouveler <= 0) return;
        long reste = Math.max(1, coffre.renouveler - level.getGameTime());
        level.getBlockTicks().clearArea(new BoundingBox(pos));   // un ancien réveil au même endroit empêcherait le nouveau
        level.scheduleTick(pos, level.getBlockState(pos).getBlock(), (int) Math.min(reste, Integer.MAX_VALUE));
    }

    /** Le loot est revenu : nouveau code sur le coffre et sur ses indices (si c'est réglé ainsi, et s'ils sont toujours là). */
    static void reapparaitre(ServerLevel level, BlockPos pos, BlockState state, DoorBlockEntity coffre) {
        if (coffre.renouveler <= 0) return;
        if (level.getGameTime() < coffre.renouveler) {
            programmer(level, pos, coffre);
            return;
        }
        coffre.renouveler = 0;
        coffre.setChanged();
        Loot.Category loot = Loot.forBlock(state.getBlock());
        if (loot == null || !loot.nouveauCode() || coffre.cadre == null) return;
        if (!relie(level, coffre.cadre, pos) || coffre.cadre2 != null && !relie(level, coffre.cadre2, pos)) return;
        ecrire(level, pos, coffre, tirer(level, coffre), coffre.cadre, coffre.cadre2);
    }

    /** Coffre cassé : ses indices perdent leur code. */
    static void casse(ServerLevel level, BlockPos pos, DoorBlockEntity coffre) {
        LootNetwork.oublier(level, pos);
        if (coffre.cadre != null && level.isLoaded(coffre.cadre)) effacer(level, coffre.cadre, pos);
        if (coffre.cadre2 != null && level.isLoaded(coffre.cadre2)) effacer(level, coffre.cadre2, pos);
    }

    @SubscribeEvent
    public static void surDepart(PlayerEvent.PlayerLoggedOutEvent event) {
        CHOIX.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void surArret(ServerStoppedEvent event) {
        CHOIX.clear();
    }
}
