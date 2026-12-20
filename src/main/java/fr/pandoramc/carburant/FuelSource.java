package fr.pandoramc.carburant;

/** Ce que le mini-jeu de pompage demande à un bloc source de carburant (draisine, cuve, cuve haute de deux blocs). */
public interface FuelSource {
    int reserveMax();

    double recharge();

    /** Une trappe à ouvrir avant de pomper (draisine) ? Sinon : vanne (cuve). */
    boolean hasHatch();
}
