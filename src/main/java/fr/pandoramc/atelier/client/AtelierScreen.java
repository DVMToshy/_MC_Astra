package fr.pandoramc.atelier.client;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.armes.Composants;
import fr.pandoramc.armes.Composants.Ingredient;
import fr.pandoramc.armes.Composants.Recette;
import fr.pandoramc.atelier.Atelier;
import fr.pandoramc.atelier.Atelier.Dossier;
import fr.pandoramc.atelier.Demontage;
import fr.pandoramc.atelier.Etapes;
import fr.pandoramc.content.ItemEdits;
import fr.pandoramc.outfit.OutfitPieceItem;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Écran d'une table de craft : le plateau de la table vu du dessus. À gauche, sur un support propre au métier, les recettes du
 * dossier puis les ingrédients de celle choisie ; à droite, l'objet en 3D et le bouton. Tout est placé sur un plan de 448×252
 * (la texture du fond), agrandi d'un bloc à la taille de la fenêtre. L'apparence d'une table = son fond et son {@link Style}.
 */
public class AtelierScreen extends Screen {
    private static final int W = 448, H = 252, X0 = 14, Y0 = 36, X1 = 214, Y1 = 226, XM = 106;
    private static final int[] BOUTON = {270, 198, 127, 21}, BOUTON_TRAVAIL = {160, 225, 127, 21}, OBJET = {262, 62, 142, 118};
    private static final float PAS = 21.5F;

    /** Encre, encre pâle (recettes pas choisies), possédé, manquant, trait de sélection ; {@code pochoir} : titres peints en haut, ou null. */
    private record Style(int encre, int pale, int ok, int manque, int trait, boolean ecran, String[] pochoir, int peinture) {
        Style(int encre, int pale, int ok, int manque, int trait) {
            this(encre, pale, ok, manque, trait, false, null, 0);
        }
    }

    private static final Map<Dossier, Style> STYLES = new EnumMap<>(Map.of(
            Dossier.FORTUNE, new Style(0xFF22160C, 0xFF402A16, 0xFF26541A, 0xFF9C1C10, 0xFF9C1C10),
            Dossier.MUNITIONS, new Style(0xFF241C10, 0xFF68583A, 0xFF2E5C22, 0xFFA02416, 0xFFA02416, false, new String[] {"PLANS", "CHARGEMENT"}, 0xFFCEC8A0),
            Dossier.MENUISIER, new Style(0xFF302014, 0xFF684A2C, 0xFF2C5A22, 0xFFA42414, 0xFFA42414),
            Dossier.COUTURE, new Style(0xFF3A221A, 0xFF7E5C3C, 0xFF30602C, 0xFFA82422, 0xFFA82422),
            Dossier.PHARMACIE, new Style(0xFF1C2846, 0xFF68707E, 0xFF226E3C, 0xFFB02218, 0xFFB02218, false, new String[] {"PRÉPARATIONS", ""}, 0xFF3A8054),
            Dossier.ELECTRONIQUE, new Style(0xFF8CFFB0, 0xFF46A870, 0xFF8CFFB0, 0xFFFF9646, 0xFF8CFFB0, true, null, 0),
            Dossier.MECANICIEN, new Style(0xFFE8F0F6, 0xFF8EACC8, 0xFF96E28C, 0xFFFF9270, 0xFFFFC454),
            Dossier.FORGE, new Style(0xFFECEADE, 0xFFA0A29C, 0xFFA8DC8C, 0xFFFF8C60, 0xFFFFAA46),
            Dossier.DEMONTAGE, new Style(0xFF241A10, 0xFF624A2E, 0xFF285820, 0xFF9E2214, 0xFFB25410)));

    /** Dernière recette regardée de chaque dossier, gardée d'une ouverture à l'autre. */
    private static final Map<Dossier, String> DERNIERE = new HashMap<>();

    /** À partir de tant de recettes, on peut chercher et choisir un rayon. */
    private static final int BEAUCOUP = 14;
    /** Le rayon regardé en dernier dans chaque dossier. */
    private static final Map<Dossier, Rayon> RAYONS = new EnumMap<>(Dossier.class);

    /** Les rayons d'une table qui sait faire beaucoup de choses ; TOUT et PRET ne sont pas des sortes d'objets. */
    private enum Rayon {
        TOUT("Tout"), PRET("Faisable"), HAUTS("Hauts"), BAS("Bas"), CHAUSSURES("Chaussures"), TETES("Têtes"), VISAGES("Visages"), COU("Cou"), GILETS("Gilets"), SACS("Sacs"), MAINS("Mains"),
        MATERIAUX("Matériaux"), ARMES("Armes et outils"), SOINS("Soins"), LUMIERES("Lumières"), MANGER("À manger, à boire"), CUISINE("Cuisine"), MEUBLES("Meubles"), CAMP("Camp"), CULTURE("Culture et eau"),
        BLOCS("Coffres et portes"), MACHINES("Tables et machines"), CASSE("À démonter"), MATERIEL("Autres");

        final String nom;

        Rayon(String nom) {
            this.nom = nom;
        }

