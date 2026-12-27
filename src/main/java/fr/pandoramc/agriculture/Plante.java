package fr.pandoramc.agriculture;

import java.util.HashMap;
import java.util.Map;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Tout ce qui se cultive. Les valeurs sont celles de départ : elles se règlent dans F6 › Systèmes › Agriculture.
 * Lumière voulue : 0 ombre, 1 moyenne, 2 forte.
 */
public enum Plante {
    TOMATE("Tomate", false, "tomate", 2, 150, 30, 2, 3, 10),
    COURGETTE("Courgette", false, "courgette", 2, 150, 30, 1, 2, 10),
    POMME_DE_TERRE("Pomme de terre", false, "pomme_de_terre", 1, 100, 35, 2, 4, 8),
    HARICOT("Haricot vert", false, "haricot_vert", 1, 60, 25, 2, 3, 6),
    PETIT_POIS("Petit pois", false, "petits_pois", 1, 60, 25, 2, 3, 6),
    LENTILLE("Lentille", false, "lentilles", 1, 60, 25, 2, 3, 6),
    CAROTTE("Carotte", false, "carotte", 1, 90, 30, 2, 4, 6),
    OIGNON("Oignon", false, "oignon", 2, 60, 30, 2, 3, 4),
    LAITUE("Laitue", false, "laitue", 1, 130, 15, 1, 2, 8),
    CONCOMBRE("Concombre", false, "concombre", 2, 160, 30, 2, 3, 10),
    MAIS("Maïs", false, "epi_de_mais", 2, 140, 35, 2, 3, 6),
    CHAMPIGNON_DE_PARIS("Champignon de Paris", true, "champignon", 0, 100, 20, 1, 3, 4),
    CEPE("Cèpe", true, "cepe_frais", 0, 100, 20, 1, 2, 6),
    GIROLLES("Girolle", true, "girolle", 0, 100, 20, 1, 2, 6),
    PLEUROTES("Pleurote", true, "pleurote", 0, 150, 25, 1, 2, 4),
    SHIITAKES("Shiitaké", true, "shiitake", 0, 150, 25, 1, 2, 4),
    COULEMELLE("Coulemelle", true, "coulemelle_fraiche", 0, 100, 20, 1, 1, 6),
    MORILLES("Morille", true, "morille", 0, 100, 20, 1, 2, 8),
    LAMPIONS_BLEUS("Lampion bleu", true, "chapeau_de_lampion", 0, 100, 25, 1, 2, 6),
    AMANITE_ROUGE("Amanite rouge", true, "chapeau_d_amanite", 0, 60, 30, 1, 1, 4),
    VESSE_TOXIQUE("Vesse toxique", true, "spores_toxiques", 0, 60, 30, 1, 1, 4);

    public static final String[] ETAPES = {"Pousse", "Jeune plant", "En fleurs", "À récolter"}, ETAPES_CHAMPI = {"Mycélium", "Premières têtes", "Jeunes", "À récolter"};
    private static final Map<Item, Plante> PAR_SEMENCE = new HashMap<>(), PAR_RECOLTE = new HashMap<>();

    public final String nom, recolte;
    public final boolean champignon;
    final int lumiere, eau, minutes, min, max, maladie;

    Plante(String nom, boolean champignon, String recolte, int lumiere, int eau, int minutes, int min, int max, int maladie) {
        this.nom = nom;
        this.champignon = champignon;
        this.recolte = recolte;
        this.lumiere = lumiere;
        this.eau = eau;
        this.minutes = minutes;
        this.min = min;
        this.max = max;
        this.maladie = maladie;
    }

    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    /** Haricots, pois et lentilles nourrissent la terre au lieu de l'épuiser. */
    public boolean legumineuse() {
        return this == HARICOT || this == PETIT_POIS || this == LENTILLE;
    }

    /** Sachet de graines ou bocal de mycélium. */
    public String semence() {
        return (champignon ? "mycelium_" : "graines_") + id();
    }

    public String etape(int i) {
        // Ceux-là se récoltent avant de fleurir.
        if (i == 2) switch (this) {
            case CAROTTE: return "La racine grossit";
            case OIGNON: return "Le bulbe grossit";
            case LAITUE: return "La pomme se forme";
            default: break;
        }
        return (champignon ? ETAPES_CHAMPI : ETAPES)[Math.clamp(i, 0, 3)];
    }

    /** Couleur des lueurs qui flottent autour quand elle est un OGM lumineux. */
    int lueur() {
        return switch (this) {
            case TOMATE -> 0xFF8E62;
            case COURGETTE -> 0xD2FF7C;
            case POMME_DE_TERRE -> 0xFF9CE2;
            case HARICOT -> 0xE4FF86;
            case PETIT_POIS -> 0x9CFFE0;
            case LENTILLE -> 0xFFD680;
            case CAROTTE -> 0xFFB866;
            case OIGNON -> 0xFFEB8C;
            case LAITUE -> 0xBCFF9C;
            case CONCOMBRE -> 0x8AFFCC;
            case MAIS -> 0xFFE480;
            case CHAMPIGNON_DE_PARIS -> 0x9CD2FF;
            case CEPE -> 0xFFCB7A;
            case GIROLLES -> 0xFFE67C;
            case PLEUROTES -> 0xD2B4FF;
            case SHIITAKES -> 0x80FADA;
            case COULEMELLE -> 0xB8FF96;
            case MORILLES -> 0xFFAE74;
            case LAMPIONS_BLEUS -> 0x66F0E4;
            case AMANITE_ROUGE -> 0xFF94B8;
            case VESSE_TOXIQUE -> 0xE2FF72;
        };
    }

    /** Un réglage de cette plante (voir {@link AgriReglages}). */
    public int v(String param) {
        return AgriReglages.v("plantes", id(), param);
    }

    public static Item item(String id) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, id));
    }

    private static void remplir() {
        if (!PAR_SEMENCE.isEmpty()) return;
        for (Plante p : values()) {
            PAR_RECOLTE.put(item(p.recolte), p);
            PAR_SEMENCE.put(item(p.semence()), p);
        }
    }

    @Nullable
    public static Plante deSemence(ItemStack s) {
        remplir();
        return s.isEmpty() ? null : PAR_SEMENCE.get(s.getItem());
    }

    @Nullable
    public static Plante deRecolte(ItemStack s) {
        remplir();
        return s.isEmpty() ? null : PAR_RECOLTE.get(s.getItem());
    }

    @Nullable
    public static Plante parId(String id) {
        for (Plante p : values()) if (p.id().equals(id)) return p;
        return null;
    }
}
