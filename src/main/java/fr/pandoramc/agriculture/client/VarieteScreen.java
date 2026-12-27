package fr.pandoramc.agriculture.client;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.agriculture.Agriculture;
import fr.pandoramc.agriculture.Plante;
import fr.pandoramc.agriculture.Variete;
import fr.pandoramc.catalogue.client.Champ;
import fr.pandoramc.catalogue.client.LivreScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** L'étiquette d'une lignée devenue stable : le joueur y écrit le nom de sa variété et, s'il veut, sa signature. */
public class VarieteScreen extends LivreScreen {
    private static final int W = 210, H = 134, X = 82, CW = W - X - 12, VERT = 0xFF3D6B34, ROUILLE = 0xFF80301C;
    private static final ResourceLocation PAPIER = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/gui/armes/papier.png");

    private final Variete.Ouvre lignee;
    private final ItemStack sachet;
    private final Champ nom = new Champ("", Variete.LONGUEUR), auteur = new Champ("", Variete.SIGNATURE);
    private boolean envoye;

    private VarieteScreen(Variete.Ouvre o) {
        super(Component.literal("Nouvelle variété"), VERT, ROUILLE);
        lignee = o;
        sachet = new ItemStack(Plante.item(plante().semence()));
        sachet.set(Agriculture.GENES.get(), o.genes());
        focus = nom;
    }

    static void ouvrir(Variete.Ouvre o) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen == null) mc.setScreen(new VarieteScreen(o));
        else if (!(mc.screen instanceof VarieteScreen)) PacketDistributor.sendToServer(new Variete.Nomme(o.plante(), o.genes(), "", ""));
    }

    private Plante plante() {
        return Plante.values()[Math.clamp(lignee.plante(), 0, Plante.values().length - 1)];
    }

    private void valider() {
        if (nom.value().isBlank()) return;
        envoyer(nom.value().strip());
        onClose();
    }

    private void envoyer(String s) {
        if (envoye) return;
        envoye = true;
        PacketDistributor.sendToServer(new Variete.Nomme(lignee.plante(), lignee.genes(), s, auteur.value().strip()));
    }

    @Override
    protected void init() {
        k = Math.min(3F, Math.min(Math.max(1, height * 0.68F / H), (width - 20F) / W));
        bx = Math.round(width / 2F - W * k / 2);
        by = Math.round(height / 2F - H * k / 2);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        envoyer("");
        super.removed();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0x90000000);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        zones.clear();
        mx = (mouseX - bx) / k;
        my = (mouseY - by) / k;
        g.pose().pushPose();
        g.pose().translate(bx, by, 0);
        g.pose().scale(k, k, 1);
        // La feuille est en hauteur : couchée, elle garde ses proportions.
        image(g, PAPIER, (W - H) / 2F, (H - W) / 2F, H, W, 90);
        g.pose().pushPose();
        g.pose().translate(10, 20, 0);
        g.pose().scale(62 / 16F, 62 / 16F, 62 / 16F);   // aussi en profondeur, sinon le sachet est mal éclairé
        g.renderItem(sachet, 0, 0);
        g.pose().popPose();
        centered(g, nom.value(), TEXTE, 1.1F, 41, 98, 66, PENCIL);
        if (!auteur.value().isBlank()) centered(g, "Fait par : " + auteur.value().strip(), TEXTE, 0.85F, 41, 109, 66, FAINT);
        text(g, "NOUVELLE VARIÉTÉ", TITRE, 1.05F, X, 19, ROUILLE);
        text(g, fit(plante().nom + ", lignée stable à 100 %", TEXTE, 1.05F, CW), TEXTE, 1.05F, X, 31, INK);
        text(g, fit(String.join(", ", lignee.genes().traits().stream().map(t -> t.nom).toList()), TEXTE, 1.05F, CW), TEXTE, 1.05F, X, 41, VERT);
        label(g, "SON NOM", nom, X, 54, CW);
        field(g, nom, TEXTE, 1.1F, PENCIL, X, 57, CW, 13, 9, "Écris un nom…");
        label(g, "SIGNATURE, SI TU VEUX", auteur, X, 79, CW);
        field(g, auteur, TEXTE, 1.1F, PENCIL, X, 82, CW, 13, 9, "Fait par…");
        button(g, X, 103, 62, 15, "Nommer", VERT, !nom.value().isBlank(), this::valider);
        button(g, X + 66, 103, CW - 66, 15, "Plus tard", 0, true, this::onClose);
        g.pose().popPose();
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        for (int i = zones.size() - 1; button == 0 && i >= 0; i--) {
            Zone z = zones.get(i);
            if (!in(z.x(), z.y(), z.w(), z.h())) continue;
            z.action().run();
            break;
        }
        return true;
    }

    @Override
    public boolean charTyped(char c, int mods) {
        return focus.typed(c);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_ESCAPE) return super.keyPressed(key, scan, mods);
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) valider();
        else if (key == GLFW.GLFW_KEY_TAB) focus = focus == nom ? auteur : nom;
        else focus.key(key);
        return true;
    }
}
