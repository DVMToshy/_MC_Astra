package fr.pandoramc.atelier.client;

import fr.pandoramc.atelier.Etapes.Etape;

/** Quelle {@link Tache} joue chaque étape (voir {@link fr.pandoramc.atelier.Etapes}). */
final class Taches {
    private Taches() {
    }

    static Tache creer(Chantier e, Etape etape) {
        return switch (etape.icone()) {
            case "tracer" -> new Decoupe.Tracer(e);
            case "scier" -> new Decoupe.Couper(e, Decoupe.SCIE);
            case "couper" -> new Decoupe.Couper(e, Decoupe.CISEAUX);
            case "cisailler" -> new Decoupe.Couper(e, Decoupe.CISAILLE);
            case "tailler" -> new Decoupe.Tailler(e);
            case "tronconner" -> new Decoupe.Tronconner(e, etape.sujet());
            case "limer" -> new Decoupe.Limer(e);
            case "poncer" -> new Surface.Poncer(e);
            case "vernir" -> new Surface.Vernir(e);
            case "derouiller" -> new Surface.Derouiller(e, etape.sujet());
            case "polir" -> new Surface.Polir(e);
            case "affuter" -> new Surface.Affuter(e);
            case "redresser" -> new Assemblage.Redresser(e, etape.sujet());
            case "percer" -> new Assemblage.Percer(e);
            case "clouer" -> new Assemblage.Clouer(e);
            case "visser" -> new Assemblage.Visser(e);
            case "boulonner" -> new Assemblage.Boulonner(e);
            case "coller" -> new Assemblage.Coller(e);
            case "nouer" -> new Assemblage.Enrouler(e, false);
            case "bander" -> new Assemblage.Enrouler(e, true);
            case "coudre" -> new Assemblage.Coudre(e);
            default -> new Assemblage.Monter(e, etape.sujet());
        };
    }
}
