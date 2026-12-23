package fr.pandoramc.tente.client;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.station.client.Ui;
import fr.pandoramc.tente.TenteBlockEntity;
import fr.pandoramc.tente.Tentes;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** Aménager la tente : plan vu de dessus à gauche (entrée en bas), ce qu'on a dans l'inventaire pour l'emplacement choisi à droite. */
public class TenteScreen extends Screen {
    private static final int W = 330, H = 196, PLAN_X = 14, PLAN_Y = 38, PLAN_W = 144, PLAN_H = 126;
    private static final int LISTE_X = 172, LISTE_W = W - LISTE_X - 12, LIGNE = 22, LIGNES = 5;
    private static final int FOND = 0xF01B1D1A, CADRE = 0xFF2A2D28, TUILE = 0xFF3A3F36, TUILE_SUR = 0xFF4A5145, CHOISI = 0xFF9DB36A, TOILE = 0xFF31362C;

    private final BlockPos pos;
    private int choix, defile;

    /** Une ligne de la liste : un objet compatible et sa case d'inventaire. */
    private record Ligne(ItemStack stack, int casier, int total) {}

    public TenteScreen(BlockPos pos, int choix) {
        super(Component.literal("Aménager"));
        this.pos = pos;
        this.choix = choix;
    }

    private TenteBlockEntity tente() {
        return minecraft.level != null && minecraft.level.getBlockEntity(pos) instanceof TenteBlockEntity t ? t : null;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        if (tente() == null || minecraft.player.distanceToSqr(Vec3.atCenterOf(pos)) > 64) onClose();
    }

    private int x0() {
        return (width - W) / 2;
    }

    private int y0() {
        return (height - H) / 2;
    }

    /** Tuile d'un emplacement sur le plan : x, y, largeur, hauteur. L'entrée (nord du modèle) est en bas. */
    private int[] tuile(List<Tentes.Emplacement> places, Tentes.Emplacement e) {
        // Le plan est agrandi pour remplir son cadre : les emplacements restent écartés les uns des autres.
        double x0 = 99, x1 = -99, z0 = 99, z1 = -99;
        for (Tentes.Emplacement p : places) {
            if (p.type().equals("lampe")) continue;
            x0 = Math.min(x0, p.x() - p.boite()[0] / 2);
            x1 = Math.max(x1, p.x() + p.boite()[0] / 2);
            z0 = Math.min(z0, p.z() - p.boite()[2] / 2);
            z1 = Math.max(z1, p.z() + p.boite()[2] / 2);
        }
        double k = Math.min((PLAN_W - 12) / (x1 - x0), (PLAN_H - 12) / (z1 - z0));
        boolean lampe = e.type().equals("lampe");
        int w = lampe ? 20 : (int) (e.boite()[0] * k) - 3, h = lampe ? 20 : (int) (e.boite()[2] * k) - 3;
        int cx = x0() + PLAN_X + PLAN_W / 2 - (int) Math.round((e.x() - (x0 + x1) / 2) * k);
        int cy = y0() + PLAN_Y + PLAN_H / 2 - (int) Math.round((e.z() - (z0 + z1) / 2) * k);
        return new int[] {cx - w / 2, cy - h / 2, w, h};
    }

    private List<Ligne> lignes(Tentes.Emplacement e) {
        List<Ligne> out = new ArrayList<>();
        List<ItemStack> items = minecraft.player.getInventory().items;
        for (int i = 0; i < items.size(); i++) {
            ItemStack s = items.get(i);
            if (!e.accepte(s) || out.stream().anyMatch(l -> ItemStack.isSameItemSameComponents(l.stack(), s))) continue;
            int total = items.stream().filter(o -> ItemStack.isSameItemSameComponents(o, s)).mapToInt(ItemStack::getCount).sum();
            out.add(new Ligne(s, i, total));
        }
        return out;
    }

