package fr.pandoramc.atelier.client;

import fr.pandoramc.atelier.Etapes.Etape;

/** Quelle {@link Tache} joue chaque étape (voir {@link fr.pandoramc.atelier.Etapes}). */
final class Taches {
    private Taches() {
    }

    static Tache creer(Chantier e, Etape etape) {
        return switch (etape.icone()) {
            case "souffler" -> new Forgeron.Souffler(e);
            case "rougir" -> new Forgeron.Rougir(e, 0.05F);
            case "rechauffer" -> new Forgeron.Rougir(e, 0.4F);
            case "degrossir" -> new Forgeron.Battre(e, false);
            case "affiner" -> new Forgeron.Battre(e, true);
            case "tremper" -> new Forgeron.Tremper(e);
            case "brosser" -> new Forgeron.Brosser(e);
            case "tracer" -> new Decoupe.Tracer(e);
            case "scier" -> new Decoupe.Couper(e, Decoupe.SCIE);
            case "couper" -> new Decoupe.Couper(e, Decoupe.CISEAUX);
            case "chalumeau" -> new Decoupe.Couper(e, Decoupe.CHALUMEAU);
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
            case "engrenages" -> new Mecanisme.Engrener(e);
            case "graisser" -> new Mecanisme.Graisser(e, e.coups("engrenages"));
            case "demarrer" -> new Mecanisme.Demarrer(e);
            case "denuder" -> new Circuit.Denuder(e);
            case "composants" -> new Circuit.Garnir(e);
            case "souder" -> new Circuit.Souder(e);
            case "cabler" -> new Circuit.Cabler(e);
            case "tester" -> new Circuit.Tester(e);
            case "peser" -> new Preparation.Peser(e, etape.sujet());
            case "broyer" -> new Preparation.Broyer(e, etape.sujet());
            case "verser" -> new Preparation.Verser(e);
            case "chauffer" -> new Preparation.Chauffer(e);
            case "filtrer" -> new Preparation.Filtrer(e);
            case "presser" -> new Preparation.Presser(e);
            case "remplir" -> new Preparation.Remplir(e);
            case "imbiber" -> new Preparation.Imbiber(e);
            case "ecouvillonner" -> new Recharge.Ecouvillonner(e);
            case "amorcer" -> new Recharge.Amorcer(e);
            case "doser" -> new Recharge.Doser(e);
            case "poser" -> new Recharge.Ogiver(e);
            case "sertir" -> new Recharge.Sertir(e);
            case "ranger" -> new Recharge.Ranger(e);
            case "epingler" -> new Textile.Epingler(e);
            case "piquer" -> new Textile.Piquer(e);
            case "repasser" -> new Textile.Repasser(e);
            case "devisser" -> new Demonter.Devisser(e);
            case "decoudre" -> new Demonter.Decoudre(e);
            case "forcer" -> new Demonter.Forcer(e);
            case "casser" -> new Demonter.Casser(e);
            case "extraire" -> new Demonter.Extraire(e);
            case "coudre" -> new Assemblage.Coudre(e);
            default -> new Assemblage.Monter(e, etape.sujet());
        };
    }
}
