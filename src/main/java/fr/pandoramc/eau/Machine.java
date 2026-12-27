package fr.pandoramc.eau;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.agriculture.AgriReglages;
import fr.pandoramc.agriculture.AgriReglages.Fiche;
import fr.pandoramc.agriculture.AgriReglages.Page;
import fr.pandoramc.agriculture.AgriReglages.Param;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/** Récupérateurs et traitements de l'eau, avec leurs valeurs de départ (F6 › Systèmes › Eau) et la place de l'eau dans leur modèle. */
public enum Machine {
    RECUPERATEUR_EAU("Récupérateur d’eau de pluie", Source.PLUIE, 60, 60, 0, 0),
    PETITE_CUVE_DE_PLUIE("Petite cuve de pluie", Source.PLUIE, 200, 200, 0, 0),
    CUVE_DE_PLUIE("Cuve de pluie", Source.PLUIE, 500, 400, 0, 0),
    GRANDE_CUVE_DE_PLUIE("Grande cuve de pluie", Source.PLUIE, 1000, 800, 0, 0),
    RECUPERATEUR_DE_RIVIERE("Récupérateur de rivière", Source.RIVIERE, 60, 300, 0, 0),
    FILET_A_BROUILLARD("Filet à brouillard", Source.NUIT, 40, 10, 0, 0),
    CONDENSEUR_D_AIR("Condenseur d’air", Source.AIR, 20, 5, 8, 0),
    FILTRE_A_EAU("Filtre à eau de fortune", Source.FILTRE, 10, 5, 0, 40),
    FILTRE_A_GRAVITE("Filtre à gravité", Source.FILTRE, 15, 10, 0, 100),
    DISTILLATEUR_SOLAIRE("Distillateur solaire", Source.SOLEIL, 8, 4, 0, 0),
    STATION_DE_TRAITEMENT("Station de traitement", Source.STATION, 100, 100, 20, 400);

    /** D'où vient l'eau, ou ce qui la traite. */
    public enum Source {
        PLUIE, RIVIERE, NUIT, AIR, FILTRE, SOLEIL, STATION;

        public boolean traite() {
            return ordinal() >= FILTRE.ordinal();
        }
    }

    /** Où l'eau se voit, en pixels du modèle : une boîte, ou un tube à 8 pans de rayon {@code r} si {@code r > 0} (x0, z0 : son axe). */
    public record Zone(double x0, double y0, double z0, double x1, double y1, double z1, double r) {
        static Zone boite(double x0, double y0, double z0, double x1, double y1, double z1) {
            return new Zone(x0, y0, z0, x1, y1, z1, 0);
        }

        static Zone tube(double x, double z, double r, double y0, double y1) {
            return new Zone(x, y0, z, x, y1, z, r);
        }
    }

    /**
     * Une pièce qui bouge, dessinée par le jeu (content/cultures) : elle tourne autour de {@code axe}, qui passe par (x, y, z) en pixels du modèle.
     * {@code angle} : toit grand ouvert, en degrés ; 0 pour une roue, qui tourne sans fin.
     */
    public record Piece(String modele, Direction.Axis axe, double x, double y, double z, float angle) {}

    /** Page du menu et préfixe des réglages. */
    public static final String PAGE = "eau";

    public final String nom;
    public final Source source;
    /** Litres par cuve, dixièmes de litre par minute, dixièmes de litre de gazole par heure, litres filtrés par recharge. */
    final int reserve, debit, conso, usure;

