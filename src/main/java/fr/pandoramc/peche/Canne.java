package fr.pandoramc.peche;

import net.minecraft.world.item.ItemStack;

/** Les trois cannes. Portée en blocs, solidité en kilos, vitesse du moulinet en blocs par seconde (valeurs de départ). */
public enum Canne {
    FORTUNE("canne_de_fortune", "Canne de fortune", "fortune", 9, 3, 24, 90),
    MOULINET("canne_a_moulinet", "Canne à moulinet", "moulinet", 24, 9, 42, 220),
    RENFORCEE("canne_renforcee", "Canne renforcée", "gros", 30, 50, 36, 350);

    public final String id, nom, pieces;
    final int portee, kilos, vitesse, usure;

    Canne(String id, String nom, String pieces, int portee, int kilos, int vitesse, int usure) {
        this.id = id;
        this.nom = nom;
        this.pieces = pieces;
        this.portee = portee;
        this.kilos = kilos;
        this.vitesse = vitesse;
        this.usure = usure;
    }

    public static Canne de(ItemStack s) {
        return s.getItem() instanceof CanneItem c ? c.sorte : null;
    }

    static Canne id(String id) {
        for (Canne c : values()) if (c.id.equals(id)) return c;
        return null;
    }

    public int v(String param) {
        return Peche.v(id, param);
    }

    /** Une prise tire sur cette canne : 1, c'est sa limite. */
    float charge(int grammes, float force) {
        return Math.clamp((float) Math.pow(grammes / 1000.0 / Math.max(1, v("kilos")), 0.42) * force * Peche.v(Peche.GENERAL, "difficulte") / 100F, 0.12F, 1.7F);
    }
}
