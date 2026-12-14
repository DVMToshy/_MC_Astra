package fr.pandoramc.money;

import java.util.function.Supplier;

import com.mojang.serialization.Codec;

import fr.pandoramc.PandoraMC;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Argent des joueurs, en dollars : ce qu'ils ont en poche (espèces) et en banque.
 * Les montants sont gardés en centimes pour éviter les erreurs d'arrondi.
 * Pour l'instant aucun moyen d'en gagner (Ethan : « on verra plus tard ») : tout commence à 0 $.
 */
public final class Money {
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, PandoraMC.MODID);

    public static final Supplier<AttachmentType<Long>> CASH = ATTACHMENTS.register("cash",
            () -> AttachmentType.builder(() -> 0L).serialize(Codec.LONG).copyOnDeath().build());

    public static final Supplier<AttachmentType<Long>> BANK = ATTACHMENTS.register("bank",
            () -> AttachmentType.builder(() -> 0L).serialize(Codec.LONG).copyOnDeath().build());

    /** Montant maximal d'un solde : 1 milliard de dollars. */
    public static final long MAX = 100_000_000_000L;

    private Money() {}

    public static void register(IEventBus modEventBus) {
        ATTACHMENTS.register(modEventBus);
    }

    private static Supplier<AttachmentType<Long>> account(boolean bank) {
        return bank ? BANK : CASH;
    }

    /** Solde en centimes : en banque si {@code bank}, sinon en poche. */
    public static long get(Player player, boolean bank) {
        return player.getData(account(bank));
    }

    public static void set(ServerPlayer player, boolean bank, long cents) {
        player.setData(account(bank), Math.clamp(cents, 0L, MAX));
        sync(player);
    }

    /** Retire {@code cents} si le joueur les a. Renvoie false sinon (rien n'est retiré). */
    public static boolean pay(ServerPlayer player, boolean bank, long cents) {
        if (cents <= 0) return true;
        long have = get(player, bank);
        if (have < cents) return false;
        set(player, bank, have - cents);
        return true;
    }

    /** Envoie les deux soldes au joueur (affichés dans la boutique). */
    public static void sync(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new BalancePayload(get(player, false), get(player, true)));
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sync(player);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sync(player);
    }

    /** « 12 $ », « 2,50 $ », « 1 240 $ ». */
    public static String format(long cents) {
        long dollars = Math.abs(cents) / 100;
        long rest = Math.abs(cents) % 100;
        StringBuilder text = new StringBuilder(Long.toString(dollars));
        for (int i = text.length() - 3; i > 0; i -= 3) text.insert(i, ' ');
        if (rest != 0) text.append(',').append(rest < 10 ? "0" : "").append(rest);
        return (cents < 0 ? "-" : "") + text + " $";
    }

    /** Lit un prix tapé par un admin : « 12 », « 2,5 », « 2.50 », « 12 $ ». -1 si invalide. */
    public static long parse(String text) {
        String clean = text.replace("$", "").replace(" ", "").replace(" ", "").replace(',', '.').strip();
        if (clean.isEmpty()) return 0;
        try {
            var value = new java.math.BigDecimal(clean);
            if (value.signum() < 0) return -1;
            return value.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            return -1;
        }
    }
}