    private static boolean dans(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        super.render(g, mx, my, partialTick);
        TenteBlockEntity tente = tente();
        if (tente == null) return;
        List<Tentes.Emplacement> places = tente.emplacements();
        choix = Math.min(choix, places.size() - 1);
        int x = x0(), y = y0();
        Ui.smoothRound(g, x, y, W, H, 8, FOND);
        g.drawString(font, Ui.modernBold("Aménager : " + new ItemStack(tente.getBlockState().getBlock()).getHoverName().getString()), x + 14, y + 13, Ui.TEXT, false);

        // Plan de la tente
        Ui.smoothRound(g, x + PLAN_X, y + PLAN_Y, PLAN_W, PLAN_H, 6, TOILE);
        Component entree = Ui.modern("Entrée");
        g.drawString(font, entree, x + PLAN_X + (PLAN_W - font.width(entree)) / 2, y + PLAN_Y + PLAN_H + 6, Ui.MUTED, false);
        for (int i = 0; i < places.size(); i++) {
            int[] t = tuile(places, places.get(i));
            boolean sur = dans(mx, my, t[0], t[1], t[2], t[3]);
            if (i == choix) Ui.smoothRound(g, t[0] - 1, t[1] - 1, t[2] + 2, t[3] + 2, 5, CHOISI);
            Ui.smoothRound(g, t[0], t[1], t[2], t[3], 4, sur ? TUILE_SUR : TUILE);
            ItemStack s = tente.objet(i);
            if (s.isEmpty()) g.drawCenteredString(font, "+", t[0] + t[2] / 2, t[1] + t[3] / 2 - 4, Ui.MUTED);
            else g.renderItem(s, t[0] + t[2] / 2 - 8, t[1] + t[3] / 2 - 8);
            if (sur) g.renderTooltip(font, s.isEmpty() ? Component.literal(places.get(i).nom()) : s.getHoverName(), mx, my);
        }

        // Emplacement choisi
        Tentes.Emplacement e = places.get(choix);
        int lx = x + LISTE_X;
        g.drawString(font, Ui.modernBold(e.nom()), lx, y + 38, Ui.TEXT, false);
        ItemStack pose = tente.objet(choix);
        int ly = y + 52;
        if (tente.plein(choix)) {
            Ui.smoothRound(g, lx, ly, LISTE_W, 20, 4, CADRE);
            g.renderItem(pose, lx + 3, ly + 2);
            nom(g, "Vide-le avant de l'enlever", lx + 23, ly + 6, LISTE_W - 27, Ui.MUTED);
        } else if (pose.isEmpty()) {
            g.drawString(font, Ui.modern("Vide"), lx, ly + 7, Ui.MUTED, false);
        } else {
            boolean sur = dans(mx, my, lx, ly, LISTE_W, 20);
            Ui.smoothRound(g, lx, ly, LISTE_W, 20, 4, sur ? 0xFF5A3A32 : CADRE);
            g.renderItem(pose, lx + 3, ly + 2);
            nom(g, sur ? "Reprendre" : pose.getHoverName().getString(), lx + 23, ly + 6, LISTE_W - 27, Ui.TEXT);
        }
        g.drawString(font, Ui.modern("Dans ton inventaire"), lx, y + 80, Ui.MUTED, false);
        List<Ligne> liste = lignes(e);
        defile = Math.max(0, Math.min(defile, liste.size() - LIGNES));
        if (liste.isEmpty()) {
            g.drawWordWrap(font, Ui.modern(switch (e.type()) {
                case "lit" -> "Il te faut un lit ou un sac de couchage.";
                case "lampe" -> "Il te faut une lanterne.";
                default -> "Il te faut une caisse, une boîte, une chaise, une table ou une lanterne.";
            }), lx, y + 94, LISTE_W, Ui.TEXT);
        }
        for (int i = 0; i < Math.min(LIGNES, liste.size()); i++) {
            Ligne l = liste.get(i + defile);
            int cy = y + 92 + i * (LIGNE - 2);
            Ui.smoothRound(g, lx, cy, LISTE_W, LIGNE - 4, 4, dans(mx, my, lx, cy, LISTE_W, LIGNE - 4) ? TUILE_SUR : CADRE);
            g.renderItem(l.stack(), lx + 3, cy + 1);
            String n = l.total() > 1 ? "x" + l.total() : "";
            nom(g, l.stack().getHoverName().getString(), lx + 23, cy + 5, LISTE_W - 32 - font.width(Ui.modern(n)), Ui.TEXT);
            g.drawString(font, Ui.modern(n), lx + LISTE_W - 5 - font.width(Ui.modern(n)), cy + 5, Ui.MUTED, false);
        }
    }

    /** Nom coupé avec « … » s'il est trop long pour la place. */
    private void nom(GuiGraphics g, String texte, int x, int y, int w, int couleur) {
        String t = texte;
        while (font.width(Ui.modern(t)) > w && t.length() > 2) t = t.substring(0, t.length() - 2).stripTrailing() + "…";
        g.drawString(font, Ui.modern(t), x, y, couleur, false);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        TenteBlockEntity tente = tente();
        if (tente == null || button != 0) return super.mouseClicked(mx, my, button);
        // La lampe est dessinée en dernier : elle passe devant.
        for (int i = tente.emplacements().size() - 1; i >= 0; i--) {
            int[] t = tuile(tente.emplacements(), tente.emplacements().get(i));
            if (dans(mx, my, t[0], t[1], t[2], t[3])) {
                choix = i;
                defile = 0;
                clic();
                return true;
            }
        }
        int lx = x0() + LISTE_X;
        if (tente.plein(choix)) return super.mouseClicked(mx, my, button);
        if (!tente.objet(choix).isEmpty() && dans(mx, my, lx, y0() + 52, LISTE_W, 20)) {
            envoyer(-1);
            return true;
        }
        List<Ligne> liste = lignes(tente.emplacements().get(choix));
        for (int i = 0; i < Math.min(LIGNES, liste.size() - defile); i++) {
            if (dans(mx, my, lx, y0() + 92 + i * (LIGNE - 2), LISTE_W, LIGNE - 4)) {
                envoyer(liste.get(i + defile).casier());
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        defile -= (int) Math.signum(dy);
        return true;
    }

    private void envoyer(int casier) {
        clic();
        PacketDistributor.sendToServer(new Tentes.Amenager(pos, choix, casier));
    }

    private void clic() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1F));
    }
}