        static Rayon de(Recette r) {
            if (!(icone(r.item()).getItem() instanceof OutfitPieceItem p)) return switch (ItemEdits.baseTab(r.item().substring(r.item().indexOf(':') + 1))) {
                case "materiel", "depecage" -> Etapes.coupe(r.item()) ? ARMES : MATERIAUX;
                case "armes" -> ARMES;
                case "medical" -> SOINS;
                case "lumieres" -> LUMIERES;
                case "nourriture", "ingredients", "plats" -> MANGER;
                case "cuisine", "cuisine_meubles" -> CUISINE;
                case "maison", "casino", "enigmes" -> MEUBLES;
                case "camp" -> CAMP;
                case "culture", "eau", "flore" -> CULTURE;
                case "blocs" -> BLOCS;
                case "tables", "labo" -> MACHINES;
                case "recuperation" -> CASSE;
                default -> MATERIEL;
            };
            String e = p.piece().equipement();
            if (e != null) return switch (e) {
                case "cagoule" -> VISAGES;
                case "collier" -> COU;
                case "gilet" -> GILETS;
                case "sac" -> SACS;
                default -> MAINS;
            };
            return switch (p.piece().slot()) {
                case HEAD -> TETES;
                case LEGS -> BAS;
                case FEET -> CHAUSSURES;
                default -> HAUTS;
            };
        }
    }

    private final BlockPos pos;
    private final Dossier dossier;
    private final Style style;
    /** Le niveau de la table, et son nom. */
    private final int niveau;
    private final String nom;
    private final ResourceLocation fond;
    private final Runnable listener = this::recharger;
    /** Toutes celles de la table, puis celles du rayon et de la recherche. */
    private List<Recette> toutes = List.of(), recettes = List.of();
    private Recette recette;
    private List<Rayon> rayons = List.of();
    private String cherche = "";
    private boolean ecrit;
    private int page;

    private float yaw, pitch = 18;
    private boolean rotating, touched, espace;
    /** Mini-jeu en cours, ou null ; puis message du serveur. */
    private Fabrication jeu;
    private Atelier.ResultPayload annonce;
    private long annonceAt, msgAt;
    private String msg = "";
    private boolean msgOk;

    private float k;
    private int x0, y0;

    public AtelierScreen(BlockPos pos, Dossier dossier) {
        super(Component.literal(dossier.nom));
        this.pos = pos;
        this.dossier = dossier;
        this.style = STYLES.get(dossier);
        var bloc = Minecraft.getInstance().level.getBlockState(pos).getBlock();
        this.niveau = Atelier.niveau(bloc);
        this.nom = demontage() ? new ItemStack(bloc).getHoverName().getString() : dossier.nom;
        this.fond = texture(demontage() ? dossier.id() + "_" + niveau : dossier.id());
        recharger();
        Atelier.LISTENERS.add(listener);
    }

    public static void brancher() {
        Atelier.opener = (pos, d) -> Minecraft.getInstance().setScreen(new AtelierScreen(pos, d));
        Atelier.onResult = p -> {
            if (Minecraft.getInstance().screen instanceof AtelierScreen s) s.resultat(p);
        };
        Atelier.onVue = AtelierClient::recevoir;
    }

    private static ResourceLocation texture(String nom) {
        return ResourceLocation.fromNamespaceAndPath("pandoramc", "textures/gui/atelier/" + nom + ".png");
    }

    private void recharger() {
        Recette avant = recette;
        toutes = Atelier.recettes(dossier).stream().filter(r -> !Composants.stack(r.item(), 1).isEmpty())
                // au démontage, ce qui demande une meilleure table reste montré
                .filter(r -> demontage() || Atelier.permis(dossier, r.item(), Minecraft.getInstance().level.getBlockState(pos).getBlock())).toList();
        // d'abord ce que le joueur a sur lui
        if (demontage()) toutes = toutes.stream().sorted(java.util.Comparator.comparing((Recette r) -> !Demontage.permis(r.item(), niveau)).thenComparingInt(r -> Composants.manque(Minecraft.getInstance().player, r))).toList();
        Set<Rayon> la = EnumSet.noneOf(Rayon.class);
        toutes.forEach(r -> la.add(Rayon.de(r)));
        // un seul rayon : pas de choix à faire
        rayons = new ArrayList<>(la.size() < 2 ? List.of() : List.of(Rayon.TOUT, Rayon.PRET));
        if (la.size() > 1) rayons.addAll(la);
        filtrer();
        // un admin vient de changer ou de supprimer la recette en cours
        if (jeu != null && !avant.equals(recette)) arreter();
    }

    private boolean beaucoup() {
        return toutes.size() > BEAUCOUP;
    }

    private Rayon rayon() {
        Rayon r = RAYONS.getOrDefault(dossier, Rayon.TOUT);
        return beaucoup() && rayons.contains(r) ? r : Rayon.TOUT;
    }

    /** Garde les recettes du rayon dont le nom contient tous les mots cherchés, et revient à la dernière regardée si elle y est. */
    private void filtrer() {
        Rayon r = rayon();
        String[] mots = simple(cherche).split(" +");
        recettes = !beaucoup() ? toutes : toutes.stream().filter(q -> r == Rayon.TOUT || (r == Rayon.PRET ? faisable(q) : Rayon.de(q) == r))
                .filter(q -> cherche.isBlank() || Arrays.stream(mots).allMatch(simple(icone(q.item()).getHoverName().getString())::contains)).toList();
        page = 0;
        for (int i = 0; i < recettes.size(); i++) if (recettes.get(i).item().equals(DERNIERE.get(dossier))) page = i;
        recette = recettes.isEmpty() ? null : recettes.get(page);
        touched = false;
    }

    /** Sans majuscules ni accents. */
    private static String simple(String t) {
        return Normalizer.normalize(t, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).strip();
    }

