package fr.pandoramc.laptop.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.lwjgl.glfw.GLFW;

import org.joml.Matrix4f;
import org.joml.Vector4f;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.laptop.LaptopBlockEntity;
import fr.pandoramc.laptop.LaptopData;
import fr.pandoramc.laptop.LaptopData.Item;
import fr.pandoramc.laptop.LaptopNetwork;
import fr.pandoramc.laptop.LaptopNetwork.ActionPayload;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * L'écran du PC portable, ouvert au clic droit sur un PC allumé (maquette Claude Design « Écrans du PC portable ») :
 * démarrage animé, premier démarrage (image de profil, nom, mot de passe), connexion, puis le bureau
 * (icônes déplaçables, dossiers, notes, corbeille, paramètres, boutique d'applis, calculatrice).
 * <p>Tout est dessiné dans un écran virtuel de {@link #SW}×{@link #SH} pixels, agrandi ou réduit selon la fenêtre.
 * Le contenu vient du bloc-entité (synchronisé par le serveur) ; chaque action est appliquée tout de suite ici
 * puis envoyée au serveur, qui renvoie le bureau à jour à tout le monde.
 */
public class LaptopScreen extends Screen {
    static final int SW = 436, SH = 276, BAR = 28, DESK_H = LaptopData.DESK_H;

    static final int INK = 0xFF2B3440, MUTED_INK = 0xFF5B6B7E, PAPER = 0xFFF4F6F9, BAR_BG = 0xFFE3E8EE;
    static final int BLUE = 0xFF3D8BD9, GREEN = 0xFF34C759, RED_SOFT = 0xFFFFB3AD, WHITE = 0xFFFFFFFF;

    private static final ResourceLocation HUGE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "ui_huge");

    static ResourceLocation tex(String name) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/gui/pc/" + name + ".png");
    }

    // --- Petites briques ------------------------------------------------------------------

    /** Champ de saisie dessiné à la main. */
    static final class Field {
        String value = "";
        final int max;
        final boolean secret, multiline;
        String placeholder;
        Runnable onEnter = () -> {};

        Field(int max, boolean secret, boolean multiline, String placeholder) {
            this.max = max;
            this.secret = secret;
            this.multiline = multiline;
            this.placeholder = placeholder;
        }
    }

    enum HitKind { CLICK, ICON, TITLE, FIELD, BLOCK, DESK, RESIZE }

    /** Zone cliquable enregistrée pendant le dessin (la dernière enregistrée est au-dessus). */
    record Hit(int x, int y, int w, int h, HitKind kind, Runnable action, int id, Field field) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private static final class Win {
        String kind;
        int item;
        int x, y, w, h;
        long openedAt;
        int scroll;
        /** Boutique : défilement en pixels (cible) et position affichée, qui la rejoint en douceur. */
        double px, shown;
        long lastFrame;
    }

    // --- État ------------------------------------------------------------------------------

    private final BlockPos pos;
    private int view;
    private final long openedAt = Util.getMillis();
    private long bootAt = -1;
    /** Vitesse de la machine : durée du démarrage et du chargement après la connexion (ms). */
    private final int bootMs, loginMs;
    /** Vieux PC : la barre de démarrage avance par à-coups. */
    private final boolean old;
    /** Terminal : écran de connexion façon vieux terminal récupéré, bureau réduit, relié à un générateur. */
    private final boolean terminal;
    private long offAt = -1;
    /** Terminal : déjà vu allumé (pour fermer l'écran s'il s'éteint ensuite). */
    private boolean seenOn;

    final List<Hit> hits = new ArrayList<>();
    private final List<Hit> lastHits = new ArrayList<>();
    Field focus;
    double mx, my;
    private float scale = 1f;
    private int ox, oy;

    // premier démarrage
    private int step = 1, pic = LaptopData.AVATAR_SKIN;
    private long stepAt = openedAt;
    private final Field nameField = new Field(LaptopData.MAX_NAME, false, false, "Nom, prénom ou pseudo");
    private final Field pass1 = new Field(32, true, false, "Mot de passe");
    private final Field pass2 = new Field(32, true, false, "Confirme le mot de passe");

    // connexion
    private final Field passField = new Field(32, true, false, "Mot de passe");
    /** PC de faction : identifiant du compte ; PC administration (1re connexion) : nom de la faction. */
    private final Field userField = new Field(24, false, false, "Identifiant");
    private final Field factionField = new Field(32, false, false, "Nom de la faction");
    /** PC administration ? (connexion réservée aux officiers, appli Administration). */
    private final boolean adminPc;
    /** Comptes de faction connectés, par PC (pseudo, grade, droits) : reçus du serveur. */
    static final java.util.Map<BlockPos, com.google.gson.JsonObject> ACCOUNTS = new java.util.HashMap<>();
    private FactionAdminApp adminApp;
    private ImmobilierApp immoApp;
    private boolean waiting;
    private long waitingAt;
    private String error = "";
    private long errorAt;
    private long welcomeAt = -1;
    private String pendingName = "";
    private int pendingAvatar = -1;

    // bureau
    private long deskAt = -1;
    private final Map<Integer, Long> appearAt = new HashMap<>();
    private final Set<Integer> known = new HashSet<>();
    private int dragId = -1;
    private double dragDx, dragDy, dragSx, dragSy;
    private boolean dragMoved;
    private int[] menu;
    private Win win;
    /** Appli Embauche ouverte (sinon null). */
    private EmbaucheApp emploi;
    /** Jeu ouvert (Empilo, Plume), sinon null. */
    private PcJeu jeu;
    /** Appli Générateur ouverte (terminaux), sinon null. */
    private GeneratorApp generatorApp;
    private GestionApp gestionApp;
    private DocumentApp documentApp;
    /** Terminal : menu du clic droit sur une note ou un dossier {id, x, y} (sinon null). */
    private int[] itemMenu;
    /** Pinceau de l'image en cours (PC de faction seulement). */
    private PhosphorGraphics phosG;
    private boolean winDrag;
    /** Redimensionnement : 1 bord droit, 2 bord bas, 3 coin (0 = rien). */
    private int winResize;
    /** Liste de la boutique : zone de défilement (x, y, w, h, hauteur d'une rangée, défilement max). */
    private int[] storeArea;
    /** Glisser pour défiler : 1 dans la liste, 2 sur la barre ; -1 = rien. */
    private int scrollDrag = -1;
    private double scrollStartY;
    private double scrollStart;
    private double winDx, winDy;

    // fenêtres
    private final Field search = new Field(24, false, false, "Rechercher");
    private final Map<String, Long> downloads = new HashMap<>();
    private final Map<String, Integer> durations = new HashMap<>();
    private final Field noteTitle = new Field(LaptopData.MAX_NAME, false, false, "Titre");
    private final Field noteText = new Field(LaptopData.MAX_TEXT, false, true, "Écris ici…");
    private String noteTitleSent = "", noteTextSent = "";
    private long noteEditedAt;
    private final Field newPass = new Field(32, true, false, "Nouveau mot de passe");
    private String settingsMsg = "";
    private String calc = "0";
    private double calcAcc;
    private String calcOp = "";
    private boolean calcFresh = true;

    private LaptopScreen(BlockPos pos, boolean boot, int view) {
        super(Component.literal("PC portable"));
        this.pos = pos;
        if (boot) bootAt = openedAt;
        String id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(
                Minecraft.getInstance().level == null ? net.minecraft.world.level.block.Blocks.AIR
                        : Minecraft.getInstance().level.getBlockState(pos).getBlock()).getPath();
        int[] speed = speed(id);
        bootMs = speed[0];
        loginMs = speed[1];
        old = speed[2] == 1;
        terminal = Minecraft.getInstance().level != null
                && fr.pandoramc.laptop.LaptopNetwork.isTerminal(Minecraft.getInstance().level.getBlockState(pos));
        adminPc = Minecraft.getInstance().level != null
                && fr.pandoramc.laptop.LaptopNetwork.isAdminTerminal(Minecraft.getInstance().level.getBlockState(pos));
        setView(view);
        nameField.onEnter = this::nextStep;
        pass1.onEnter = () -> focus = pass2;
        pass2.onEnter = terminal ? this::createFaction : this::finishSetup;
        passField.onEnter = this::login;
        userField.onEnter = () -> focus = passField;
        factionField.onEnter = () -> focus = userField;
        newPass.onEnter = this::savePassword;
    }

    /**
     * Démarrage et chargement de la session selon la machine : portables un peu, PC fixes récents presque pas,
     * vieux PC fixes vraiment (barre de démarrage lente, rond de chargement 10 secondes).
     * @return {démarrage ms, chargement ms, vieux (1/0)}
     */
    private static int[] speed(String id) {
        if (id.startsWith("vieux_pc") || id.startsWith("ordi_8bits") || id.equals("pc_2000")) return new int[] {7000, 10000, 1};
        if (id.startsWith("terminal_")) return new int[] {6200, 4500, 1};
        if (id.startsWith("pc_gamer") || id.startsWith("tout_en_un") || id.startsWith("ecran_incurve")) return new int[] {1100, 350, 0};
        return new int[] {2600, 1500, 0};
    }

    /** Le serveur demande d'ouvrir l'écran. */
    public static void open(BlockPos pos, boolean boot, int view) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof LaptopScreen s && s.pos.equals(pos)) {
            s.setView(view);
            return;
        }
        mc.setScreen(new LaptopScreen(pos, boot, view));
    }

    /** Réponse du serveur (premier démarrage ou connexion) ; {@code msg} : la raison d'un refus. */
    public static void result(BlockPos pos, boolean ok, String msg) {
        if (Minecraft.getInstance().screen instanceof LaptopScreen s && s.pos.equals(pos)) {
            s.serverMsg = msg;
            s.onResult(ok);
        }
    }

    /** Compte de faction connecté sur ce PC (ou aucun). */
    public static void account(BlockPos pos, String json) {
        try {
            ACCOUNTS.put(pos.immutable(), com.google.gson.JsonParser.parseString(json).getAsJsonObject());
        } catch (Exception e) {
            ACCOUNTS.remove(pos);
        }
    }

    private com.google.gson.JsonObject account() {
        return ACCOUNTS.get(pos);
    }

    /** Droit du compte connecté (PC de faction) ; toujours vrai sur les autres PC. */
    boolean can(String perm) {
        if (!terminal) return true;
        com.google.gson.JsonObject a = account();
        if (a == null || !a.has("perms")) return false;
        for (com.google.gson.JsonElement e : a.getAsJsonArray("perms")) if (e.getAsString().equals(perm)) return true;
        return false;
    }

    /** Appli visible pour le compte connecté (PC de faction). */
    private boolean allowed(String kind) {
        return switch (kind) {
            case "generateur" -> can("generateur");
            case "gestion" -> can("gestion");
            case "document" -> can("documents");
            case "administration" -> adminPc && can("admin");
            case "immobilier" -> can("immobilier.appli");
            default -> true;
        };
    }

    private String serverMsg = "";

    private void setView(int v) {
        view = v;
        focus = v == LaptopNetwork.VIEW_SETUP ? null : v == LaptopNetwork.VIEW_LOGIN ? (terminal ? userField : passField)
                : v == LaptopNetwork.VIEW_FACTION ? factionField : null;
        if (v == LaptopNetwork.VIEW_DESKTOP) enterDesktop();
    }

    private void enterDesktop() {
        view = LaptopNetwork.VIEW_DESKTOP;
        deskAt = Util.getMillis();
        welcomeAt = -1;
        focus = null;
        known.clear();
        appearAt.clear();
        LaptopData d = data();
        if (d != null) {
            int k = 0;
            for (Item i : d.items) {
                if (!i.onDesk()) continue;
                known.add(i.id);
                appearAt.put(i.id, deskAt + 150 + 60L * k++);
            }
        }
    }

    private LaptopBlockEntity entity() {
        return minecraft != null && minecraft.level != null && minecraft.level.getBlockEntity(pos) instanceof LaptopBlockEntity pc ? pc : null;
    }

    private LaptopData data() {
        LaptopBlockEntity pc = entity();
        return pc == null ? null : pc.data();
    }

    private void send(int action, int id, int a, int b, int c, String s1, String s2) {
        PacketDistributor.sendToServer(new ActionPayload(pos, action, id, a, b, c, s1, s2));
    }

    void click() {
        if (minecraft != null) minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.6F));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        LaptopBlockEntity pc = entity();
        if (pc == null || minecraft.player == null || minecraft.player.distanceToSqr(pos.getCenter()) > 8 * 8) {
            onClose();
            return;
        }
        // Terminal éteint par une coupure de courant (générateur arrêté) : l'écran se ferme.
        // (Seulement après l'avoir vu allumé : à l'ouverture, le bloc peut arriver un peu après l'écran.)
        if (terminal && pc.getBlockState().getBlock() instanceof fr.pandoramc.laptop.LaptopBlock) {
            boolean on = pc.getBlockState().getValue(fr.pandoramc.laptop.LaptopBlock.ETAT) != fr.pandoramc.laptop.LaptopBlock.FERME;
            if (on) seenOn = true;
            else if (seenOn && offAt < 0) {
                onClose();
                return;
            }
        }
        long now = Util.getMillis();
        if (offAt >= 0 && now - offAt > 500) {
            super.onClose();
            return;
        }
        if (waiting && now - waitingAt > 3000) waiting = false;
        if (welcomeAt >= 0 && now - welcomeAt > Math.max(loginMs, 300)) enterDesktop();
        // La note s'enregistre une seconde après la dernière touche.
        if (noteEditedAt > 0 && now - noteEditedAt > 1000) flushNote();
        // Téléchargements de la boutique.
        for (Map.Entry<String, Long> e : new ArrayList<>(downloads.entrySet())) {
            long t = now - e.getValue();
            if (t > durations.getOrDefault(e.getKey(), 2500) + 700) {
                downloads.remove(e.getKey());
                send(LaptopNetwork.INSTALL, 0, 0, 0, 0, e.getKey(), "");
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1.6F));
            }
        }
    }

    @Override
    public void onClose() {
        flushNote();
        if (documentApp != null) documentApp.closed();
        super.onClose();
    }

    // --- Saisie --------------------------------------------------------------------------

    private void toVirtual(double mouseX, double mouseY) {
        mx = (mouseX - ox) / scale;
        my = (mouseY - oy) / scale;
    }

    private Hit hitAt(double x, double y) {
        for (int k = lastHits.size() - 1; k >= 0; k--) {
            Hit h = lastHits.get(k);
            if (h.contains(x, y)) return h;
        }
        return null;
    }

    private boolean busy() {
        return offAt >= 0 || (bootAt >= 0 && Util.getMillis() - bootAt < bootMs * 0.88F);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        toVirtual(mouseX, mouseY);
        if (busy()) return true;
        Hit h = hitAt(mx, my);
        if (button == 1) {
            itemMenu = null;
            if (view == LaptopNetwork.VIEW_DESKTOP && (h == null || h.kind == HitKind.DESK) && my < DESK_H) {
                menu = new int[] {(int) mx, (int) my};
                click();
            } else if (terminal && view == LaptopNetwork.VIEW_DESKTOP && h != null && h.kind == HitKind.ICON && data() != null) {
                // Terminal (pas de corbeille) : clic droit sur une note ou un dossier › Supprimer.
                Item it = data().get(h.id);
                if (it != null && it.userMade()) {
                    itemMenu = new int[] {it.id, (int) mx, (int) my};
                    menu = null;
                    click();
                }
            }
            return true;
        }
        if (button != 0) return true;
        if (menu != null && (h == null || h.kind != HitKind.CLICK || h.id != 7)) menu = null;
        if (itemMenu != null && (h == null || h.kind != HitKind.CLICK || h.id != 8)) itemMenu = null;
        // Embauche : dans une liste, on peut cliquer ou tenir et glisser pour faire défiler.
        if (emploi != null && win != null && win.kind.equals("emploi") && emploi.press(mx, my, h)) {
            focus = null;
            return true;
        }
        if (jeu != null && win != null && jeu.press(mx, my, h)) {
            focus = null;
            return true;
        }
        if (h == null) {
            focus = null;
            return true;
        }
        switch (h.kind) {
            case CLICK -> {
                click();
                h.action.run();
            }
            case FIELD -> focus = h.field;
            case ICON -> {
                focus = null;
                LaptopData d = data();
                Item it = d == null ? null : d.get(h.id);
                if (it != null) {
                    dragId = it.id;
                    dragDx = mx - it.x;
                    dragDy = my - it.y;
                    dragSx = mx;
                    dragSy = my;
                    dragMoved = false;
                }
            }
            case TITLE -> {
                if (win != null) {
                    winDrag = true;
                    winDx = mx - win.x;
                    winDy = my - win.y;
                }
            }
            case RESIZE -> {
                if (win != null) {
                    winResize = h.id;
                    winDx = mx - (win.x + win.w);
                    winDy = my - (win.y + win.h);
                }
            }
            case BLOCK -> {
                // clic dans une fenêtre, à côté des boutons : on garde la fenêtre.
                // Dans la boutique, on peut tenir et glisser pour faire défiler.
                int[] a = storeArea;
                if (win != null && win.kind.equals("boutique") && a != null && a[5] > 0
                        && mx >= a[0] && mx < a[0] + a[2] + 8 && my >= a[1] && my < a[1] + a[3]) {
                    scrollDrag = mx >= a[0] + a[2] ? 2 : 1;
                    scrollStartY = my;
                    scrollStart = win.px;
                }
            }
            case DESK -> focus = null;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        toVirtual(mouseX, mouseY);
        LaptopData d = data();
        if (dragId >= 0 && d != null) {
            Item it = d.get(dragId);
            if (it != null) {
                if (!dragMoved && Math.abs(mx - dragSx) + Math.abs(my - dragSy) > 3) dragMoved = true;
                if (dragMoved) {
                    it.x = Mth.clamp((int) (mx - dragDx), 0, LaptopData.DESK_W - LaptopData.CELL_W);
                    it.y = Mth.clamp((int) (my - dragDy), 0, DESK_H - LaptopData.CELL_H);
                }
            }
            return true;
        }
        if (emploi != null && emploi.drag(mx, my)) return true;
        if (adminApp != null && win != null && win.kind.equals("administration") && adminApp.drag(mx, my)) return true;
        if (winDrag && win != null) {
            win.x = Mth.clamp((int) (mx - winDx), 0, SW - win.w);
            win.y = Mth.clamp((int) (my - winDy), 0, DESK_H - win.h);
            return true;
        }
        if (scrollDrag > 0 && win != null && storeArea != null) {
            int[] a = storeArea;
            double dy = my - scrollStartY;
            // Dans la liste on tire le contenu (vers le haut = descendre) ; sur la barre on tire le curseur.
            double delta = scrollDrag == 1 ? -dy : dy * a[4] / Math.max(1, a[3]);
            win.px = Mth.clamp(scrollStart + delta, 0, a[5]);
            // En tirant le contenu, il suit le doigt sans retard.
            if (scrollDrag == 1) win.shown = win.px;
            return true;
        }
        if (winResize > 0 && win != null) {
            int[] min = minSize(win.kind);
            if ((winResize & 1) != 0) win.w = Mth.clamp((int) (mx - winDx) - win.x, min[0], SW - win.x);
            if ((winResize & 2) != 0) win.h = Mth.clamp((int) (my - winDy) - win.y, min[1], DESK_H - win.y);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        toVirtual(mouseX, mouseY);
        winDrag = false;
        winResize = 0;
        scrollDrag = -1;
        if (adminApp != null) adminApp.release();
        if (emploi != null && emploi.release()) return true;
        if (dragId >= 0) {
            int id = dragId;
            dragId = -1;
            LaptopData d = data();
            Item it = d == null ? null : d.get(id);
            if (it != null) {
                if (dragMoved) drop(d, it);
                else {
                    click();
                    openItem(it);
                }
            }
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        toVirtual(mouseX, mouseY);
        if (win != null && win.kind.equals("emploi") && emploi != null) emploi.scrolled(mx, my, scrollY);
        else if (win != null && win.kind.equals("gestion") && gestionApp != null) gestionApp.scrolled(scrollY);
        else if (win != null && win.kind.equals("administration") && adminApp != null) adminApp.scrolled(scrollY);
        else if (win != null && win.kind.equals("immobilier") && immoApp != null) immoApp.scrolled(scrollY);
        else if (win != null && win.kind.equals("document") && documentApp != null) documentApp.scrolled(scrollY);
        else if (win != null && win.kind.equals("generateur") && generatorApp != null) generatorApp.scrolled(scrollY);
        else if (win != null && win.kind.equals("boutique")) {
            int max = storeArea != null ? storeArea[5] : 0;
            win.px = Mth.clamp(win.px - scrollY * 34, 0, max);
        } else if (win != null) win.scroll = Math.max(0, win.scroll - (int) Math.signum(scrollY));
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && (menu != null || itemMenu != null)) {
            menu = null;
            itemMenu = null;
            return true;
        }
        // Échap ferme d'abord la fenêtre ouverte ; sans fenêtre, il ferme l'écran (le PC reste allumé).
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && win != null && view == LaptopNetwork.VIEW_DESKTOP) {
            closeWin();
            return true;
        }
        // Jeux : flèches, Espace, P… vont au jeu ouvert.
        if (jeu != null && win != null && (win.kind.equals("empilo") || win.kind.equals("plume")) && jeu.key(keyCode)) return true;
        if (focus != null) {
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
                if (!focus.value.isEmpty()) focus.value = focus.value.substring(0, focus.value.length() - 1);
                edited();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_TAB) {
                // Tab : champ suivant (Maj+Tab : précédent), dans l'ordre de l'écran.
                List<Field> fields = new ArrayList<>();
                for (Hit hh : lastHits) if (hh.kind == HitKind.FIELD && !fields.contains(hh.field)) fields.add(hh.field);
                int i = fields.indexOf(focus);
                if (i >= 0 && fields.size() > 1) focus = fields.get(Math.floorMod(i + (Screen.hasShiftDown() ? -1 : 1), fields.size()));
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                if (focus.multiline) type("\n");
                else focus.onEnter.run();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_V && Screen.hasControlDown() && minecraft != null) {
                type(minecraft.keyboardHandler.getClipboard().replace("\r", ""));
                return true;
            }
            if (keyCode != GLFW.GLFW_KEY_ESCAPE) return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (focus != null && c >= ' ' && c != 127) {
            type(String.valueOf(c));
            return true;
        }
        return super.charTyped(c, modifiers);
    }

    private void type(String s) {
        if (focus == null) return;
        if (!focus.multiline) s = s.replace("\n", "");
        int room = focus.max - focus.value.length();
        if (room <= 0) return;
        focus.value += s.length() > room ? s.substring(0, room) : s;
        edited();
    }

    private void edited() {
        if (focus == noteText || focus == noteTitle) noteEditedAt = Util.getMillis();
        if (focus == passField || focus == pass1 || focus == pass2) error = "";
        if (focus == search && win != null) {
            win.scroll = 0;
            win.px = 0;
            win.shown = 0;
        }
    }

    // --- Actions ---------------------------------------------------------------------------

    private void nextStep() {
        if (step == 2 && nameField.value.strip().isEmpty()) return;
        step++;
        stepAt = Util.getMillis();
        error = "";
        focus = step == 2 ? nameField : step == 3 ? pass1 : null;
    }

    private void backStep() {
        step = Math.max(1, step - 1);
        stepAt = Util.getMillis();
        error = "";
        focus = step == 2 ? nameField : null;
    }

    private void finishSetup() {
        if (pass1.value.length() < 4) {
            fail("Au moins 4 caractères");
            return;
        }
        if (!pass1.value.equals(pass2.value)) {
            fail("Les deux mots de passe sont différents");
            return;
        }
        sendSetup(pass1.value);
    }

    private void sendSetup(String password) {
        if (waiting) return;
        waiting = true;
        waitingAt = Util.getMillis();
        pendingName = nameField.value.strip();
        pendingAvatar = pic;
        send(LaptopNetwork.SETUP, pic, 0, 0, 0, pendingName, password);
    }

    private void login() {
        if (waiting) return;
        waiting = true;
        waitingAt = Util.getMillis();
        if (terminal) {
            pendingName = userField.value.strip();
            send(LaptopNetwork.LOGIN, 0, 0, 0, 0, userField.value, passField.value);
        } else send(LaptopNetwork.LOGIN, 0, 0, 0, 0, passField.value, "");
    }

    /** PC administration, 1re connexion : crée la faction et le compte du dirigeant. */
    private void createFaction() {
        if (waiting) return;
        if (factionField.value.isBlank()) {
            fail("Donne un nom à la faction");
            focus = factionField;
            return;
        }
        if (userField.value.isBlank()) {
            fail("Choisis un identifiant");
            focus = userField;
            return;
        }
        if (!pass1.value.equals(pass2.value)) {
            fail("Les deux codes sont différents");
            focus = pass2;
            return;
        }
        waiting = true;
        waitingAt = Util.getMillis();
        pendingName = userField.value.strip();
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        o.addProperty("faction", factionField.value);
        o.addProperty("pseudo", userField.value);
        o.addProperty("code", pass1.value);
        send(LaptopNetwork.FACTION_SETUP, 0, 0, 0, 0, o.toString(), "");
    }

    private void fail(String text) {
        error = text;
        errorAt = Util.getMillis();
        if (minecraft != null) minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BASS, 0.7F));
    }

    private void onResult(boolean ok) {
        waiting = false;
        if (ok) {
            welcomeAt = Util.getMillis();
            focus = null;
            if (view == LaptopNetwork.VIEW_SETUP) step = 4;
            if (minecraft != null) minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1.4F));
        } else {
            passField.value = "";
            if (!serverMsg.isEmpty()) fail(serverMsg);
            else fail(view == LaptopNetwork.VIEW_SETUP ? "Ce PC est déjà configuré" : "Mot de passe incorrect");
        }
    }

    private void powerOff() {
        flushNote();
        send(LaptopNetwork.POWER_OFF, 0, 0, 0, 0, "", "");
        offAt = Util.getMillis();
        menu = null;
    }

    private void openItem(Item it) {
        if (!allowed(it.kind)) return;
        menu = null;
        flushNote();
        Win w = new Win();
        w.kind = switch (it.kind) {
            case "explorer", "corbeille", "parametres", "boutique", "dossier", "note", "calculatrice", "emploi", "empilo", "plume", "generateur", "gestion", "document", "administration", "immobilier" -> it.kind;
            default -> "app";
        };
        w.item = it.id;
        w.w = switch (w.kind) {
            case "boutique" -> 360;
            case "emploi" -> 432;
            case "generateur" -> 340;
            case "gestion", "document", "administration", "immobilier" -> 420;
            case "empilo" -> 280;
            case "plume" -> 260;
            case "calculatrice" -> 150;
            case "app" -> 220;
            default -> 260;
        };
        w.h = switch (w.kind) {
            case "boutique" -> 236;
            case "emploi" -> 244;
            case "generateur" -> 236;
            case "gestion", "document", "administration", "immobilier" -> 236;
            case "empilo", "plume" -> 235;
            case "calculatrice" -> 206;
            case "app" -> 150;
            default -> 184;
        };
        w.x = (SW - w.w) / 2;
        w.y = Math.max(0, (DESK_H - w.h) / 2);
        emploi = w.kind.equals("emploi") ? new EmbaucheApp(this) : null;
        jeu = PcJeu.create(this, w.kind);
        if (documentApp != null) documentApp.closed();
        generatorApp = w.kind.equals("generateur") ? new GeneratorApp(this, pos) : null;
        gestionApp = w.kind.equals("gestion") ? new GestionApp(this, pos) : null;
        adminApp = w.kind.equals("administration") ? new FactionAdminApp(this, pos) : null;
        immoApp = w.kind.equals("immobilier") ? new ImmobilierApp(this, pos) : null;
        documentApp = w.kind.equals("document") ? new DocumentApp(this, pos, false) : null;
        w.openedAt = Util.getMillis();
        win = w;
        focus = null;
        if (w.kind.equals("note")) {
            noteTitle.value = noteTitleSent = it.name;
            noteText.value = noteTextSent = it.text;
            focus = noteText;
        }
        if (w.kind.equals("parametres")) {
            newPass.value = "";
            settingsMsg = "";
        }
    }

    private void openKind(String kind) {
        LaptopData d = data();
        Item it = d == null ? null : d.find(kind);
        if (it != null) openItem(it);
    }

    private void closeWin() {
        flushNote();
        win = null;
        emploi = null;
        jeu = null;
        generatorApp = null;
        gestionApp = null;
        adminApp = null;
        immoApp = null;
        if (documentApp != null) documentApp.closed();
        documentApp = null;
        focus = null;
    }

    private void flushNote() {
        noteEditedAt = 0;
        if (win == null || !win.kind.equals("note")) return;
        LaptopData d = data();
        Item it = d == null ? null : d.get(win.item);
        if (it == null) return;
        String title = noteTitle.value.strip();
        if (!title.isEmpty() && !title.equals(noteTitleSent)) {
            it.name = title;
            noteTitleSent = title;
            send(LaptopNetwork.RENAME, it.id, 0, 0, 0, title, "");
        }
        if (!noteText.value.equals(noteTextSent)) {
            it.text = noteText.value;
            noteTextSent = noteText.value;
            send(LaptopNetwork.WRITE, it.id, 0, 0, 0, noteText.value, "");
        }
    }

    private void create(String kind) {
        LaptopData d = data();
        if (d == null || menu == null) return;
        int count = 0;
        for (Item i : d.items) if (i.kind.equals(kind)) count++;
        String name = kind.equals("dossier") ? "Nouveau dossier" + (count > 0 ? " " + (count + 1) : "") : "Note" + (count > 0 ? " " + (count + 1) : "");
        int x = LaptopData.clampX(menu[0] - LaptopData.CELL_W / 2), y = LaptopData.clampY(menu[1] - 14);
        int id = d.nextId++;
        Item it = new Item(id, kind, name, x, y);
        d.items.add(it);
        send(LaptopNetwork.CREATE, id, x, y, 0, kind, name);
        menu = null;
    }

    /** Où lâcher l'icône déplacée : un dossier ou la corbeille du bureau, ou le dossier ouvert dans la fenêtre. */
    private Item dropTarget(LaptopData d, Item it) {
        if (win != null && win.kind.equals("dossier") && win.item != it.id && mx >= win.x && mx < win.x + win.w
                && my >= win.y && my < win.y + win.h) {
            Item folder = d.get(win.item);
            if (folder != null && !isInside(d, folder, it.id)) return folder;
        }
        // Zone large : il suffit que le pointeur ou le centre de l'icône soit près du dossier.
        double icx = it.x + LaptopData.CELL_W / 2.0, icy = it.y + LaptopData.CELL_H / 2.0;
        Item best = null;
        double bestDist = Double.MAX_VALUE;
        for (Item t : d.items) {
            if (t == it || !t.onDesk() || !(t.kind.equals("dossier") || t.kind.equals("corbeille"))) continue;
            if (t.kind.equals("dossier") && isInside(d, t, it.id)) continue;
            if (t.kind.equals("corbeille") && !(it.userMade() || LaptopData.isStoreApp(it.kind))) continue;
            double tcx = t.x + LaptopData.CELL_W / 2.0, tcy = t.y + LaptopData.CELL_H / 2.0;
            double dp = Math.max(Math.abs(mx - tcx) - LaptopData.CELL_W / 2.0, Math.abs(my - tcy) - LaptopData.CELL_H / 2.0);
            double di = Math.max(Math.abs(icx - tcx) - LaptopData.CELL_W / 2.0, Math.abs(icy - tcy) - LaptopData.CELL_H / 2.0);
            double dist = Math.min(dp, di);
            if (dist <= 10 && dist < bestDist) {
                best = t;
                bestDist = dist;
            }
        }
        return best;
    }

    private void drop(LaptopData d, Item it) {
        Item t = dropTarget(d, it);
        if (t != null && t.kind.equals("dossier")) {
            it.parent = t.id;
            it.x = (int) (dragSx - dragDx);
            it.y = (int) (dragSy - dragDy);
            send(LaptopNetwork.MOVE, it.id, it.x, it.y, t.id, "", "");
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.ITEM_PICKUP, 1.4F));
            return;
        }
        if (t != null && t.kind.equals("corbeille")) {
            it.trashed = true;
            it.x = (int) (dragSx - dragDx);
            it.y = (int) (dragSy - dragDy);
            send(LaptopNetwork.MOVE, it.id, it.x, it.y, -1, "", "");
            send(LaptopNetwork.TRASH, it.id, 0, 0, 0, "", "");
            if (win != null && win.item == it.id) win = null;
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.ITEM_PICKUP, 0.8F));
            return;
        }
        send(LaptopNetwork.MOVE, it.id, it.x, it.y, -1, "", "");
    }

    /** Le dossier {@code folder} est-il l'élément {@code id} ou rangé dedans ? */
    private static boolean isInside(LaptopData d, Item folder, int id) {
        for (int guard = 0; folder != null && guard < 100; guard++) {
            if (folder.id == id) return true;
            folder = d.get(folder.parent);
        }
        return false;
    }

    private void toDesk(Item it) {
        LaptopData d = data();
        if (d == null) return;
        int[] at = d.freeSpot();
        it.parent = -1;
        it.x = at[0];
        it.y = at[1];
        send(LaptopNetwork.MOVE, it.id, at[0], at[1], -1, "", "");
    }

    private void restore(Item it) {
        LaptopData d = data();
        it.trashed = false;
        Item parent = d == null ? null : d.get(it.parent);
        if (parent == null || parent.trashed) it.parent = -1;
        send(LaptopNetwork.RESTORE, it.id, 0, 0, 0, "", "");
    }

    private void savePassword() {
        LaptopData d = data();
        if (d == null) return;
        String v = newPass.value;
        if (terminal) {
            if (v.length() < 3) {
                settingsMsg = "Au moins 3 caractères";
                return;
            }
            send(LaptopNetwork.PASSWORD, 0, 0, 0, 0, v, "");
            newPass.value = "";
            settingsMsg = "Code enregistré";
            return;
        }
        if (!v.isEmpty() && v.length() < 4) {
            settingsMsg = "Au moins 4 caractères";
            return;
        }
        send(LaptopNetwork.PASSWORD, 0, 0, 0, 0, v, "");
        d.hasPassword = !v.isEmpty();
        newPass.value = "";
        settingsMsg = v.isEmpty() ? "Mot de passe retiré" : "Mot de passe enregistré";
    }

    private void install(String kind) {
        if (downloads.containsKey(kind)) return;
        downloads.put(kind, Util.getMillis());
        durations.put(kind, 2200 + (int) (Math.random() * 900));
    }

    private void calcPress(String k) {
        double cur;
        try {
            cur = Double.parseDouble(calc.replace(',', '.'));
        } catch (NumberFormatException e) {
            cur = 0;
        }
        switch (k) {
            case "C" -> {
                calc = "0";
                calcOp = "";
                calcFresh = true;
            }
            case "," -> {
                calc = calcFresh ? "0," : calc.contains(",") ? calc : calc + ",";
                calcFresh = false;
            }
            case "+", "−", "×", "÷", "=" -> {
                double acc = cur;
                if (!calcOp.isEmpty() && !calcFresh) acc = apply(calcOp, calcAcc, cur);
                else if (!calcOp.isEmpty()) acc = calcAcc;
                calc = format(acc);
                calcAcc = acc;
                calcOp = k.equals("=") ? "" : k;
                calcFresh = true;
            }
            default -> {
                calc = calcFresh || calc.equals("0") ? k : calc.length() < 12 ? calc + k : calc;
                calcFresh = false;
            }
        }
    }

    private static double apply(String op, double a, double b) {
        return switch (op) {
            case "+" -> a + b;
            case "−" -> a - b;
            case "×" -> a * b;
            default -> b == 0 ? Double.NaN : a / b;
        };
    }

    private static String format(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "Erreur";
        double r = Math.round(v * 1e8) / 1e8;
        String s = r == Math.rint(r) && Math.abs(r) < 1e15 ? String.valueOf((long) r) : String.valueOf(r);
        return s.replace('.', ',');
    }

    // --- Dessin : outils -------------------------------------------------------------------

    static Component c(String s, int style) {
        return switch (style) {
            case 1 -> Ui.modernBold(s);
            case 2 -> Ui.modernBig(s);
            case 3 -> Ui.modernTitle(s);
            case 4 -> Component.literal(s).withStyle(Style.EMPTY.withFont(HUGE));
            default -> Ui.modern(s);
        };
    }

    private static final ResourceLocation TERM = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "term"),
            TERM_BIG = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "term_big"),
            TERM_TITLE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "term_title");

    /** Texte dans la police de l'écran : moderne sur les PC, police de vieux terminal sur les PC de faction. */
    Component comp(String s, int style) {
        if (!terminal) return c(s, style);
        Style st = switch (style) {
            case 2 -> Style.EMPTY.withFont(TERM_BIG);
            case 3, 4 -> Style.EMPTY.withFont(TERM_TITLE);
            default -> Style.EMPTY.withFont(TERM);
        };
        return Component.literal(s).withStyle(st);
    }

    void text(GuiGraphics g, String s, int x, int y, int color, int style, boolean shadow) {
        g.drawString(font, comp(s, style), x, y, color, shadow);
    }

    void textC(GuiGraphics g, String s, int cx, int y, int color, int style, boolean shadow) {
        Component t = comp(s, style);
        g.drawString(font, t, cx - font.width(t) / 2, y, color, shadow);
    }

    int width(String s, int style) {
        return font.width(comp(s, style));
    }

    String fit(String s, int w, int style) {
        if (width(s, style) <= w) return s;
        while (s.length() > 1 && width(s + "…", style) > w) s = s.substring(0, s.length() - 1);
        return s + "…";
    }

    List<FormattedCharSequence> wrap(String s, int w, int style) {
        return font.split(comp(s, style), w);
    }

    static void image(GuiGraphics g, ResourceLocation t, int x, int y, int w, int h, int tw, int th, float alpha) {
        Minecraft.getInstance().getTextureManager().getTexture(t).setFilter(true, false);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1F, 1F, 1F, alpha);
        g.blit(t, x, y, w, h, 0, 0, tw, th, tw, th);
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
        RenderSystem.disableBlend();
    }

    static void icon(GuiGraphics g, String name, int x, int y, int size) {
        image(g, tex(name), x, y, size, size, 64, 64, 1F);
    }

    /** Icône blanche teintée d'une couleur (ARGB). */
    static void tinted(GuiGraphics g, String name, int x, int y, int size, int argb) {
        ResourceLocation t = tex(name);
        Minecraft.getInstance().getTextureManager().getTexture(t).setFilter(true, false);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(((argb >> 16) & 255) / 255F, ((argb >> 8) & 255) / 255F, (argb & 255) / 255F, (argb >>> 24) / 255F);
        g.blit(t, x, y, size, size, 0, 0, 64, 64, 64, 64);
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
        RenderSystem.disableBlend();
    }

    net.minecraft.client.gui.Font font() {
        return font;
    }

    static void iconAlpha(GuiGraphics g, String name, int x, int y, int size, float alpha) {
        image(g, tex(name), x, y, size, size, 64, 64, alpha);
    }

    void hit(int x, int y, int w, int h, HitKind kind, Runnable action) {
        hits.add(new Hit(x, y, w, h, kind, action, 0, null));
    }

    boolean over(int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /** Bouton plein (bleu par défaut). */
    void button(GuiGraphics g, int x, int y, int w, int h, String label, int bg, int fg, Runnable action) {
        boolean hov = over(x, y, w, h);
        Ui.smoothRound(g, x, y, w, h, Math.min(6, h / 2), hov ? brighten(bg) : bg);
        textC(g, label, x + w / 2, y + (h - 7) / 2, fg, 1, false);
        hits.add(new Hit(x, y, w, h, HitKind.CLICK, action, 0, null));
    }

    /** Bouton transparent sur le fond d'écran. */
    private void ghost(GuiGraphics g, int x, int y, int w, int h, String label, Runnable action) {
        if (over(x, y, w, h)) Ui.smoothRound(g, x, y, w, h, 6, 0x1FFFFFFF);
        textC(g, label, x + w / 2, y + (h - 7) / 2, WHITE, 0, true);
        hits.add(new Hit(x, y, w, h, HitKind.CLICK, action, 0, null));
    }

    static int brighten(int argb) {
        int a = argb >>> 24, r = (argb >> 16) & 255, gg = (argb >> 8) & 255, b = argb & 255;
        r = Math.min(255, r + 18);
        gg = Math.min(255, gg + 18);
        b = Math.min(255, b + 18);
        return (a << 24) | (r << 16) | (gg << 8) | b;
    }

    /** Champ de saisie ; {@code dark} : sur le fond d'écran (verre), sinon dans une fenêtre claire. */
    void field(GuiGraphics g, Field f, int x, int y, int w, int h, boolean dark, boolean bad) {
        boolean focused = focus == f;
        int border = bad ? RED_SOFT : focused ? (dark ? 0xC0FFFFFF : BLUE) : dark ? 0x4DFFFFFF : 0xFFCFD6DE;
        Ui.smoothRound(g, x, y, w, h, 6, border);
        Ui.smoothRound(g, x + 1, y + 1, w - 2, h - 2, 5, dark ? 0xFF2A3550 : WHITE);
        if (dark) Ui.smoothRound(g, x + 1, y + 1, w - 2, h - 2, 5, 0x1FFFFFFF);
        int fg = dark ? WHITE : INK;
        boolean caret = focused && (Util.getMillis() / 500) % 2 == 0;
        if (f.multiline) {
            int ly = y + 5, lines = 0;
            String shown = f.value.isEmpty() ? f.placeholder : f.value;
            int color = f.value.isEmpty() ? (dark ? 0x99FFFFFF : 0xFF8C99A8) : fg;
            List<FormattedCharSequence> all = new ArrayList<>();
            for (String para : shown.split("\n", -1)) all.addAll(para.isEmpty() ? List.of(FormattedCharSequence.EMPTY) : wrap(para, w - 12, 0));
            int max = (h - 8) / 9;
            int from = Math.max(0, all.size() - max);
            int lastX = x + 6;
            for (int k = from; k < all.size(); k++) {
                g.drawString(font, all.get(k), x + 6, ly, color, false);
                lastX = x + 6 + font.width(all.get(k));
                ly += 9;
                lines++;
            }
            if (caret) {
                int cy = f.value.isEmpty() ? y + 5 : y + 5 + (lines - 1) * 9;
                int cx = f.value.isEmpty() ? x + 6 : lastX + 1;
                g.fill(cx, cy - 1, cx + 1, cy + 8, fg);
            }
        } else {
            String shown = f.secret ? "•".repeat(f.value.length()) : f.value;
            int ty = y + (h - 7) / 2;
            if (f.value.isEmpty()) {
                text(g, f.placeholder, x + 7, ty, dark ? 0x99FFFFFF : 0xFF8C99A8, 0, false);
                if (caret) g.fill(x + 6, ty - 1, x + 7, ty + 8, fg);
            } else {
                int avail = w - 14;
                while (shown.length() > 1 && width(shown, 0) > avail) shown = shown.substring(1);
                text(g, shown, x + 7, ty, fg, 0, false);
                if (caret) {
                    int cx = x + 7 + width(shown, 0) + 1;
                    g.fill(cx, ty - 1, cx + 1, ty + 8, fg);
                }
            }
        }
        hits.add(new Hit(x, y, w, h, HitKind.FIELD, null, 0, f));
    }

    /** Petit rond de chargement qui tourne. */
    static void spinner(GuiGraphics g, int cx, int cy, int r, int rgb) {
        long t = Util.getMillis();
        for (int k = 0; k < 8; k++) {
            double a = k * Math.PI / 4 + t / 130.0;
            float alpha = 0.2F + 0.8F * (((k + (int) (t / 100)) % 8) / 7F);
            int x = cx + (int) Math.round(Math.cos(a) * r), y = cy + (int) Math.round(Math.sin(a) * r);
            g.fill(x - 1, y - 1, x + 1, y + 1, Ui.alpha(rgb, alpha));
        }
    }

    static float ease(float t) {
        t = Mth.clamp(t, 0F, 1F);
        return 1F - (1F - t) * (1F - t) * (1F - t);
    }

    /** Petit rebond : de 0 à 1 avec un léger dépassement. */
    static float pop(float t) {
        t = Mth.clamp(t, 0F, 1F);
        float c1 = 1.70158F, c3 = c1 + 1F;
        return 1F + c3 * (float) Math.pow(t - 1F, 3) + c1 * (float) Math.pow(t - 1F, 2);
    }

    /** Découpe le dessin à un rectangle de l'écran virtuel (en tenant compte de l'agrandissement). */
    void clipBegin(GuiGraphics g, int x0, int y0, int x1, int y1) {
        g.flush();
        Matrix4f m = g.pose().last().pose();
        Vector4f a = m.transform(new Vector4f(x0, y0, 0, 1)), b = m.transform(new Vector4f(x1, y1, 0, 1));
        Window w = Minecraft.getInstance().getWindow();
        double s = w.getGuiScale();
        int px0 = (int) Math.floor(Math.min(a.x, b.x) * s), px1 = (int) Math.ceil(Math.max(a.x, b.x) * s);
        int py0 = (int) Math.floor(Math.min(a.y, b.y) * s), py1 = (int) Math.ceil(Math.max(a.y, b.y) * s);
        RenderSystem.enableScissor(px0, w.getHeight() - py1, Math.max(0, px1 - px0), Math.max(0, py1 - py0));
    }

    void clipEnd(GuiGraphics g) {
        g.flush();
        RenderSystem.disableScissor();
    }

    void scaled(GuiGraphics g, float cx, float cy, float s) {
        g.pose().translate(cx, cy, 0);
        g.pose().scale(s, s, 1F);
        g.pose().translate(-cx, -cy, 0);
    }

    private PlayerSkin skin(LaptopData d) {
        Minecraft mc = Minecraft.getInstance();
        if (d == null || d.owner == null) return mc.player != null ? mc.player.getSkin() : DefaultPlayerSkin.get(new java.util.UUID(0L, 0L));
        if (mc.player != null && d.owner.equals(mc.player.getUUID())) return mc.player.getSkin();
        PlayerInfo info = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(d.owner);
        return info != null ? info.getSkin() : DefaultPlayerSkin.get(d.owner);
    }

    /** Image de profil ronde : visage du skin, garçon ou fille. */
    private void avatar(GuiGraphics g, int kind, PlayerSkin skin, int x, int y, int size) {
        if (kind == LaptopData.AVATAR_SKIN) {
            Ui.smoothRound(g, x, y, size, size, size / 2, 0xFF7FAE6A);
            int face = Math.round(size * 0.62F);
            PlayerFaceRenderer.draw(g, skin, x + (size - face) / 2, y + (size - face) / 2, face);
        } else {
            icon(g, kind == LaptopData.AVATAR_FILLE ? "avatar_fille" : "avatar_garcon", x, y, size);
        }
    }

    private boolean isDay(LaptopData d) {
        if (d != null && d.wallpaper == LaptopData.FOND_JOUR) return true;
        if (d != null && d.wallpaper == LaptopData.FOND_NUIT) return false;
        long t = minecraft == null || minecraft.level == null ? 6000 : Math.floorMod(minecraft.level.getDayTime(), 24000L);
        return t < 12500L || t >= 23500L;
    }

    private String clock() {
        long t = minecraft == null || minecraft.level == null ? 6000 : Math.floorMod(minecraft.level.getDayTime(), 24000L);
        int h = (int) ((t / 1000L + 6L) % 24L), m = (int) (t % 1000L * 60L / 1000L);
        return String.format("%02d:%02d", h, m);
    }

    // --- Dessin --------------------------------------------------------------------------

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0x66000000);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g, mouseX, mouseY, partialTick);
        // PC de faction : pinceau qui peut passer les applis au vert phosphore.
        phosG = terminal ? new PhosphorGraphics(minecraft, g) : null;
        if (phosG != null) {
            g.flush();
            g = phosG;
        }
        scale = Math.min(1.6F, Math.min((width - 24F) / (SW + 16F), (height - 24F) / (SH + 16F)));
        long now = Util.getMillis();
        float appear = ease((now - openedAt) / 220F);
        ox = Math.round((width - SW * scale) / 2F);
        oy = Math.round((height - SH * scale) / 2F + (1F - appear) * 8F);
        toVirtual(mouseX, mouseY);
        hits.clear();

        g.pose().pushPose();
        g.pose().translate(ox, oy, 0);
        g.pose().scale(scale, scale, 1F);
        // Cadre du PC.
        Ui.smoothRound(g, -8, -8, SW + 16, SH + 16, 12, 0xFF121418);
        Ui.smoothRound(g, -8, -8, SW + 16, SH + 16, 12, 0x08FFFFFF);
        g.fill(0, 0, SW, SH, 0xFF0B1630);

        LaptopData d = data();
        if (d != null) {
            if (view == LaptopNetwork.VIEW_DESKTOP) renderDesktop(g, d, now);
            else renderLock(g, d, now);
        }
        renderPower(g, now);
        // Terminal : vieil écran cathodique (lignes, scintillement, parasites), plus discret sur le bureau.
        if (terminal) crt(g, now, view == LaptopNetwork.VIEW_DESKTOP && welcomeAt < 0 ? 0.7F : 1F);
        g.pose().popPose();
        if (phosG != null) phosG.flush();
        lastHits.clear();
        lastHits.addAll(hits);
    }

    private void wallpaper(GuiGraphics g, LaptopData d) {
        image(g, tex(isDay(d) ? "fond_jour" : "fond_nuit"), 0, 0, SW, SH, 872, 552, 1F);
    }

    /** Démarrage (logo + barre) et extinction (l'image s'écrase en une ligne). */
    private void renderPower(GuiGraphics g, long now) {
        if (bootAt >= 0 && terminal) {
            renderTerminalBoot(g, now);
        } else if (bootAt >= 0) {
            float t = (now - bootAt) / (float) bootMs;
            if (t < 1F) {
                float alpha = t < 0.72F ? 1F : 1F - (t - 0.72F) / 0.28F;
                g.pose().pushPose();
                g.pose().translate(0, 0, 400);
                g.fill(0, 0, SW, SH, Ui.alpha(0x07090D, alpha));
                float lt = (now - bootAt) / (bootMs * 0.85F);
                float logo = ease(lt / 0.35F);
                g.pose().pushPose();
                scaled(g, SW / 2F, SH / 2F - 14, 0.5F + 0.5F * logo);
                iconAlpha(g, "etoile", SW / 2 - 16, SH / 2 - 30, 32, logo * alpha);
                g.pose().popPose();
                float bar = Mth.clamp((lt - 0.2F) / 0.7F, 0F, 1F);
                bar = bar * bar * (3F - 2F * bar);
                if (old) {
                    // Vieux PC : la barre avance par paliers, avec des pauses.
                    float stepped = (float) Math.floor(bar * 9F) / 9F;
                    bar = stepped + Math.max(0F, (bar * 9F - (float) Math.floor(bar * 9F)) - 0.7F) / 0.3F / 9F;
                }
                int bx = SW / 2 - 35, by = SH / 2 + 14;
                Ui.smoothRound(g, bx, by, 70, 2, 1, Ui.alpha(0xFFFFFF, 0.14F * alpha));
                if (bar > 0.02F) Ui.smoothRound(g, bx, by, Math.max(2, (int) (70 * bar)), 2, 1, Ui.alpha(0xE8EEF6, alpha));
                g.pose().popPose();
            }
        }
        if (offAt >= 0) {
            float t = Mth.clamp((now - offAt) / 450F, 0F, 1F);
            g.pose().pushPose();
            g.pose().translate(0, 0, 400);
            g.fill(0, 0, SW, SH, Ui.alpha(0x07090D, ease(t / 0.5F)));
            float h = t < 0.6F ? SH * (1F - t / 0.6F) : 1F;
            float w = t < 0.6F ? SW : SW * (1F - (t - 0.6F) / 0.4F);
            float a = t < 0.6F ? 1F : 1F - (t - 0.6F) / 0.4F;
            g.fill((int) (SW / 2F - w / 2F), (int) (SH / 2F - h / 2F), (int) (SW / 2F + w / 2F), (int) (SH / 2F + Math.max(1F, h / 2F)), Ui.alpha(0xDFE8F3, a));
            g.pose().popPose();
        }
    }

    private void powerButton(GuiGraphics g, int x, int y, int size) {
        Ui.smoothRound(g, x, y, size, size, size / 2, over(x, y, size, size) ? 0x2EFFFFFF : 0x1AFFFFFF);
        icon(g, "alim", x + size / 4, y + size / 4, size / 2);
        hit(x, y, size, size, HitKind.CLICK, this::powerOff);
    }

    // --- Connexion et premier démarrage ---------------------------------------------------

    private int shake(long now) {
        if (error.isEmpty() || now - errorAt > 400) return 0;
        float t = (now - errorAt) / 400F;
        return Math.round((float) Math.sin(t * Math.PI * 6) * 4.5F * (1F - t));
    }

    /** Monte doucement après le démarrage (comme la maquette). */
    private float rise(long now, int delay) {
        long start = bootAt >= 0 ? bootAt + Math.round(bootMs * 0.8F) + delay : openedAt;
        return ease((now - start) / 600F);
    }

    private void renderLock(GuiGraphics g, LaptopData d, long now) {
        if (terminal) {
            renderTerminalLock(g, d, now);
            return;
        }
        wallpaper(g, d);
        g.fill(0, 0, SW, SH, 0x38060A16);
        if (welcomeAt >= 0) {
            renderWelcome(g, d, now);
        } else if (view == LaptopNetwork.VIEW_SETUP) {
            renderSetup(g, d, now);
        } else {
            renderLogin(g, d, now);
        }
        powerButton(g, SW - 32, SH - 32, 22);
    }

    // --- Terminal : vieux système récupéré (connexion, démarrage, écran abîmé) --------------

    static final int PHOS = 0xFFA6CF9C, PHOS_DIM = 0xFF5F7F59, PHOS_BG = 0xFF0A0F0B, AMBER = 0xFFD9A441;

    /** Texte dans la police d'origine (pixels), avec un léger halo de phosphore. */
    private void mono(GuiGraphics g, String s, int x, int y, int color) {
        // Minecraft dessine opaque un texte presque transparent : on n'affiche pas ce qui est trop pâle.
        int a = color >>> 24;
        if (a < 6) return;
        int ga = (int) (a * 0.18F);
        if (ga >= 6) {
            int glow = (ga << 24) | (color & 0xFFFFFF);
            g.drawString(font, s, x - 1, y, glow, false);
            g.drawString(font, s, x + 1, y, glow, false);
        }
        g.drawString(font, s, x, y, color, false);
    }

    private void monoC(GuiGraphics g, String s, int cx, int y, int color) {
        mono(g, s, cx - font.width(s) / 2, y, color);
    }

    /** Petit bruit stable (même valeur pour les mêmes entrées). */
    private static float noise(long a, long b) {
        long h = a * 0x9E3779B97F4A7C15L + b * 0xC2B2AE3D27D4EB4FL;
        h ^= h >>> 29;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 32;
        return (h & 0xFFFF) / 65535F;
    }

    /** Fond du terminal : noir verdâtre, lueur au centre, bords assombris, quelques taches sur la dalle. */
    private void terminalBg(GuiGraphics g) {
        g.fill(0, 0, SW, SH, PHOS_BG);
        for (int k = 0; k < 6; k++) {
            int w = 150 + k * 48, h = 90 + k * 30;
            Ui.smoothRound(g, SW / 2 - w / 2, SH / 2 - h / 2 - 8, w, h, h / 2, 0x0A6F9A68);
        }
        // Taches et rayures (toujours aux mêmes endroits).
        for (int k = 0; k < 26; k++) {
            int x = (int) (noise(k, 1) * SW), y = (int) (noise(k, 2) * SH), r = 1 + (int) (noise(k, 3) * 3);
            g.fill(x, y, x + r, y + r, Ui.alpha(noise(k, 4) > 0.5F ? 0x000000 : 0x8FB58A, 0.10F + noise(k, 5) * 0.12F));
        }
        g.fill(46, 210, 120, 211, 0x0FFFFFFF);
        g.fill(300, 52, 302, 98, 0x0A000000);
        // Bords plus sombres (verre bombé).
        for (int i = 0; i < 28; i++) {
            int a = Ui.alpha(0x000000, 0.32F * (1F - i / 28F));
            g.fill(i, 0, i + 1, SH, a);
            g.fill(SW - i - 1, 0, SW - i, SH, a);
            g.fill(0, i, SW, i + 1, a);
            g.fill(0, SH - i - 1, SW, SH - i, a);
        }
    }

    /** Effets de vieil écran : lignes de balayage, scintillement, bande qui défile, rares clignotements et parasites. */
    private void crt(GuiGraphics g, long now, float strength) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 450);
        int line = Ui.alpha(0x000000, 0.10F * strength);
        for (int y = 0; y < SH; y += 2) g.fill(0, y, SW, y + 1, line);
        float flicker = 0.5F + 0.5F * (float) (Math.sin(now / 37.0) * Math.sin(now / 113.0));
        g.fill(0, 0, SW, SH, Ui.alpha(0x000000, 0.035F * strength * flicker));
        int band = (int) ((now / 22) % (SH + 60)) - 30;
        g.fill(0, band, SW, band + 18, Ui.alpha(0xCFE8C8, 0.022F * strength));
        // Clignotement occasionnel (quelques fois par minute, très bref).
        long slot = now / 3700;
        if (noise(slot, 7) < 0.35F && now % 3700 < 70) g.fill(0, 0, SW, SH, Ui.alpha(0x000000, 0.28F * strength));
        // Parasites : deux traits qui sautent de temps en temps.
        long gs = now / 1900;
        if (noise(gs, 11) < 0.45F && now % 1900 < 140) {
            for (int k = 0; k < 2; k++) {
                int y = (int) (noise(gs, 20 + k) * SH), x = (int) (noise(gs, 30 + k) * SW * 0.6F), w = 40 + (int) (noise(gs, 40 + k) * 160);
                g.fill(x, y, x + w, y + 1, Ui.alpha(0xDFF2D8, 0.22F * strength));
                g.fill(x + 6, y + 1, x + w + 6, y + 2, Ui.alpha(0x000000, 0.25F * strength));
            }
        }
        g.pose().popPose();
    }

    /** Démarrage du terminal : lignes de diagnostic qui s'affichent une à une, puis une barre en caractères. */
    private void renderTerminalBoot(GuiGraphics g, long now) {
        float t = (now - bootAt) / (float) bootMs;
        if (t >= 1F) return;
        float alpha = t < 0.8F ? 1F : 1F - (t - 0.8F) / 0.2F;
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.fill(0, 0, SW, SH, Ui.alpha(0x050806, alpha));
        String[][] lines = {
                {"0.03", "BIOS 2.07 - (c) Ministère des Communications"},
                {"0.10", "Mémoire ........................ 640 Ko  OK"},
                {"0.18", "Disque C: ...................... OK"},
                {"0.27", "Horloge ........................ resynchronisée"},
                {"0.36", "Alimentation ................... INSTABLE"},
                {"0.45", "Liaison réseau ................. signal faible"},
                {"0.55", "Registre des groupes ........... trouvé"},
                {"0.64", "Chargement du système"}};
        int y = 22;
        for (String[] l : lines) {
            if (t < Float.parseFloat(l[0])) break;
            boolean warn = l[1].contains("INSTABLE") || l[1].contains("faible");
            mono(g, l[1], 22, y, Ui.alpha(warn ? AMBER : PHOS, alpha));
            y += 12;
        }
        if (t >= 0.64F) {
            int cells = 24, done = Mth.clamp((int) ((t - 0.64F) / 0.2F * cells), 0, cells);
            mono(g, "[" + "#".repeat(done) + ".".repeat(cells - done) + "]", 22, y + 4, Ui.alpha(PHOS, alpha));
        } else if ((now / 400) % 2 == 0) {
            g.fill(22, y + 1, 28, y + 9, Ui.alpha(PHOS, alpha));
        }
        g.pose().popPose();
    }

    private void renderTerminalLock(GuiGraphics g, LaptopData d, long now) {
        terminalBg(g);
        mono(g, adminPc ? "ADMINISTRATION · SECTEUR 07" : "TERMINAL DE SECTEUR 07", 18, 14, PHOS_DIM);
        String time = clock();
        mono(g, time, SW - 18 - font.width(time), 14, PHOS_DIM);
        g.fill(18, 26, SW - 18, 27, 0x405F7F59);
        if (welcomeAt >= 0) renderTerminalWelcome(g, d, now);
        else if (view == LaptopNetwork.VIEW_FACTION) renderFactionSetup(g, now);
        else if (view == LaptopNetwork.VIEW_SETUP) renderSetup(g, d, now);
        else renderTerminalLogin(g, d, now);
        g.fill(18, SH - 30, SW - 44, SH - 29, 0x405F7F59);
        mono(g, "ALIM. INSTABLE  ·  LIAISON FAIBLE  ·  MÉM 640K", 18, SH - 22, Ui.alpha(PHOS_DIM, 0.8F));
        powerButton(g, SW - 32, SH - 32, 22);
    }

    private void renderTerminalLogin(GuiGraphics g, LaptopData d, long now) {
        float r = rise(now, 0);
        int lift = Math.round((1F - r) * 6);
        g.pose().pushPose();
        g.pose().translate(SW / 2F, 62 + lift, 0);
        g.pose().scale(2F, 2F, 1F);
        String title = adminPc ? "ADMINISTRATION" : "ACCÈS AU RÉSEAU";
        mono(g, title, -font.width(title) / 2, 0, Ui.alpha(PHOS, Math.max(0.05F, r)));
        g.pose().popPose();
        monoC(g, "Identification requise", SW / 2, 86 + lift, Ui.alpha(PHOS_DIM, Math.max(0.05F, r)));
        int sx = shake(now);
        int bw = 236, bx = SW / 2 - bw / 2 + sx, by = 106 + lift, bh = 58;
        g.fill(bx, by, bx + bw, by + bh, 0x66000000);
        outline(g, bx, by, bw, bh, 0x805F7F59);
        outline(g, bx + 2, by + 2, bw - 4, bh - 4, 0x305F7F59);
        boolean userCaret = focus == userField && (now / 450) % 2 == 0;
        mono(g, "IDENTIFIANT : " + userField.value.toUpperCase(java.util.Locale.ROOT) + (userCaret ? "_" : ""), bx + 12, by + 12,
                focus == userField ? PHOS : PHOS_DIM);
        hits.add(new Hit(bx, by + 8, bw, 14, HitKind.FIELD, null, 0, userField));
        boolean caret = focus == passField && (now / 450) % 2 == 0;
        String code = "*".repeat(Math.min(passField.value.length(), 20));
        mono(g, "CODE        : " + code + (caret ? "_" : ""), bx + 12, by + 26, focus == passField ? PHOS : PHOS_DIM);
        hits.add(new Hit(bx, by + 22, bw, 14, HitKind.FIELD, null, 0, passField));
        if (waiting) {
            String dots = ".".repeat((int) ((now / 300) % 4));
            mono(g, "Vérification" + dots, bx + 12, by + 41, AMBER);
        } else if (!error.isEmpty()) {
            mono(g, "ACCÈS REFUSÉ : " + error.toLowerCase(java.util.Locale.ROOT), bx + 12, by + 41, AMBER);
        } else {
            mono(g, adminPc ? "Officiers et dirigeants uniquement." : "Compte de faction requis.", bx + 12, by + 41, PHOS_DIM);
        }
        String label = "[ CONNEXION ]";
        int lw = font.width(label) + 12, lx = SW / 2 - lw / 2, ly = by + bh + 12;
        boolean hov = over(lx, ly, lw, 16);
        if (hov) g.fill(lx, ly, lx + lw, ly + 16, 0xFFA6CF9C);
        mono(g, label, lx + 6, ly + 4, hov ? PHOS_BG : PHOS);
        hit(lx, ly, lw, 16, HitKind.CLICK, this::login);
    }

    /** PC administration, 1re connexion : nom de la faction, identifiant et code du dirigeant. */
    private void renderFactionSetup(GuiGraphics g, long now) {
        float r = rise(now, 0);
        int lift = Math.round((1F - r) * 6);
        g.pose().pushPose();
        g.pose().translate(SW / 2F, 40 + lift, 0);
        g.pose().scale(2F, 2F, 1F);
        String title = "NOUVELLE FACTION";
        mono(g, title, -font.width(title) / 2, 0, Ui.alpha(PHOS, Math.max(0.05F, r)));
        g.pose().popPose();
        monoC(g, "Aucune faction n'est enregistrée sur ce générateur.", SW / 2, 62 + lift, PHOS_DIM);
        int sx = shake(now);
        int bw = 270, bx = SW / 2 - bw / 2 + sx, by = 78 + lift, bh = 86;
        g.fill(bx, by, bx + bw, by + bh, 0x66000000);
        outline(g, bx, by, bw, bh, 0x805F7F59);
        outline(g, bx + 2, by + 2, bw - 4, bh - 4, 0x305F7F59);
        Field[] fields = {factionField, userField, pass1, pass2};
        String[] labels = {"FACTION     : ", "DIRIGEANT   : ", "CODE        : ", "CONFIRMER   : "};
        for (int k = 0; k < fields.length; k++) {
            Field f = fields[k];
            boolean caret = focus == f && (now / 450) % 2 == 0;
            String v = f.secret ? "*".repeat(Math.min(f.value.length(), 20)) : f.value.toUpperCase(java.util.Locale.ROOT);
            mono(g, labels[k] + v + (caret ? "_" : ""), bx + 12, by + 10 + k * 14, focus == f ? PHOS : PHOS_DIM);
            hits.add(new Hit(bx, by + 6 + k * 14, bw, 14, HitKind.FIELD, null, 0, f));
        }
        if (waiting) mono(g, "Enregistrement" + ".".repeat((int) ((now / 300) % 4)), bx + 12, by + 70, AMBER);
        else if (!error.isEmpty()) mono(g, "ERREUR : " + error.toLowerCase(java.util.Locale.ROOT), bx + 12, by + 70, AMBER);
        else mono(g, "Tu seras le dirigeant de la faction.", bx + 12, by + 70, PHOS_DIM);
        String label = "[ CRÉER LA FACTION ]";
        int lw = font.width(label) + 12, lx = SW / 2 - lw / 2, ly = by + bh + 10;
        boolean hov = over(lx, ly, lw, 16);
        if (hov) g.fill(lx, ly, lx + lw, ly + 16, 0xFFA6CF9C);
        mono(g, label, lx + 6, ly + 4, hov ? PHOS_BG : PHOS);
        hit(lx, ly, lw, 16, HitKind.CLICK, this::createFaction);
    }

    private void renderTerminalWelcome(GuiGraphics g, LaptopData d, long now) {
        float t = (now - welcomeAt) / (float) Math.max(loginMs, 300);
        monoC(g, "IDENTIFICATION ACCEPTÉE", SW / 2, 92, PHOS);
        String name = !pendingName.isEmpty() ? pendingName : d.name;
        monoC(g, "Bienvenue, " + name, SW / 2, 110, PHOS);
        int cells = 24, done = Mth.clamp((int) (t * cells), 0, cells);
        monoC(g, "[" + "#".repeat(done) + ".".repeat(cells - done) + "]", SW / 2, 134, PHOS_DIM);
        monoC(g, "Ouverture de la session", SW / 2, 150, PHOS_DIM);
    }

    private void renderWelcome(GuiGraphics g, LaptopData d, long now) {
        int kind = pendingAvatar >= 0 ? pendingAvatar : d.avatar;
        String name = !pendingName.isEmpty() ? pendingName : d.name;
        float t = (now - welcomeAt) / 1000F;
        int ax = SW / 2 - 24, ay = 84;
        for (int k = 0; k < 2; k++) {
            float p = t - k * 0.5F;
            if (p < 0 || p > 1) continue;
            int grow = Math.round(11 * p);
            Ui.smoothRound(g, ax - grow, ay - grow, 48 + 2 * grow, 48 + 2 * grow, 24 + grow, Ui.alpha(0x34C759, 0.55F * (1F - p)));
        }
        avatar(g, kind, skin(d), ax, ay, 48);
        float a = ease(t / 0.3F);
        String hello = "Bienvenue, " + name;
        int w = width(hello, 3) + 14;
        int x0 = SW / 2 - w / 2;
        int y = 150 + Math.round((1F - a) * 4);
        spinner(g, x0 + 4, y + 5, 4, 0xFFFFFF);
        text(g, hello, x0 + 14, y, Ui.alpha(0xFFFFFF, Math.max(0.05F, a)), 3, true);
        if (loginMs >= 3000 && t > 1.2F) {
            // Vieux PC : la session met du temps à se charger.
            textC(g, "Préparation du bureau…", SW / 2, y + 20, Ui.alpha(0xFFFFFF, 0.8F * ease((t - 1.2F) / 0.5F)), 0, true);
        }
    }

    private void renderLogin(GuiGraphics g, LaptopData d, long now) {
        float r1 = rise(now, 0), r2 = rise(now, 200);
        int off1 = Math.round((1F - r1) * 7), off2 = Math.round((1F - r2) * 7);
        String time = clock();
        textC(g, time, SW / 2, 26 + off1, Ui.alpha(0xF2F5F9, Math.max(0.05F, r1)), 4, true);
        int y0 = 104 + off2;
        avatar(g, d.avatar, skin(d), SW / 2 - 24, y0, 48);
        int sx = shake(now);
        if (d.hasPassword) {
            int fx = SW / 2 - 76 + sx, fy = y0 + 62;
            field(g, passField, fx, fy, 126, 22, true, !error.isEmpty());
            button(g, fx + 130, fy, 22, 22, "", BLUE, WHITE, this::login);
            if (waiting) spinner(g, fx + 141, fy + 11, 4, 0xFFFFFF);
            else icon(g, "fleche", fx + 135, fy + 5, 12);
            if (!error.isEmpty()) textC(g, error, SW / 2, fy + 29, RED_SOFT, 0, true);
        } else {
            int bw = width("Se connecter", 1) + 34;
            int bx = SW / 2 - bw / 2, by = y0 + 62;
            button(g, bx, by, bw, 22, "", BLUE, WHITE, this::login);
            text(g, "Se connecter", bx + 10, by + 8, WHITE, 1, false);
            if (waiting) spinner(g, bx + bw - 13, by + 11, 4, 0xFFFFFF);
            else icon(g, "fleche", bx + bw - 19, by + 5, 12);
            textC(g, "Aucun mot de passe sur ce PC", SW / 2, by + 30, WHITE, 0, true);
        }
    }

    private void dots(GuiGraphics g, int y) {
        int total = 0;
        for (int n = 1; n <= 3; n++) total += (n == step ? 14 : 4) + (n < 3 ? 4 : 0);
        int x = SW / 2 - total / 2;
        for (int n = 1; n <= 3; n++) {
            int w = n == step ? 14 : 4;
            Ui.smoothRound(g, x, y, w, 4, 2, n <= step ? WHITE : 0x59FFFFFF);
            x += w + 4;
        }
    }

    private void renderSetup(GuiGraphics g, LaptopData d, long now) {
        float r = rise(now, 0);
        int lift = Math.round((1F - r) * 7);
        dots(g, 18 + lift);
        float st = ease((now - stepAt) / 350F);
        int slide = Math.round((1F - st) * 13);
        g.pose().pushPose();
        g.pose().translate(slide, lift, 0);
        PlayerSkin mine = minecraft != null && minecraft.player != null ? minecraft.player.getSkin() : DefaultPlayerSkin.get(new java.util.UUID(0L, 0L));
        if (step == 1) {
            textC(g, "Choisis une image de profil", SW / 2, 58, WHITE, 3, true);
            String[] labels = {"Mon visage", "Garçon", "Fille"};
            int cw = 75, ch = 86, gap = 9, x0 = SW / 2 - (3 * cw + 2 * gap) / 2, y = 80;
            for (int k = 0; k < 3; k++) {
                int x = x0 + k * (cw + gap);
                boolean on = pic == k;
                boolean hov = over(x + slide, y + lift, cw, ch);
                Ui.smoothRound(g, x, y, cw, ch, 9, on ? WHITE : 0x2EFFFFFF);
                Ui.smoothRound(g, x + 1, y + 1, cw - 2, ch - 2, 8, on ? 0xFF41587C : hov ? 0xFF33465F : 0xFF2B3A52);
                avatar(g, k, mine, x + (cw - 48) / 2, y + 8, 48);
                textC(g, labels[k], x + cw / 2, y + 66, WHITE, 1, false);
                if (on) {
                    Ui.smoothRound(g, x + cw - 17, y + 5, 12, 12, 6, GREEN);
                    icon(g, "coche", x + cw - 15, y + 7, 8);
                }
                final int choice = k;
                hit(x + slide, y + lift, cw, ch, HitKind.CLICK, () -> pic = choice);
            }
            int bw = 70;
            buttonAt(g, SW / 2 - bw / 2, 182, bw, 22, "Suivant", BLUE, this::nextStep, slide, lift);
        } else if (step == 2) {
            avatar(g, pic, mine, SW / 2 - 24, 48, 48);
            textC(g, "Comment t’appelles-tu ?", SW / 2, 106, WHITE, 3, true);
            fieldAt(g, nameField, SW / 2 - 75, 124, 150, 23, slide, lift);
            textC(g, "Il s’affichera à chaque connexion.", SW / 2, 154, WHITE, 0, true);
            boolean ready = !nameField.value.strip().isEmpty();
            ghostAt(g, SW / 2 - 67, 172, 60, 22, "Retour", this::backStep, slide, lift);
            buttonAt(g, SW / 2 - 3, 172, 70, 22, "Suivant", ready ? BLUE : 0x803D8BD9, this::nextStep, slide, lift);
        } else if (step == 3) {
            int sx = shake(now);
            textC(g, "Choisis un mot de passe", SW / 2, 50, WHITE, 3, true);
            textC(g, "Il protège ce PC. Tu pourras le changer dans les Paramètres.", SW / 2, 66, WHITE, 0, true);
            fieldAt(g, pass1, SW / 2 - 75 + sx, 82, 150, 23, slide, lift);
            fieldAt(g, pass2, SW / 2 - 75 + sx, 110, 150, 23, slide, lift);
            if (!error.isEmpty()) textC(g, error, SW / 2, 139, RED_SOFT, 0, true);
            ghostAt(g, SW / 2 - 67, 152, 60, 22, "Retour", this::backStep, slide, lift);
            buttonAt(g, SW / 2 - 3, 152, 70, 22, "Terminer", BLUE, this::finishSetup, slide, lift);
            if (waiting) spinner(g, SW / 2 + 78, 163, 4, 0xFFFFFF);
            String skip = "Continuer sans mot de passe";
            int w = width(skip, 0) + 12;
            int lx = SW / 2 - w / 2, ly = 182;
            boolean hov = over(lx + slide, ly + lift, w, 16);
            textC(g, skip, SW / 2, ly + 4, hov ? WHITE : 0xE6FFFFFF, 0, true);
            g.fill(SW / 2 - w / 2 + 6, ly + 13, SW / 2 + w / 2 - 6, ly + 14, hov ? WHITE : 0x99FFFFFF);
            hit(lx + slide, ly + lift, w, 16, HitKind.CLICK, () -> sendSetup(""));
        }
        g.pose().popPose();
    }

    // Variantes décalées (l'étape glisse en arrivant) : la zone cliquable suit le dessin.
    private void buttonAt(GuiGraphics g, int x, int y, int w, int h, String label, int bg, Runnable action, int dx, int dy) {
        boolean hov = over(x + dx, y + dy, w, h);
        Ui.smoothRound(g, x, y, w, h, 6, hov ? brighten(bg) : bg);
        textC(g, label, x + w / 2, y + (h - 7) / 2, WHITE, 1, false);
        hit(x + dx, y + dy, w, h, HitKind.CLICK, action);
    }

    private void ghostAt(GuiGraphics g, int x, int y, int w, int h, String label, Runnable action, int dx, int dy) {
        if (over(x + dx, y + dy, w, h)) Ui.smoothRound(g, x, y, w, h, 6, 0x1FFFFFFF);
        textC(g, label, x + w / 2, y + (h - 7) / 2, WHITE, 0, true);
        hit(x + dx, y + dy, w, h, HitKind.CLICK, action);
    }

    private void fieldAt(GuiGraphics g, Field f, int x, int y, int w, int h, int dx, int dy) {
        field(g, f, x, y, w, h, true, f != nameField && !error.isEmpty());
        hits.remove(hits.size() - 1);
        hits.add(new Hit(x + dx, y + dy, w, h, HitKind.FIELD, null, 0, f));
    }

    // --- PC de faction : bureau de vieux terminal (même style que la connexion) --------------

    /** Vert phosphore vif, ambre et rouille : les seules teintes du vieil écran. */
    static final int PHOS_HI = 0xC4ECB8, PHOS_RUST = 0xE0704E, PHOS_DARK = 0x070B08;
    /** Fond des fenêtres (le « papier » des applis une fois passé au phosphore). */
    static final int TERM_WIN = 0xFF0B110C;

    /**
     * Couleur d'une appli (pensée pour un fond clair) traduite pour le vieil écran : le clair devient sombre,
     * l'encre devient vert phosphore ; les couleurs vives gardent leur sens (rouge → rouille, orange/jaune → ambre,
     * le reste → vert vif). La transparence ne change pas.
     */
    static int phos(int argb) {
        int a = argb >>> 24;
        float r = ((argb >> 16) & 255) / 255F, gg = ((argb >> 8) & 255) / 255F, b = (argb & 255) / 255F;
        float max = Math.max(r, Math.max(gg, b)), min = Math.min(r, Math.min(gg, b));
        float lum = 0.299F * r + 0.587F * gg + 0.114F * b, sat = max - min;
        boolean accent = sat > 0.22F;
        int fam = PHOS_HI;
        if (accent && r >= gg && r > b + 0.15F) fam = r > gg * 1.6F ? PHOS_RUST : (AMBER & 0xFFFFFF);
        float level;
        if (a < 0xF0 && lum < 0.3F && a > 0x20) {
            return argb;                                // ombres et voiles : restent sombres
        } else if (a >= 0xF0 && lum < 0.09F) {
            level = 0.04F;                              // texte noir sur une pastille vive : reste sombre
        } else if (accent && lum < 0.72F) {
            level = 0.9F;                               // boutons, jauges, textes de couleur
        } else if (lum >= 0.93F) {
            level = 0.03F + (lum - 0.93F) / 0.07F * 0.07F;
        } else {
            level = 0.1F + (0.93F - lum) / 0.93F * 0.9F;
        }
        level = Mth.clamp(level, 0F, 1F);
        int out = 0;
        for (int sh = 0; sh <= 16; sh += 8) {
            int c0 = (PHOS_DARK >> sh) & 255, c1 = (fam >> sh) & 255;
            out |= Math.round(c0 + (c1 - c0) * level) << sh;
        }
        return (a << 24) | out;
    }

    /**
     * Dessine sans la palette phosphore (vraies couleurs), p. ex. les sceaux de cire : sinon le rouge, le bordeaux
     * et l'orange deviennent la même rouille et le vert, le bleu, le violet et le noir le même vert.
     */
    void realColors(Runnable draw) {
        java.util.function.IntUnaryOperator remap = phosG != null ? phosG.remap : null, tint = Ui.tint;
        boolean square = Ui.square;
        if (phosG != null) phosG.remap = null;
        Ui.tint = null;
        Ui.square = false;
        try {
            draw.run();
        } finally {
            if (phosG != null) phosG.remap = remap;
            Ui.tint = tint;
            Ui.square = square;
        }
    }

    /** Cette couleur (RVB) telle quelle, ou éclaircie juste ce qu'il faut pour se lire sur l'écran sombre d'un PC de faction (noir, bleu nuit...). */
    int lisible(int rgb) {
        if (!terminal) return 0xFF000000 | rgb;
        float lum = luminance(rgb);
        // D'abord la même teinte en plus vif, puis un peu de blanc si ça ne suffit pas.
        int max = Math.max(1, Math.max(rgb >> 16 & 255, Math.max(rgb >> 8 & 255, rgb & 255)));
        float vif = lum >= LISIBLE ? 1 : Math.min(255F / max, LISIBLE / Math.max(lum, 0.001F));
        float reste = lum * vif, blanc = reste >= LISIBLE ? 0 : (LISIBLE - reste) / (1 - reste);
        int out = 0xFF000000;
        for (int sh = 0; sh <= 16; sh += 8) {
            float c = Math.min(255, ((rgb >> sh) & 255) * vif);
            out |= Math.round(c + (255 - c) * blanc) << sh;
        }
        return out;
    }

    private static final float LISIBLE = 0.42F;

    private static float luminance(int rgb) {
        return (0.299F * ((rgb >> 16) & 255) + 0.587F * ((rgb >> 8) & 255) + 0.114F * (rgb & 255)) / 255F;
    }

    /** Texte dans la vraie couleur d'une faction ou d'un grade, jamais ramenée au vert. */
    void texteVrai(GuiGraphics g, String texte, int x, int y, int rgb, int style) {
        realColors(() -> text(g, texte, x, y, lisible(rgb), style, false));
    }

    /** Pastille dans la vraie couleur, avec un liseré clair si elle se confond avec l'écran. */
    void pastilleVraie(GuiGraphics g, int x, int y, int w, int h, int r, int rgb) {
        realColors(() -> {
            if (!terminal) {
                Ui.smoothRound(g, x, y, w, h, r, 0xFF000000 | rgb);
                return;
            }
            if (luminance(rgb) < 0.2F) g.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xFF6E8A68);
            g.fill(x, y, x + w, y + h, 0xFF000000 | rgb);
        });
    }

    /** Nom de grade sur une étiquette de sa vraie couleur : écrit en noir ou en blanc selon ce qui se lit. */
    void etiquetteVraie(GuiGraphics g, String texte, int x, int y, int w, int h, int rgb) {
        pastilleVraie(g, x, y, w, h, 4, rgb);
        realColors(() -> text(g, texte, x + 5, y + 1, luminance(rgb) > 0.45F ? 0xFF101418 : 0xFFF4F7F2, 0, false));
    }

    /** Petits pictogrammes 12×12 en pixels de phosphore (les icônes colorées font trop moderne ici). */
    private static final Map<String, String[]> GLYPHS = Map.ofEntries(
            Map.entry("dossier", new String[] {
                    "............", "............", ".####.......", ".#..#######.", ".##########.", ".#........#.",
                    ".#........#.", ".#........#.", ".#........#.", ".##########.", "............", "............"}),
            Map.entry("note", new String[] {
                    "............", "..######....", "..#....##...", "..#.##.#.#..", "..#....####.", "..#.#####.#.",
                    "..#.......#.", "..#.#####.#.", "..#.......#.", "..#.###...#.", "..#########.", "............"}),
            Map.entry("generateur", new String[] {
                    "............", ".......##...", "......##....", ".....##.....", "....##......", "...#######..",
                    "......##....", ".....##.....", "....##......", "...##.......", "..##........", "............"}),
            Map.entry("gestion", new String[] {
                    "............", ".........##.", ".........##.", "......##.##.", "......##.##.", "...##.##.##.",
                    "...##.##.##.", "...##.##.##.", "...##.##.##.", ".##########.", "............", "............"}),
            Map.entry("document", new String[] {
                    "............", "..#######...", "..#.....##..", "..#.###..#..", "..#......#..", "..#.####.#..",
                    "..#......#..", "..#...##.#..", "..#..#..##..", "..#...##.#..", "..########..", "............"}),
            Map.entry("immobilier", new String[] {
                    "............", ".....##.....", "....#..#....", "...#....#...", "..#......#..", ".##########.",
                    "..#......#..", "..#.##.#.#..", "..#.##.###..", "..#.##...#..", "..########..", "............"}),
            Map.entry("administration", new String[] {
                    "............", "..########..", "..#......#..", "..#..##..#..", "..#.####.#..", "..#..##..#..",
                    "..#..##..#..", "...#....#...", "....#..#....", ".....##.....", "............", "............"}),
            Map.entry("explorer", new String[] {
                    "............", ".###........", ".#..........", ".#.#####....", ".#.#...#....", ".#.#####....",
                    ".#..........", ".#.#####....", ".#.#...#....", "...#####....", "............", "............"}),
            Map.entry("parametres", new String[] {
                    "............", ".....##.....", "..#.####.#..", "...######...", "..###..###..", ".###....###.",
                    ".###....###.", "..###..###..", "...######...", "..#.####.#..", ".....##.....", "............"}),
            Map.entry("plus", new String[] {
                    "............", "............", ".....##.....", ".....##.....", ".....##.....", "..########..",
                    "..########..", ".....##.....", ".....##.....", ".....##.....", "............", "............"}),
            Map.entry("alim", new String[] {
                    "............", ".....##.....", "..#..##..#..", ".#...##...#.", ".#...##...#.", ".#........#.",
                    ".#........#.", "..#......#..", "...######...", "............", "............", "............"}),
            Map.entry("corbeille", new String[] {
                    "............", "....####....", ".##########.", "..#......#..", "..#.#..#.#..", "..#.#..#.#..",
                    "..#.#..#.#..", "..#.#..#.#..", "..#......#..", "..########..", "............", "............"}));

    /** Dessin 12×12 d'un pictogramme (lignes de « # » et de « . »), ou null. Sert aussi à l'écran du bloc. */
    public static String[] glyphRows(String kind) {
        return GLYPHS.get(kind);
    }

    /** Pictogramme d'une appli ou d'un fichier ; {@code px} : taille d'un pixel du dessin. */
    static void glyph(GuiGraphics g, String kind, int x, int y, int px, int color) {
        String[] rows = GLYPHS.get(kind);
        if (rows == null) {
            // Appli sans dessin : un cadre avec sa première lettre.
            int s = 12 * px;
            LaptopScreen.outline(g, x + px, y + px, s - 2 * px, s - 2 * px, color);
            String l = kind.isEmpty() ? "?" : kind.substring(0, 1).toUpperCase(java.util.Locale.ROOT);
            Minecraft mc = Minecraft.getInstance();
            g.pose().pushPose();
            g.pose().translate(x + s / 2F, y + s / 2F, 0);
            g.pose().scale(px, px, 1F);
            g.drawString(mc.font, l, -mc.font.width(l) / 2, -4, color, false);
            g.pose().popPose();
            return;
        }
        for (int r = 0; r < rows.length; r++) {
            String row = rows[r];
            int run = -1;
            for (int c = 0; c <= row.length(); c++) {
                boolean on = c < row.length() && row.charAt(c) == '#';
                if (on && run < 0) run = c;
                if (!on && run >= 0) {
                    g.fill(x + run * px, y + r * px, x + c * px, y + (r + 1) * px, color);
                    run = -1;
                }
            }
        }
    }

    /** Pictogramme avec un léger halo (comme le texte du terminal). */
    private void glowGlyph(GuiGraphics g, String kind, int x, int y, int px, int color) {
        int ga = (int) ((color >>> 24) * 0.16F);
        if (ga >= 6) {
            int glow = (ga << 24) | (color & 0xFFFFFF);
            glyph(g, kind, x - 1, y, px, glow);
            glyph(g, kind, x + 1, y, px, glow);
        }
        glyph(g, kind, x, y, px, color);
    }

    /** Bureau du PC de faction : même écran sombre que la connexion, nom de la faction en filigrane, invite en bas. */
    private void terminalDesk(GuiGraphics g, long now) {
        terminalBg(g);
        float da = ease((now - deskAt) / 500F);
        com.google.gson.JsonObject acc = account();
        String faction = acc != null && acc.has("faction") ? acc.get("faction").getAsString() : "";
        if (faction.isEmpty()) faction = "SECTEUR 07";
        faction = faction.toUpperCase(java.util.Locale.ROOT);
        // Filigrane en bas à droite (ne gêne pas les icônes, souvent en haut à gauche).
        int fw = font.width(faction) * 2;
        int fx = SW - 22 - fw, fy = DESK_H - 50;
        g.pose().pushPose();
        g.pose().translate(fx, fy, 0);
        g.pose().scale(2F, 2F, 1F);
        // À la couleur de la faction.
        int couleur = acc != null && acc.has("creee") && acc.get("creee").getAsBoolean() ? lisible(acc.get("factionCouleur").getAsInt()) : 0;
        mono(g, faction, 0, 0, couleur == 0 ? Ui.alpha(PHOS, 0.12F * da) : Ui.alpha(couleur, 0.75F * da));
        g.pose().popPose();
        String sub = adminPc ? "ADMINISTRATION · TERMINAL RELIÉ AU GÉNÉRATEUR" : "TERMINAL RELIÉ AU GÉNÉRATEUR";
        mono(g, sub, SW - 22 - font.width(sub), fy + 20, Ui.alpha(PHOS_DIM, 0.5F * da));
        // Invite de commande qui clignote.
        String who = acc != null && acc.has("pseudo") ? acc.get("pseudo").getAsString().toUpperCase(java.util.Locale.ROOT) : "SESSION";
        String prompt = "C:\\" + who + ">";
        mono(g, prompt, 14, DESK_H - 16, Ui.alpha(PHOS_DIM, 0.75F * da));
        if ((now / 530) % 2 == 0) {
            int cx = 14 + font.width(prompt) + 2;
            g.fill(cx, DESK_H - 15, cx + 5, DESK_H - 8, Ui.alpha(PHOS_DIM, 0.75F * da));
        }
        // Mise en route : une ligne claire descend une fois sur l'écran.
        if (now - deskAt < 700) {
            int ly = (int) ((now - deskAt) / 700F * DESK_H);
            g.fill(0, ly, SW, ly + 2, Ui.alpha(PHOS_HI, 0.18F));
            g.fill(0, ly + 2, SW, DESK_H, Ui.alpha(PHOS_DARK, 0.55F));
        }
    }

    /** Icône du bureau sur le PC de faction : pictogramme vert, nom en dessous, cadre au survol. */
    private void terminalIcon(GuiGraphics g, Item it, long now, boolean dragging, boolean hov) {
        int x = it.x, y = it.y, w = LaptopData.CELL_W, h = LaptopData.CELL_H;
        long start = appearAt.getOrDefault(it.id, 0L);
        // Apparition : l'icône « s'allume » d'un coup après un court délai (pas de rebond).
        float on = now < start ? 0F : Mth.clamp((now - start) / 120F, 0F, 1F);
        if (hov || dragId == it.id) {
            g.fill(x, y, x + w, y + h, dragging ? 0x30A6CF9C : 0x1CA6CF9C);
            outline(g, x, y, w, h, 0x905F7F59);
        }
        if (on > 0.01F) {
            int col = Ui.alpha(PHOS, on);
            glowGlyph(g, it.kind, x + (w - 24) / 2, y + 3, 2, col);
            String name = fit(label(it).toUpperCase(java.util.Locale.ROOT), w - 2, 0);
            textC(g, name, x + w / 2, y + 31, Ui.alpha(hov ? PHOS_HI : PHOS & 0xFFFFFF, Math.max(0.05F, on)), 0, false);
        }
        hits.add(new Hit(x, y, w, h, HitKind.ICON, null, it.id, null));
    }

    /** Case carrée de la barre (pictogramme) : s'inverse au survol, comme le bouton [ CONNEXION ]. */
    private boolean termCell(GuiGraphics g, int x, int y, int size, String kind, boolean active, Runnable action) {
        boolean hov = over(x, y, size, size);
        if (hov) g.fill(x, y, x + size, y + size, PHOS);
        else outline(g, x, y, size, size, active ? 0xC0A6CF9C : 0x605F7F59);
        glyph(g, kind, x + (size - 12) / 2, y + (size - 12) / 2, 1, hov ? PHOS_BG : active ? PHOS : 0xFF8FB386);
        if (active && !hov) g.fill(x + 3, y + size - 2, x + size - 3, y + size - 1, PHOS);
        hit(x, y, size, size, HitKind.CLICK, action);
        return hov;
    }

    /** Barre du bas du PC de faction : cases carrées, compte, grade et heure en caractères de terminal. */
    private void terminalTaskbar(GuiGraphics g) {
        int y = SH - BAR;
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        g.fill(0, y, SW, SH, 0xF5050806);
        g.fill(0, y, SW, y + 1, 0x905F7F59);
        g.fill(0, y + 2, SW, y + 3, 0x305F7F59);
        hit(0, y, SW, BAR, HitKind.BLOCK, null);
        int cy = y + 6, size = 18, bx = 6;
        termCell(g, bx, cy, size, "plus", menu != null, () -> menu = menu == null ? new int[] {30, DESK_H - 60} : null);
        g.fill(bx + size + 5, cy + 2, bx + size + 6, cy + size - 2, 0x605F7F59);
        String[] all = {"explorer", "generateur", "gestion", "document", "immobilier", "administration", "parametres"};
        int qx = bx + size + 11;
        for (String k : all) {
            if (!allowed(k) || (k.equals("administration") && !adminPc)) continue;
            boolean open = win != null && win.kind.equals(k);
            termCell(g, qx, cy, size, k, open, () -> openKind(k));
            qx += size + 4;
        }
        // À droite : [ARRÊT]  HH:MM  PSEUDO [GRADE]
        int rx = SW - 6 - size;
        termCell(g, rx, cy, size, "alim", false, this::powerOff);
        String time = clock();
        rx -= 8 + font.width(time);
        mono(g, time, rx, cy + 5, PHOS);
        com.google.gson.JsonObject acc = account();
        if (acc != null && acc.has("pseudo")) {
            String grade = "[" + acc.get("grade").getAsString().toUpperCase(java.util.Locale.ROOT) + "]";
            int gc = acc.get("gradeCouleur").getAsInt();
            rx -= 10 + font.width(grade);
            g.fill(rx - 4, cy + 3, rx - 3, cy + 15, 0x605F7F59);
            mono(g, grade, rx, cy + 5, lisible(gc));
            String who = acc.get("pseudo").getAsString().toUpperCase(java.util.Locale.ROOT);
            int maxW = Math.max(30, rx - 8 - qx - 6);
            while (who.length() > 1 && font.width(who) > maxW) who = who.substring(0, who.length() - 1);
            rx -= 6 + font.width(who);
            mono(g, who, rx, cy + 5, PHOS_DIM);
        }
        g.pose().popPose();
    }

    /** Menu du clic droit sur le PC de faction : boîte à double trait, ligne inversée au survol. */
    private void terminalMenu(GuiGraphics g, int x, int y, String[][] rows, Runnable[] actions, int id) {
        int w = 116, h = 6 + rows.length * 16;
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        g.fill(x + 3, y + 3, x + w + 3, y + h + 3, 0x80000000);
        g.fill(x, y, x + w, y + h, 0xF5070B08);
        outline(g, x, y, w, h, 0xC05F7F59);
        outline(g, x + 2, y + 2, w - 4, h - 4, 0x305F7F59);
        for (int k = 0; k < rows.length; k++) {
            int ry = y + 3 + k * 16;
            boolean hov = over(x + 3, ry, w - 6, 16);
            boolean danger = rows[k][1].equals("Supprimer");
            int fg = hov ? PHOS_BG : danger ? AMBER : PHOS;
            if (hov) g.fill(x + 3, ry, x + w - 3, ry + 16, danger ? AMBER : PHOS);
            glyph(g, rows[k][0], x + 6, ry + 2, 1, fg);
            mono(g, rows[k][1].toUpperCase(java.util.Locale.ROOT), x + 22, ry + 4, fg);
            hits.add(new Hit(x + 3, ry, w - 6, 16, HitKind.CLICK, actions[k], id, null));
        }
        g.pose().popPose();
    }

    /** Cadre d'une fenêtre sur le PC de faction : bord à double trait, titre en capitales, [X] pour fermer. */
    private void terminalWindowFrame(GuiGraphics g, Item it, int x, int y, int w, int h, String title) {
        g.fill(x + 4, y + 4, x + w + 4, y + h + 4, 0x70000000);
        g.fill(x, y, x + w, y + h, TERM_WIN);
        hit(x, y, w, h, HitKind.BLOCK, null);
        g.fill(x + 1, y + 1, x + w - 1, y + 23, 0xFF101A12);
        g.fill(x + 1, y + 23, x + w - 1, y + 24, 0xA05F7F59);
        hit(x, y, w - 24, 24, HitKind.TITLE, null);
        glyph(g, it.kind, x + 7, y + 6, 1, PHOS);
        String t = title.toUpperCase(java.util.Locale.ROOT);
        while (t.length() > 1 && font.width(t) > w - 70) t = t.substring(0, t.length() - 1);
        mono(g, t, x + 24, y + 8, PHOS);
        // Trait qui prolonge le titre, façon vieille interface en caractères.
        int lx = x + 24 + font.width(t) + 6;
        if (lx < x + w - 34) {
            g.fill(lx, y + 11, x + w - 34, y + 12, 0x605F7F59);
            g.fill(lx, y + 13, x + w - 34, y + 14, 0x305F7F59);
        }
        String close = "[X]";
        int cw = font.width(close) + 6, cx = x + w - cw - 4;
        boolean hov = over(cx, y + 5, cw, 14);
        if (hov) g.fill(cx, y + 5, cx + cw, y + 19, AMBER);
        mono(g, close, cx + 3, y + 8, hov ? PHOS_BG : PHOS_DIM);
        hit(cx, y + 5, cw, 14, HitKind.CLICK, this::closeWin);
    }

    // --- Bureau ------------------------------------------------------------------------------

    private void renderDesktop(GuiGraphics g, LaptopData d, long now) {
        if (terminal) {
            terminalDesk(g, now);
        } else {
            float da = ease((now - deskAt) / 600F);
            g.pose().pushPose();
            scaled(g, SW / 2F, SH / 2F, 1.05F - 0.05F * da);
            wallpaper(g, d);
            g.pose().popPose();
        }
        hit(0, 0, SW, DESK_H, HitKind.DESK, null);

        // Icônes (celle qu'on déplace en dernier, au-dessus des autres).
        Item dragged = null;
        for (Item it : d.items) {
            if (!it.onDesk() || !allowed(it.kind)) continue;
            if (!known.contains(it.id)) {
                known.add(it.id);
                appearAt.put(it.id, now);
            }
            if (it.id == dragId && dragMoved) {
                dragged = it;
                continue;
            }
            desktopIcon(g, it, now, false);
        }
        Item target = dragged == null ? null : dropTarget(d, dragged);
        if (target != null && target.onDesk() && !(win != null && win.item == target.id && over(win.x, win.y, win.w, win.h))) {
            // Le dossier (ou la corbeille) qui va recevoir l'icône s'éclaire.
            if (terminal) {
                g.fill(target.x, target.y, target.x + LaptopData.CELL_W, target.y + LaptopData.CELL_H, 0x40A6CF9C);
                outline(g, target.x - 1, target.y - 1, LaptopData.CELL_W + 2, LaptopData.CELL_H + 2, PHOS);
            } else {
                Ui.smoothRound(g, target.x - 2, target.y - 2, LaptopData.CELL_W + 4, LaptopData.CELL_H + 4, 8, 0xB0FFFFFF);
                Ui.smoothRound(g, target.x, target.y, LaptopData.CELL_W, LaptopData.CELL_H, 6, 0xFF3D8BD9);
            }
            desktopIcon(g, target, now, false);
        }

        if (win != null) renderWindow(g, d, now);
        if (win != null && target != null && target.id == win.item && over(win.x, win.y, win.w, win.h)) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 120);
            int oc = terminal ? PHOS : 0xFF3D8BD9;
            outline(g, win.x - 1, win.y - 1, win.w + 2, win.h + 2, oc);
            outline(g, win.x, win.y, win.w, win.h, oc);
            g.pose().popPose();
        }
        if (dragged != null) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 150);
            desktopIcon(g, dragged, now, true);
            g.pose().popPose();
        }
        if (menu != null) renderMenu(g, now);
        if (itemMenu != null) renderItemMenu(g, d);
        renderTaskbar(g, d);
    }

    private static String label(Item it) {
        String[] app = LaptopData.storeApp(it.kind);
        return app != null ? app[1] : it.name;
    }

    private void desktopIcon(GuiGraphics g, Item it, long now, boolean dragging) {
        int x = it.x, y = it.y;
        long start = appearAt.getOrDefault(it.id, 0L);
        float p = now < start ? 0F : pop((now - start) / 450F);
        boolean hov = !dragging && dragId < 0 && over(x, y, LaptopData.CELL_W, LaptopData.CELL_H) && win == null
                || dragging;
        if (terminal) {
            terminalIcon(g, it, now, dragging, hov);
            return;
        }
        if (hov || (dragId == it.id)) Ui.smoothRound(g, x, y, LaptopData.CELL_W, LaptopData.CELL_H, 6, dragging ? 0x38FFFFFF : 0x29FFFFFF);
        if (p > 0.01F) {
            g.pose().pushPose();
            scaled(g, x + 23, y + 17, Math.max(0.01F, p));
            iconAlpha(g, it.kind, x + 9, y + 3, 28, Math.min(1F, p));
            g.pose().popPose();
            String name = fit(label(it), LaptopData.CELL_W - 2, 0);
            textC(g, name, x + LaptopData.CELL_W / 2, y + 33, Ui.alpha(0xFFFFFF, Math.min(1F, p)), 0, true);
        }
        hits.add(new Hit(x, y, LaptopData.CELL_W, LaptopData.CELL_H, HitKind.ICON, null, it.id, null));
    }

    private void renderMenu(GuiGraphics g, long now) {
        if (terminal) {
            int x = Math.min(menu[0], SW - 120), y = Math.min(menu[1], DESK_H - 42);
            terminalMenu(g, x, y, new String[][] {{"dossier", "Nouveau dossier"}, {"note", "Nouvelle note"}},
                    new Runnable[] {() -> create("dossier"), () -> create("note")}, 7);
            return;
        }
        int w = 100, h = 50;
        int x = Math.min(menu[0], SW - w - 4), y = Math.min(menu[1], DESK_H - h - 4);
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        Ui.smoothRound(g, x + 1, y + 3, w, h, 7, 0x40000000);
        Ui.smoothRound(g, x, y, w, h, 7, PAPER);
        String[][] rows = {{"dossier", "Nouveau dossier"}, {"note", "Nouvelle note"}};
        for (int k = 0; k < 2; k++) {
            int ry = y + 3 + k * 22;
            if (over(x + 3, ry, w - 6, 22)) Ui.smoothRound(g, x + 3, ry, w - 6, 22, 5, BAR_BG);
            icon(g, rows[k][0], x + 8, ry + 5, 12);
            text(g, rows[k][1], x + 25, ry + 8, INK, 1, false);
            final String kind = rows[k][0];
            hits.add(new Hit(x + 3, ry, w - 6, 22, HitKind.CLICK, () -> create(kind), 7, null));
        }
        g.pose().popPose();
    }

    /** Terminal : petit menu « Supprimer » sur une note ou un dossier (pas de corbeille sur ces machines). */
    private void renderItemMenu(GuiGraphics g, LaptopData d) {
        Item it = d.get(itemMenu[0]);
        if (it == null) {
            itemMenu = null;
            return;
        }
        int w = 100, h = 28;
        int x = Math.min(itemMenu[1], SW - w - 4), y = Math.min(itemMenu[2], DESK_H - h - 4);
        int id = it.id;
        Runnable delete = () -> {
            LaptopData data = data();
            if (data != null) {
                // Disparaît tout de suite ici ; le serveur efface aussi ce qu'il contient.
                java.util.Set<Integer> gone = new HashSet<>();
                gone.add(id);
                boolean grew = true;
                while (grew) {
                    grew = false;
                    for (Item i : data.items) if (!gone.contains(i.id) && gone.contains(i.parent)) grew = gone.add(i.id);
                }
                data.items.removeIf(i -> gone.contains(i.id));
                if (win != null && gone.contains(win.item)) closeWin();
            }
            send(LaptopNetwork.DELETE, id, 0, 0, 0, "", "");
            itemMenu = null;
        };
        if (terminal) {
            terminalMenu(g, Math.min(itemMenu[1], SW - 120), Math.min(itemMenu[2], DESK_H - 26),
                    new String[][] {{"corbeille", "Supprimer"}}, new Runnable[] {delete}, 8);
            return;
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        Ui.smoothRound(g, x + 1, y + 3, w, h, 7, 0x40000000);
        Ui.smoothRound(g, x, y, w, h, 7, PAPER);
        int ry = y + 3;
        if (over(x + 3, ry, w - 6, 22)) Ui.smoothRound(g, x + 3, ry, w - 6, 22, 5, BAR_BG);
        icon(g, "corbeille", x + 8, ry + 5, 12);
        text(g, "Supprimer", x + 25, ry + 8, 0xFFB3261E, 1, false);
        hits.add(new Hit(x + 3, ry, w - 6, 22, HitKind.CLICK, delete, 8, null));
        g.pose().popPose();
    }

    private void renderTaskbar(GuiGraphics g, LaptopData d) {
        if (terminal) {
            terminalTaskbar(g);
            return;
        }
        int y = SH - BAR;
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        g.fill(0, y, SW, SH, 0xD10A0F18);
        hit(0, y, SW, BAR, HitKind.BLOCK, null);
        int bx = 5;
        Ui.smoothRound(g, bx, y + 4, 20, 20, 5, over(bx, y + 4, 20, 20) ? brighten(BLUE) : BLUE);
        icon(g, "plus", bx + 5, y + 9, 10);
        hits.add(new Hit(bx, y + 4, 20, 20, HitKind.CLICK, () -> menu = menu == null ? new int[] {30, DESK_H - 60} : null, 7, null));
        g.fill(bx + 26, y + 8, bx + 27, y + 20, 0x2EFFFFFF);
        String[] all = terminal ? new String[] {"explorer", "generateur", "gestion", "document", "immobilier", "administration", "parametres"} : new String[] {"explorer", "boutique", "parametres"};
        List<String> ql = new ArrayList<>();
        for (String k : all) if (allowed(k) && (!k.equals("administration") || adminPc)) ql.add(k);
        String[] quick = ql.toArray(new String[0]);
        for (int k = 0; k < quick.length; k++) {
            int qx = bx + 32 + k * 22;
            if (over(qx, y + 4, 20, 20)) Ui.smoothRound(g, qx, y + 4, 20, 20, 5, 0x24FFFFFF);
            icon(g, quick[k], qx + 4, y + 8, 12);
            final String kind = quick[k];
            hit(qx, y + 4, 20, 20, HitKind.CLICK, () -> openKind(kind));
        }
        String time = clock();
        text(g, time, SW - 34 - width(time, 1) - 6, y + 11, 0xFFE8EEF6, 1, false);
        // PC de faction : compte connecté et son grade.
        com.google.gson.JsonObject acc = terminal ? account() : null;
        if (acc != null && acc.has("pseudo")) {
            String who = acc.get("pseudo").getAsString(), grade = acc.get("grade").getAsString();
            int gx = SW - 34 - width(time, 1) - 18;
            int gw = width(grade, 0) + 10;
            gx -= gw;
            Ui.smoothRound(g, gx, y + 8, gw, 12, 5, 0xFF000000 | acc.get("gradeCouleur").getAsInt());
            text(g, grade, gx + 5, y + 10, 0xFF101418, 0, false);
            text(g, who, gx - 6 - width(who, 1), y + 11, 0xFFE8EEF6, 1, false);
        }
        powerButton(g, SW - 26, y + 4, 20);
        g.pose().popPose();
    }

    // --- Fenêtres -----------------------------------------------------------------------------

    private void renderWindow(GuiGraphics g, LaptopData d, long now) {
        Item it = d.get(win.item);
        if (it == null || it.trashed && !win.kind.equals("corbeille")) {
            win = null;
            return;
        }
        // La fenêtre reste toujours dans l'écran du PC.
        win.w = Math.min(win.w, SW);
        win.h = Math.min(win.h, DESK_H);
        win.x = Mth.clamp(win.x, 0, SW - win.w);
        win.y = Mth.clamp(win.y, 0, DESK_H - win.h);
        float p = ease((now - win.openedAt) / 220F);
        g.pose().pushPose();
        g.pose().translate(0, 0, 100);
        g.pose().translate(0, (1F - p) * 5F, 0);
        scaled(g, win.x + win.w / 2F, win.y + win.h / 2F, 0.94F + 0.06F * p);
        int x = win.x, y = win.y, w = win.w, h = win.h;
        String title = switch (win.kind) {
            case "explorer" -> "Dossiers";
            case "corbeille" -> "Corbeille";
            case "parametres" -> "Paramètres";
            case "boutique" -> "Boutique";
            default -> label(it);
        };
        if (terminal) {
            terminalWindowFrame(g, it, x, y, w, h, title);
        } else {
            Ui.smoothRound(g, x - 2, y + 2, w + 4, h + 4, 9, 0x40000000);
            Ui.smoothRound(g, x, y, w, h, 7, PAPER);
            hit(x, y, w, h, HitKind.BLOCK, null);
            // Barre de titre (on la tient pour déplacer la fenêtre).
            Ui.smoothRound(g, x, y, w, 24, 7, BAR_BG);
            g.fill(x, y + 12, x + w, y + 24, BAR_BG);
            hit(x, y, w - 24, 24, HitKind.TITLE, null);
            icon(g, it.kind, x + 7, y + 5, 14);
            text(g, fit(title, w - 60, 1), x + 26, y + 9, INK, 1, false);
            int cx = x + w - 22;
            if (over(cx, y + 2, 20, 20)) Ui.smoothRound(g, cx, y + 2, 20, 20, 5, 0xFFD3DAE2);
            icon(g, "fermer", cx + 5, y + 7, 10);
            hit(cx, y + 2, 20, 20, HitKind.CLICK, this::closeWin);
        }
        // PC de faction : le contenu des applis (pensé clair et arrondi) passe au vert phosphore, coins carrés.
        boolean phosphor = terminal && phosG != null;
        if (phosphor) {
            phosG.remap = LaptopScreen::phos;
            Ui.tint = LaptopScreen::phos;
            Ui.square = true;
        }
        try {
            int bx = x + 9, by = y + 32, bw = w - 18, bh = h - 40;
            switch (win.kind) {
                case "dossier" -> rows(g, d, children(d, it.id), bx, by, bw, bh, "Sur le bureau",
                        "Dossier vide. Glisse une icône du bureau sur ce dossier pour la ranger ici.", this::toDesk);
                case "explorer" -> rows(g, d, folders(d), bx, by, bw, bh, "Sur le bureau",
                        "Aucun dossier. Fais un clic droit sur le bureau pour en créer un.", this::toDesk);
                case "corbeille" -> rows(g, d, trash(d), bx, by, bw, bh, "Restaurer", "La corbeille est vide.", this::restore);
                case "note" -> renderNote(g, bx, by, bw, bh);
                case "parametres" -> renderSettings(g, d, bx, by, bw, bh);
                case "boutique" -> renderStore(g, d, x, y + 24, w, h - 24, now);
                case "emploi" -> {
                    if (emploi == null) emploi = new EmbaucheApp(this);
                    emploi.render(g, x, y + 24, w, h - 24, now);
                }
                case "empilo", "plume" -> {
                    if (jeu == null) jeu = PcJeu.create(this, win.kind);
                    jeu.render(g, x, y + 24, w, h - 24, now);
                }
                case "calculatrice" -> renderCalc(g, bx, y + 30, bw, h - 38);
                case "generateur" -> {
                    if (generatorApp == null) generatorApp = new GeneratorApp(this, pos);
                    generatorApp.render(g, x, y + 24, w, h - 24, now);
                }
                case "administration" -> {
                    if (adminApp == null) adminApp = new FactionAdminApp(this, pos);
                    adminApp.render(g, x, y + 24, w, h - 24, now);
                }
                case "immobilier" -> {
                    if (immoApp == null) immoApp = new ImmobilierApp(this, pos);
                    immoApp.render(g, x, y + 24, w, h - 24, now);
                }
                case "gestion" -> {
                    if (gestionApp == null) gestionApp = new GestionApp(this, pos);
                    gestionApp.render(g, x, y + 24, w, h - 24, now);
                }
                case "document" -> {
                    if (documentApp == null) documentApp = new DocumentApp(this, pos, false);
                    documentApp.render(g, x, y + 24, w, h - 24, now);
                }
                default -> renderApp(g, it, x, y + 24, w, h - 24);
            }
        } finally {
            if (phosphor) {
                phosG.remap = null;
                Ui.tint = null;
                Ui.square = false;
            }
        }
        // Poignées pour agrandir / réduire : bord droit, bord bas, coin.
        hits.add(new Hit(x + w - 4, y + 24, 6, h - 24, HitKind.RESIZE, null, 1, null));
        hits.add(new Hit(x, y + h - 4, w, 6, HitKind.RESIZE, null, 2, null));
        hits.add(new Hit(x + w - 10, y + h - 10, 12, 12, HitKind.RESIZE, null, 3, null));
        g.pose().pushPose();
        g.pose().translate(0, 0, 80);   // au-dessus des caches de la boutique
        int grip = terminal ? (over(x + w - 10, y + h - 10, 12, 12) || winResize > 0 ? PHOS : PHOS_DIM)
                : over(x + w - 10, y + h - 10, 12, 12) || winResize > 0 ? 0xFF5B6B7E : 0xFFAAB4C0;
        if (terminal) {
            outline(g, x, y, w, h, 0xC05F7F59);
            outline(g, x + 2, y + 2, w - 4, h - 4, 0x285F7F59);
        }
        for (int k = 0; k < 3; k++) {
            g.fill(x + w - 4 - k * 3, y + h - 4, x + w - 3 - k * 3, y + h - 3, grip);
            if (k > 0) g.fill(x + w - 4, y + h - 4 - k * 3, x + w - 3, y + h - 3 - k * 3, grip);
        }
        g.fill(x + w - 7, y + h - 7, x + w - 6, y + h - 6, grip);
        g.pose().popPose();
        g.pose().popPose();
    }

    static void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y + 1, x + 1, y + h - 1, color);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    /** Taille minimale d'une fenêtre (largeur, hauteur). */
    private static int[] minSize(String kind) {
        return switch (kind) {
            case "boutique" -> new int[] {200, 150};
            case "emploi" -> new int[] {360, 200};
            case "generateur" -> new int[] {300, 200};
            case "gestion", "document", "administration", "immobilier" -> new int[] {360, 200};
            case "calculatrice" -> new int[] {120, 160};
            case "empilo" -> new int[] {230, 190};
            case "plume" -> new int[] {180, 160};
            case "parametres" -> new int[] {220, 180};
            case "app" -> new int[] {150, 120};
            default -> new int[] {180, 120};
        };
    }

    private static List<Item> children(LaptopData d, int folder) {
        List<Item> out = new ArrayList<>();
        for (Item i : d.items) if (i.parent == folder && !i.trashed) out.add(i);
        return out;
    }

    private static List<Item> folders(LaptopData d) {
        List<Item> out = new ArrayList<>();
        for (Item i : d.items) if (i.kind.equals("dossier") && !i.trashed) out.add(i);
        return out;
    }

    private static List<Item> trash(LaptopData d) {
        List<Item> out = new ArrayList<>();
        for (Item i : d.items) if (i.trashed) out.add(i);
        return out;
    }

    private interface ItemAction {
        void run(Item it);
    }

    private void rows(GuiGraphics g, LaptopData d, List<Item> list, int x, int y, int w, int h, String actionLabel, String empty,
                      ItemAction action) {
        if (list.isEmpty()) {
            List<FormattedCharSequence> lines = wrap(empty, w - 30, 0);
            int ty = y + h / 2 - lines.size() * 9 / 2;
            for (FormattedCharSequence l : lines) {
                g.drawString(font, l, x + w / 2 - font.width(l) / 2, ty, MUTED_INK, false);
                ty += 9;
            }
            return;
        }
        int rowH = 22, gap = 4, visible = Math.max(1, (h + gap) / (rowH + gap));
        win.scroll = Math.min(win.scroll, Math.max(0, list.size() - visible));
        for (int k = 0; k < visible && k + win.scroll < list.size(); k++) {
            Item it = list.get(k + win.scroll);
            int ry = y + k * (rowH + gap);
            Ui.smoothRound(g, x, ry, w, rowH, 5, over(x, ry, w, rowH) ? 0xFFEEF2F6 : WHITE);
            icon(g, it.kind, x + 5, ry + 4, 14);
            int aw = width(actionLabel, 1) + 12, ow = width("Ouvrir", 1) + 12;
            text(g, fit(label(it), w - aw - ow - 40, 0), x + 25, ry + 8, INK, 0, false);
            boolean showAction = !actionLabel.equals("Sur le bureau") || it.parent >= 0;
            int ax = x + w - aw - 4;
            if (showAction) smallButton(g, ax, ry + 3, aw, 16, actionLabel, () -> action.run(it));
            if (!it.trashed) smallButton(g, (showAction ? ax : x + w - 4) - ow - 4, ry + 3, ow, 16, "Ouvrir", () -> openItem(it));
        }
        if (list.size() > visible) scrollbar(g, x + w + 3, y, h, list.size(), visible);
    }

    void smallButton(GuiGraphics g, int x, int y, int w, int h, String label, Runnable action) {
        Ui.smoothRound(g, x, y, w, h, 4, over(x, y, w, h) ? 0xFFD3DAE2 : BAR_BG);
        textC(g, label, x + w / 2, y + (h - 7) / 2, INK, 1, false);
        hit(x, y, w, h, HitKind.CLICK, action);
    }

    private void scrollbar(GuiGraphics g, int x, int y, int h, int total, int visible) {
        int maxScroll = Math.max(1, total - visible);
        int th = Math.max(12, h * visible / total);
        int ty = y + (h - th) * Math.min(win.scroll, maxScroll) / maxScroll;
        Ui.smoothRound(g, x, y, 3, h, 1, 0x1A2B3440);
        Ui.smoothRound(g, x, ty, 3, th, 1, 0x662B3440);
    }

    private void renderNote(GuiGraphics g, int x, int y, int w, int h) {
        text(g, "Titre", x, y - 2, MUTED_INK, 0, false);
        field(g, noteTitle, x, y + 8, w, 20, false, false);
        text(g, "Note", x, y + 34, MUTED_INK, 0, false);
        int ty = y + 44;
        Ui.smoothRound(g, x, ty, w, h - 44, 6, 0xFFE8D47A);
        field(g, noteText, x, ty, w, h - 44, false, false);
    }

    private void renderSettings(GuiGraphics g, LaptopData d, int x, int y, int w, int h) {
        // PC de faction : pas de fond d'écran à choisir, seulement le code du compte.
        if (terminal) {
            renderPasswordBox(g, d, x, y - 2, w);
            return;
        }
        renderWallpaperChoice(g, d, x, y, w);
        renderPasswordBox(g, d, x, y + 54, w);
    }

    private void renderWallpaperChoice(GuiGraphics g, LaptopData d, int x, int y, int w) {
        Ui.smoothRound(g, x, y - 2, w, 50, 6, WHITE);
        text(g, "Fond d’écran", x + 8, y + 5, INK, 1, false);
        text(g, fit("Auto suit le jour et la nuit. Pour ce PC seulement.", w - 16, 0), x + 8, y + 16, MUTED_INK, 0, false);
        String[] names = {"Auto", "Jour", "Nuit"};
        int px = x + 8, py = y + 28;
        Ui.smoothRound(g, px, py, 3 * 36 + 4, 16, 5, BAR_BG);
        for (int k = 0; k < 3; k++) {
            int bx = px + 2 + k * 36;
            boolean on = d.wallpaper == k;
            if (on) Ui.smoothRound(g, bx, py + 2, 36, 12, 4, WHITE);
            else if (over(bx, py + 2, 36, 12)) Ui.smoothRound(g, bx, py + 2, 36, 12, 4, 0x80FFFFFF);
            textC(g, names[k], bx + 18, py + 5, INK, on ? 1 : 0, false);
            final int mode = k;
            hit(bx, py + 2, 36, 12, HitKind.CLICK, () -> {
                d.wallpaper = mode;
                send(LaptopNetwork.WALLPAPER, 0, mode, 0, 0, "", "");
            });
        }
    }

    private void renderPasswordBox(GuiGraphics g, LaptopData d, int x, int y2, int w) {
        Ui.smoothRound(g, x, y2, w, 64, 6, WHITE);
        text(g, terminal ? "Code de mon compte" : "Mot de passe", x + 8, y2 + 7, INK, 1, false);
        text(g, fit(terminal ? "Change le code de ton compte de faction (3 caractères min.)."
                : d.hasPassword ? "Demandé à chaque connexion. Laisse vide pour le retirer."
                : "Aucun mot de passe. Écris-en un pour protéger ce PC.", w - 16, 0), x + 8, y2 + 18, MUTED_INK, 0, false);
        field(g, newPass, x + 8, y2 + 34, w - 96, 20, false, false);
        button(g, x + w - 84, y2 + 34, 76, 20, "Enregistrer", BLUE, WHITE, this::savePassword);
        if (!settingsMsg.isEmpty()) text(g, settingsMsg, x + 2, y2 + 70, settingsMsg.startsWith("Au") ? 0xFFD9443C : 0xFF1E8F5A, 1, false);
    }

    private void renderApp(GuiGraphics g, Item it, int x, int y, int w, int h) {
        float p = ease((Util.getMillis() - win.openedAt) / 300F);
        int cy = y + h / 2 - 34 + Math.round((1F - p) * 4);
        icon(g, it.kind, x + w / 2 - 20, cy, 40);
        textC(g, label(it), x + w / 2, cy + 48, INK, 2, false);
        textC(g, "Cette appli arrive bientôt.", x + w / 2, cy + 61, MUTED_INK, 0, false);
    }

    private void renderCalc(GuiGraphics g, int x, int y, int w, int h) {
        Ui.smoothRound(g, x, y, 28, 32, 6, over(x, y, 28, 32) ? 0xFFD3DAE2 : BAR_BG);
        textC(g, "C", x + 14, y + 12, INK, 2, false);
        hit(x, y, 28, 32, HitKind.CLICK, () -> calcPress("C"));
        Ui.smoothRound(g, x + 32, y, w - 32, 32, 6, INK);
        String shown = fit(calc, w - 44, 3);
        text(g, shown, x + w - 6 - width(shown, 3), y + 11, WHITE, 3, false);
        String[] keys = {"7", "8", "9", "÷", "4", "5", "6", "×", "1", "2", "3", "−", "0", ",", "=", "+"};
        int gap = 4, kw = (w - 3 * gap) / 4, ky0 = y + 36, kh = (h - 36 - 3 * gap) / 4;
        for (int k = 0; k < 16; k++) {
            int kx = x + (k % 4) * (kw + gap), ky = ky0 + (k / 4) * (kh + gap);
            String key = keys[k];
            boolean op = "÷×−+".contains(key);
            int bg = op ? BLUE : key.equals("=") ? INK : WHITE;
            int fg = op || key.equals("=") ? WHITE : INK;
            Ui.smoothRound(g, kx, ky, kw, kh, 6, over(kx, ky, kw, kh) ? (bg == WHITE ? 0xFFEEF2F6 : brighten(bg)) : bg);
            textC(g, key, kx + kw / 2, ky + kh / 2 - 4, fg, 2, false);
            hit(kx, ky, kw, kh, HitKind.CLICK, () -> calcPress(key));
        }
    }

    // --- Boutique ------------------------------------------------------------------------------

    private void renderStore(GuiGraphics g, LaptopData d, int x, int y, int w, int h, long now) {
        List<String[]> apps = new ArrayList<>();
        String q = search.value.strip().toLowerCase();
        for (String[] a : LaptopData.STORE) if ((a[1] + " " + a[2]).toLowerCase().contains(q)) apps.add(a);
        int gx = x + 10, gy = y + 36, gap = 5, cols = Mth.clamp((w - 20 + gap) / (100 + gap), 1, 4);
        int cw = (w - 20 - (cols - 1) * gap) / cols, chh = 78;
        int totalRows = (apps.size() + cols - 1) / cols;
        // Liste qui défile au pixel près : on dessine toutes les cartes décalées, puis on cache ce qui dépasse.
        int areaTop = gy, areaH = Math.max(20, y + h - 15 - gy), areaBottom = areaTop + areaH;
        int contentH = Math.max(0, totalRows * (chh + gap) - gap) + 4;
        int maxPx = Math.max(0, contentH - areaH);
        win.px = Mth.clamp(win.px, 0, maxPx);
        long t = Util.getMillis();
        float dt = win.lastFrame == 0 ? 1F : Math.min(0.1F, (t - win.lastFrame) / 1000F);
        win.lastFrame = t;
        win.shown += (win.px - win.shown) * Math.min(1F, dt * 16F);
        if (Math.abs(win.px - win.shown) < 0.3) win.shown = win.px;
        win.shown = Mth.clamp(win.shown, 0, maxPx);
        storeArea = new int[] {gx, areaTop, w - 20, areaH, contentH, maxPx};
        if (apps.isEmpty()) {
            textC(g, "Aucune appli ne correspond.", x + w / 2, gy + 40, MUTED_INK, 0, false);
            return;
        }
        int off = (int) Math.round(win.shown);
        int firstHit = hits.size();
        // Les cartes ne dépassent jamais de la liste (ni sur la barre des tâches).
        clipBegin(g, x, areaTop, x + w, areaBottom);
        for (int k = 0; k < apps.size(); k++) {
            int r = k / cols, col = k % cols;
            int cy = gy + r * (chh + gap) - off;
            if (cy + chh <= areaTop || cy >= areaBottom) continue;
            storeCard(g, d, apps.get(k), gx + col * (cw + gap), cy, cw, chh, now);
        }
        clipEnd(g);
        // Un bouton à moitié caché ne se clique pas.
        for (int k = hits.size() - 1; k >= firstHit; k--) {
            Hit hh = hits.get(k);
            if (hh.y() < areaTop || hh.y() + hh.h() > areaBottom) hits.remove(k);
        }
        // Caches par-dessus (plus haut en z) : bandeau du haut avec le titre et la recherche, bas de la fenêtre.
        g.pose().pushPose();
        g.pose().translate(0, 0, 60);
        g.fill(x, y, x + w, areaTop, PAPER);
        g.fill(x, areaBottom, x + w, y + h - 7, PAPER);
        Ui.smoothRound(g, x, y + h - 14, w, 14, 7, PAPER);
        storeHeader(g, x, y, w);
        if (maxPx > 0) {
            int th = Math.max(14, areaH * areaH / Math.max(1, contentH));
            int ty = areaTop + (int) ((areaH - th) * (win.shown / maxPx));
            Ui.smoothRound(g, x + w - 6, areaTop, 3, areaH, 1, 0x1A2B3440);
            Ui.smoothRound(g, x + w - 6, ty, 3, th, 1, scrollDrag == 2 ? 0x992B3440 : 0x662B3440);
        }
        g.pose().popPose();
    }

    private void storeHeader(GuiGraphics g, int x, int y, int w) {
        text(g, "Applications", x + 12, y + 8, INK, 3, false);
        text(g, "Clique sur Obtenir : l’appli arrive sur le bureau.", x + 12, y + 21, MUTED_INK, 0, false);
        Ui.smoothRound(g, x + w - 118, y + 8, 106, 20, 6, 0xFFCFD6DE);
        field(g, search, x + w - 118, y + 8, 106, 20, false, false);
        if (search.value.isEmpty() && focus != search) {
            // petite loupe devant le texte d'aide
            Ui.smoothRound(g, x + w - 117, y + 9, 104, 18, 5, WHITE);
            icon(g, "loupe", x + w - 112, y + 13, 10);
            text(g, "Rechercher", x + w - 99, y + 14, 0xFF8C99A8, 0, false);
        }
    }

    private void storeCard(GuiGraphics g, LaptopData d, String[] app, int x, int y, int w, int h, long now) {
        String kind = app[0];
        boolean hov = over(x, y, w, h);
        Ui.smoothRound(g, x, y + 1, w, h, 7, hov ? 0x26142035 : 0x10142035);
        Ui.smoothRound(g, x, y, w, h, 7, WHITE);
        icon(g, kind, x + 8, y + 8, 26);
        text(g, fit(app[1], w - 46, 1), x + 40, y + 11, INK, 1, false);
        text(g, fit(app[2], w - 46, 0), x + 40, y + 21, MUTED_INK, 0, false);
        List<FormattedCharSequence> lines = wrap(app[3], w - 16, 0);
        for (int k = 0; k < Math.min(2, lines.size()); k++) g.drawString(font, lines.get(k), x + 8, y + 38 + k * 9, 0xFF3D4856, false);

        Item have = d.find(kind);
        boolean installed = have != null && !have.trashed;
        Long started = downloads.get(kind);
        int bx = x + 8, by = y + h - 19, bw = w - 16, bh = 14;
        if (started != null) {
            long t = now - started;
            int dur = durations.getOrDefault(kind, 2500);
            // Voile + anneau de progression sur l'icône.
            Ui.smoothRound(g, x + 8, y + 8, 26, 26, 7, 0x73101520);
            if (t < dur) {
                float pct = 1F - (1F - t / (float) dur) * (1F - t / (float) dur);
                ring(g, x + 21, y + 21, 9, pct);
                Ui.smoothRound(g, bx, by, bw, bh, 7, 0xFFDFE7F1);
                int fill = Math.round(bw * pct);
                if (fill > 3) Ui.smoothRound(g, bx, by, fill, bh, 7, BLUE);
                int pc = Math.round(pct * 100);
                String lab = pc < 3 ? "En attente…" : pc + " %";
                textC(g, lab, bx + bw / 2, by + 4, pct > 0.55F ? WHITE : INK, 1, false);
            } else {
                ring(g, x + 21, y + 21, 9, 1F);
                Ui.smoothRound(g, bx, by, bw, bh, 7, 0xFFDFE7F1);
                int lw = width("Installation…", 1) + 12;
                spinner(g, bx + bw / 2 - lw / 2 + 3, by + 7, 3, 0x3D8BD9);
                text(g, "Installation…", bx + bw / 2 - lw / 2 + 11, by + 4, INK, 1, false);
            }
        } else if (installed) {
            Ui.smoothRound(g, bx, by, bw, bh, 7, BLUE);
            Ui.smoothRound(g, bx + 1, by + 1, bw - 2, bh - 2, 6, over(bx, by, bw, bh) ? 0xFFEEF4FB : WHITE);
            textC(g, "Ouvrir", bx + bw / 2, by + 4, 0xFF1F5F9E, 1, false);
            hit(bx, by, bw, bh, HitKind.CLICK, () -> openItem(have));
            Ui.smoothRound(g, x + 27, y + 27, 11, 11, 6, WHITE);
            Ui.smoothRound(g, x + 28, y + 28, 9, 9, 5, GREEN);
            icon(g, "coche", x + 29, y + 29, 7);
        } else {
            button(g, bx, by, bw, bh, "Obtenir", BLUE, WHITE, () -> install(kind));
        }
    }

    /** Anneau de progression fait de petits points. */
    private static void ring(GuiGraphics g, int cx, int cy, int r, float pct) {
        int n = 28;
        for (int k = 0; k < n; k++) {
            double a = -Math.PI / 2 + k * 2 * Math.PI / n;
            int x = cx + (int) Math.round(Math.cos(a) * r), y = cy + (int) Math.round(Math.sin(a) * r);
            int color = k < Math.round(pct * n) ? WHITE : 0x4DFFFFFF;
            g.fill(x - 1, y - 1, x + 1, y + 1, color);
        }
    }
}
