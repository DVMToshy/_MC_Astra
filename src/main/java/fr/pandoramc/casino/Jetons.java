package fr.pandoramc.casino;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

/** Les jetons sont de vrais objets de l'inventaire : on les compte, on les prend (en rendant la monnaie) et on les donne. */
public final class Jetons {
    public static final int[] VALEURS = {1, 5, 25, 100, 500, 1000};

    private Jetons() {}

    public static Item item(int rang) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "jeton_casino_" + VALEURS[rang]));
    }

    private static int rang(ItemStack s) {
        if (s.isEmpty()) return -1;
        for (int i = 0; i < VALEURS.length; i++) if (s.is(item(i))) return i;
        return -1;
    }

    public static int total(Player p) {
        long n = 0;
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            int r = rang(inv.getItem(i));
            if (r >= 0) n += (long) VALEURS[r] * inv.getItem(i).getCount();
        }
        return (int) Math.min(n, Integer.MAX_VALUE);
    }

    /** Combien de jetons de chaque sorte pour cette somme, les plus gros d'abord. */
    public static int[] decouper(int montant) {
        int[] n = new int[VALEURS.length];
        for (int i = VALEURS.length - 1; i >= 0; i--) {
            n[i] = montant / VALEURS[i];
            montant %= VALEURS[i];
        }
        return n;
    }

    private static void retirer(Inventory inv, int rang, int combien) {
        for (int i = 0; i < inv.getContainerSize() && combien > 0; i++) {
            ItemStack s = inv.getItem(i);
            if (rang(s) != rang) continue;
            int k = Math.min(combien, s.getCount());
            s.shrink(k);
            combien -= k;
        }
    }

    /** Prend exactement cette somme ; faux, sans rien toucher, si le joueur ne l'a pas. */
    public static boolean prendre(ServerPlayer p, int montant) {
        if (montant <= 0 || total(p) < montant) return false;
        Inventory inv = p.getInventory();
        int[] a = new int[VALEURS.length];
        for (int i = 0; i < inv.getContainerSize(); i++) {
            int r = rang(inv.getItem(i));
            if (r >= 0) a[r] += inv.getItem(i).getCount();
        }
        int reste = montant;
        for (int i = VALEURS.length - 1; i >= 0; i--) {
            int k = Math.min(a[i], reste / VALEURS[i]);
            retirer(inv, i, k);
            a[i] -= k;
            reste -= k * VALEURS[i];
        }
        // plus de petits jetons : on casse le plus petit qui suffit
        for (int i = 0; i < VALEURS.length && reste > 0; i++) {
            if (a[i] == 0 || VALEURS[i] < reste) continue;
            retirer(inv, i, 1);
            int monnaie = VALEURS[i] - reste;
            reste = 0;
            donner(p, monnaie);
        }
        inv.setChanged();
        return true;
    }

    public static void donner(ServerPlayer p, int montant) {
        int[] n = decouper(montant);
        for (int i = VALEURS.length - 1; i >= 0; i--) {
            while (n[i] > 0) {
                ItemStack s = new ItemStack(item(i), Math.min(64, n[i]));
                if (s.isEmpty()) return;
                n[i] -= s.getCount();
                if (!p.getInventory().add(s) || !s.isEmpty()) p.drop(s, false);
            }
        }
    }

    /** « 12 450 ». */
    public static String texte(long n) {
        String s = Long.toString(Math.abs(n));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (i > 0 && (s.length() - i) % 3 == 0) b.append(' ');
            b.append(s.charAt(i));
        }
        return (n < 0 ? "-" : "") + b;
    }

    /** Ce que le casino doit à des joueurs partis avant d'être payés : rendu à leur retour. */
    static final class Dettes extends SavedData {
        private final Map<UUID, Integer> du = new HashMap<>();

        static Dettes de(MinecraftServer s) {
            return s.overworld().getDataStorage().computeIfAbsent(new Factory<>(Dettes::new, Dettes::lire), "pandoramc_casino");
        }

        private static Dettes lire(CompoundTag t, HolderLookup.Provider r) {
            Dettes d = new Dettes();
            for (String k : t.getAllKeys()) d.du.put(UUID.fromString(k), t.getInt(k));
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag t, HolderLookup.Provider r) {
            du.forEach((k, v) -> t.putInt(k.toString(), v));
            return t;
        }

        void ajouter(UUID j, int montant) {
            du.merge(j, montant, Integer::sum);
            setDirty();
        }

        int solder(UUID j) {
            Integer n = du.remove(j);
            if (n != null) setDirty();
            return n == null ? 0 : n;
        }
    }

    /** Paie un joueur, tout de suite s'il est là, sinon à son retour. */
    static void payer(MinecraftServer s, UUID j, int montant) {
        if (montant <= 0) return;
        ServerPlayer p = s.getPlayerList().getPlayer(j);
        if (p != null && p.isAlive() && !p.isRemoved()) donner(p, montant);
        else Dettes.de(s).ajouter(j, montant);
    }

    static void solder(ServerPlayer p) {
        int n = Dettes.de(p.server).solder(p.getUUID());
        if (n <= 0) return;
        donner(p, n);
        p.displayClientMessage(net.minecraft.network.chat.Component.literal("Le casino te devait " + texte(n) + " : tes jetons sont dans ton inventaire."), false);
    }
}
