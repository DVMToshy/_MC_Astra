package fr.pandoramc.station.client;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import fr.pandoramc.personnage.client.PersonnageScreen;
import fr.pandoramc.mob.Adoption;
import fr.pandoramc.mob.Apparitions;
import fr.pandoramc.mob.Butin;
import fr.pandoramc.armes.Tacz;
import fr.pandoramc.armes.client.TaczGunList;
import fr.pandoramc.mob.Bandit;
import fr.pandoramc.mob.Bandits;
import fr.pandoramc.mob.Comportement;
import fr.pandoramc.mob.Contagion;
import fr.pandoramc.mob.Famille;
import fr.pandoramc.mob.Fossoyeur;
import fr.pandoramc.mob.MobNetwork;
import fr.pandoramc.mob.Migration;
import fr.pandoramc.mob.Mobs;
import fr.pandoramc.mob.Maree;
import fr.pandoramc.mob.Traine;
import fr.pandoramc.mob.Zones;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import java.util.Locale;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Menu Systèmes › Mob : la liste des monstres du mod (rangés par catégorie, comportement ou apparition, avec une
 * recherche) et, pour chacun, un aperçu animé (animations et
 * couleurs) et ses réglages : vie, armure, dégâts, vitesses, détection… « Actualiser » les applique à tout
 * le serveur, y compris aux monstres déjà présents. « Faire apparaître » en pose un devant soi.
 */
public class MobScreen extends Screen {
    private static final int HEAD = 34;
    private static final int LEFT = 118;
    private static final int TOAST_MS = 2600;
    private static final int PREVIEW_W = 138, PREVIEW_H = 116;

    private record Hit(int x, int y, int w, int h, Runnable action) {}

    private interface Step {
        void apply(int delta);
    }

    private final Screen parent;
    private final List<Hit> hits = new ArrayList<>();
    /** Réglages en cours de modification : monstre → réglage → valeur. */
    private final Map<String, Map<String, Integer>> edit = new LinkedHashMap<>();
    private int sel = Math.max(0, DEFS.indexOf(Mobs.def(Fossoyeur.ID)));
    private boolean dirty = false;
    private int scroll = 0, contentH = 0;
    /** Défilement de la liste de gauche. */
    private int listScroll = 0, listH = 0;

    /** Façons de ranger la liste des mobs. */
    private enum Tri {
        FAMILLE("Par catégorie"), COMPORTEMENT("Par comportement"), APPARITION("Par apparition"), NOM("De A à Z");

        final String label;

        Tri(String label) {
            this.label = label;
        }
    }

    /** Un groupe de la liste ; {@code nom} est vide pour la liste de A à Z. */
    private record Groupe(String nom, List<Mobs.Def> mobs) {}

    /** Rangement choisi et groupes dépliés : gardés quand on ferme le menu. */
    private static Tri tri = Tri.FAMILLE;
    private static final Set<String> OUVERTS = new HashSet<>(Set.of(cle(Tri.FAMILLE, Famille.MONSTRE.label)));
    private static final Set<Famille> ZONE_OUVERTES = new HashSet<>();
    private boolean menuTri = false;
    private final ModernField filtre = new ModernField(24, "Rechercher", c -> true);
    /** Aperçu : animation jouée, depuis quand, couleur montrée et angle. */
    private String anim = "idle";
    private long animAt = Util.getMillis();
    private int look = 0;
    private float yaw = 35F;
    private boolean turning = false;
    private int pvX, pvY, pvW, pvH;
    private LivingEntity figure = null;
    private String figureOf = "";
    private long toastAt = -TOAST_MS;
    private String toastText = "";

    /** Zones anti-spawn : catégorie ouverte (index dans {@link #cats}, -1 = un monstre est ouvert, -2 = « Partout »). */
    private static final class Cat {
        int id;
        String name;
        int color;
        boolean hostiles, passives;
        Set<String> blocked;
        int rate;

        Cat(Zones.Category c) {
            id = c.id();
            name = c.name();
            color = c.color();
            hostiles = c.hostiles();
            passives = c.passives();
            blocked = new LinkedHashSet<>(c.blocked());
            rate = c.rate();
        }

        Zones.Category freeze() {
            return new Zones.Category(id, name, color, hostiles, passives, Set.copyOf(blocked), rate);
        }
    }

    private final List<Cat> cats = new ArrayList<>();
    private int cat = -1;

    /** Butin et cadavre en cours de modification, par monstre (voir {@link Butin}). */
    private static final class DropEdit {
        String item;
        int min, max, chance;
        int quand;

        DropEdit(Butin.Drop d) {
            item = d.item();
            min = d.min();
            max = d.max();
            chance = d.chance();
            quand = d.quand();
        }
    }

    private static final class LootEdit {
        int corps, coupes;
        final List<DropEdit> drops = new ArrayList<>();

        LootEdit(Butin.Entry e) {
            corps = e.corps();
            coupes = e.coupes();
            for (Butin.Drop d : e.drops()) drops.add(new DropEdit(d));
        }

        Butin.Entry freeze() {
            List<Butin.Drop> list = new ArrayList<>();
            for (DropEdit d : drops) list.add(new Butin.Drop(d.item, d.min, d.max, d.chance, d.quand));
            return new Butin.Entry(corps, coupes, list);
        }
    }

    private final Map<String, LootEdit> loot = new LinkedHashMap<>();
    /** Fenêtre de choix d'un item pour le butin. */
    private boolean picking = false;
    private int pickScroll = 0, pickMax = 0;
    private String pickQuery = null;
    private List<ResourceLocation> pickList = List.of();
    private final ModernField search = new ModernField(32, "Rechercher", c -> true);
    private final ModernField nameField = new ModernField(32, "Nom de la catégorie", c -> true);
    private boolean namePending = false;
    private long deleteAskedAt = -10_000;

    /** Bandit : arme montrée dans l'aperçu, choix d'une arme TaCZ ouvert, liste des armes TaCZ. */
    private int weaponSel = 0;
    private boolean pickingGun = false;
    private List<TaczGunList.Gun> guns = null;
    private long removeLookAskedAt = -10_000;

    public MobScreen(Screen parent) {
        super(Component.literal("Mob"));
        this.parent = parent;
        reload();
        Mobs.listener = () -> {
            if (minecraft != null && minecraft.screen == this && !dirty) reload();
        };
        reloadLoot();
        Butin.listener = () -> {
            if (minecraft != null && minecraft.screen == this && !dirty) reloadLoot();
        };
        Bandits.listener = () -> {};
        reloadCats();
        Zones.listener = () -> {
            if (minecraft != null && minecraft.screen == this && !namePending) reloadCats();
        };
        nameField.onChange = v -> {
            if (cat >= 0 && cat < cats.size()) {
                cats.get(cat).name = v.isBlank() ? "Zone" : v.trim();
                namePending = true;
            }
        };
        filtre.onChange = v -> listScroll = 0;
        filtre.onEnter = () -> {
            List<Groupe> trouves = groupes();
            if (!trouves.isEmpty()) choisir(trouves.get(0).mobs().get(0));
            filtre.focused = false;
        };
        nameField.onEnter = () -> {
            nameField.focused = false;
            pushCats();
        };
    }

    private void reloadLoot() {
        loot.clear();
        for (Mobs.Def d : Mobs.DEFS) loot.put(d.id(), new LootEdit(Butin.of(d.id())));
    }

    private LootEdit loot(Mobs.Def d) {
        return loot.computeIfAbsent(d.id(), k -> new LootEdit(Butin.of(k)));
    }

    private void reloadCats() {
        cats.clear();
        for (Zones.Category c : Zones.categories()) cats.add(new Cat(c));
        if (cat >= cats.size()) cat = cats.isEmpty() ? -2 : cats.size() - 1;
        if (cat >= 0 && !nameField.focused) nameField.setValue(cats.get(cat).name);
    }

    /** Envoie les catégories au serveur (qui les garde et les renvoie à tout le monde). */
    private void pushCats() {
        List<Zones.Category> list = new ArrayList<>();
        for (Cat c : cats) list.add(c.freeze());
        PacketDistributor.sendToServer(new MobNetwork.ZoneActionPayload("categories", Zones.categoriesJson(list)));
        namePending = false;
    }

    private void openCat(int i) {
        if (namePending) pushCats();
        cat = i;
        scroll = 0;
        nameField.focused = false;
        nameField.setValue(cats.get(i).name);
    }

    private void reload() {
        edit.clear();
        for (Mobs.Def d : Mobs.DEFS) {
            Map<String, Integer> m = new LinkedHashMap<>();
            for (Mobs.Stat s : d.all()) m.put(s.key(), Mobs.get(d.id(), s.key()));
            m.put(Mobs.VARIANTS, Mobs.get(d.id(), Mobs.VARIANTS));
            edit.put(d.id(), m);
        }
    }

    /** Les monstres réglés ici. Les bandits sont des PNJ posés : réglés un par un (Maj + clic droit sur eux). */
    private static final List<Mobs.Def> DEFS = Mobs.DEFS.stream().filter(d -> !d.id().equals(Bandit.ID))
            .sorted(Comparator.comparing(d -> simple(d.name()))).toList();

    private static List<Mobs.Def> defs() {
        return DEFS;
    }

    private Mobs.Def def() {
        return defs().get(Math.max(0, Math.min(defs().size() - 1, sel)));
    }

    private int value(Mobs.Def d, String key) {
        Integer v = edit.get(d.id()).get(key);
        return v == null ? d.base(key) : v;
    }

    private void set(Mobs.Def d, String key, int value) {
        edit.get(d.id()).put(key, d.clamp(key, value));
        dirty = true;
    }

    private void actualiser() {
        PacketDistributor.sendToServer(new MobNetwork.SavePayload(Mobs.toJson(edit)));
        Map<String, Butin.Entry> frozen = new LinkedHashMap<>();
        for (Map.Entry<String, LootEdit> e : loot.entrySet()) frozen.put(e.getKey(), e.getValue().freeze());
        PacketDistributor.sendToServer(new Butin.SavePayload(Butin.toJson(frozen)));
        dirty = false;
        toast("Monstres actualisés pour tout le serveur");
    }

    private void spawn() {
        PacketDistributor.sendToServer(new MobNetwork.SpawnPayload(def().id(), look));
        toast(def().name() + " apparu devant toi");
    }

    // ---- géométrie ----

    private int W() {
        return Math.min(width - 16, 454);
    }

    private int H() {
        return Math.min(height - 16, 280);
    }

    private int x0() {
        return (width - W()) / 2;
    }

    private int y0() {
        return (height - H()) / 2;
    }

    private int bodyTop() {
        return y0() + HEAD + 1;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (namePending) pushCats();
        Zones.listener = () -> {};
        Mobs.listener = () -> {};
        Butin.listener = () -> {};
        Bandits.listener = () -> {};
        MobNetwork.migration = p -> {};
        Bandit.previewWeapon = ItemStack.EMPTY;
        minecraft.setScreen(parent);
    }

