package fr.pandoramc.laptop.client;

import fr.pandoramc.laptop.Embauche;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.network.PacketDistributor;

/** Côté client de l'appli Embauche : dernier état reçu du serveur et réponses en attente. */
public final class EmbaucheClient {
    /** Compte connecté (null : personne), tel que le serveur l'a envoyé. */
    static CompoundTag compte;
    /** Un état a déjà été reçu (sinon on affiche un chargement). */
    static boolean loaded;
    /** Réponses pas encore lues par l'appli, dans l'ordre. */
    static final java.util.ArrayDeque<CompoundTag> replies = new java.util.ArrayDeque<>();

    private EmbaucheClient() {}

    public static void receive(CompoundTag tag) {
        compte = tag.contains("Compte") ? tag.getCompound("Compte") : null;
        loaded = true;
        if (replies.size() < 32) replies.add(tag);
    }

    static void send(CompoundTag tag) {
        PacketDistributor.sendToServer(new Embauche.ActionPayload(tag));
    }

    static void send(String op) {
        CompoundTag t = new CompoundTag();
        t.putString("Op", op);
        send(t);
    }

    static void send(String op, String job) {
        CompoundTag t = new CompoundTag();
        t.putString("Op", op);
        t.putString("Job", job);
        send(t);
    }
}
