package fr.pandoramc.laptop;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Ce que contient un PC portable : son profil (image, nom, mot de passe défini ou non), son fond d'écran
 * et les icônes de son bureau (applis, dossiers, notes, corbeille). Le même objet sert au serveur (sauvegarde)
 * et aux joueurs proches (interface + écran 3D). Le mot de passe lui-même n'est jamais ici : il reste dans
 * {@link LaptopBlockEntity}, côté serveur.
 * <p>Les positions sont en pixels de l'interface : le bureau fait {@link #DESK_W}×{@link #DESK_H}.
 */
public final class LaptopData {
    public static final int DESK_W = 436, DESK_H = 248, CELL_W = 46, CELL_H = 42;
    public static final int MAX_ITEMS = 80, MAX_NAME = 16, MAX_TEXT = 1000;
    public static final int AVATAR_SKIN = 0, AVATAR_GARCON = 1, AVATAR_FILLE = 2;
    public static final int FOND_AUTO = 0, FOND_JOUR = 1, FOND_NUIT = 2;

    /** Applis de la boutique : id, nom, catégorie, description. */
    public static final String[][] STORE = {
            {"calculatrice", "Calculatrice", "Outils", "Calculs rapides du quotidien."},
            {"galerie", "Galerie", "Photos", "Range et regarde tes photos."},
            {"annonces", "Le Bon Plan", "Petites annonces", "Achète et vends près de chez toi."},
            {"darkchat", "Dark Chat", "Messagerie", "Discussions anonymes, sans trace."},
            {"bourse", "Bourse", "Finance", "Suis les cours et place tes ordres."},
            {"banque", "Banque", "Finance", "Ton compte, tes virements, ta carte."},
            {"messages", "Messages", "Messagerie", "Discute avec tes contacts et tes groupes."},
            {"entreprise", "Entreprise", "Travail", "Gère ton entreprise et tes employés, ou accède à ton compte employé."},
            {"emploi", "Embauche", "Emploi", "Trouve un emploi, vois les annonces de recrutement et crée ton CV."},
            {"media", "Fil info", "Actualités", "Toute l’actualité, en direct."},
            {"empilo", "Empilo", "Jeux", "Empile les blocs qui tombent et complète des lignes."},
            {"plume", "Plume", "Jeux", "Bats des ailes et passe entre les colonnes."},
    };

    public static final class Item {
        public int id;
        public String kind;
        public String name;
        public String text = "";
        public int x, y;
        public int parent = -1;
        public boolean trashed;

        public Item(int id, String kind, String name, int x, int y) {
            this.id = id;
            this.kind = kind;
            this.name = name;
            this.x = x;
            this.y = y;
        }

        public boolean onDesk() {
            return parent < 0 && !trashed;
        }

        public boolean userMade() {
            return kind.equals("dossier") || kind.equals("note");
        }
    }

    public boolean setup;
    public int avatar;
    public UUID owner;
    public String ownerName = "";
    public String name = "";
    public boolean hasPassword;
    public int wallpaper = FOND_AUTO;
    public int nextId = 1;
    public final List<Item> items = new ArrayList<>();

    public LaptopData() {
        add("explorer", "Dossiers", 7, 6);
        add("corbeille", "Corbeille", 7, 51);
        add("parametres", "Paramètres", 7, 96);
        add("boutique", "Boutique", 7, 141);
    }

    /** Bureau d'un terminal : Dossiers, une note, Paramètres, Générateur, Gestion et Document. */
    public static LaptopData terminal(boolean admin) {
        LaptopData d = new LaptopData();
        d.items.clear();
        d.nextId = 1;
        d.add("explorer", "Dossiers", 7, 6);
        d.add("note", "Notes", 7, 51);
        d.add("parametres", "Paramètres", 7, 96);
        d.add("generateur", "Générateur", 7, 141);
        d.add("gestion", "Gestion", 57, 6);
        d.add("document", "Document", 57, 51);
        d.add("immobilier", "Immobilier", 57, 141);
        if (admin) d.add("administration", "Administration", 57, 96);
        return d;
    }