    // ---- dessin ----

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        super.render(g, mx, my, partialTick);
        hits.clear();
        int x0 = x0(), y0 = y0(), W = W(), H = H();
        Ui.smoothRound(g, x0, y0, W, H, 9, 0xE0141619);
        renderHeader(g, mx, my);
        g.fill(x0, y0 + HEAD, x0 + W, y0 + HEAD + 1, 0x18FFFFFF);
        g.fill(x0 + LEFT - 1, bodyTop(), x0 + LEFT, y0 + H - 4, 0x14FFFFFF);
        boolean devant = picking || menuTri;
        renderList(g, devant ? -1 : mx, devant ? -1 : my);
        renderEditor(g, devant ? -1 : mx, devant ? -1 : my);
        renderToast(g);
        if (menuTri) {
            hits.clear();
            renderMenuTri(g, mx, my);
        }
        if (picking) {
            hits.clear();
            renderPicker(g, mx, my);
        }
    }

    private void renderHeader(GuiGraphics g, int mx, int my) {
        int x0 = x0(), y0 = y0(), W = W();
        boolean back = SystemsScreen.in(mx, my, x0 + 8, y0 + 8, 18, 18);
        Ui.smoothRound(g, x0 + 8, y0 + 8, 18, 18, 6, back ? 0x33FFFFFF : 0x1AFFFFFF);
        Ui.icon(g, SystemsScreen.icon("retour"), x0 + 12, y0 + 12, 10);
        hits.add(new Hit(x0 + 8, y0 + 8, 18, 18, this::onClose));
        g.drawString(font, Ui.modern("Systèmes"), x0 + 33, y0 + 6, 0xFF8E9298, false);
        g.drawString(font, Ui.modernTitle("Mob"), x0 + 33, y0 + 17, Ui.TEXT, false);

        int by = y0 + 9;
        Component act = Ui.modernBold(dirty ? "Actualiser •" : "Actualiser");
        int bw = font.width(act) + 20, bx = x0 + W - bw - 10;
        pill(g, act, bx, by, bw, 16, SystemsScreen.in(mx, my, bx, by, bw, 16) ? 0xFF3DBA6F : 0xFF30A55E, 0xFFFFFFFF);
        hits.add(new Hit(bx, by, bw, 16, this::actualiser));

        if (cat >= 0 || cat <= -2) return;
        Component add = Ui.modernBold("Faire apparaître");
        int aw = font.width(add) + 20, ax = bx - aw - 6;
        pill(g, add, ax, by, aw, 16, SystemsScreen.in(mx, my, ax, by, aw, 16) ? 0x38FFFFFF : 0x22FFFFFF, Ui.TEXT);
        hits.add(new Hit(ax, by, aw, 16, this::spawn));
    }

    // ---- liste de gauche : onglets, recherche, rangement ----

    /** Sans accents ni majuscules, pour chercher et ranger. */
    private static String simple(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).strip();
    }

    private static String cle(Tri tri, String groupe) {
        return tri + "/" + groupe;
    }

    /** Le groupe d'un mob dans ce rangement, d'après ses réglages en cours. */
    private String groupeDe(Mobs.Def d, Tri tri) {
        return switch (tri) {
            case FAMILLE -> d.famille().label;
            case COMPORTEMENT -> Comportement.of(value(d, Comportement.KEY)).label;
            case APPARITION -> value(d, Apparitions.NOMBRE) > 0 ? "Viennent seuls" : "Posés à la main";
            case NOM -> "";
        };
    }

    /** Les groupes dans l'ordre d'affichage, sans les vides ni les mobs que la recherche écarte. */
    private List<Groupe> groupes() {
        List<String> noms = new ArrayList<>();
        switch (tri) {
            case FAMILLE -> {
                for (Famille f : Famille.values()) noms.add(f.label);
            }
            case COMPORTEMENT -> {
                for (Comportement c : List.of(Comportement.TRES_AGRESSIF, Comportement.AGRESSIF)) noms.add(c.label);
                for (Comportement c : Comportement.values()) if (!noms.contains(c.label)) noms.add(c.label);
            }
            case APPARITION -> noms.addAll(List.of("Viennent seuls", "Posés à la main"));
            case NOM -> noms.add("");
        }
        Map<String, List<Mobs.Def>> parNom = new LinkedHashMap<>();
        for (String nom : noms) parNom.put(nom, new ArrayList<>());
        String[] mots = simple(filtre.value()).split("\\s+");
        for (Mobs.Def d : defs()) {
            String texte = simple(d.name() + " " + groupeDe(d, Tri.FAMILLE) + " " + groupeDe(d, Tri.COMPORTEMENT));
            boolean garde = true;
            for (String mot : mots) garde &= texte.contains(mot);
            if (garde) parNom.get(groupeDe(d, tri)).add(d);
        }
        return parNom.entrySet().stream().filter(e -> !e.getValue().isEmpty()).map(e -> new Groupe(e.getKey(), e.getValue())).toList();
    }

    /** Ouvre la fiche d'un mob, et le groupe où il est rangé. */
    private void choisir(Mobs.Def d) {
        if (namePending) pushCats();
        cat = -1;
        nameField.focused = false;
        sel = defs().indexOf(d);
        scroll = 0;
        look = 0;
        weaponSel = 0;
        pickingGun = false;
        anim = "idle";
        animAt = Util.getMillis();
        OUVERTS.add(cle(tri, groupeDe(d, tri)));
    }

    private void ouvrirPartout() {
        if (namePending) pushCats();
        cat = -2;
        scroll = 0;
        nameField.focused = false;
    }

    private void renderList(GuiGraphics g, int mx, int my) {
        boolean zones = cat != -1, migration = cat == MIGRATION;
        int x = x0() + 6, w = LEFT - 12, y = bodyTop() + 6;
        int top = y + (zones ? 22 : 56), bottom = y0() + H() - 4, before = hits.size();
        boolean dedans = my >= top && my < bottom;
        g.enableScissor(x0(), top, x0() + LEFT - 1, bottom);
        int fin = migration ? renderGroupes(g, dedans ? mx : -1, dedans ? my : -1, x, top + 2 - listScroll, w)
                : zones ? renderZones(g, dedans ? mx : -1, dedans ? my : -1, x, top + 2 - listScroll, w)
                : renderMobs(g, dedans ? mx : -1, dedans ? my : -1, x, top + 2 - listScroll, w);
        g.disableScissor();
        // Une ligne à moitié cachée ne se clique que sur sa partie visible.
        List<Hit> lignes = new ArrayList<>(hits.subList(before, hits.size()));
        hits.subList(before, hits.size()).clear();
        for (Hit h : lignes) {
            int haut = Math.max(h.y(), top), bas = Math.min(h.y() + h.h(), bottom);
            if (bas > haut) hits.add(new Hit(h.x(), haut, h.w(), bas - haut, h.action()));
        }
        listH = fin + 4 + listScroll - top;
        listScroll = Math.max(0, Math.min(listScroll, listH - (bottom - top)));
        if (listH > bottom - top) {
            int bar = Math.max(12, (bottom - top) * (bottom - top) / listH);
            int by = top + (bottom - top - bar) * listScroll / (listH - (bottom - top));
            g.fill(x0() + LEFT - 3, by, x0() + LEFT - 1, by + bar, 0x40FFFFFF);
        }

        // Onglets Mobs / Zones / Migration.
        Ui.smoothRound(g, x, y, w, 16, 5, 0x14FFFFFF);
        onglet(g, mx, my, "Mobs", x, y, 30, !zones, () -> {
            if (namePending) pushCats();
            nameField.focused = false;
            cat = -1;
            scroll = listScroll = 0;
        });
        onglet(g, mx, my, "Zones", x + 31, y, 30, zones && !migration, () -> {
            ouvrirPartout();
            listScroll = 0;
        });
        onglet(g, mx, my, "Migration", x + 62, y, w - 62, migration, this::ouvrirMigration);
        if (zones) return;

        // Recherche.
        y += 19;
        Ui.smoothRound(g, x, y, w, 16, 5, filtre.focused ? 0x2EFFFFFF : 0x16FFFFFF);
        Ui.icon(g, Ui.ICON_SEARCH, x + 5, y + 4, 8);
        filtre.render(g, font, x + 17, ty(y, 16), w - 36, Ui.TEXT, false);
        hits.add(new Hit(x, y, w, 16, () -> filtre.focused = true));
        if (!filtre.value().isEmpty()) {
            boolean hover = SystemsScreen.in(mx, my, x + w - 16, y, 16, 16);
            g.drawString(font, Ui.modern("×"), x + w - 11, ty(y, 16), hover ? 0xFFFFFFFF : 0xFF9DA1A8, false);
            hits.add(new Hit(x + w - 16, y, 16, 16, () -> {
                filtre.setValue("");
                listScroll = 0;
            }));
        }

        // Rangement.
        y += 19;
        boolean hover = SystemsScreen.in(mx, my, x, y, w, 14);
        if (hover || menuTri) Ui.smoothRound(g, x, y, w, 14, 5, 0x1CFFFFFF);
        g.drawString(font, Ui.modern(tri.label), x + 5, ty(y, 14), 0xFFB4B8BE, false);
        fleche(g, x + w - 11, y + 5, true, 0xFFB4B8BE);
        hits.add(new Hit(x, y, w, 14, () -> menuTri = true));
    }

    private void onglet(GuiGraphics g, int mx, int my, String nom, int x, int y, int w, boolean on, Runnable action) {
        boolean hover = SystemsScreen.in(mx, my, x, y, w, 16);
        pill(g, on ? Ui.modernBold(nom) : Ui.modern(nom), x, y, w, 16, on ? 0xFFE6E6E6 : hover ? 0x20FFFFFF : 0, on ? 0xFF111111 : Ui.TEXT);
        hits.add(new Hit(x, y, w, 16, action));
    }

    /** Petite flèche de 5 pixels : vers le bas (déplié) ou vers la droite (replié). */
    private static void fleche(GuiGraphics g, int x, int y, boolean bas, int color) {
        // Dessinée deux fois plus grande puis réduite : le bord est plus fin.
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(0.5F, 0.5F, 1F);
        for (int i = 0; i < 5; i++) {
            if (bas) g.fill(i, i, 10 - i, i + 1, color);
            else g.fill(2 + i, i - 2, 3 + i, 8 - i, color);
        }
        g.pose().popPose();
    }

    /** Les mobs, rangés en groupes qu'on déplie ; pendant une recherche tout est déplié. Renvoie le y de fin. */
    private int renderMobs(GuiGraphics g, int mx, int my, int x, int y, int w) {
        List<Groupe> groupes = groupes();
        boolean cherche = !filtre.value().isBlank();
        if (groupes.isEmpty()) {
            g.drawString(font, Ui.modern("Aucun mob trouvé"), x + 4, y + 4, 0xFF8A8E95, false);
            return y + 17;
        }
        for (Groupe groupe : groupes) {
            boolean titre = !groupe.nom().isEmpty();
            String cle = cle(tri, groupe.nom());
            boolean ouvert = !titre || cherche || OUVERTS.contains(cle);
            if (titre) {
                if (SystemsScreen.in(mx, my, x, y, w, 16)) Ui.smoothRound(g, x, y, w, 16, 5, 0x12FFFFFF);
                fleche(g, x + 3, y + 7, ouvert, 0xFF8A8E95);
                Component nombre = Ui.modern(String.valueOf(groupe.mobs().size()));
                // Replié, le groupe du mob affiché reste reconnaissable à son nom en blanc.
                boolean contient = groupe.mobs().contains(def());
                g.drawString(font, Ui.modernBold(groupe.nom()), x + 12, ty(y, 16), contient ? Ui.TEXT : 0xFFB4B8BE, false);
                g.drawString(font, nombre, x + w - 5 - font.width(nombre), ty(y, 16), 0xFF8A8E95, false);
                hits.add(new Hit(x, y, w, 16, () -> {
                    if (!OUVERTS.remove(cle)) OUVERTS.add(cle);
                }));
                y += 17;
            }
            if (!ouvert) continue;
            int retrait = titre ? 8 : 0;
            for (Mobs.Def d : groupe.mobs()) {
                boolean on = d == def(), hover = SystemsScreen.in(mx, my, x, y, w, 16);
                if (on || hover) Ui.smoothRound(g, x, y, w, 16, 5, on ? 0x2AFFFFFF : 0x12FFFFFF);
                Ui.smoothRound(g, x + 5 + retrait, y + 6, 4, 4, 2, 0xFF000000 | d.color());
                g.drawString(font, Ui.modern(SystemsScreen.fit(font, d.name(), w - 17 - retrait)), x + 13 + retrait, ty(y, 16), Ui.TEXT, false);
                hits.add(new Hit(x, y, w, 16, () -> choisir(d)));
                y += 17;
            }
        }
        return y;
    }

    /** Les zones anti-spawn : « Partout », puis une ligne par catégorie. Renvoie le y de fin. */
    private int renderZones(GuiGraphics g, int mx, int my, int x, int y, int w) {
        boolean partout = cat == -2, survol = SystemsScreen.in(mx, my, x, y, w, 16);
        if (partout || survol) Ui.smoothRound(g, x, y, w, 16, 5, partout ? 0x2AFFFFFF : 0x12FFFFFF);
        boolean any = Zones.vanillaMonsters() || Zones.vanillaOthers();
        Ui.smoothRound(g, x + 5, y + 5, 6, 6, 3, any ? 0xFFD0464B : 0x40FFFFFF);
        g.drawString(font, Ui.modern("Partout"), x + 14, ty(y, 16), Ui.TEXT, false);
        hits.add(new Hit(x, y, w, 16, this::ouvrirPartout));
        y += 17;
        for (int i = 0; i < cats.size(); i++) {
            Cat c = cats.get(i);
            boolean on = i == cat, hover = SystemsScreen.in(mx, my, x, y, w, 16);
            if (on || hover) Ui.smoothRound(g, x, y, w, 16, 5, on ? 0x2AFFFFFF : 0x12FFFFFF);
            Ui.smoothRound(g, x + 5, y + 5, 6, 6, 2, 0xFF000000 | c.color);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, c.name, w - 20)), x + 14, ty(y, 16), Ui.TEXT, false);
            int idx = i;
            hits.add(new Hit(x, y, w, 16, () -> openCat(idx)));
            y += 17;
        }
        if (SystemsScreen.in(mx, my, x, y, w, 16)) Ui.smoothRound(g, x, y, w, 16, 5, 0x12FFFFFF);
        g.drawString(font, Ui.modern("+ Nouvelle catégorie"), x + 4, ty(y, 16), 0xFF9FE3BF, false);
        hits.add(new Hit(x, y, w, 16, this::newCat));
        return y + 17;
    }

    /** Le choix du rangement, par-dessus la liste. */
    private void renderMenuTri(GuiGraphics g, int mx, int my) {
        int x = x0() + 6, w = LEFT - 12, y = bodyTop() + 60;
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        hits.add(new Hit(0, 0, width, height, () -> menuTri = false));
        Ui.smoothRound(g, x, y, w, Tri.values().length * 17 + 5, 6, 0xFF24272C);
        int ly = y + 3;
        for (Tri t : Tri.values()) {
            boolean on = t == tri, hover = SystemsScreen.in(mx, my, x + 3, ly, w - 6, 16);
            if (on || hover) Ui.smoothRound(g, x + 3, ly, w - 6, 16, 5, on ? 0x2AFFFFFF : 0x14FFFFFF);
            g.drawString(font, Ui.modern(t.label), x + 9, ty(ly, 16), Ui.TEXT, false);
            hits.add(new Hit(x + 3, ly, w - 6, 16, () -> {
                tri = t;
                menuTri = false;
                listScroll = 0;
                OUVERTS.add(cle(t, groupeDe(def(), t)));
            }));
            ly += 17;
        }
        g.pose().popPose();
    }

    private void newCat() {
        if (cats.size() >= 24) {
            toast("24 catégories au maximum");
            return;
        }
        Cat c = new Cat(new Zones.Category(0, "Zone " + (cats.size() + 1), Zones.COLORS[cats.size() % Zones.COLORS.length], false, true, Zones.defaultBlocked(), 100));
        cats.add(c);
        openCat(cats.size() - 1);
        nameField.focused = true;
        pushCats();
        toast("Catégorie créée : monstres bloqués, animaux autorisés");
    }

    private void renderEditor(GuiGraphics g, int mx, int my) {
        if (cat >= 0 && cat < cats.size()) {
            renderCategory(g, mx, my, cats.get(cat));
            return;
        }
        if (cat == -2) {
            renderEverywhere(g, mx, my);
            return;
        }
        if (cat == MIGRATION) {
            renderMigration(g, mx, my);
            return;
        }
        Mobs.Def d = def();
        if (pickingGun && d.id().equals(Bandit.ID)) {
            renderGunPicker(g, mx, my);
            return;
        }
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16;
        int top = bodyTop() + 1, bottom = y0() + H() - 4;
        boolean inView = my >= top && my < bottom;
        int hx = inView ? mx : -1, hy = inView ? my : -1;
        g.enableScissor(x0() + LEFT, top, x0() + W(), bottom);
        int y = top + 6 - scroll;

        // Aperçu animé (on le tourne en le faisant glisser).
        Ui.smoothRound(g, ex, y, PREVIEW_W, PREVIEW_H, 8, 0x12FFFFFF);
        pvX = ex;
        pvY = Math.max(y, top);
        pvW = PREVIEW_W;
        pvH = Math.max(0, Math.min(y + PREVIEW_H, bottom) - pvY);
        drawFigure(g, d, ex, y);

        // Nom, animations, couleurs.
        int ix = ex + PREVIEW_W + 8, iw = ew - PREVIEW_W - 8;
        g.drawString(font, Ui.modernBig(d.name()), ix, y + 1, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, d.desc(), iw)), ix, y + 13, 0xFF9DA1A8, false);
        label(g, "Animation de l'aperçu", ix, y + 28);
        int cx = ix, cy = y + 38;
        for (Mobs.Anim a : d.anims()) {
            Component text = Ui.modern(a.label());
            int cw = font.width(text) + 12;
            if (cx + cw > ix + iw) {
                cx = ix;
                cy += 17;
            }
            boolean on = a.id().equals(anim), hover = SystemsScreen.in(hx, hy, cx, cy, cw, 14);
            pill(g, text, cx, cy, cw, 14, on ? 0xFFE6E6E6 : hover ? 0x30FFFFFF : 0x1CFFFFFF, on ? 0xFF111111 : Ui.TEXT);
            hits.add(new Hit(cx, cy, cw, 14, () -> {
                anim = a.id();
                animAt = Util.getMillis();
            }));
            cx += cw + 3;
        }
        // Les animations tiennent sur 2 lignes ; s'il en faut plus, les couleurs descendent d'autant.
        int colY = Math.max(y + 74, cy + 19);
        if (d.variants().isEmpty()) {
            // Bandit : pas de couleurs, mais l'apparence et l'arme montrées (choisies plus bas).
            if (d.id().equals(Bandit.ID)) banditPreviewInfo(g, ix, cy + 22, iw);
        } else {
            label(g, "Couleurs qui apparaissent", ix, colY);
            int mask = value(d, Mobs.VARIANTS);
            int half = (iw - 3) / 2;
            for (int i = 0; i < d.variants().size(); i++) {
                Mobs.Variant v = d.variants().get(i);
                int vx = ix + (i % 2) * (half + 3), vy = colY + 10 + (i / 2) * 17;
                boolean enabled = (mask & (1 << i)) != 0;
                boolean hover = SystemsScreen.in(hx, hy, vx, vy, half, 14);
                Ui.smoothRound(g, vx, vy, half, 14, 6, i == look ? 0x38FFFFFF : hover ? 0x26FFFFFF : 0x16FFFFFF);
                Ui.smoothRound(g, vx + 5, vy + 4, 6, 6, 3, 0xFF000000 | v.color());
                g.drawString(font, Ui.modern(SystemsScreen.fit(font, v.name(), half - 36)), vx + 15, ty(vy, 14),
                        enabled ? Ui.TEXT : 0xFF8E9298, false);
                // Petit interrupteur : cette couleur peut apparaître ou non.
                int sx = vx + half - 19;
                Ui.smoothRound(g, sx, vy + 3, 14, 8, 4, enabled ? 0xFF30A55E : 0x30FFFFFF);
                Ui.smoothRound(g, enabled ? sx + 7 : sx + 1, vy + 4, 6, 6, 3, 0xFFFFFFFF);
                int idx = i;
                hits.add(new Hit(vx, vy, half - 22, 14, () -> look = idx));
                hits.add(new Hit(sx - 3, vy, 22, 14, () -> {
                    int next = mask ^ (1 << idx);
                    if (next == 0) {
                        toast("Il faut garder au moins une couleur");
                    } else {
                        set(d, Mobs.VARIANTS, next);
                        look = idx;
                    }
                }));
            }
        }
        y = Math.max(y + PREVIEW_H, d.variants().isEmpty() ? cy + 19 : colY + 10 + ((d.variants().size() + 1) / 2) * 17) + 10;

        // Bandit : apparences (créateur de personnage + tenue) et armes.
        if (d.id().equals(Bandit.ID)) y = renderBandit(g, ex, y, ew, hx, hy);

        // Réglages.
        g.drawString(font, Ui.modernBold("Réglages"), ex, y, Ui.TEXT, false);
        Component hint = Ui.modern("Maj + clic : par 10");
        g.drawString(font, hint, ex + ew - font.width(hint), y, 0xFF8A8E95, false);
        y += 14;
        int q = (ew - 8) / 3;
        List<Mobs.Stat> stats = d.stats().stream().filter(s -> !s.key().startsWith(Traine.CLE) && !s.key().startsWith(Maree.CLE) && !s.key().startsWith(Contagion.CLE)
                && !s.key().startsWith(Adoption.CLE)).toList();
        for (int i = 0; i < stats.size(); i++) {
            Mobs.Stat s = stats.get(i);
            int sx = ex + (i % 3) * (q + 4), sy = y + (i / 3) * 32;
            stepper(g, s.label(), show(s, value(d, s.key())), sx, sy, q, hx, hy, delta -> set(d, s.key(), value(d, s.key()) + delta));
        }
        y += ((stats.size() + 2) / 3) * 32 + 2;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "2 PV = 1 cœur. Un joueur qui sprinte court à 5,6 blocs/s.", ew)),
                ex, y, 0xFF8A8E95, false);
        y += 18;

        y = renderAdoption(g, d, ex, y, ew, hx, hy);
        y = renderTraine(g, d, ex, y, ew, hx, hy);
        y = renderMaree(g, d, ex, y, ew, hx, hy);
        y = renderContagion(g, d, ex, y, ew, hx, hy);
        y = renderBehaviour(g, d, ex, y, ew, hx, hy);
        y = renderLoot(g, d, ex, y, ew, hx, hy);

        // Retour aux valeurs de base.
        Component reset = Ui.modernBold("Valeurs de base");
        int rw = font.width(reset) + 20;
        boolean rh = SystemsScreen.in(hx, hy, ex, y, rw, 16);
        pill(g, reset, ex, y, rw, 16, rh ? 0x30FFFFFF : 0x1CFFFFFF, Ui.TEXT);
        hits.add(new Hit(ex, y, rw, 16, () -> {
            for (Mobs.Stat s : d.all()) set(d, s.key(), s.def());
            set(d, Mobs.VARIANTS, d.base(Mobs.VARIANTS));
            // Le butin (items) est gardé : seuls le cadavre et les coupes reviennent à leur valeur de base.
            loot(d).corps = Butin.CORPS_DEF;
            loot(d).coupes = Butin.COUPES_DEF;
        }));
        y += 24;
        contentH = y + scroll - top;
        g.disableScissor();
    }

    // ---- bandit ----

    private void banditAction(String action, int index, String arg) {
        PacketDistributor.sendToServer(Bandits.ActionPayload.of(action, index, arg));
    }

    /** À droite de l'aperçu : quelle apparence et quelle arme on regarde. */
    private void banditPreviewInfo(GuiGraphics g, int ix, int y, int iw) {
        List<Bandits.Look> looks = Bandits.looks();
        List<ItemStack> weapons = Bandits.weapons();
        label(g, "Montré dans l'aperçu", ix, y);
        String a = looks.isEmpty() ? "Skin de base (aucune apparence)" : "Apparence " + (Math.floorMod(look, looks.size()) + 1) + " sur " + looks.size();
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, a, iw)), ix, y + 11, Ui.TEXT, false);
        String w = weapons.isEmpty() ? "À mains nues (aucune arme)"
                : weapons.get(Math.floorMod(weaponSel, weapons.size())).getHoverName().getString();
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, w, iw)), ix, y + 22, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Clique une apparence ou une arme plus bas.", iw)), ix, y + 34, 0xFF8A8E95, false);
    }

    /** Liste des apparences (skin du créateur + tenue) et des armes des bandits. */
    private int renderBandit(GuiGraphics g, int ex, int y, int ew, int hx, int hy) {
        int top = bodyTop() + 1, bottom = y0() + H() - 4;
        List<Bandits.Look> looks = Bandits.looks();
        List<ItemStack> weapons = Bandits.weapons();

        // Apparences.
        g.drawString(font, Ui.modernBold("Apparences (" + looks.size() + ")"), ex, y + 3, Ui.TEXT, false);
        Component create = Ui.modernBold("+ Créer avec le créateur");
        int cw = font.width(create) + 16, cx = ex + ew - cw;
        pill(g, create, cx, y, cw, 14, SystemsScreen.in(hx, hy, cx, y, cw, 14) ? 0xFF3DBA6F : 0xFF30A55E, 0xFFFFFFFF);
        vis(top, bottom, new Hit(cx, y, cw, 14, this::openBanditCreator));
        y += 18;
        if (looks.isEmpty()) {
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Aucune : les bandits prennent un skin de base de Minecraft.", ew)),
                    ex, y, 0xFF8A8E95, false);
            y += 14;
        } else {
            int px = ex;
            for (int i = 0; i < looks.size(); i++) {
                Component text = Ui.modern("Apparence " + (i + 1));
                int pw = font.width(text) + 12;
                if (px + pw > ex + ew) {
                    px = ex;
                    y += 17;
                }
                boolean on = i == Math.floorMod(look, looks.size()), hover = SystemsScreen.in(hx, hy, px, y, pw, 14);
                pill(g, text, px, y, pw, 14, on ? 0xFFE6E6E6 : hover ? 0x30FFFFFF : 0x1CFFFFFF, on ? 0xFF111111 : Ui.TEXT);
                int idx = i;
                vis(top, bottom, new Hit(px, y, pw, 14, () -> look = idx));
                px += pw + 3;
            }
            y += 19;
            // L'apparence choisie : sa tenue et ses boutons.
            int cur = Math.floorMod(look, looks.size());
            Bandits.Look sel = looks.get(cur);
            Ui.smoothRound(g, ex, y, ew, 22, 6, 0x12FFFFFF);
            g.drawString(font, Ui.modern("Tenue"), ex + 6, ty(y + 3, 16), 0xFFB4B8BE, false);
            int ix = ex + 36;
            boolean any = false;
            for (int i = 0; i < Bandits.OUTFIT.length; i++) {
                ItemStack piece = sel.piece(i);
                if (piece.isEmpty()) continue;
                g.renderItem(piece, ix, y + 3);
                ix += 18;
                any = true;
            }
            if (!any) g.drawString(font, Ui.modern("aucune"), ix, ty(y + 3, 16), 0xFF8A8E95, false);
            boolean asking = Util.getMillis() - removeLookAskedAt < 3000;
            Component del = Ui.modernBold(asking ? "Confirmer" : "Retirer");
            int dw = font.width(del) + 14, dx = ex + ew - dw - 4;
            pill(g, del, dx, y + 4, dw, 14, asking ? 0xFFB83A3F : SystemsScreen.in(hx, hy, dx, y + 4, dw, 14) ? 0x30FFFFFF : 0x1CFFFFFF,
                    asking ? 0xFFFFFFFF : Ui.TEXT);
            vis(top, bottom, new Hit(dx, y + 4, dw, 14, () -> {
                if (Util.getMillis() - removeLookAskedAt >= 3000) {
                    removeLookAskedAt = Util.getMillis();
                    return;
                }
                removeLookAskedAt = -10_000;
                banditAction("retirer_apparence", cur, "");
                look = Math.max(0, cur - 1);
                toast("Apparence retirée");
            }));
            Component wear = Ui.modernBold("Mettre ma tenue");
            int ww = font.width(wear) + 14, wx = dx - ww - 4;
            pill(g, wear, wx, y + 4, ww, 14, SystemsScreen.in(hx, hy, wx, y + 4, ww, 14) ? 0x30FFFFFF : 0x1CFFFFFF, Ui.TEXT);
            vis(top, bottom, new Hit(wx, y + 4, ww, 14, () -> banditAction("tenue", cur, "")));
            y += 25;
            g.drawString(font, Ui.modern(SystemsScreen.fit(font,
                    "« Mettre ma tenue » copie ce que tu portes (tête, torse, jambes, pieds) sur cette apparence.", ew)),
                    ex, y, 0xFF8A8E95, false);
            y += 13;
        }
        y += 6;

        // Armes.
        g.drawString(font, Ui.modernBold("Armes (" + weapons.size() + ")"), ex, y + 3, Ui.TEXT, false);
        int bx = ex + ew;
        if (Tacz.loaded()) {
            Component tacz = Ui.modernBold("+ Arme à feu TaCZ");
            int tw = font.width(tacz) + 16;
            bx -= tw;
            int tx = bx;
            pill(g, tacz, tx, y, tw, 14, SystemsScreen.in(hx, hy, tx, y, tw, 14) ? 0xFF3DBA6F : 0xFF30A55E, 0xFFFFFFFF);
            vis(top, bottom, new Hit(tx, y, tw, 14, () -> {
                pickingGun = true;
                scroll = 0;
                if (guns == null) guns = TaczGunList.all();
            }));
            bx -= 4;
        }
        Component hand = Ui.modernBold("+ Arme en main");
        int hw = font.width(hand) + 16;
        bx -= hw;
        int hx0 = bx;
        pill(g, hand, hx0, y, hw, 14, SystemsScreen.in(hx, hy, hx0, y, hw, 14) ? 0x38FFFFFF : 0x22FFFFFF, Ui.TEXT);
        vis(top, bottom, new Hit(hx0, y, hw, 14, () -> banditAction("arme_main", 0, "")));
        y += 18;
        if (weapons.isEmpty()) {
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Aucune : les bandits se battent à mains nues.", ew)), ex, y, 0xFF8A8E95, false);
            y += 14;
        } else {
            int half = (ew - 4) / 2;
            for (int i = 0; i < weapons.size(); i++) {
                ItemStack stack = weapons.get(i);
                int wx = ex + (i % 2) * (half + 4), wy = y + (i / 2) * 20;
                boolean on = i == Math.floorMod(weaponSel, weapons.size());
                boolean hover = SystemsScreen.in(hx, hy, wx, wy, half, 18);
                Ui.smoothRound(g, wx, wy, half, 18, 5, on ? 0x34FFFFFF : hover ? 0x24FFFFFF : 0x14FFFFFF);
                g.renderItem(stack, wx + 2, wy + 1);
                g.drawString(font, Ui.modern(SystemsScreen.fit(font, stack.getHoverName().getString(), half - 42)), wx + 21, ty(wy, 18),
                        Ui.TEXT, false);
                int xb = wx + half - 16;
                boolean xh = SystemsScreen.in(hx, hy, xb, wy + 3, 13, 12);
                Ui.smoothRound(g, xb, wy + 3, 13, 12, 4, xh ? 0xFFB83A3F : 0x22FFFFFF);
                g.drawString(font, Ui.modern("×"), xb + 4, ty(wy + 3, 12), 0xFFFFFFFF, false);
                int idx = i;
                vis(top, bottom, new Hit(wx, wy, half - 18, 18, () -> weaponSel = idx));
                vis(top, bottom, new Hit(xb, wy + 3, 13, 12, () -> {
                    banditAction("retirer_arme", idx, "");
                    if (weaponSel >= idx && weaponSel > 0) weaponSel--;
                }));
            }
            y += ((weapons.size() + 1) / 2) * 20 + 2;
        }
        for (String line : List.of(
                Tacz.loaded() ? "Arme à feu : il vise et tire par rafales, recharge quand le chargeur est vide."
                        : "TaCZ n'est pas chargé : seulement des armes blanches (relance le jeu après son téléchargement).",
                "Chaque bandit prend une apparence et une arme au hasard en apparaissant.",
                "Maj + clic droit sur un bandit : son menu (équipement, zone, réapparition, factions).")) {
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, line, ew)), ex, y, 0xFF8A8E95, false);
            y += 11;
        }
        y += 3;
        Component again = Ui.modernBold("Rééquiper les bandits déjà posés");
        int aw = font.width(again) + 20;
        pill(g, again, ex, y, aw, 15, SystemsScreen.in(hx, hy, ex, y, aw, 15) ? 0x30FFFFFF : 0x1CFFFFFF, Ui.TEXT);
        vis(top, bottom, new Hit(ex, y, aw, 15, () -> banditAction("reequiper", 0, "")));
        return y + 24;
    }

    private void openBanditCreator() {
        if (minecraft == null) return;
        List<Bandits.Look> looks = Bandits.looks();
        Bandits.Look model = looks.isEmpty() ? null : looks.get(Math.floorMod(look, looks.size()));
        minecraft.setScreen(new PersonnageScreen(this, new SkinTarget("Bandit", "Nouvelle apparence de bandit",
                model == null ? "" : model.skin(), model != null && model.slim(), r -> {
                    PacketDistributor.sendToServer(new Bandits.ActionPayload("apparence", 0, "", r.png(), r.slim()));
                    look = Bandits.looks().size();   // la nouvelle, dès qu'elle arrive
                })));
    }

    /** Choix d'une arme à feu parmi celles des packs TaCZ installés. */
    private void renderGunPicker(GuiGraphics g, int mx, int my) {
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16;
        int top = bodyTop() + 1, bottom = y0() + H() - 4;
        boolean inView = my >= top && my < bottom;
        int hx = inView ? mx : -1, hy = inView ? my : -1;
        g.enableScissor(x0() + LEFT, top, x0() + W(), bottom);
        int y = top + 6 - scroll;
        g.drawString(font, Ui.modernBig("Armes à feu TaCZ"), ex, y + 2, Ui.TEXT, false);
        Component close = Ui.modernBold("Fermer");
        int cw = font.width(close) + 18, cx = ex + ew - cw;
        pill(g, close, cx, y, cw, 15, SystemsScreen.in(hx, hy, cx, y, cw, 15) ? 0x38FFFFFF : 0x22FFFFFF, Ui.TEXT);
        vis(top, bottom, new Hit(cx, y, cw, 15, () -> {
            pickingGun = false;
            scroll = 0;
        }));
        y += 20;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Clique une arme pour l'ajouter à la liste des bandits.", ew)),
                ex, y, 0xFF8A8E95, false);
        y += 14;
        List<TaczGunList.Gun> list = guns == null ? List.of() : guns;
        if (list.isEmpty()) {
            g.drawString(font, Ui.modern("Aucune arme trouvée (pack d'armes TaCZ absent ?)."), ex, y, 0xFF8A8E95, false);
            y += 14;
        }
        int half = (ew - 4) / 2;
        String lastType = null;
        int col = 0;
        for (TaczGunList.Gun gun : list) {
            if (!gun.type().equals(lastType)) {
                if (col != 0) y += 18;
                col = 0;
                lastType = gun.type();
                g.drawString(font, Ui.modernBold(gun.type().isEmpty() ? "AUTRES" : gun.type().toUpperCase(java.util.Locale.ROOT)),
                        ex + 2, y + 2, 0xFF8A8E95, false);
                y += 13;
            }
            int gx = ex + col * (half + 4);
            boolean hover = SystemsScreen.in(hx, hy, gx, y, half, 16);
            Ui.smoothRound(g, gx, y, half, 16, 5, hover ? 0x30FFFFFF : 0x16FFFFFF);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, gun.name(), half - 12)), gx + 6, ty(y, 16), Ui.TEXT, false);
            vis(top, bottom, new Hit(gx, y, half, 16, () -> {
                banditAction("arme_tacz", 0, gun.id());
                weaponSel = Bandits.weapons().size();
                pickingGun = false;
                scroll = 0;
                toast(gun.name() + " ajouté");
            }));
            col++;
            if (col == 2) {
                col = 0;
                y += 18;
            }
        }
        if (col != 0) y += 18;
        y += 8;
        contentH = y + scroll - top;
        g.disableScissor();
    }

    /** Comportement tout prêt (fuyant, curieux…), sens (sourd, aveugle) et ses réglages. */
    private int renderBehaviour(GuiGraphics g, Mobs.Def d, int ex, int y, int ew, int hx, int hy) {
        if (d.ai().isEmpty()) return y;
        int top = bodyTop() + 1, bottom = y0() + H() - 4;
        g.drawString(font, Ui.modernBold("Comportement"), ex, y, Ui.TEXT, false);
        y += 13;
        Comportement current = Comportement.of(value(d, Comportement.KEY));
        int cx = ex;
        for (Comportement c : Comportement.values()) {
            Component text = Ui.modern(c.label);
            int cw = font.width(text) + 14;
            if (cx + cw > ex + ew) {
                cx = ex;
                y += 18;
            }
            boolean on = c == current, hover = SystemsScreen.in(hx, hy, cx, y, cw, 15);
            int accent = c.fights() ? (c == Comportement.NEUTRE ? 0xFFE6E6E6 : 0xFFE0787C) : 0xFF9FE3BF;
            pill(g, text, cx, y, cw, 15, on ? accent : hover ? 0x30FFFFFF : 0x1CFFFFFF, on ? 0xFF111111 : Ui.TEXT);
            vis(top, bottom, new Hit(cx, y, cw, 15, () -> set(d, Comportement.KEY, c.ordinal())));
            cx += cw + 3;
        }
        y += 19;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, current.desc + ".", ew)), ex, y, 0xFF9DA1A8, false);
        y += 13;

        // Les sens : deux interrupteurs.
        int half = (ew - 4) / 2;
        String[][] senses = {{Comportement.DEAF, "Sourd", "N'entend pas les pas"}, {Comportement.BLIND, "Aveugle", "Ne voit rien"}};
        for (int i = 0; i < 2; i++) {
            String key = senses[i][0];
            boolean on = value(d, key) != 0;
            int sx = ex + i * (half + 4);
            boolean hover = SystemsScreen.in(hx, hy, sx, y, half, 16);
            Ui.smoothRound(g, sx, y, half, 16, 6, hover ? 0x26FFFFFF : 0x16FFFFFF);
            g.drawString(font, Ui.modernBold(senses[i][1]), sx + 6, ty(y, 16), on ? Ui.TEXT : 0xFFB4B8BE, false);
            int lw = font.width(Ui.modernBold(senses[i][1])) + 12;
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, senses[i][2], half - lw - 28)), sx + lw, ty(y, 16), 0xFF8A8E95, false);
            int tx = sx + half - 20;
            Ui.smoothRound(g, tx, y + 4, 14, 8, 4, on ? 0xFFD08A3A : 0x30FFFFFF);
            Ui.smoothRound(g, on ? tx + 7 : tx + 1, y + 5, 6, 6, 3, 0xFFFFFFFF);
            vis(top, bottom, new Hit(sx, y, half, 16, () -> set(d, key, on ? 0 : 1)));
        }
        y += 20;
        boolean deaf = value(d, Comportement.DEAF) != 0, blind = value(d, Comportement.BLIND) != 0;
        String senseHint = deaf && blind ? "Sourd et aveugle : il ne sent un joueur que s'il le touche presque ou le frappe."
                : blind ? "Aveugle : il se repère au bruit. Un joueur accroupi passe presque inaperçu."
                : deaf ? "Sourd : il ne réagit qu'à ce qu'il voit (et au toucher)."
                : "Il voit et entend. Accroupi, on fait moins de bruit ; en sprint, beaucoup plus.";
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, senseHint, ew)), ex, y, 0xFF8A8E95, false);
        y += 14;

        // Réglages utiles pour ce comportement.
        List<Mobs.Stat> shown = new ArrayList<>();
        for (Comportement.Setting a : d.ai()) {
            if (!a.shownFor(current)) continue;
            if (a.stat().key().equals("vue") && blind) continue;
            if (a.stat().key().equals("ouie") && deaf) continue;
            shown.add(a.stat());
        }
        int q = (ew - 8) / 3;
        for (int i = 0; i < shown.size(); i++) {
            Mobs.Stat s = shown.get(i);
            int sx = ex + (i % 3) * (q + 4), sy = y + (i / 3) * 32;
            stepper(g, s.label(), show(s, value(d, s.key())), sx, sy, q, hx, hy, delta -> set(d, s.key(), value(d, s.key()) + delta));
        }
        y += ((shown.size() + 2) / 3) * 32 + 2;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, hint(current), ew)), ex, y, 0xFF8A8E95, false);
        return y + 18;
    }

    private static String hint(Comportement c) {
        return switch (c) {
            case FUYANT -> "Il fuit dès qu'un joueur le regarde ou s'approche à la distance de fuite.";
            case CURIEUX -> "Il suit les joueurs de loin et détale s'ils s'approchent à la distance de fuite.";
            case NEUTRE -> "Il ignore les joueurs, mais riposte si on le frappe.";
            case AGRESSIF -> "Il attaque ce qu'il voit ou entend, puis cherche encore un moment.";
            case TRES_AGRESSIF -> "Une fois lancé, il ne lâche qu'à la distance d'abandon.";
            case PAISIBLE -> "Il ignore les joueurs et ne se défend pas : si on le frappe, il s'enfuit.";
        };
    }

    // ---- traînée et effets transmis ----

    /** Ne garde, parmi les zones cliquables ajoutées depuis {@code avant}, que celles qui sont visibles. */
    private void trier(int avant) {
        List<Hit> added = new ArrayList<>(hits.subList(avant, hits.size()));
        hits.subList(avant, hits.size()).clear();
        for (Hit h : added) vis(bodyTop() + 1, y0() + H() - 4, h);
    }

    private void reglage(GuiGraphics g, Mobs.Def d, Mobs.Stat s, int x, int y, int w, int hx, int hy) {
        stepper(g, s.label(), show(s, value(d, s.key())), x, y, w, hx, hy, delta -> set(d, s.key(), value(d, s.key()) + delta));
    }

    /** L'animal qu'on peut apprivoiser ou élever : difficulté, faim, reproduction, croissance. */
    private int renderAdoption(GuiGraphics g, Mobs.Def d, int ex, int y, int ew, int hx, int hy) {
        List<Mobs.Stat> stats = d.stats().stream().filter(s -> s.key().startsWith(Adoption.CLE)).toList();
        if (stats.isEmpty()) return y;
        int before = hits.size(), q = (ew - 8) / 3;
        boolean elevage = stats.stream().noneMatch(s -> s.key().equals(Adoption.CLE + "actif"));
        g.drawString(font, Ui.modernBold(elevage ? "Élevage et reproduction" : "Adoption et reproduction"), ex, y, Ui.TEXT, false);
        y += 14;
        for (int i = 0; i < stats.size(); i++) reglage(g, d, stats.get(i), ex + (i % 3) * (q + 4), y + (i / 3) * 32, q, hx, hy);
        y += (stats.size() + 2) / 3 * 32 + 2;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "En jeu : Maj + clic droit, main vide, sur l'animal ouvre sa fiche.", ew)), ex, y, 0xFF8A8E95, false);
        trier(before);
        return y + 18;
    }

    /** Le monstre qui attrape les joueurs par les jambes : chance, distance, difficulté pour se libérer. */
    private int renderTraine(GuiGraphics g, Mobs.Def d, int ex, int y, int ew, int hx, int hy) {
        List<Mobs.Stat> stats = d.stats().stream().filter(s -> s.key().startsWith(Traine.CLE)).toList();
        if (stats.isEmpty()) return y;
        int before = hits.size(), q = (ew - 8) / 3;
        g.drawString(font, Ui.modernBold("Traînée par les jambes"), ex, y, Ui.TEXT, false);
        y += 14;
        for (int i = 0; i < stats.size(); i++) reglage(g, d, stats.get(i), ex + (i % 3) * (q + 4), y + (i / 3) * 32, q, hx, hy);
        y += (stats.size() + 2) / 3 * 32 + 2;
        String hint = value(d, Traine.CLE + "chance") == 0 ? "0 % : il n'attrape jamais les joueurs."
                : "Le joueur se libère avec gauche et droite. Prise : ½ morsure, fin du trajet : 1 morsure.";
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, hint, ew)), ex, y, 0xFF8A8E95, false);
        trier(before);
        return y + 18;
    }

    /** Les rats mutants qui se rassemblent : combien, à quelle vitesse, et la difficulté pour se dégager. */
    private int renderMaree(GuiGraphics g, Mobs.Def d, int ex, int y, int ew, int hx, int hy) {
        List<Mobs.Stat> stats = d.stats().stream().filter(s -> s.key().startsWith(Maree.CLE)).toList();
        if (stats.isEmpty()) return y;
        int before = hits.size(), q = (ew - 8) / 3;
        g.drawString(font, Ui.modernBold("Marée de rats"), ex, y, Ui.TEXT, false);
        y += 14;
        for (int i = 0; i < stats.size(); i++) reglage(g, d, stats.get(i), ex + (i % 3) * (q + 4), y + (i / 3) * 32, q, hx, hy);
        y += (stats.size() + 2) / 3 * 32 + 2;
        String hint = value(d, Maree.CLE + "nombre") < 2 ? "0 ou 1 rat : ils ne se rassemblent jamais."
                : "Assez nombreux, ils engloutissent le joueur, qui se dégage avec gauche et droite.";
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, hint, ew)), ex, y, 0xFF8A8E95, false);
        trier(before);
        return y + 18;
    }

    /** Ce que chaque couleur transmet en frappant : maladie ou effet, chance, durée et force. */
    private int renderContagion(GuiGraphics g, Mobs.Def d, int ex, int y, int ew, int hx, int hy) {
        if (d.stat(Contagion.SORTE + 0) == null) return y;
        int before = hits.size();
        g.drawString(font, Ui.modernBold("Maladies et effets par couleur"), ex, y, Ui.TEXT, false);
        y += 14;
        for (int i = 0; i < d.variants().size(); i++) {
            Mobs.Stat sorte = d.stat(Contagion.SORTE + i), chance = d.stat(Contagion.CHANCE + i), duree = d.stat(Contagion.DUREE + i),
                    force = d.stat(Contagion.FORCE + i);
            if (sorte == null || chance == null || duree == null || force == null) continue;
            Mobs.Variant v = d.variants().get(i);
            Contagion c = Contagion.of(value(d, sorte.key()));
            int h = c == Contagion.AUCUNE ? 32 : 64, sw = 130, in = ew - 12;
            Ui.smoothRound(g, ex, y, ew, h, 6, 0x10FFFFFF);
            Ui.smoothRound(g, ex + 7, y + 13, 6, 6, 3, 0xFF000000 | v.color());
            g.drawString(font, Ui.modernBold(SystemsScreen.fit(font, v.name(), ew - sw - 34)), ex + 18, ty(y + 8, 16), Ui.TEXT, false);
            int n = Contagion.values().length;
            stepper(g, sorte.label(), c.nom, ex + ew - sw - 6, y + 2, sw, hx, hy,
                    delta -> set(d, sorte.key(), Math.floorMod(value(d, sorte.key()) + Integer.signum(delta), n)));
            if (c != Contagion.AUCUNE) {
                int nb = c.dure() ? 3 : 2, q = (in - 4 * (nb - 1)) / nb, x = ex + 6, sy = y + 33;
                reglage(g, d, chance, x, sy, q, hx, hy);
                if (c.dure()) reglage(g, d, duree, x + q + 4, sy, q, hx, hy);
                // Une infection n'a que trois niveaux.
                int max = c == Contagion.INFECTION ? 3 : force.max(), f = Math.min(max, value(d, force.key()));
                stepper(g, force.label(), c.force(f), x + (nb - 1) * (q + 4), sy, q, hx, hy, delta -> set(d, force.key(), Math.min(max, f + delta)));
            }
            y += h + 4;
        }
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Infection : soignée par les antibiotiques (réglée dans Systèmes › Médical).", ew)),
                ex, y, 0xFF8A8E95, false);
        trier(before);
        return y + 18;
    }

    // ---- butin et cadavre ----

    /** Butin (à la mort / au dépeçage), durée du cadavre et coupes du mini-jeu de dépeçage. */
    private int renderLoot(GuiGraphics g, Mobs.Def d, int ex, int y, int ew, int hx, int hy) {
        int top = bodyTop() + 1, bottom = y0() + H() - 4;
        LootEdit l = loot(d);
        int before = hits.size();
        g.drawString(font, Ui.modernBold("Butin et cadavre"), ex, y, Ui.TEXT, false);
        y += 14;
        int q = (ew - 8) / 3;
        stepper(g, "Cadavre au sol", l.corps == 0 ? "Aussitôt parti" : l.corps + " s", ex, y, q, hx, hy, delta -> {
            l.corps = Math.max(0, Math.min(Butin.CORPS_MAX, l.corps + delta * 5));
            dirty = true;
        });
        stepper(g, "Coupes au dépeçage", String.valueOf(l.coupes), ex + q + 4, y, q, hx, hy, delta -> {
            l.coupes = Math.max(Butin.COUPES_MIN, Math.min(Butin.COUPES_MAX, l.coupes + Integer.signum(delta)));
            dirty = true;
        });
        y += 32;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font,
                "Après sa mort, il reste couché ce temps. Clic droit avec un couteau de cuisine : dépeçage.", ew)),
                ex, y, 0xFF8A8E95, false);
        y += 14;

        if (l.drops.isEmpty()) {
            g.drawString(font, Ui.modern("Aucun item : il ne lâche rien et le dépeçage ne donne rien."), ex, y, 0xFF8A8E95, false);
            y += 14;
        }
        for (int i = 0; i < l.drops.size(); i++) {
            DropEdit e = l.drops.get(i);
            int rh = 48;
            Ui.smoothRound(g, ex, y, ew, rh - 3, 6, 0x10FFFFFF);
            ItemStack stack = stackOf(e.item);
            g.renderItem(stack, ex + 4, y + 2);
            String name = stack.isEmpty() ? e.item + " (introuvable)" : stack.getHoverName().getString();
            // Quand : à la mort, au dépeçage ou à la découpe (clic = suivant).
            Component when = Ui.modernBold(e.quand == Butin.DECOUPE ? "À la découpe" : e.quand == Butin.DEPECAGE ? "Au dépeçage" : "À la mort");
            int ww = font.width(when) + 14, wx = ex + ew - 22 - ww;
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, name, wx - ex - 28)), ex + 24, ty(y + 2, 16), Ui.TEXT, false);
            boolean wh = SystemsScreen.in(hx, hy, wx, y + 3, ww, 14);
            pill(g, when, wx, y + 3, ww, 14, e.quand == Butin.DECOUPE ? (wh ? 0xFFE07A74 : 0xFFC9605A) : e.quand == Butin.DEPECAGE ? (wh ? 0xFFE0956A : 0xFFD08A3A) : (wh ? 0x38FFFFFF : 0x24FFFFFF),
                    e.quand != Butin.MORT ? 0xFF111111 : Ui.TEXT);
            hits.add(new Hit(wx, y + 3, ww, 14, () -> {
                e.quand = (e.quand + 1) % 3;
                dirty = true;
            }));
            int xb = ex + ew - 18;
            boolean xh = SystemsScreen.in(hx, hy, xb, y + 3, 14, 14);
            Ui.smoothRound(g, xb, y + 3, 14, 14, 4, xh ? 0xFFB83A3F : 0x22FFFFFF);
            g.drawString(font, Ui.modern("×"), xb + 4, ty(y + 3, 14), 0xFFFFFFFF, false);
            hits.add(new Hit(xb, y + 3, 14, 14, () -> {
                l.drops.remove(e);
                dirty = true;
            }));
            int sy = y + 18, sq = (ew - 16) / 3;
            stepper(g, "Minimum", String.valueOf(e.min), ex + 4, sy, sq, hx, hy, delta -> {
                e.min = Math.max(1, Math.min(Butin.COUNT_MAX, e.min + delta));
                if (e.max < e.min) e.max = e.min;
                dirty = true;
            });
            stepper(g, "Maximum", String.valueOf(e.max), ex + 8 + sq, sy, sq, hx, hy, delta -> {
                e.max = Math.max(1, Math.min(Butin.COUNT_MAX, e.max + delta));
                if (e.min > e.max) e.min = e.max;
                dirty = true;
            });
            stepper(g, "Chance", e.chance + " %", ex + 12 + 2 * sq, sy, sq, hx, hy, delta -> {
                int step = Math.abs(delta) >= 10 ? 10 : 5;
                e.chance = Math.max(1, Math.min(100, (e.chance == 1 && delta > 0 ? 0 : e.chance) + Integer.signum(delta) * step));
                dirty = true;
            });
            y += rh + 2;
        }
        int bx = ex;
        if (l.drops.size() < Butin.MAX_DROPS) {
            Component add = Ui.modernBold("+ Ajouter un item");
            int aw = font.width(add) + 20;
            boolean ah = SystemsScreen.in(hx, hy, bx, y, aw, 16);
            pill(g, add, bx, y, aw, 16, ah ? 0x30FFFFFF : 0x1CFFFFFF, 0xFF9FE3BF);
            hits.add(new Hit(bx, y, aw, 16, this::openPicker));
            bx += aw + 6;
        }
        Butin.Entry base = Butin.base(d.id());
        if (!base.drops().isEmpty()) {
            // Remet le butin de départ (cuir, viande, os, œil, tendons…) à la place de la liste actuelle.
            Component reset = Ui.modernBold("Butin de base");
            int rw = font.width(reset) + 20;
            boolean rh = SystemsScreen.in(hx, hy, bx, y, rw, 16);
            pill(g, reset, bx, y, rw, 16, rh ? 0x30FFFFFF : 0x1CFFFFFF, Ui.TEXT);
            hits.add(new Hit(bx, y, rw, 16, () -> {
                l.drops.clear();
                for (Butin.Drop dr : base.drops()) l.drops.add(new DropEdit(dr));
                dirty = true;
                toast("Butin de base remis : clique sur Actualiser");
            }));
        }
        y += 20;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font,
                "« À la mort » : tombe au sol quand il meurt. « Au dépeçage » : au couteau. « À la découpe » : ensuite, à la hache de boucher.", ew)),
                ex, y, 0xFF8A8E95, false);
        // Seules les zones cliquables visibles comptent (le reste est caché par le défilement).
        List<Hit> added = new ArrayList<>(hits.subList(before, hits.size()));
        hits.subList(before, hits.size()).clear();
        for (Hit h : added) vis(top, bottom, h);
        return y + 18;
    }

    private static ItemStack stackOf(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) return ItemStack.EMPTY;
        Item item = BuiltInRegistries.ITEM.get(rl);
        return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    private void openPicker() {
        picking = true;
        pickScroll = 0;
        pickQuery = null;
        search.setValue("");
        search.focused = true;
        nameField.focused = false;
    }

    private List<ResourceLocation> pickList() {
        String q = search.value().toLowerCase(Locale.ROOT).strip();
        if (q.equals(pickQuery)) return pickList;
        pickQuery = q;
        List<ResourceLocation> mod = new ArrayList<>(), other = new ArrayList<>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR) continue;
            ResourceLocation rl = BuiltInRegistries.ITEM.getKey(item);
            String name = new ItemStack(item).getHoverName().getString().toLowerCase(Locale.ROOT);
            if (!q.isEmpty() && !name.contains(q) && !rl.getPath().contains(q)) continue;
            (rl.getNamespace().equals(fr.pandoramc.PandoraMC.MODID) ? mod : other).add(rl);
        }
        mod.addAll(other);
        pickList = mod;
        return pickList;
    }

    /** Fenêtre de choix : clic sur un item = il rejoint le butin du monstre (au dépeçage par défaut). */
    private void renderPicker(GuiGraphics g, int mx, int my) {
        Mobs.Def d = def();
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.fill(x0(), y0(), x0() + W(), y0() + H(), 0x80000000);
        int w = Math.min(W() - 40, 300), h = Math.min(H() - 30, 220), x = (width - w) / 2, y = (height - h) / 2;
        hits.add(new Hit(0, 0, width, height, () -> picking = false));
        Ui.smoothRound(g, x, y, w, h, 8, 0xF61B1D22);
        hits.add(new Hit(x, y, w, h, () -> {}));
        g.drawString(font, Ui.modernBold(SystemsScreen.fit(font, "Butin de « " + d.name() + " »", w - 170)), x + 8, ty(y + 5, 16), Ui.TEXT, false);
        int sw = 90, sx = x + w - sw - 60;
        Ui.smoothRound(g, sx, y + 5, sw, 16, 5, 0x1FFFFFFF);
        search.render(g, font, sx + 6, ty(y + 5, 16), sw - 12, Ui.TEXT, false);
        Component ok = Ui.modernBold("Fermer");
        int ow = font.width(ok) + 18, ox = x + w - ow - 6;
        pill(g, ok, ox, y + 5, ow, 16, 0xFFE6E6E6, 0xFF111111);
        hits.add(new Hit(ox, y + 5, ow, 16, () -> picking = false));
        g.fill(x, y + 25, x + w, y + 26, 0x18FFFFFF);

        List<ResourceLocation> list = pickList();
        int cell = 22, cols = (w - 12) / cell, gx = x + 6 + ((w - 12) - cols * cell) / 2, gy = y + 30;
        int viewH = h - 34;
        g.enableScissor(x, gy, x + w, gy + viewH);
        ItemStack hoverStack = ItemStack.EMPTY;
        for (int i = 0; i < list.size(); i++) {
            int cx = gx + (i % cols) * cell, cy = gy + (i / cols) * cell - pickScroll;
            if (cy + cell < gy || cy > gy + viewH) continue;
            ResourceLocation rl = list.get(i);
            ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.get(rl));
            boolean hv = SystemsScreen.in(mx, my, cx, cy, cell - 2, cell - 2) && my >= gy && my < gy + viewH;
            Ui.smoothRound(g, cx, cy, cell - 2, cell - 2, 4, hv ? 0x22FFFFFF : 0x0EFFFFFF);
            g.renderItem(stack, cx + 2, cy + 2);
            if (hv) hoverStack = stack;
            if (cy >= gy - 2 && cy + cell <= gy + viewH + 2) {
                String key = rl.toString();
                hits.add(new Hit(cx, cy, cell - 2, cell - 2, () -> {
                    LootEdit l = loot(d);
                    if (l.drops.size() < Butin.MAX_DROPS) {
                        l.drops.add(new DropEdit(new Butin.Drop(key, 1, 1, 100, true)));
                        dirty = true;
                        toast(stack.getHoverName().getString() + " ajouté au butin");
                    }
                    picking = false;
                }));
            }
        }
        g.disableScissor();
        int rows = (list.size() + cols - 1) / cols;
        pickMax = Math.max(0, rows * cell - viewH);
        if (list.isEmpty()) g.drawCenteredString(font, Ui.modern("Rien ne correspond"), x + w / 2, gy + 20, 0xFF8E9298);
        if (!hoverStack.isEmpty()) g.renderTooltip(font, hoverStack, mx, my);
        g.pose().popPose();
    }

    /** Une catégorie de zones : nom, couleur, monstres bloqués, zones posées. */
    private void renderCategory(GuiGraphics g, int mx, int my, Cat c) {
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16;
        int top = bodyTop() + 1, bottom = y0() + H() - 4;
        boolean inView = my >= top && my < bottom;
        int hx = inView ? mx : -1, hy = inView ? my : -1;
        g.enableScissor(x0() + LEFT, top, x0() + W(), bottom);
        int y = top + 6 - scroll;

        // Nom + couleur (clic sur la pastille : couleur suivante).
        label(g, "Nom de la catégorie", ex, y);
        int nw = Math.min(170, ew - 30);
        Ui.smoothRound(g, ex, y + 10, nw, 16, 5, nameField.focused ? 0x2EFFFFFF : 0x16FFFFFF);
        nameField.render(g, font, ex + 6, ty(y + 10, 16), nw - 12, Ui.TEXT, false);
        vis(top, bottom, new Hit(ex, y + 10, nw, 16, () -> nameField.focused = true));
        int dx = ex + nw + 6;
        boolean dh = SystemsScreen.in(hx, hy, dx, y + 10, 16, 16);
        Ui.smoothRound(g, dx, y + 10, 16, 16, 5, dh ? 0x30FFFFFF : 0x16FFFFFF);
        Ui.smoothRound(g, dx + 4, y + 14, 8, 8, 4, 0xFF000000 | c.color);
        vis(top, bottom, new Hit(dx, y + 10, 16, 16, () -> {
            int i = 0;
            while (i < Zones.COLORS.length && Zones.COLORS[i] != c.color) i++;
            c.color = Zones.COLORS[(i + 1) % Zones.COLORS.length];
            pushCats();
        }));

        // Délimiteur + suppression.
        int by = y + 32;
        Component take = Ui.modernBold("Prendre le délimiteur");
        int tw = font.width(take) + 20;
        pill(g, take, ex, by, tw, 16, SystemsScreen.in(hx, hy, ex, by, tw, 16) ? 0xFF3DBA6F : 0xFF30A55E, 0xFFFFFFFF);
        vis(top, bottom, new Hit(ex, by, tw, 16, () -> {
            if (namePending) pushCats();
            if (c.id <= 0) {
                toast("Un instant, la catégorie s'enregistre…");
                return;
            }
            PacketDistributor.sendToServer(new MobNetwork.ZoneActionPayload("delimiteur", String.valueOf(c.id)));
            toast("Délimiteur « " + c.name + " » dans ta main");
        }));
        boolean asking = Util.getMillis() - deleteAskedAt < 3000;
        Component del = Ui.modernBold(asking ? "Confirmer la suppression" : "Supprimer la catégorie");
        int dw = font.width(del) + 20, delX = ex + tw + 6;
        pill(g, del, delX, by, dw, 16, asking ? 0xFFB83A3F : SystemsScreen.in(hx, hy, delX, by, dw, 16) ? 0x30FFFFFF : 0x1CFFFFFF,
                asking ? 0xFFFFFFFF : Ui.TEXT);
        vis(top, bottom, new Hit(delX, by, dw, 16, () -> {
            if (Util.getMillis() - deleteAskedAt >= 3000) {
                deleteAskedAt = Util.getMillis();
                return;
            }
            deleteAskedAt = -10_000;
            cats.remove(c);
            cat = -2;
            nameField.focused = false;
            pushCats();
            toast("Catégorie et ses zones supprimées");
        }));
        g.drawString(font, Ui.modern(SystemsScreen.fit(font,
                "Clic droit sur 2 blocs = 2 coins (toute la hauteur). Maj + clic droit : autre catégorie.", ew)),
                ex, by + 20, 0xFF8A8E95, false);
        y = by + 38;

        // Qui peut apparaître : mobs de Minecraft (hostiles / passifs), puis chaque mob du mod.
        g.drawString(font, Ui.modernBold("Qui peut apparaître dans ces zones"), ex, y, Ui.TEXT, false);
        y += 13;
        int half = (ew - 4) / 2;
        y = yesNo(g, hx, hy, ex, y, half, "Mobs hostiles vanilla", c.hostiles, () -> {
            c.hostiles = !c.hostiles;
            pushCats();
        });
        y -= 18;
        yesNo(g, hx, hy, ex + half + 4, y, half, "Mobs passifs vanilla", c.passives, () -> {
            c.passives = !c.passives;
            pushCats();
        });
        y += 22;
        g.drawString(font, Ui.modernBold("Mobs du mod"), ex, y, 0xFFB4B8BE, false);
        y += 12;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font,
                "Clic sur un nom : déplie. Oui / Non : toute la catégorie, un mob, ou une seule variante.", ew)), ex, y, 0xFF8A8E95, false);
        y += 13;
        for (Famille f : Famille.values()) y = familleRules(g, hx, hy, ex, y, ew, c, f);
        y += 4;

        // Taux d'apparition.
        g.drawString(font, Ui.modernBold("Taux d'apparition"), ex, y, Ui.TEXT, false);
        Component hint = Ui.modern("Maj + clic : par 50 %");
        g.drawString(font, hint, ex + ew - font.width(hint), y, 0xFF8A8E95, false);
        y += 12;
        int rw = Math.min(150, ew);
        int before = hits.size();
        stepper(g, "Pour les mobs autorisés", c.rate + " %", ex, y, rw, hx, hy, delta -> {
            int step = Math.abs(delta) >= 10 ? 50 : 10;
            c.rate = Math.max(0, Math.min(Zones.RATE_MAX, c.rate + Integer.signum(delta) * step));
            pushCats();
        });
        // Les boutons du stepper ne doivent compter que s'ils sont visibles.
        List<Hit> added = new ArrayList<>(hits.subList(before, hits.size()));
        hits.subList(before, hits.size()).clear();
        for (Hit h : added) vis(top, bottom, h);
        String rateText = c.rate == 0 ? "Aucune apparition naturelle dans ces zones."
                : c.rate < 100 ? "Moins de mobs que d'habitude (" + c.rate + " % des apparitions)."
                : c.rate == 100 ? "Comme d'habitude."
                : "Plus de mobs que d'habitude (environ " + String.valueOf(c.rate / 100.0).replace('.', ',') + " fois plus).";
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, rateText, ew - rw - 8)), ex + rw + 8, y + 14, 0xFF9DA1A8, false);
        y += 32;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font,
                "Œufs, commandes et « Faire apparaître » marchent toujours.", ew)), ex, y, 0xFF8A8E95, false);
        y += 16;

        // Zones posées.
        List<Zones.Zone> mine = new ArrayList<>();
        for (Zones.Zone z : Zones.zones()) if (z.category() == c.id) mine.add(z);
        g.drawString(font, Ui.modernBold("Zones posées (" + mine.size() + ")"), ex, y, Ui.TEXT, false);
        y += 13;
        if (mine.isEmpty()) {
            g.drawString(font, Ui.modern("Aucune : prends le délimiteur et clique 2 coins."), ex, y, 0xFF8A8E95, false);
            y += 14;
        }
        for (Zones.Zone z : mine) {
            Ui.smoothRound(g, ex, y, ew, 15, 5, 0x12FFFFFF);
            String dim = z.dim().endsWith("the_nether") ? " · Nether" : z.dim().endsWith("the_end") ? " · End"
                    : z.dim().equals("minecraft:overworld") ? "" : " · " + z.dim();
            String text = "x " + z.x1() + " → " + z.x2() + ", z " + z.z1() + " → " + z.z2() + "  ("
                    + (z.x2() - z.x1() + 1) + " × " + (z.z2() - z.z1() + 1) + ")" + dim;
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, text, ew - 30)), ex + 6, ty(y, 15), Ui.TEXT, false);
            int xb = ex + ew - 18;
            boolean h = SystemsScreen.in(hx, hy, xb, y + 1, 14, 13);
            Ui.smoothRound(g, xb, y + 1, 14, 13, 4, h ? 0xFFB83A3F : 0x22FFFFFF);
            g.drawString(font, Ui.modern("×"), xb + 4, ty(y + 1, 13), 0xFFFFFFFF, false);
            vis(top, bottom, new Hit(xb, y + 1, 14, 13, () -> {
                PacketDistributor.sendToServer(new MobNetwork.ZoneActionPayload("supprimer", String.valueOf(z.id())));
                toast("Zone supprimée");
            }));
            y += 17;
        }
        y += 8;
        contentH = y + scroll - top;
        g.disableScissor();
    }

    /** « Partout » : bloquer les mobs de Minecraft dans tout le monde. */
    private void renderEverywhere(GuiGraphics g, int mx, int my) {
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16;
        int y = bodyTop() + 7;
        g.drawString(font, Ui.modernBig("Partout dans le monde"), ex, y, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Bloque les mobs de Minecraft partout, même hors des zones.", ew)),
                ex, y + 13, 0xFF9DA1A8, false);
        y += 32;
        boolean m = Zones.vanillaMonsters(), o = Zones.vanillaOthers();
        y = toggleRow(g, mx, my, ex, y, ew, "Monstres de Minecraft", "Zombies, squelettes, creepers, araignées…", m,
                () -> PacketDistributor.sendToServer(new MobNetwork.ZoneActionPayload("vanilla", (m ? "0" : "1") + "," + (o ? "1" : "0"))));
        y = toggleRow(g, mx, my, ex, y, ew, "Autres créatures de Minecraft", "Animaux, villageois, poissons, chauves-souris…", o,
                () -> PacketDistributor.sendToServer(new MobNetwork.ZoneActionPayload("vanilla", (m ? "1" : "0") + "," + (o ? "0" : "1"))));
        y += 4;
        for (String line : List.of("Rouge = n'apparaît plus nulle part, et ceux déjà là disparaissent.",
                "Œufs, commandes et « Faire apparaître » marchent toujours.",
                "Les monstres du mod (Fossoyeur…) ne sont pas touchés.")) {
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, line, ew)), ex, y, 0xFF8A8E95, false);
            y += 11;
        }
    }

    // ---- migration ----

    /** Valeur de {@link #cat} quand la page Migration est ouverte. */
    private static final int MIGRATION = -3;
    private final Map<String, Integer> migr = new LinkedHashMap<>();
    private List<Migration.Vue> hardes = List.of();
    private boolean migrRecue = false;
    private long migrDemande = 0, migrEnvoi = 0;

    private void ouvrirMigration() {
        if (namePending) pushCats();
        nameField.focused = false;
        cat = MIGRATION;
        scroll = listScroll = 0;
        migrRecue = false;
        MobNetwork.migration = p -> {
            hardes = Migration.lireVues(p.hardes());
            // Un réglage en train de changer n'est pas remplacé par l'ancien.
            if (migrRecue && migrEnvoi != 0) return;
            for (Map.Entry<String, com.google.gson.JsonElement> e : com.google.gson.JsonParser.parseString(p.reglages()).getAsJsonObject().entrySet())
                migr.put(e.getKey(), e.getValue().getAsInt());
            migrRecue = true;
        };
        migration("voir", "");
    }

    private void migration(String action, String arg) {
        migrDemande = Util.getMillis();
        PacketDistributor.sendToServer(new MobNetwork.MigrationActionPayload(action, arg));
    }

    private void regler(Mobs.Stat s, int delta) {
        migr.merge(s.key(), 0, (a, b) -> Math.max(s.min(), Math.min(s.max(), a + delta)));
        migrEnvoi = Util.getMillis() + 400;
    }

    /** Envoie les réglages changés, et redemande où en sont les hardes. */
    @Override
    public void tick() {
        super.tick();
        long now = Util.getMillis();
        if (migrEnvoi != 0 && (now > migrEnvoi || cat != MIGRATION)) {
            migrEnvoi = 0;
            migration("reglages", Migration.json(migr));
        } else if (cat == MIGRATION && now - migrDemande > 1000) migration("voir", "");
    }

    @Override
    public void removed() {
        if (migrEnvoi != 0) {
            migrEnvoi = 0;
            migration("reglages", Migration.json(migr));
        }
        super.removed();
    }

    /** À gauche : ce qui migre, à combien ils sont, et un clic pour en faire passer une harde devant soi. */
    private int renderGroupes(GuiGraphics g, int mx, int my, int x, int y, int w) {
        if (!migrRecue) return y;
        label(g, "Faire passer une harde", x + 2, y + 2);
        y += 14;
        for (Migration.Groupe groupe : Migration.Groupe.values()) {
            boolean actif = migr.getOrDefault(Migration.ACTIF, 0) != 0 && migr.getOrDefault(groupe.cle(), 0) > 0;
            if (!actif) continue;
            boolean hover = SystemsScreen.in(mx, my, x, y, w, 16);
            Ui.smoothRound(g, x, y, w, 16, 5, hover ? 0x30FFFFFF : 0x18FFFFFF);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, groupe.label, w - 10)), x + 6, ty(y, 16), Ui.TEXT, false);
            hits.add(new Hit(x, y, w, 16, () -> {
                migration("appeler", groupe.name());
                toast(groupe.label + " : ils arrivent derrière toi");
            }));
            y += 18;
        }
        return y;
    }

    private void renderMigration(GuiGraphics g, int mx, int my) {
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16, top = bodyTop() + 1, bottom = y0() + H() - 4;
        boolean inView = my >= top && my < bottom;
        int hx = inView ? mx : -1, hy = inView ? my : -1, avant = hits.size();
        g.enableScissor(x0() + LEFT, top, x0() + W(), bottom);
        int y = top + 6 - scroll;
        g.drawString(font, Ui.modernBig("Migration"), ex, y, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Les mobs de la forêt voyagent ensemble pour trouver à manger.", ew)), ex, y + 13, 0xFF9DA1A8, false);
        y += 30;
        if (migrRecue) {
            boolean actif = migr.getOrDefault(Migration.ACTIF, 0) != 0;
            Component etat = Ui.modernBold(actif ? "Activée" : "Arrêtée");
            int bw = font.width(etat) + 20;
            pill(g, etat, ex + ew - bw, y - 30, bw, 16, actif ? 0xFF30A55E : 0xFFD0464B, 0xFFFFFFFF);
            hits.add(new Hit(ex + ew - bw, y - 30, bw, 16, () -> {
                migr.put(Migration.ACTIF, actif ? 0 : 1);
                migrEnvoi = Util.getMillis();
            }));
            y = reglagesMigration(g, Migration.GENERAUX, ex, y, ew, hx, hy);
            g.drawString(font, Ui.modernBold("Animaux par harde (0 = ne migre pas)"), ex, y, Ui.TEXT, false);
            y = reglagesMigration(g, Migration.EFFECTIFS, ex, y + 14, ew, hx, hy);
            g.drawString(font, Ui.modernBold("Hardes en ce moment"), ex, y, Ui.TEXT, false);
            y += 14;
            if (hardes.isEmpty()) {
                g.drawString(font, Ui.modern(actif ? "Aucune pour l'instant : il faut un joueur près d'une forêt." : "La migration est arrêtée."), ex, y, 0xFF8A8E95, false);
                y += 14;
            }
            for (Migration.Vue h : hardes) y = ligneHarde(g, h, ex, y, ew, hx, hy);
        }
        g.disableScissor();
        contentH = y + scroll - top;
        // Un bouton à moitié caché ne se clique que sur sa partie visible.
        List<Hit> boutons = new ArrayList<>(hits.subList(avant, hits.size()));
        hits.subList(avant, hits.size()).clear();
        for (Hit h : boutons) vis(top, bottom, h);
    }

    private int reglagesMigration(GuiGraphics g, List<Mobs.Stat> stats, int x, int y, int w, int hx, int hy) {
        int q = (w - 8) / 3;
        for (int i = 0; i < stats.size(); i++) {
            Mobs.Stat s = stats.get(i);
            stepper(g, s.label(), show(s, migr.getOrDefault(s.key(), s.def())), x + (i % 3) * (q + 4), y + (i / 3) * 32, q, hx, hy, delta -> regler(s, delta));
        }
        return y + (stats.size() + 2) / 3 * 32 + 4;
    }

    private int ligneHarde(GuiGraphics g, Migration.Vue h, int x, int y, int w, int hx, int hy) {
        Ui.smoothRound(g, x, y, w, 28, 6, 0x14FFFFFF);
        Ui.smoothRound(g, x + 7, y + 8, 4, 4, 2, h.presente() ? 0xFF30A55E : 0x60FFFFFF);
        g.drawString(font, Ui.modernBold(SystemsScreen.fit(font, h.nom() + " (" + h.effectif() + ")", w - 110)), x + 16, y + 5, Ui.TEXT, false);
        String ou = h.enRoute() ? "En route, encore " + h.reste() + " blocs" : h.reste() >= 60 ? "En halte, encore " + h.reste() / 60 + " min" : "Sur le départ";
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, ou + "  ·  " + h.x() + ", " + h.z(), w - 110)), x + 16, y + 16, 0xFF8A8E95, false);
        int bx = x + w - 92;
        if (!h.enRoute()) bouton(g, "Partir", bx, y + 7, hx, hy, () -> migration("partir", String.valueOf(h.numero())));
        bouton(g, "Y aller", bx + 45, y + 7, hx, hy, () -> migration("aller", String.valueOf(h.numero())));
        return y + 31;
    }

    private void bouton(GuiGraphics g, String texte, int x, int y, int hx, int hy, Runnable action) {
        pill(g, Ui.modern(texte), x, y, 42, 14, SystemsScreen.in(hx, hy, x, y, 42, 14) ? 0x40FFFFFF : 0x22FFFFFF, Ui.TEXT);
        hits.add(new Hit(x, y, 42, 14, action));
    }

    private int toggleRow(GuiGraphics g, int mx, int my, int x, int y, int w, String title, String sub, boolean blocked, Runnable flip) {
        boolean h = SystemsScreen.in(mx, my, x, y, w, 28);
        Ui.smoothRound(g, x, y, w, 28, 6, h ? 0x26FFFFFF : 0x14FFFFFF);
        g.drawString(font, Ui.modernBold(title), x + 8, y + 5, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, sub, w - 110)), x + 8, y + 16, 0xFF8A8E95, false);
        Component state = Ui.modern(blocked ? "Bloqués" : "Autorisés");
        int sx = x + w - 26;
        g.drawString(font, state, sx - 6 - font.width(state), y + 10, blocked ? 0xFFE0787C : 0xFF9FE3BF, false);
        Ui.smoothRound(g, sx, y + 9, 18, 10, 5, blocked ? 0xFFD0464B : 0xFF30A55E);
        Ui.smoothRound(g, blocked ? sx + 1 : sx + 9, y + 10, 8, 8, 4, 0xFFFFFFFF);
        hits.add(new Hit(x, y, w, 28, () -> {
            flip.run();
            toast(blocked ? title + " : autorisés" : title + " : bloqués partout");
        }));
        return y + 32;
    }

    /** Une famille de mobs dans une catégorie de zones : Oui / Non pour toute la famille, et ses mobs une fois dépliée. */
    private int familleRules(GuiGraphics g, int hx, int hy, int x, int y, int w, Cat c, Famille f) {
        List<Mobs.Def> mobs = defs().stream().filter(d -> d.famille() == f).toList();
        if (mobs.isEmpty()) return y;
        Zones.Category regles = c.freeze();
        boolean aucun = mobs.stream().allMatch(d -> c.blocked.contains(Zones.mobKey(d)));
        boolean tous = mobs.stream().allMatch(d -> regles.blockedVariants(d) == 0);
        boolean ouvert = ZONE_OUVERTES.contains(f);
        int top = bodyTop() + 1, bottom = y0() + H() - 4;
        Ui.smoothRound(g, x, y, w, 16, 5, SystemsScreen.in(hx, hy, x, y, w, 16) ? 0x30FFFFFF : 0x20FFFFFF);
        fleche(g, x + 5, y + 7, ouvert, 0xFFB4B8BE);
        Component nom = Ui.modernBold(f.label);
        g.drawString(font, nom, x + 15, ty(y, 16), Ui.TEXT, false);
        g.drawString(font, Ui.modern(String.valueOf(mobs.size())), x + 21 + font.width(nom), ty(y, 16), 0xFF8A8E95, false);
        Component etat = Ui.modernBold(aucun ? "Non" : tous ? "Oui" : "En partie");
        int pw = Math.max(30, font.width(etat) + 12), px = x + w - pw - 3;
        pill(g, etat, px, y + 2, pw, 12, aucun ? 0xFFD0464B : tous ? 0xFF30A55E : 0xFFB9791F, 0xFFFFFFFF);
        vis(top, bottom, new Hit(x, y, w, 16, () -> {
            if (!ZONE_OUVERTES.remove(f)) ZONE_OUVERTES.add(f);
        }));
        vis(top, bottom, new Hit(px, y, pw + 3, 16, () -> {
            for (Mobs.Def d : mobs) setBanned(c, d, aucun ? 0 : d.base(Mobs.VARIANTS), !aucun);
            pushCats();
        }));
        y += 18;
        if (!ouvert) return y;
        for (Mobs.Def d : mobs) y = mobRules(g, hx, hy, x + 8, y, w - 8, c, d);
        return y + 3;
    }

    /** Un mob du mod dans une catégorie : Oui / Non pour tout le mob, puis une case par variante ; renvoie le y suivant. */
    private int mobRules(GuiGraphics g, int hx, int hy, int x, int y, int w, Cat c, Mobs.Def d) {
        List<Mobs.Variant> variants = d.variants();
        int banned = c.freeze().blockedVariants(d), n = variants.size();
        boolean all = c.blocked.contains(Zones.mobKey(d));
        int left = n - Integer.bitCount(banned);
        String state = all ? "Non" : left == n ? "Oui" : left + " sur " + n;
        int color = all ? 0xFFD0464B : left == n ? 0xFF30A55E : 0xFFB9791F;
        ruleRow(g, hx, hy, x, y, w, d.name(), state, color, () -> {
            setBanned(c, d, all ? 0 : d.base(Mobs.VARIANTS), !all);
            pushCats();
        });
        y += 18;
        if (n > 1) {
            int cols = 3, cw = (w - 10 - (cols - 1) * 3) / cols;
            for (int i = 0; i < n; i++) {
                Mobs.Variant v = variants.get(i);
                int vx = x + 10 + (i % cols) * (cw + 3), vy = y + (i / cols) * 16;
                boolean ok = (banned >> i & 1) == 0, hover = SystemsScreen.in(hx, hy, vx, vy, cw, 14);
                Ui.smoothRound(g, vx, vy, cw, 14, 6, hover ? 0x26FFFFFF : 0x12FFFFFF);
                Ui.smoothRound(g, vx + 5, vy + 4, 6, 6, 3, 0xFF000000 | v.color());
                g.drawString(font, Ui.modern(SystemsScreen.fit(font, v.name(), cw - 38)), vx + 15, ty(vy, 14), ok ? Ui.TEXT : 0xFF8E9298, false);
                int sx = vx + cw - 19;
                Ui.smoothRound(g, sx, vy + 3, 14, 8, 4, ok ? 0xFF30A55E : 0xFFD0464B);
                Ui.smoothRound(g, ok ? sx + 7 : sx + 1, vy + 4, 6, 6, 3, 0xFFFFFFFF);
                int bit = 1 << i;
                vis(bodyTop() + 1, y0() + H() - 4, new Hit(vx, vy, cw, 14, () -> {
                    int next = banned ^ bit;
                    setBanned(c, d, next, next == d.base(Mobs.VARIANTS));
                    pushCats();
                }));
            }
            y += ((n + cols - 1) / cols) * 16 + 3;
        }
        return y;
    }

    /** Écrit les interdits d'un mob : tout le mob, ou seulement certaines variantes (un bit par variante). */
    private static void setBanned(Cat c, Mobs.Def d, int mask, boolean all) {
        String key = Zones.mobKey(d);
        c.blocked.removeIf(k -> k.equals(key) || k.startsWith(key + "#"));
        if (all) {
            c.blocked.add(key);
            return;
        }
        for (int i = 0; i < d.variants().size(); i++) {
            if ((mask >> i & 1) != 0) c.blocked.add(Zones.variantKey(d, d.variants().get(i)));
        }
    }

    /** Case « nom … Oui / Non » ; renvoie le y suivant. */
    private int yesNo(GuiGraphics g, int mx, int my, int x, int y, int w, String label, boolean yes, Runnable flip) {
        return ruleRow(g, mx, my, x, y, w, label, yes ? "Oui" : "Non", yes ? 0xFF30A55E : 0xFFD0464B, flip);
    }

    /** Case « nom … état » cliquable ; renvoie le y suivant. */
    private int ruleRow(GuiGraphics g, int mx, int my, int x, int y, int w, String label, String text, int color, Runnable flip) {
        boolean h = SystemsScreen.in(mx, my, x, y, w, 16);
        Ui.smoothRound(g, x, y, w, 16, 5, h ? 0x26FFFFFF : 0x14FFFFFF);
        Component state = Ui.modernBold(text);
        int pw = Math.max(30, font.width(state) + 12), px = x + w - pw - 3;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, label, w - pw - 14)), x + 6, ty(y, 16), Ui.TEXT, false);
        pill(g, state, px, y + 2, pw, 12, color, 0xFFFFFFFF);
        if (y + 16 > bodyTop() + 1 && y < y0() + H() - 4) hits.add(new Hit(x, y, w, 16, flip));
        return y + 18;
    }

    /** Ajoute une zone cliquable seulement si elle est visible (pas cachée par le défilement). */
    private void vis(int top, int bottom, Hit hit) {
        if (hit.y() + hit.h() > top && hit.y() < bottom) hits.add(hit);
    }

    /** Le monstre, dans l'animation et la couleur choisies. */
    private void drawFigure(GuiGraphics g, Mobs.Def d, int x, int y) {
        if (minecraft == null || minecraft.level == null || pvH <= 0) return;
        if (figure == null || !figureOf.equals(d.id())) {
            figure = d.type().get().create(minecraft.level);
            figureOf = d.id();
        }
        if (figure == null) return;
        if (figure instanceof Bandit) {
            List<ItemStack> weapons = Bandits.weapons();
            Bandit.previewWeapon = weapons.isEmpty() ? ItemStack.EMPTY : weapons.get(Math.floorMod(weaponSel, weapons.size()));
        }
        if (figure instanceof Mobs.Custom custom) custom.preview(anim, (Util.getMillis() - animAt) / 50F, look);
        float angle = 180F + yaw;
        figure.yBodyRot = angle;
        figure.yBodyRotO = angle;
        figure.setYRot(angle);
        figure.setXRot(0F);
        figure.yHeadRot = angle;
        figure.yHeadRotO = angle;
        g.enableScissor(pvX, pvY, pvX + pvW, pvY + pvH);
        // Vu un peu de dessus.
        Quaternionf tilt = new Quaternionf().rotateX(-0.22F);
        Quaternionf pose = new Quaternionf().rotateZ((float) Math.PI).mul(tilt);
        // Les petits animaux (rat) sont agrandis pour remplir l'aperçu.
        float zoom = figure instanceof Mobs.Custom c ? c.previewZoom() : 1F;
        float scale = zoom * Math.min(300F, 36F * 1.5F / Math.max(0.1F, Math.max(figure.getBbHeight(), figure.getBbWidth())));
        Vector3f translate = new Vector3f(0F, figure.getBbHeight() / 2F + 0.1F * 36F / scale, 0F);
        InventoryScreen.renderEntityInInventory(g, x + PREVIEW_W / 2F, y + PREVIEW_H / 2F, scale, translate, pose, tilt, figure);
        g.disableScissor();
    }

    private static String show(Mobs.Stat s, int value) {
        // Réglage « oui / non ».
        if (s.min() == 0 && s.max() == 1 && s.unit().isEmpty()) return value != 0 ? "Oui" : "Non";
        String n = s.div() == 10 ? value / 10 + "," + value % 10 : String.valueOf(value);
        return s.unit().isEmpty() ? n : n + " " + s.unit();
    }

    private void label(GuiGraphics g, String text, int x, int y) {
        g.drawString(font, Ui.modern(text), x, y, 0xFFB4B8BE, false);
    }

    /** Étiquette + « − valeur + ». Maj = par 10. */
    private void stepper(GuiGraphics g, String label, String value, int x, int y, int w, int mx, int my, Step step) {
        label(g, SystemsScreen.fit(font, label, w), x, y);
        int h = 16;
        y += 10;
        Ui.smoothRound(g, x, y, w, h, 5, 0x16FFFFFF);
        boolean lh = SystemsScreen.in(mx, my, x, y, 16, h), rh = SystemsScreen.in(mx, my, x + w - 16, y, 16, h);
        Ui.smoothRound(g, x + 2, y + 2, 12, 12, 6, lh ? 0x40FFFFFF : 0x20FFFFFF);
        Ui.smoothRound(g, x + w - 14, y + 2, 12, 12, 6, rh ? 0x40FFFFFF : 0x20FFFFFF);
        g.fill(x + 5, y + 7, x + 11, y + 9, 0xFFE6E8EB);
        g.fill(x + w - 11, y + 7, x + w - 5, y + 9, 0xFFE6E8EB);
        g.fill(x + w - 9, y + 5, x + w - 7, y + 11, 0xFFE6E8EB);
        Component v = Ui.modern(SystemsScreen.fit(font, value, w - 34));
        g.drawString(font, v, x + (w - font.width(v)) / 2, ty(y, h), Ui.TEXT, false);
        hits.add(new Hit(x, y, 16, h, () -> step.apply(hasShiftDown() ? -10 : -1)));
        hits.add(new Hit(x + w - 16, y, 16, h, () -> step.apply(hasShiftDown() ? 10 : 1)));
    }

    /** Y du texte pour qu'il soit centré dans une boîte de hauteur {@code h} (police Inter). */
    private static int ty(int y, int h) {
        return y + (h - 8) / 2 - 1;
    }

    /** Bouton plein et arrondi, texte centré. */
    private void pill(GuiGraphics g, Component text, int x, int y, int w, int h, int bg, int color) {
        Ui.smoothRound(g, x, y, w, h, Math.min(6, h / 2), bg);
        g.drawString(font, text, x + (w - font.width(text)) / 2, ty(y, h), color, false);
    }

    // ---- toast ----

    private void toast(String text) {
        toastText = text;
        toastAt = Util.getMillis();
    }

    private void renderToast(GuiGraphics g) {
        long age = Util.getMillis() - toastAt;
        if (age >= TOAST_MS) return;
        float a = age < 150 ? age / 150F : age > TOAST_MS - 300 ? (TOAST_MS - age) / 300F : 1F;
        if (a < 0.05F) return;
        Component c = Ui.modernBold(toastText);
        int w = font.width(c) + 20, x = (width - w) / 2;
        int y = y0() + H() + 4;
        if (y + 16 > height) y = y0() + H() - 22;
        Ui.smoothRound(g, x, y, w, 16, 6, Ui.alpha(0x14301E, 0.95F * a));
        g.drawString(font, c, x + 10, y + 4, Ui.alpha(0x9FE3BF, Math.max(0.1F, a)), false);
    }

    // ---- souris ----

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) return super.mouseClicked(mx, my, button);
        if (picking) {
            for (int i = hits.size() - 1; i >= 0; i--) {
                Hit h = hits.get(i);
                if (SystemsScreen.in(mx, my, h.x(), h.y(), h.w(), h.h())) {
                    h.action().run();
                    click();
                    return true;
                }
            }
            return true;
        }
        filtre.focused = false;
        if (nameField.focused) {
            nameField.focused = false;
            if (namePending) pushCats();
        }
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (SystemsScreen.in(mx, my, h.x(), h.y(), h.w(), h.h())) {
                h.action().run();
                click();
                return true;
            }
        }
        if (pvH > 0 && SystemsScreen.in(mx, my, pvX, pvY, pvW, pvH)) {
            turning = true;
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (turning) {
            yaw = (float) ((yaw + dx * 1.5) % 360.0);
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (turning) {
            turning = false;
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (picking) {
            pickScroll = Math.max(0, Math.min(pickMax, pickScroll - (int) Math.round(scrollY * 18)));
            return true;
        }
        if (menuTri) return true;
        if (mx < x0() + LEFT) {
            // Le bas de la liste est borné au dessin.
            listScroll = Math.max(0, listScroll - (int) Math.round(scrollY * 18));
        } else {
            int view = H() - HEAD - 5;
            scroll = Math.max(0, Math.min(Math.max(0, contentH - view), scroll - (int) Math.round(scrollY * 18)));
        }
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (picking) {
            if (key == 256) {
                picking = false;
                return true;
            }
            search.focused = true;
            search.keyPressed(key);
            return true;
        }
        if (menuTri && key == 256) {
            menuTri = false;
            return true;
        }
        if (filtre.keyPressed(key)) return true;
        if (nameField.focused) {
            boolean was = nameField.focused;
            nameField.keyPressed(key);
            if (was && !nameField.focused && namePending) pushCats();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (picking) {
            if (search.charTyped(c)) pickScroll = 0;
            return true;
        }
        return filtre.charTyped(c) || nameField.charTyped(c) || super.charTyped(c, modifiers);
    }

    private void click() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }
}
