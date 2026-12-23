package fr.pandoramc.immobilier;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import fr.pandoramc.document.Documents;
import fr.pandoramc.document.Documents.Doc;
import fr.pandoramc.generateur.Bases;
import fr.pandoramc.immobilier.Immobilier.Bien;
import fr.pandoramc.immobilier.Immobilier.Etat;
import fr.pandoramc.immobilier.Immobilier.Expulsion;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Expulsion d'un habitant : décidée sur le PC de faction (délai et message), imprimée, puis collée sur la sonnette du logement. Le délai,
 * en jours réels, part à ce moment-là ; à la fin, l'habitant perd le logement. Rien de ce qu'il y a laissé n'est touché.
 */
public final class Expulsions {
    public static final int JOURS_MIN = 1, JOURS_MAX = 30, MESSAGE = 160;
    private static final long JOUR = 86_400_000L;
    private static final int COULEUR = 0x8C2A1C;

    private Expulsions() {}

    /** Un logement loué ou acheté ne se reprend pas d'un clic : il faut expulser son habitant (le staff, lui, le peut depuis le F6). */
    public static boolean habite(Bien b) {
        return b.habitant != null && b.etat == Immobilier.OCCUPE;
    }

    static String date(long ms) {
        return DateTimeFormatter.ofPattern("dd/MM/yyyy 'à' HH:mm", Locale.FRANCE).format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()));
    }

    private static String nom(Bien b) {
        return b.nom.isEmpty() ? "ce logement" : "« " + b.nom + " »";
    }

    private static String jours(int n) {
        return n + (n > 1 ? " jours" : " jour");
    }

    // ---------------------------------------------------------------- sur le PC

    static String decider(MinecraftServer server, Bien b, int jours, String message) {
        if (!habite(b)) return "Personne n'habite ce logement.";
        if (b.expulsion != null && b.expulsion.fin() > 0) return "L'avis est déjà affiché : annule d'abord cette expulsion.";
        // Un nouveau numéro : les avis imprimés avant ne valent plus.
        b.expulsion = new Expulsion(ImmobilierData.get(server).numero(), Math.clamp(jours, JOURS_MIN, JOURS_MAX), message, 0);
        ImmobilierNetwork.change(server);
        return "Expulsion prête : imprime l'avis, puis colle-le sur la sonnette.";
    }

    static String annuler(MinecraftServer server, Bien b) {
        Expulsion e = b.expulsion;
        if (e == null) return "Aucune expulsion en cours.";
        b.expulsion = null;
        if (e.fin() > 0 && b.habitant != null) prevenir(server, b.habitant, "Ton expulsion de " + nom(b) + " est annulée : tu gardes le logement.");
        ImmobilierNetwork.change(server);
        return "Expulsion annulée.";
    }

    /** L'avis tel qu'on le lit ; une fois affiché, il porte la date limite. */
    static Doc texte(MinecraftServer server, String agence, Bien b) {
        Expulsion e = b.expulsion;
        String corps = "À l'habitant de ce logement.\n\nVous devez avoir quitté les lieux dans un délai de " + jours(e.jours())
                + ", compté à partir de l'affichage de cet avis sur votre sonnette. Passé ce délai, le logement ne sera plus à vous.";
        if (!e.message().isEmpty()) corps += "\n\n" + e.message();
        Etat etat = ImmobilierData.get(server).agences.get(agence);
        boolean faction = fr.pandoramc.generateur.Comptes.created(server, agence);
        String qui = faction ? Bases.name(server, agence) : etat == null ? "" : etat.reglages.agence();
        return new Doc(Doc.EXPULSION, b.nom.isEmpty() ? "Logement n° " + b.id : b.nom, corps,
                e.fin() > 0 ? "avant le " + date(e.fin()) : jours(e.jours()) + " après l'affichage", b.lieu, "", qui,
                faction ? Bases.color(server, agence) : 0x8A8E95, "", COULEUR);
    }

    static ItemStack avis(MinecraftServer server, String agence, Bien b) {
        ItemStack stack = new ItemStack(Documents.DOCUMENT.get());
        stack.set(Documents.DOC.get(), texte(server, agence, b));
        CompoundTag t = new CompoundTag();
        t.putInt("Avis", b.expulsion.numero());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(t));
        return stack;
    }

    /** Numéro de cet avis d'expulsion, 0 si l'objet n'en est pas un. */
    static int numero(ItemStack stack) {
        return stack.is(Documents.DOCUMENT.get()) ? stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getInt("Avis") : 0;
    }

    // ---------------------------------------------------------------- à la porte

    /** Colle l'avis sur la sonnette : le délai commence. */
    static void coller(ServerPlayer p, ItemStack stack, SonnetteBlockEntity s) {
        Bien b = s.fiche();
        Expulsion e = b == null || b.supprime > 0 ? null : b.expulsion;
        String non = e == null || e.numero() != numero(stack) ? autre(p.server, numero(stack)) : e.fin() > 0 ? "Cet avis est déjà affiché ici." : null;
        if (non != null) {
            p.displayClientMessage(Component.literal(non), true);
            return;
        }
        long fin = System.currentTimeMillis() + e.jours() * JOUR;
        b.expulsion = new Expulsion(e.numero(), e.jours(), e.message(), fin);
        stack.shrink(1);
        ImmobilierNetwork.change(p.server);
        s.suivre();
        s.getLevel().playSound(null, s.getBlockPos(), SoundEvents.BOOK_PAGE_TURN, SoundSource.BLOCKS, 1F, 0.8F);
        p.displayClientMessage(Component.literal("Avis affiché : départ le " + date(fin) + " au plus tard."), true);
        if (b.habitant != null) prevenir(p.server, b.habitant, rappel(b));
    }

    /** Pourquoi un avis ne va pas sur cette sonnette. */
    private static String autre(MinecraftServer server, int numero) {
        for (Etat e : ImmobilierData.get(server).agences.values()) {
            for (Bien b : e.biens) {
                if (b.expulsion != null && b.expulsion.numero() == numero) return "Cet avis est pour " + nom(b) + ", pas pour ce logement.";
            }
        }
        return "Cet avis n'est plus valable.";
    }

    private static String rappel(Bien b) {
        return "Avis d'expulsion pour " + nom(b) + " : tu dois être parti le " + date(b.expulsion.fin()) + " au plus tard. Lis l'avis sur ta sonnette.";
    }

    // ---------------------------------------------------------------- le temps passe

    @SubscribeEvent
    public static void surTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 100 == 0) echeances(event.getServer(), System.currentTimeMillis());
    }

    static void echeances(MinecraftServer server, long maintenant) {
        List<Bien> finis = new ArrayList<>();
        for (Etat e : ImmobilierData.get(server).agences.values()) {
            for (Bien b : e.biens) if (b.expulsion != null && b.expulsion.fin() > 0 && b.expulsion.fin() <= maintenant) finis.add(b);
        }
        if (finis.isEmpty()) return;
        for (Bien b : finis) {
            UUID qui = b.habitant;
            ImmobilierNetwork.loger(server, b, null);
            b.expulsion = null;
            if (qui != null) prevenir(server, qui, "Le délai est passé : " + nom(b) + " n'est plus à toi.");
        }
        ImmobilierNetwork.change(server);
    }

    /** Dit au joueur ce qui arrive à son logement, ou le lui garde pour sa prochaine connexion. */
    private static void prevenir(MinecraftServer server, UUID qui, String s) {
        ServerPlayer p = server.getPlayerList().getPlayer(qui);
        if (p != null) dire(p, s);
        else ImmobilierData.get(server).courrier(qui, s);
    }

    private static void dire(ServerPlayer p, String s) {
        p.sendSystemMessage(Component.literal(s).withStyle(ChatFormatting.GOLD));
    }

    @SubscribeEvent
    public static void surConnexion(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        ImmobilierData data = ImmobilierData.get(p.server);
        List<String> recus = data.releverCourrier(p.getUUID());
        for (String s : recus) dire(p, s);
        for (Etat e : data.agences.values()) {
            for (Bien b : e.biens) {
                if (b.supprime > 0 || b.expulsion == null || b.expulsion.fin() == 0 || !p.getUUID().equals(b.habitant)) continue;
                String s = rappel(b);
                if (!recus.contains(s)) dire(p, s);
            }
        }
    }
}