    /** Anciens terminaux : l'appli Faction laisse sa place au Générateur, Gestion et Document sont ajoutées si besoin. */
    public void upgradeTerminal(boolean admin) {
        Item old = find("faction");
        if (old != null) {
            old.kind = "generateur";
            old.name = "Générateur";
        }
        for (String[] app : admin ? new String[][] {{"generateur", "Générateur"}, {"gestion", "Gestion"}, {"document", "Document"}, {"immobilier", "Immobilier"}, {"administration", "Administration"}}
                : new String[][] {{"generateur", "Générateur"}, {"gestion", "Gestion"}, {"document", "Document"}, {"immobilier", "Immobilier"}}) {
            if (find(app[0]) != null || items.size() >= MAX_ITEMS) continue;
            int[] at = freeSpot();
            add(app[0], app[1], at[0], at[1]);
        }
    }

    public Item add(String kind, String name, int x, int y) {
        Item item = new Item(nextId++, kind, name, x, y);
        items.add(item);
        return item;
    }

    public Item get(int id) {
        for (Item i : items) if (i.id == id) return i;
        return null;
    }

    public Item find(String kind) {
        for (Item i : items) if (i.kind.equals(kind)) return i;
        return null;
    }

    public static String[] storeApp(String kind) {
        for (String[] a : STORE) if (a[0].equals(kind)) return a;
        return null;
    }

    public static boolean isStoreApp(String kind) {
        return storeApp(kind) != null;
    }

    /** Une place libre sur le bureau, en colonnes de haut en bas. */
    public int[] freeSpot() {
        for (int c = 0; c < 9; c++) {
            for (int r = 0; r < 5; r++) {
                int x = 7 + c * 50, y = 6 + r * 45;
                boolean taken = false;
                for (Item i : items) {
                    if (i.onDesk() && Math.abs(i.x - x) < 42 && Math.abs(i.y - y) < 39) {
                        taken = true;
                        break;
                    }
                }
                if (!taken) return new int[] {x, y};
            }
        }
        return new int[] {DESK_W / 2 - CELL_W / 2, DESK_H / 2 - CELL_H / 2};
    }

    public static int clampX(int x) {
        return Math.max(0, Math.min(DESK_W - CELL_W, x));
    }

    public static int clampY(int y) {
        return Math.max(0, Math.min(DESK_H - CELL_H, y));
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("setup", setup);
        tag.putInt("avatar", avatar);
        if (owner != null) tag.putUUID("owner", owner);
        tag.putString("ownerName", ownerName);
        tag.putString("name", name);
        tag.putBoolean("hasPassword", hasPassword);
        tag.putInt("wallpaper", wallpaper);
        tag.putInt("nextId", nextId);
        ListTag list = new ListTag();
        for (Item i : items) {
            CompoundTag t = new CompoundTag();
            t.putInt("id", i.id);
            t.putString("kind", i.kind);
            t.putString("name", i.name);
            if (!i.text.isEmpty()) t.putString("text", i.text);
            t.putInt("x", i.x);
            t.putInt("y", i.y);
            t.putInt("parent", i.parent);
            t.putBoolean("trashed", i.trashed);
            list.add(t);
        }
        tag.put("items", list);
        return tag;
    }

    public static LaptopData load(CompoundTag tag) {
        LaptopData d = new LaptopData();
        d.setup = tag.getBoolean("setup");
        d.avatar = tag.getInt("avatar");
        d.owner = tag.hasUUID("owner") ? tag.getUUID("owner") : null;
        d.ownerName = tag.getString("ownerName");
        d.name = tag.getString("name");
        d.hasPassword = tag.getBoolean("hasPassword");
        d.wallpaper = tag.getInt("wallpaper");
        if (tag.contains("items", Tag.TAG_LIST)) {
            d.items.clear();
            ListTag list = tag.getList("items", Tag.TAG_COMPOUND);
            for (int k = 0; k < list.size(); k++) {
                CompoundTag t = list.getCompound(k);
                Item i = new Item(t.getInt("id"), t.getString("kind"), t.getString("name"), t.getInt("x"), t.getInt("y"));
                i.text = t.getString("text");
                i.parent = t.getInt("parent");
                i.trashed = t.getBoolean("trashed");
                d.items.add(i);
            }
            d.nextId = Math.max(tag.getInt("nextId"), 1);
            for (Item i : d.items) d.nextId = Math.max(d.nextId, i.id + 1);
        }
        return d;
    }
}