    Machine(String nom, Source source, int reserve, int debit, int conso, int usure) {
        this.nom = nom;
        this.source = source;
        this.reserve = reserve;
        this.debit = debit;
        this.conso = conso;
        this.usure = usure;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public boolean traite() {
        return source.traite();
    }

    /** A un bouton marche / arrêt. */
    public boolean bouton() {
        return source == Source.AIR || source == Source.STATION;
    }

    /** Cuve à toit ouvrant : la pluie n'y entre que toit ouvert. */
    public boolean cuve() {
        return this == PETITE_CUVE_DE_PLUIE || this == CUVE_DE_PLUIE || this == GRANDE_CUVE_DE_PLUIE;
    }

    /** Son modèle posé ne change pas : ce qui bouge est dessiné à part. */
    boolean fixe() {
        return !pieces().isEmpty();
    }

    /** Le toit d'une cuve, ou la roue du récupérateur de rivière. */
    public List<Piece> pieces() {
        return PIECES.getOrDefault(this, List.of());
    }

    private static final Map<Machine, List<Piece>> PIECES = Map.of(
            PETITE_CUVE_DE_PLUIE, List.of(new Piece("toit_petite_cuve", Direction.Axis.X, 8, 19.4, 15.4, 100)),
            CUVE_DE_PLUIE, List.of(new Piece("toit_cuve_g", Direction.Axis.Z, 0.25, 19, 8, 100), new Piece("toit_cuve_d", Direction.Axis.Z, 15.75, 19, 8, -100)),
            GRANDE_CUVE_DE_PLUIE, List.of(new Piece("toit_grande_cuve_av", Direction.Axis.X, 16, 23, 0.25, -100), new Piece("toit_grande_cuve_ar", Direction.Axis.X, 16, 23, 15.75, 100)),
            RECUPERATEUR_DE_RIVIERE, List.of(new Piece("roue_de_riviere", Direction.Axis.X, 8, 5.5, 22.5, 0)));

    /** Le dessus de l'eau dans une cuve ouverte : l'intérieur de la cuve, du fond à ras bord ; ou null. */
    @Nullable
    public Zone dessus() {
        return switch (this) {
            case PETITE_CUVE_DE_PLUIE -> Zone.tube(8, 8, 6.3, 4.8, 18);
            case CUVE_DE_PLUIE -> Zone.boite(2, 4.6, 2, 14, 18, 14);
            case GRANDE_CUVE_DE_PLUIE -> Zone.boite(1.5, 5, 1.5, 30.5, 21.6, 14.5);
            case RECUPERATEUR_DE_RIVIERE -> Zone.tube(8, 6.6, 4.8, 4.8, 9.4);
            default -> null;
        };
    }

    /** L'eau non potable dans le modèle, ou null si elle ne se voit pas. */
    @Nullable
    public Zone brute() {
        return switch (this) {
            case CUVE_DE_PLUIE -> Zone.boite(1.2, 4.6, 1.2, 14.8, 18, 14.8);
            case FILET_A_BROUILLARD -> Zone.boite(4.2, 0.6, 4.4, 12.2, 5, 11.6);
            case CONDENSEUR_D_AIR -> Zone.boite(2.8, 4.5, 2.8, 13.2, 10.1, 8.6);
            case FILTRE_A_GRAVITE -> Zone.boite(5.5, 18.6, 2.6, 6.3, 23.2, 3.4);
            case DISTILLATEUR_SOLAIRE -> Zone.boite(3.6, 7.2, 0.2, 4.4, 9, 1);
            case STATION_DE_TRAITEMENT -> Zone.boite(10.4, 5, 5.4, 19, 11.8, 12.6);
            default -> null;
        };
    }

    /** L'eau potable dans le modèle. */
    @Nullable
    public Zone potable() {
        return switch (this) {
            case FILTRE_A_GRAVITE -> Zone.boite(5.5, 10.8, 2.6, 6.3, 15, 3.4);
            case DISTILLATEUR_SOLAIRE -> Zone.tube(11, 0.6, 2, 0.5, 5);
            case STATION_DE_TRAITEMENT -> Zone.tube(24.8, 8, 5.3, 6, 21.4);
            default -> null;
        };
    }

    /** Où arrive un tuyau d'arrosage : il passe sous la machine, puis monte jusqu'à ce point. */
    public Vec3 prise() {
        return switch (this) {
            case CUVE_DE_PLUIE -> new Vec3(8, 4, 8);
            case CONDENSEUR_D_AIR -> new Vec3(8, 4, 8);
            case FILTRE_A_GRAVITE -> new Vec3(8, 9, 8.4);
            case DISTILLATEUR_SOLAIRE -> new Vec3(8, 6.5, 8);
            case STATION_DE_TRAITEMENT -> new Vec3(14.7, 5, 9);
            default -> new Vec3(8, 2.25, 8);
        };
    }

    /** D'où tombent les gouttes quand elle marche. */
    double[][] gouttes() {
        return switch (this) {
            case RECUPERATEUR_EAU -> new double[][] {{8, 17.6, 8}};
            case RECUPERATEUR_DE_RIVIERE -> new double[][] {{8, 14.8, 6}, {7, 14.8, 6}, {9, 14.8, 6}};
            case FILET_A_BROUILLARD -> new double[][] {{5, 12, 8}, {12, 18, 8}, {20, 14, 8}, {27, 20, 8}};
            case FILTRE_A_EAU -> new double[][] {{8, 19.4, 8}, {8, 12.5, 8}, {8, 5.6, 8}};
            case DISTILLATEUR_SOLAIRE -> new double[][] {{11, 5.8, 0.1}};
            default -> new double[0][];
        };
    }

    public int v(String param) {
        return AgriReglages.v(PAGE, id(), param);
    }

    @Nullable
    static Machine parId(String id) {
        for (Machine m : values()) if (m.id().equals(id)) return m;
        return null;
    }

    /** La page du menu : elle se dessine toute seule à partir de cette liste. */
    public static Page page() {
        List<Fiche> l = new ArrayList<>(Arrays.stream(values()).map(m -> {
            List<Param> p = new ArrayList<>(List.of(
                    new Param("actif", "Utilisable", 1, 0, 1, 1, ""),
                    new Param("reserve", m.traite() ? "Litres dans chaque cuve" : "Réserve pleine", m.reserve, 1, 5000, m.reserve >= 100 ? 10 : 1, " L"),
                    new Param("debit", m.traite() ? "Eau rendue potable" : "Eau recueillie", m.debit, 0, 5000, m.debit >= 60 ? 10 : 1, AgriReglages.LMIN)));
            if (m.conso > 0) p.add(new Param("conso", "Courant", m.conso, 0, 200, 1, AgriReglages.LH));
            if (m.usure > 0) p.add(new Param("usure", "Une recharge filtre", m.usure, 0, 10000, 10, " L"));
            if (m.source == Source.RIVIERE) p.add(new Param("eau", "Blocs d’eau à côté, au moins", 12, 1, 60, 1, ""));
            return new Fiche(m.id(), m.nom, m.id(), List.copyOf(p));
        }).toList());
        l.add(new Fiche("bouteille", "Bouteilles", "bouteille_vide", List.of(
                new Param("rendue", "Boire rend la bouteille vide", 1, 0, 1, 1, ""),
                new Param("riviere", "Se remplit dans une rivière", 1, 0, 1, 1, ""))));
        return new Page(PAGE, "Eau", "bouteille_eau", List.copyOf(l));
    }
}
