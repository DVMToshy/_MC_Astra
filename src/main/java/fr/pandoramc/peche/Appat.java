package fr.pandoramc.peche;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Ce qu'on accroche au bout du fil. Les deux leurres se ramènent pour attirer les carnassiers, et ne s'usent pas. */
public enum Appat {
    NU(null), VER("ver_de_terre"), ASTICOTS("asticots"), PATE("pate_a_pecher"), VIF("gardon"), CUILLERE("cuillere_de_peche"), LEURRE("leurre_de_fortune");

    public final String item;

    Appat(String item) {
        this.item = item;
    }

    public boolean leurre() {
        return this == CUILLERE || this == LEURRE;
    }

    static Appat de(ItemStack s) {
        if (s.isEmpty()) return NU;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(s.getItem());
        if (id.getNamespace().equals(PandoraMC.MODID)) for (Appat a : values()) if (id.getPath().equals(a.item)) return a;
        return NU;
    }

    /** Celui de la main gauche d'abord ; sinon le premier de l'inventaire. Un gardon ne sert de vif que dans la main gauche. */
    public static Appat choisi(Player p) {
        Appat a = de(p.getOffhandItem());
        if (a != NU) return a;
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.items.size(); i++) {
            a = de(inv.items.get(i));
            if (a != NU && a != VIF) return a;
        }
        return NU;
    }

    /** En enlève un, là où {@link #choisi} l'a trouvé. */
    void perdre(Player p) {
        if (this == NU || p.hasInfiniteMaterials()) return;
        Peche.enlever(p, item);
    }
}
