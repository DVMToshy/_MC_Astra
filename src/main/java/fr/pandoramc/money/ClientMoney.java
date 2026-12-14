package fr.pandoramc.money;

/** Côté client : derniers soldes reçus du serveur, en centimes. */
public final class ClientMoney {
    public static long cash = 0;
    public static long bank = 0;

    private ClientMoney() {}
}
