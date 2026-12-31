package fr.pandoramc.casino;

import java.util.UUID;

import fr.pandoramc.casino.Casino.Action;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/** La partie en cours sur une table. La même classe sert des deux côtés : le client n'en lit que ce qu'il a le droit de voir. */
public abstract class Partie {
    /**
     * Ce que le croupier doit faire maintenant.
     * {@code bouton} : le texte du bouton, vide s'il faut cliquer sur la table en (u, v). {@code montant} : somme à compter, ou 0.
     */
    public record Etape(String texte, String bouton, float u, float v, int montant, boolean actif) {
        static Etape bouton(String texte, String bouton) {
            return new Etape(texte, bouton, 0, 0, 0, true);
        }

        static Etape point(String texte, float[] p) {
            return new Etape(texte, "", p[0], p[1], 0, true);
        }

        static Etape attente(String texte) {
            return new Etape(texte, "", 0, 0, 0, false);
        }
    }

    protected final CasinoBlockEntity t;
    public int phase;
    /** Moment (gameTime) où la phase se termine, 0 = pas de limite. */
    public long fin;
    /** Dernier résultat, écrit pour tous. */
    public String annonce = "";

    protected Partie(CasinoBlockEntity t) {
        this.t = t;
    }

    static Partie de(CasinoBlockEntity t) {
        return switch (t.jeu) {
            case ROULETTE -> new PartieMises.Roulette(t);
            case GRANDE_ROUE -> new PartieMises.GrandeRoue(t);
            case BACCARA -> new PartieMises.Baccara(t);
            case CRAPS -> new PartieMises.Craps(t);
            case BLACKJACK -> new Blackjack(t);
            case POKER -> new Poker(t);
        };
    }

    protected long now() {
        return t.getLevel().getGameTime();
    }

    abstract void tick();

    abstract void geste(ServerPlayer p, Action a, String cible, int montant);

    /** Rien en jeu : on peut changer les règles. */
    abstract boolean libre();

    /** Ce joueur vient de quitter la table. */
    abstract void partir(UUID j);

    /** La table disparaît : tout ce qui est dessus retourne à son propriétaire. */
    abstract void rembourser();

    /** {@code tout} : pour la sauvegarde ; sinon sans les cartes cachées. */
    abstract void ecrire(CompoundTag n, boolean tout);

    abstract void lire(CompoundTag n);

    public @Nullable Etape etape() {
        return null;
    }

    /** Le croupier (ou la table à sa place) fait l'étape attendue. */
    void faire(int montant, boolean seul) {}

    /** Ce joueur a de l'argent ou une place dans la partie. */
    public boolean joue(UUID j) {
        return false;
    }
}