    private void chercher(String t) {
        cherche = t;
        filtrer();
    }

    private void changerRayon(int sens) {
        RAYONS.put(dossier, rayons.get(Math.floorMod(rayons.indexOf(rayon()) + sens, rayons.size())));
        filtrer();
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.0F, 1.0F));
    }

    private boolean demontage() {
        return dossier == Dossier.DEMONTAGE;
    }

    private String annoncer(Atelier.ResultPayload p) {
        return p.ok() ? (demontage() ? "Récupéré : " : "Fabriqué : ") + p.text() : p.text();
    }

    private void resultat(Atelier.ResultPayload p) {
        // l'objet cède sous les yeux du joueur avant de revenir à la liste
        if (demontage() && annonce == null && jeu != null && jeu.metier() instanceof Chantier c && (p.ok() || p.text().startsWith(Demontage.CASSE))) {
            if (p.ok()) c.obtenir(p.text());
            else c.briser();
        }
        // on admire la pièce finie avant de revenir à la liste
        if ((p.ok() || p.text().startsWith(Demontage.CASSE)) && annonce == null && jeu != null && jeu.metier() != null) {
            annonce = p;
            annonceAt = Util.getMillis();
            return;
        }
        annonce = null;
        jeu = null;
        msgOk = p.ok();
        msg = annoncer(p);
        msgAt = Util.getMillis();
    }

    @Override
    protected void init() {
        k = Math.min(1.4F, Math.min((width - 8F) / W, (height - 8F) / H));
        x0 = Math.round((width - W * k) / 2);
        y0 = Math.round((height - H * k) / 2);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        super.removed();
        Atelier.LISTENERS.remove(listener);
        if (jeu != null && minecraft.getConnection() != null) arreter();
    }

    /** Trop loin de la table (poussé, téléporté) : l'écran se ferme. */
    @Override
    public void tick() {
        super.tick();
        if (annonce != null && Util.getMillis() - annonceAt > 1800) resultat(annonce);
        if (minecraft.player != null && (!minecraft.player.isAlive() || minecraft.player.distanceToSqr(pos.getCenter()) > 36)) onClose();
    }

    private boolean pret() {
        return recette != null && faisable(recette);
    }

    /** Le joueur a ce qu'il faut, et la table sait le faire. */
    private boolean faisable(Recette r) {
        return Composants.manque(Minecraft.getInstance().player, r) == 0 && !tropPetite(r);
    }

    /** Il faut une table de désassemblage de niveau supérieur. */
    private boolean tropPetite(Recette r) {
        return demontage() && !Demontage.permis(r.item(), niveau);
    }

    // ---- écriture ----

    private Component texte(String t, boolean grand) {
        ResourceLocation f = ResourceLocation.fromNamespaceAndPath("pandoramc", (style.ecran() ? "atelier_ecran" : "atelier_main") + (grand ? "_grand" : ""));
        return Component.literal(t).withStyle(s -> s.withFont(f));
    }

    /** Écrit centré en hauteur sur {@code cy} ; trop long, le texte rétrécit un peu. Renvoie la largeur. */
    private float ecrire(GuiGraphics g, String t, boolean grand, float x, float cy, float max, float taille, int couleur) {
        Component c = texte(t, grand);
        float w = font.width(c), s = Math.min(taille, max / Math.max(1, w));
        g.pose().pushPose();
        g.pose().translate(x, cy, 0);
        g.pose().scale(s, s, 1);
        g.drawString(font, c, 0, -4, couleur, false);
        g.pose().popPose();
        return w * s;
    }

    /** Un nom sur une ou deux lignes (coupé entre deux mots, au plus équilibré). */
    private List<String> lignes(String t, float max) {
        if (font.width(texte(t, false)) <= max * 1.04F || t.indexOf(' ') < 0) return List.of(t);
        int coupe = -1, mieux = Integer.MAX_VALUE;
        for (int i = t.indexOf(' '); i >= 0; i = t.indexOf(' ', i + 1)) {
            int l = Math.max(font.width(texte(t.substring(0, i), false)), font.width(texte(t.substring(i + 1), false)));
            if (l < mieux) {
                mieux = l;
                coupe = i;
            }
        }
        return List.of(t.substring(0, coupe), t.substring(coupe + 1));
    }

    private float nom(GuiGraphics g, String t, float x, float cy, float max, int couleur, boolean uneLigne) {
        List<String> l = uneLigne ? List.of(t) : lignes(t, max);
        float w = 0;
        for (int i = 0; i < l.size(); i++) w = Math.max(w, ecrire(g, l.get(i), false, x, cy + (i - (l.size() - 1) / 2F) * 8.4F, max, l.size() == 1 ? 1 : 0.92F, couleur));
        return w;
    }

    private static final Map<String, ItemStack> ICONES = new HashMap<>();

    static ItemStack icone(String id) {
        return ICONES.computeIfAbsent(id, i -> {
            ItemStack s = Composants.stack(i, 1);
            return s.isEmpty() ? new ItemStack(Items.BARRIER) : s;
        });
    }

    static void item(GuiGraphics g, ItemStack s, float x, float cy, float taille) {
        g.pose().pushPose();
        g.pose().translate(x, cy - taille / 2, 0);
        g.pose().scale(taille / 16, taille / 16, 1);
        g.renderItem(s, 0, 0);
        g.pose().popPose();
    }

    // ---- dessin ----

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        g.fill(0, 0, width, height, 0x99000000);
    }

    @Override
    public void render(GuiGraphics g, int realX, int realY, float pt) {
        super.render(g, realX, realY, pt);
        if (minecraft.player == null) return;
        double mx = (realX - x0) / k, my = (realY - y0) / k;
        g.pose().pushPose();
        g.pose().translate(x0, y0, 0);
        g.pose().scale(k, k, 1);
        Metier metier = jeu == null ? null : jeu.metier();
        if (metier != null) {
            g.enableScissor(x0, y0, Math.round(x0 + W * k), Math.round(y0 + H * k));
            travail(g, metier, mx, my);
            g.disableScissor();
            g.pose().popPose();
            return;
        }
        g.blit(fond, 0, 0, W, H, 0, 0, W, H, W, H);
        g.drawString(font, Ui.modernTitle(nom), 14, 239, 0xFFE2D8BE, true);
        boolean pochoir = style.pochoir() != null;
        if (beaucoup()) filtres(g, mx, my);
        if (pochoir && beaucoup()) pochoir(g, style.pochoir()[1], XM + 5, style.peinture());
        else if (beaucoup()) {
            // la recherche a pris la place du titre
        } else if (pochoir) {
            pochoir(g, style.pochoir()[0], X0 + (dossier == Dossier.PHARMACIE ? 27 : 11), style.peinture());
            pochoir(g, style.pochoir()[1], XM + 5, style.peinture());
        } else ecrire(g, demontage() ? "À démonter" : "Recettes", true, X0 + 9, Y0 + 11, XM - X0 - 14, 1, style.encre());
        if (recette == null) {
            boolean filtre = !toutes.isEmpty(), admin = !filtre && minecraft.player.hasPermissions(2);
            float x = XM + 9, max = X1 - XM - 18;
            ecrire(g, filtre ? "Rien ne correspond" : demontage() ? "Rien à démonter" : "Rien à fabriquer", false, x, Y0 + 40, max, 1, style.encre());
            ecrire(g, filtre ? "dans cette liste." : "pour l'instant.", false, x, Y0 + 50, max, 1, style.encre());
            if (admin) {
                ecrire(g, "Ajoute des crafts dans", false, x, Y0 + 72, max, 1, style.pale());
                ecrire(g, "F6 › Systèmes › Craft", false, x, Y0 + 82, max, 1, style.pale());
            }
            g.blit(texture("bouton_eteint"), BOUTON[0], BOUTON[1], BOUTON[2], BOUTON[3], 0, 0, 127, 21, 127, 21);
        } else {
            liste(g, mx, my);
            recette(g, pochoir);
            objet(g, mx, my);
            if (jeu != null && jeu.noir() > 0) {
                g.pose().translate(0, 0, 800);
                g.fill(0, 0, W, H, ForgeScene.voile(0x080504, jeu.noir()));
            }
        }
        g.pose().popPose();
    }

    private void pochoir(GuiGraphics g, String t, int x, int couleur) {
        Component c = Component.literal(t).withStyle(s -> s.withFont(ResourceLocation.fromNamespaceAndPath("pandoramc", "profil_pochoir")));
        g.pose().pushPose();
        g.pose().translate(x, Y0 + (dossier == Dossier.PHARMACIE ? 7 : 3), 0);
        g.pose().scale(1.15F, 1.15F, 1);
        g.drawString(font, c, 0, 0, couleur, false);
        g.pose().popPose();
    }

    /** Sept recettes par page ; six s'il y a plusieurs pages, pour laisser la place des flèches. */
    private int parPage() {
        return beaucoup() || recettes.size() > 7 ? 6 : 7;
    }

    private float ligneY(int i) {
        return Y0 + (beaucoup() && !rayons.isEmpty() ? 43 : 34) + i * PAS;
    }

    private static final int[] CHERCHER = {X0 + 6, Y0 + 3, XM - X0 - 10, 15}, RAYON = {X0 + 6, Y0 + 19, XM - X0 - 10, 13};

    /** Au-dessus de la liste : la recherche, puis le rayon entre ses deux flèches. */
    private void filtres(GuiGraphics g, double mx, double my) {
        int trait = style.encre() & 0xFFFFFF;
        g.fill(CHERCHER[0], CHERCHER[1], CHERCHER[0] + CHERCHER[2], CHERCHER[1] + CHERCHER[3], trait | (ecrit || in(mx, my, CHERCHER) ? 0x2C000000 : 0x18000000));
        boolean vide = cherche.isEmpty();
        float max = CHERCHER[2] - (vide ? 8 : 18), y = CHERCHER[1] + 8;
        String t = vide && !ecrit ? "Chercher..." : cherche + (ecrit && Util.getMillis() / 500 % 2 == 0 ? "_" : "");
        ecrire(g, t, false, CHERCHER[0] + 4, y, max, 1, vide ? style.pale() : style.encre());
        if (!vide) ecrire(g, "x", false, CHERCHER[0] + CHERCHER[2] - 10, y, 10, 1, style.manque());
        if (rayons.isEmpty()) return;
        String n = rayon().nom;
        float w = Math.min(RAYON[2] - 32, font.width(texte(n, false))), cy = RAYON[1] + 7;
        ecrire(g, n, false, RAYON[0] + (RAYON[2] - w) / 2, cy, RAYON[2] - 32, 1, style.encre());
        boolean dessus = in(mx, my, RAYON), gauche = mx < RAYON[0] + RAYON[2] / 2F;
        ecrire(g, "<", true, RAYON[0] + 4, cy, 12, 0.8F, dessus && gauche ? style.trait() : style.pale());
        ecrire(g, ">", true, RAYON[0] + RAYON[2] - 12, cy, 12, 0.8F, dessus && !gauche ? style.trait() : style.pale());
    }

    /** Clic sur la recherche ou le rayon ; ailleurs, la recherche n'écoute plus le clavier. */
    private boolean clicFiltres(double mx, double my) {
        if (jeu != null || !beaucoup()) return false;
        ecrit = in(mx, my, CHERCHER);
        if (ecrit && mx > CHERCHER[0] + CHERCHER[2] - 13 && !cherche.isEmpty()) chercher("");
        if (!ecrit && !rayons.isEmpty() && in(mx, my, RAYON)) {
            changerRayon(mx < RAYON[0] + RAYON[2] / 2F ? -1 : 1);
            return true;
        }
        return ecrit;
    }

    private int[] fleche(int sens) {
        return new int[] {sens < 0 ? X0 + 10 : XM - 26, Y1 - 23, 16, 13};
    }

    private void liste(GuiGraphics g, double mx, double my) {
        int premier = page / parPage() * parPage(), pages = (recettes.size() + parPage() - 1) / parPage();
        for (int i = 0; i < parPage() && premier + i < recettes.size(); i++) {
            Recette q = recettes.get(premier + i);
            boolean sel = premier + i == page, dessus = in(mx, my, X0 + 6, ligneY(i) - PAS / 2, XM - X0 - 10, PAS);
            float y = ligneY(i), max = XM - X0 - 31;
            String t = icone(q.item()).getHoverName().getString();
            if (sel && style.ecran()) g.fill(X0 + 24, Math.round(y - 9), XM - 4, Math.round(y + 9), style.encre());
            else if (dessus && !sel) g.fill(X0 + 6, Math.round(y - 10), XM - 4, Math.round(y + 10), style.encre() & 0xFFFFFF | 0x18000000);
            item(g, icone(q.item()), X0 + 8, y, 14);
            // en vert : ce qu'on peut fabriquer tout de suite
            int couleur = sel ? style.ecran() ? 0xFF082214 : style.encre() : faisable(q) ? style.ok() : style.pale();
            float w = nom(g, t, X0 + 26, y, max, couleur, false);
            if (sel && !style.ecran()) {
                int by = Math.round(y + (lignes(t, max).size() == 1 ? 7 : 11));
                for (int u = 0; u < w + 2; u += 3) g.fill(X0 + 25 + u, by - (u > w / 2 ? 1 : 0), X0 + 28 + u, by + 1 - (u > w / 2 ? 1 : 0), style.trait());
            }
        }
        if (pages < 2) return;
        for (int s = -1; s <= 1; s += 2) {
            int[] a = fleche(s);
            boolean on = s < 0 ? page >= parPage() : page / parPage() < pages - 1;
            ecrire(g, s < 0 ? "<" : ">", true, a[0] + 4, a[1] + 6, 20, 1, on ? in(mx, my, a) ? style.trait() : style.encre() : style.encre() & 0xFFFFFF | 0x40000000);
        }
        String n = page / parPage() + 1 + " / " + pages;
        ecrire(g, n, false, (X0 + XM - font.width(texte(n, false))) / 2F, Y1 - 17, 60, 1, style.pale());
    }

    /** Hauteur de l'ingrédient n° {@code i} ; jusqu'à 9 ingrédients, les lignes se resserrent pour tenir sur la feuille. */
    private float ingredientY(int i) {
        return Y0 + 53 + (style.pochoir() != null ? 12 : 0) + i * (i == 0 ? 0 : pasIngredient());
    }

    private float pasIngredient() {
        int nb = recette.ingredients().size();
        return nb < 2 ? 21 : Math.min(21, (Y1 - 15 - ingredientY(0)) / (nb - 1));
    }

    /** Pour un objet à démonter : ses chances, et ce qu'il peut rendre. */
    private void fiche(GuiGraphics g, Demontage.Fiche f) {
        float x = XM + 9, droite = X1 - 10, y = Y0 + 32;
        ecrire(g, icone(f.item()).getHoverName().getString(), true, x, Y0 + 12, droite - x, 1, style.encre());
        boolean trop = tropPetite(recette);
        int p = f.chances(trop ? f.niveau() : niveau, 0);
        String c = p + " %";
        float cw = font.width(texte(c, true));
        ecrire(g, "Réussite", false, x, y, droite - x - cw - 4, 1, style.pale());
        ecrire(g, c, true, droite - cw, y, cw, 1, p >= 75 ? style.ok() : p >= 50 ? style.trait() : style.manque());
        int n = f.butins().size();
        ecrire(g, trop ? "Table de niveau 2 requise" : n == 0 ? "Rien à récupérer." : "Tu peux récupérer :", false, x, y + 16, droite - x, 1, trop ? style.manque() : style.pale());
        y += 34;
        float pas = n < 2 ? 21 : Math.min(21, (Y1 - 18 - y) / (n - 1));
        for (Demontage.Butin b : f.butins()) {
            String q = b.chance() < 100 ? b.chance() + " %" : b.nombre() > 1 ? "× " + b.nombre() : "";
            float w = font.width(texte(q, false)), t = Math.min(16, pas);
            item(g, icone(b.item()), x + (16 - t) / 2, y, t);
            ecrire(g, q, false, droite - w, y, Math.max(1, w), 1, b.chance() < 100 ? style.trait() : style.ok());
            nom(g, (b.chance() < 100 && b.nombre() > 1 ? b.nombre() + " × " : "") + icone(b.item()).getHoverName().getString(), x + 20, y, droite - x - 23 - w, style.encre(), pas < 19);
            y += pas;
        }
    }

    private void recette(GuiGraphics g, boolean pochoir) {
        Demontage.Fiche f = demontage() ? Demontage.fiche(recette.item()) : null;
        if (f != null) {
            fiche(g, f);
            return;
        }
        float x = XM + 9, droite = X1 - 10, y = Y0 + 34 + (pochoir ? 12 : 0);
        String n = (recette.nombre() > 1 ? recette.nombre() + " × " : "") + icone(recette.item()).getHoverName().getString();
        ecrire(g, n, true, x, Y0 + (pochoir ? 28 : 11), droite - x, 1, style.encre());
        ecrire(g, recette.ingredients().isEmpty() ? "Rien à apporter." : "Il te faut :", false, x, y, droite - x, 1, style.pale());
        y = ingredientY(0);
        float pas = pasIngredient();
        for (int rang = 0; rang < recette.ingredients().size(); rang++) {
            Ingredient i = recette.ingredients().get(rang);
            int a = Composants.compte(minecraft.player, i.item());
            boolean ok = a >= i.nombre();
            // le patron n'est pas pris : il faut juste l'avoir
            String c = Atelier.garde(i.item()) ? ok ? "gardé" : "requis" : Math.min(a, i.nombre()) + "/" + i.nombre();
            float cw = font.width(texte(c, false)), t = Math.min(16, pas);
            item(g, icone(i.item()), x + (16 - t) / 2, y, t);
            ecrire(g, c, false, droite - cw, y, cw, 1, ok ? style.ok() : style.manque());
            nom(g, icone(i.item()).getHoverName().getString(), x + 20, y, droite - x - 23 - cw, ok ? style.encre() : style.manque(), pas < 19);
            // déjà posé sur la table : rayé de la liste
            if (jeu != null && jeu.posee(rang)) g.fill(Math.round(x + 18), Math.round(y), Math.round(droite), Math.round(y) + 1, style.trait());
            y += pas;
        }
    }

    /** À droite : l'objet en 3D posé sur la table (transparent s'il manque quelque chose), l'état et le bouton. */
    private void objet(GuiGraphics g, double mx, double my) {
        boolean pret = pret();
        if (!touched && !rotating) yaw = Util.getMillis() % 12000 / 12000F * 360;
        float cx = OBJET[0] + OBJET[2] / 2F, cy = OBJET[1] + OBJET[3] / 2F;
        RenderSystem.enableBlend();
        if (jeu == null || jeu.travail()) g.blit(texture("ombre"), Math.round(cx - 46), Math.round(cy - 22), 100, 76, 0, 0, 64, 64, 64, 64);
        float taille = taille(recette.item());
        Vector4f gros = GROS.get(recette.item());
        piece3d(g, icone(recette.item()), gros, cx, cy, (jeu == null ? 104 : 78) * (gros == null ? taille : gros.w), jeu != null ? jeu.solidite() : pret ? 1 : 0.5F);
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        if (jeu != null) jeu.dessiner(g, (float) mx, (float) my);
        boolean travail = jeu != null, frais = !msg.isEmpty() && Util.getMillis() - msgAt < 3500;
        int manque = Composants.manque(minecraft.player, recette);
        String t = travail ? jeu.consigne() : frais ? msg : tropPetite(recette) ? "Il faut la table de niveau 2" : demontage() ? manque == 0 ? "Prêt à démonter" : "Tu n'as pas cet objet sur toi" : manque == 0 ? "Tu as tout ce qu'il faut" : manque == 1 ? "Il manque 1 ingrédient" : "Il manque " + manque + " ingrédients";
        int couleur = travail ? jeu.erreurRecente() ? 0xFFFF9678 : 0xFFFFE0A8 : (frais ? msgOk : pret) ? 0xFFB0E28C : 0xFFFF9678;
        Component c = Ui.modernBold(t);
        // la liste de ce qu'on a récupéré peut être longue
        if (font.width(c) > W - X1 - 30) c = Ui.modernBold(font.plainSubstrByWidth(t, W - X1 - 46) + "…");
        int tw = font.width(c), tx = Math.min(Math.round(cx - tw / 2F), W - 8 - tw);
        g.fill(tx - 5, 182, tx + tw + 5, 194, 0xBE0E0C0A);
        g.drawString(font, c, tx, 184, couleur, false);
        bouton(g, pret, travail, mx, my);
        if (jeu != null) jeu.dessinerMain(g, (float) mx, (float) my);
        g.pose().popPose();
    }

    /** Le travail par étapes prend toute la place : la consigne et le bouton passent en bas. */
    private void travail(GuiGraphics g, Metier metier, double mx, double my) {
        // le temps de voir l'objet fini compte à partir de son apparition
        if (annonce != null && annonce.ok() && !metier.fini()) annonceAt = Util.getMillis();
        metier.scene(g, minecraft, icone(recette.item()), 150 * taille(recette.item()), (float) mx, (float) my, Util.getMillis());
        g.pose().pushPose();
        g.pose().translate(0, 0, 600);
        ForgeScene.image(g, "consigne", W / 2F, 211, 250, 18, 0, 0xFFFFFFFF, false);
        Component c = Ui.modernBold(annonce == null ? jeu.consigne() : annoncer(annonce));
        float s = Math.min(1, 400F / Math.max(1, font.width(c)));
        g.pose().pushPose();
        g.pose().translate((W - font.width(c) * s) / 2F, 207, 0);
        g.pose().scale(s, s, 1);
        g.drawString(font, c, 0, 0, annonce == null ? jeu.erreurRecente() ? 0xFFFF9678 : 0xFFFFE0A8 : annonce.ok() ? 0xFFB0E28C : 0xFFFF9678, true);
        g.pose().popPose();
        Demontage.Fiche f = demontage() ? Demontage.fiche(recette.item()) : null;
        if (f != null && annonce == null) {
            // chaque erreur fait baisser les chances : on le voit tout de suite
            int p = f.chances(niveau, jeu.erreurs());
            Component r = Ui.modernBold("Réussite " + p + " %");
            g.fill(150 - font.width(r) - 12, 227, 150, 243, 0xA00C0A09);
            g.drawString(font, r, 150 - font.width(r) - 6, 231, p >= 75 ? 0xFFB0E28C : p >= 50 ? 0xFFFFC454 : 0xFFFF9678, true);
        }
        g.fill(296, 227, 354, 243, 0xA00C0A09);
        jeu.croix(g, 325, 235);
        if (annonce == null) bouton(g, true, true, mx, my);
        g.pose().popPose();
    }

    private int[] zoneBouton() {
        return jeu != null && jeu.metier() != null ? BOUTON_TRAVAIL : BOUTON;
    }

    private void bouton(GuiGraphics g, boolean pret, boolean travail, double mx, double my) {
        int[] b = zoneBouton();
        g.blit(texture(pret || travail ? "bouton" : "bouton_eteint"), b[0], b[1], b[2], b[3], 0, 0, 127, 21, 127, 21);
        if (travail) {
            // le bouton se remplit pendant le travail
            float p = jeu.avance();
            g.fill(b[0] + 1, b[1] + 1, b[0] + 1 + Math.round((b[2] - 2) * p), b[1] + b[3] - 1, 0x66FFC060);
        } else if (pret && in(mx, my, b)) g.fill(b[0] + 1, b[1] + 1, b[0] + b[2] - 1, b[1] + b[3] - 1, 0x22FFFFFF);
        Component a = Ui.modernBig(travail ? "Arrêter" : dossier.action);
        g.drawString(font, a, Math.round(b[0] + (b[2] - font.width(a)) / 2F), b[1] + 7, pret || travail ? 0xFFFFF0D6 : 0xFF8C8880, true);
    }

    private static final Map<String, Float> TAILLES = new HashMap<>();

    /** Les objets trop gros pour la table : leur milieu (x, y, z) et l'agrandissement qui les fait tenir (w). */
    private static final Map<String, Vector4f> GROS = new HashMap<>();

    /** Agrandit les petits modèles et réduit les grands : tous les objets ont à peu près la même taille sur la table. */
    private float taille(String id) {
        return TAILLES.computeIfAbsent(id, i -> {
            BakedModel m = minecraft.getItemRenderer().getModel(icone(i), minecraft.level, null, 0);
            if (m.isCustomRenderer()) return 0.9F;
            float[] a = {9, 9, 9}, b = {-9, -9, -9};
            for (int f = 0; f < 7; f++) for (BakedQuad q : m.getQuads(null, f == 6 ? null : Direction.values()[f], RandomSource.create(42))) {
                int[] v = q.getVertices();
                for (int j = 0; j < 4; j++) for (int n = 0; n < 3; n++) {
                    float c = Float.intBitsToFloat(v[j * v.length / 4 + n]);
                    a[n] = Math.min(a[n], c);
                    b[n] = Math.max(b[n], c);
                }
            }
            if (b[0] < a[0]) return 1F;
            Vector3f e = m.getTransforms().getTransform(ItemDisplayContext.FIXED).scale;
            float x = (b[0] - a[0]) * e.x(), y = (b[1] - a[1]) * e.y(), z = (b[2] - a[2]) * e.z();
            float k = 1 / Math.max(0.05F, Mth.sqrt(x * x + y * y + z * z));
            if (k < 0.5F) {
                // un gros meuble : réduit pour de bon, et tourné autour de son milieu
                PoseStack ps = new PoseStack();
                m.getTransforms().getTransform(ItemDisplayContext.FIXED).apply(false, ps);
                GROS.put(i, new Vector4f(ps.last().pose().transformPosition(new Vector3f((a[0] + b[0] - 1) / 2, (a[1] + b[1] - 1) / 2, (a[2] + b[2] - 1) / 2)), k));
            }
            return Math.clamp(k, 0.5F, 3);
        });
    }

    private void piece3d(GuiGraphics g, ItemStack stack, Vector4f gros, float cx, float cy, float size, float alpha) {
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(cx, cy, 150);
        ps.scale(size, -size, size);
        ps.mulPose(Axis.XP.rotationDegrees(pitch));
        ps.mulPose(Axis.YP.rotationDegrees(yaw));
        if (gros != null) ps.translate(-gros.x, -gros.y, -gros.z);
        g.flush();
        Lighting.setupFor3DItems();
        RenderSystem.enableDepthTest();
        var items = minecraft.getItemRenderer();
        if (alpha < 1 && items.getModel(stack, minecraft.level, null, 0).isCustomRenderer()) {
            // un vêtement ne sait pas être transparent : il reste dans l'ombre
            RenderSystem.setShaderColor(0.4F, 0.42F, 0.46F, 1);
            items.renderStatic(stack, ItemDisplayContext.FIXED, 0xF000F0, OverlayTexture.NO_OVERLAY, ps, g.bufferSource(), minecraft.level, 0);
            g.flush();
            RenderSystem.setShaderColor(1, 1, 1, 1);
        } else if (alpha < 1) {
            // d'abord la profondeur seule : sinon les faces cachées se voient à travers
            RenderSystem.colorMask(false, false, false, false);
            items.renderStatic(stack, ItemDisplayContext.FIXED, 0xF000F0, OverlayTexture.NO_OVERLAY, ps, g.bufferSource(), minecraft.level, 0);
            g.flush();
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.setShaderColor(0.85F, 0.88F, 0.92F, alpha);
            items.renderStatic(stack, ItemDisplayContext.FIXED, 0xF000F0, OverlayTexture.NO_OVERLAY, ps,
                    t -> g.bufferSource().getBuffer(Sheets.translucentItemSheet()), minecraft.level, 0);
            g.flush();
            RenderSystem.setShaderColor(1, 1, 1, 1);
        } else {
            items.renderStatic(stack, ItemDisplayContext.FIXED, 0xF000F0, OverlayTexture.NO_OVERLAY, ps, g.bufferSource(), minecraft.level, 0);
            g.flush();
        }
        ps.popPose();
    }

    // ---- souris et clavier ----

    private static boolean in(double mx, double my, double x, double y, double w, double h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static boolean in(double mx, double my, int[] r) {
        return in(mx, my, r[0], r[1], r[2], r[3]);
    }

    private void choisir(int i) {
        i = Math.clamp(i, 0, Math.max(0, recettes.size() - 1));
        if (jeu != null || i == page || recettes.isEmpty()) return;
        page = i;
        recette = recettes.get(i);
        DERNIERE.put(dossier, recette.item());
        touched = false;
        pitch = 18;
        msg = "";
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.0F, 1.0F));
    }

    private void arreter() {
        jeu = null;
        PacketDistributor.sendToServer(new Atelier.ActionPayload(pos, ""));
    }

    private void fabriquer() {
        if (jeu == null && !pret()) return;
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F, 0.6F));
        msg = "";
        if (jeu != null) arreter();
        else {
            jeu = new Fabrication(dossier, niveau, recette, OBJET[0] + OBJET[2] / 2F, OBJET[1] + OBJET[3] / 2F - 6);
            touched = false;
            pitch = 18;
            PacketDistributor.sendToServer(new Atelier.ActionPayload(pos, recette.item()));
        }
    }

    @Override
    public boolean mouseClicked(double realX, double realY, int button) {
        if (button != 0 || annonce != null) return true;
        double mx = (realX - x0) / k, my = (realY - y0) / k;
        if (clicFiltres(mx, my) || recette == null) return true;
        int premier = page / parPage() * parPage();
        if (in(mx, my, zoneBouton())) fabriquer();
        else if (jeu != null) {
            float x = XM + 9, pas = pasIngredient();
            for (int i = 0; i < recette.ingredients().size() && !jeu.travail(); i++)
                if (in(mx, my, x - 3, ingredientY(i) - pas / 2, X1 - XM - 12, pas)) jeu.prendre(i);
            jeu.presser((float) mx, (float) my);
        }
        else if (in(mx, my, OBJET)) rotating = touched = true;
        else if (in(mx, my, fleche(-1)) && premier > 0) choisir(premier - parPage());
        else if (in(mx, my, fleche(1)) && premier + parPage() < recettes.size()) choisir(premier + parPage());
        else for (int i = 0; i < parPage() && premier + i < recettes.size(); i++) {
            if (in(mx, my, X0 + 6, ligneY(i) - PAS / 2, XM - X0 - 10, PAS)) choisir(premier + i);
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (!rotating) return super.mouseDragged(mx, my, button, dx, dy);
        yaw += (float) dx * 1.2F;
        pitch = Math.clamp(pitch + (float) dy * 1.2F, -80, 80);
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        rotating = false;
        if (jeu != null && button == 0) jeu.relacher((float) ((mx - x0) / k), (float) ((my - y0) / k));
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean keyReleased(int key, int scan, int mods) {
        if (key == 32) {
            espace = false;
            if (jeu != null) jeu.relacher(Float.NaN, Float.NaN);
        }
        return super.keyReleased(key, scan, mods);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        // une longue liste se feuillette page par page
        choisir(page - (int) Math.signum(sy) * (beaucoup() ? parPage() : 1));
        return true;
    }

    @Override
    public boolean charTyped(char c, int mods) {
        if (!ecrit) return super.charTyped(c, mods);
        if (c >= ' ' && cherche.length() < 24) chercher(cherche + c);
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (ecrit) {
            // Retour arrière efface, Entrée et Échap rendent le clavier ; le reste est du texte
            if (key == 259 && !cherche.isEmpty()) chercher(hasControlDown() ? "" : cherche.substring(0, cherche.length() - 1));
            else if (key == 256 || key == 257 || key == 335) ecrit = false;
            return true;
        }
        if (key == 32) {
            if (jeu != null && !espace) jeu.presser(Float.NaN, Float.NaN);
            espace = true;
            return true;
        }
        if (key >= 262 && key <= 265) {
            choisir(page + (key == 262 || key == 264 ? 1 : -1));
            return true;
        }
        if (minecraft.options.keyInventory.matches(key, scan)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }
}
