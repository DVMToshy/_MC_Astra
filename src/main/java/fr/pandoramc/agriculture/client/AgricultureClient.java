package fr.pandoramc.agriculture.client;

import net.minecraft.world.level.biome.Biome;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.minecraft.ChatFormatting;
import fr.pandoramc.agriculture.Trait;
import fr.pandoramc.agriculture.Variete;
import fr.pandoramc.agriculture.GreffeBlockEntity;
import fr.pandoramc.agriculture.Genes;
import fr.pandoramc.agriculture.Engrais;
import fr.pandoramc.agriculture.EngraisBlockEntity;
import org.jetbrains.annotations.Nullable;

import fr.pandoramc.agriculture.AgriReglages;
import fr.pandoramc.agriculture.ArrosoirItem;
import fr.pandoramc.agriculture.BacBlockEntity;
import fr.pandoramc.agriculture.Gestes;
import fr.pandoramc.agriculture.Gestes.Geste;
import fr.pandoramc.agriculture.Gestes.Type;
import fr.pandoramc.agriculture.Materiel;
import fr.pandoramc.agriculture.MaterielBlockEntity;
import fr.pandoramc.agriculture.Ensachage;
import fr.pandoramc.agriculture.Plant;
import fr.pandoramc.agriculture.Plante;
import fr.pandoramc.agriculture.Serrage;
import fr.pandoramc.agriculture.TuyauBlock;
import fr.pandoramc.content.GiantPartBlock;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Côté joueur : gestes tenus au clic droit, jauge de récolte et fiche du bac regardé. */
public final class AgricultureClient {
    /** Largeur d'une fiche. */
    public static final int W = 138;

    /** Le geste en cours ; {@code vert} : centre de la zone verte. */
    private record Jeu(BlockPos pos, Geste geste, long debut, float vert) {
        /** Montée de la jauge, de plus en plus rapide. */
        float valeur(long now) {
            return (float) Math.pow(Math.min(1, (now - debut) / (double) Gestes.MONTEE), 1.25);
        }

        static float demi() {
            return Gestes.DEMI * AgriReglages.g("zone") / 100F;
        }

        int note(float v) {
            float d = Math.abs(v - vert);
            return d <= demi() ? 3 : d <= demi() * 2.2F ? 2 : 1;
        }
    }

    @Nullable
    private static Jeu jeu;
    /** Geste fini, clic encore enfoncé : on attend qu'il soit relâché. */
    private static boolean attend;
    private static int derniere;
    private static long finA, conseilA;

    private AgricultureClient() {}

    public static void init() {
        Ensachage.ouvreur = o -> fr.pandoramc.labo.client.LaboScreen.graines(o.pos(), Plante.values()[Math.clamp(o.plante(), 0, Plante.values().length - 1)]);
        Variete.ouvreur = VarieteScreen::ouvrir;
        Gestes.client = (be, g) -> {
            if (!g.tenu() || jeu != null) return;
            jeu = new Jeu(be.getBlockPos(), g, Util.getMillis(), 0.6F + (float) Math.random() * 0.24F);
        };
        Gestes.spectateur = v -> {
            GestesAnimations.recevoir(v);
            Minecraft mc = Minecraft.getInstance();
            // Le serveur a fini mon geste (bac plein, sachet ou arrosoir vide) : il faut relâcher avant de recommencer.
            if (!v.debut() && jeu != null && mc.player != null && v.joueur() == mc.player.getId()) {
                jeu = null;
                attend = true;
            }
        };
    }

    /** Le bloc regardé, ou le bloc principal si c'est un morceau d'un grand bloc. */
    @Nullable
    public static BlockEntity vise(Minecraft mc) {
        if (mc.level == null || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return null;
        BlockPos pos = hit.getBlockPos();
        BlockState state = mc.level.getBlockState(pos);
        return mc.level.getBlockEntity(state.getBlock() instanceof GiantPartBlock ? GiantPartBlock.main(state, pos) : pos);
    }

    @Nullable
    private static BacBlockEntity regarde(Minecraft mc) {
        return vise(mc) instanceof BacBlockEntity be ? be : null;
    }

    @SubscribeEvent
    public static void onClic(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem() || jeu == null && !attend) return;
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        boolean appuie = mc.options.keyUse.isDown() && mc.screen == null;
        if (!appuie) attend = false;
        Jeu j = jeu;
        if (j == null || mc.player == null) return;
        BacBlockEntity be = regarde(mc);
        boolean loin = be == null || !be.getBlockPos().equals(j.pos);
        if (j.geste.type() == Type.ARROSER) {
            if (appuie && !loin && ArrosoirItem.eau(mc.player.getMainHandItem()) > 0) return;
            finir(0, appuie);
            return;
        }
        if (j.geste.type() == Type.SEMER || j.geste.type() == Type.ENGRAIS) {
            if (!appuie || loin) finir(0, appuie);
            return;
        }
        if (loin) {   // regard ailleurs : geste abandonné
            finir(0, appuie);
            return;
        }
        long now = Util.getMillis();
        float v = j.valeur(now);
        if (appuie && v < 1) return;
        if (v < 0.22F) {   // simple clic : on explique, sans rien gâcher
            finir(0, false);
            conseilA = now;
            return;
        }
        derniere = j.note(v);
        finA = now;
        mc.getSoundManager().play(SimpleSoundInstance.forUI(derniere == 3 ? SoundEvents.EXPERIENCE_ORB_PICKUP : SoundEvents.UI_BUTTON_CLICK.value(), derniere == 3 ? 1.5F : derniere == 2 ? 1 : 0.6F, 0.5F));
        finir(derniere, appuie);
    }

    private static void finir(int note, boolean appuie) {
        jeu = null;
        attend = appuie;
        PacketDistributor.sendToServer(new Gestes.Fin(note));
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        jeu = null;
        attend = false;
    }

    // ---- dessin ----

    @SubscribeEvent
    public static void onGui(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.screen != null || mc.player == null) return;
        GuiGraphics g = event.getGuiGraphics();
        long now = Util.getMillis();
        int cx = g.guiWidth() / 2, cy = g.guiHeight() / 2;
        BacBlockEntity be = regarde(mc);
        Jeu j = jeu;
        if (be == null && AgriReglages.oui("infos") && vise(mc) instanceof MaterielBlockEntity m) materiel(g, mc.font, m, cx + 72, cy - 20);
        if (be == null && AgriReglages.oui("infos") && vise(mc) instanceof EngraisBlockEntity e) engrais(g, mc.font, e, cx + 72, cy - 20);
        if (be == null && AgriReglages.oui("infos") && vise(mc) instanceof GreffeBlockEntity e) greffe(g, mc.font, e, cx + 72, cy - 20);
        if (be != null && AgriReglages.oui("infos")) fiche(g, mc.font, be, mc.hitResult.getLocation(), cx + 72, cy - 34);
        if (j != null && j.geste.jauge()) jauge(g, mc.font, j, now, cx - 40, cy - 32);
        else if (AgriReglages.oui("infos") && mc.hitResult instanceof BlockHitResult h && TuyauBlock.fuit(mc.level.getBlockState(h.getBlockPos())) && !ArrosoirItem.est(mc.player.getMainHandItem(), Serrage.CLE))
            centre(g, mc.font, "Ça fuit : il faut une clé à molette", 0xFFE0B060, cx, cy + 14);
        else if (now - finA < 700) centre(g, mc.font, derniere == 3 ? "Parfait" : derniere == 2 ? "Correct" : "Raté", derniere == 3 ? 0xFF7BD88F : derniere == 2 ? 0xFFF1D27A : 0xFFE57373, cx, cy + 14);
        else if (now - conseilA < 1800) centre(g, mc.font, "Reste appuyé, puis relâche dans le vert", Ui.TEXT, cx, cy + 14);
    }

    private static void centre(GuiGraphics g, Font font, String t, int couleur, int x, int y) {
        Component c = Ui.modernBold(t);
        int w = font.width(c);
        Ui.smoothRound(g, x - w / 2 - 6, y - 3, w + 12, 14, 6, 0xC0141619);
        g.drawString(font, c, x - w / 2, y, couleur, false);
    }

    private static void jauge(GuiGraphics g, Font font, Jeu j, long now, int x, int y) {
        int h = 64, w = 12;
        float v = j.valeur(now), d = Jeu.demi();
        Ui.smoothRound(g, x - 2, y - 2, w + 4, h + 4, 5, 0xD0141619);
        bande(g, x, y, w, h, j.vert - d * 2.2F, j.vert + d * 2.2F, 0x60F1D27A);
        bande(g, x, y, w, h, j.vert - d, j.vert + d, j.note(v) == 3 ? 0xFF4FD58A : 0xFF2F8F5B);
        int ty = y + Math.round(h * (1 - v));
        g.fill(x - 3, ty - 1, x + w + 3, ty + 1, 0xFFFFFFFF);
        centre(g, font, "Récolter", Ui.TEXT, x + w / 2, y + h + 8);
    }

    private static void bande(GuiGraphics g, int x, int y, int w, int h, float bas, float haut, int couleur) {
        g.fill(x, y + Math.round(h * (1 - Math.min(1, haut))), x + w, y + Math.round(h * (1 - Math.max(0, bas))), couleur);
    }

    /** Eau, lumière et plant visé, à droite du viseur. */
    private static void fiche(GuiGraphics g, Font font, BacBlockEntity be, Vec3 vise, int x, int y) {
        Plant p = be.plant(be.vise(vise));
        boolean terre = !be.bloc().bac().sansTerreau() && AgriReglages.g("terreau") > 0;
        int h = (p == null ? 58 : p.engrais == null ? 82 : 94) + (p != null && p.genes != null ? 12 : 0) + (terre ? 12 : 0) + (be.purin() ? 12 : 0);
        x = Math.min(x, g.guiWidth() - W - 6);
        Ui.smoothRound(g, x, y, W, h, 7, 0xC8141619);
        boolean panne = !be.courant();
        g.drawString(font, Ui.modernBold(panne ? "Pas de courant" : be.bloc().bac().nom), x + 8, y + 6, panne ? 0xFFE57373 : Ui.TEXT, false);
        // Eau : jauge avec la bonne zone en vert.
        float eau = be.eau();
        boolean bon = eau >= BacBlockEntity.BAS && eau <= BacBlockEntity.HAUT;
        String mot = eau < BacBlockEntity.SEC ? "à sec" : eau < BacBlockEntity.BAS ? "un peu sec" : bon ? "bien" : eau > BacBlockEntity.NOYE ? "noyé" : "très humide";
        Biome.Precipitation ciel = be.meteo(be.getLevel());
        if (ciel == Biome.Precipitation.SNOW) mot += ", il neige";
        if (ciel == Biome.Precipitation.RAIN && eau < BacBlockEntity.HAUT && AgriReglages.oui("pluie")) mot = "il pleut, ça monte";
        ligne(g, font, "Eau", mot, bon ? 0xFF7BD88F : 0xFFE0B060, x, y + 18);
        int bx = x + 8, bw = W - 16, by = y + 30;
        g.fill(bx, by, bx + bw, by + 5, 0xFF2A302C);
        g.fill(bx + Math.round(bw * BacBlockEntity.BAS / 100), by, bx + Math.round(bw * BacBlockEntity.HAUT / 100), by + 5, 0xFF2C5A40);
        g.fill(bx, by + 1, bx + Math.round(bw * eau / 100), by + 4, be.sale() > 0.3F ? 0xFF9BA36A : 0xFF4AA8FF);
        g.fill(bx + Math.round(bw * BacBlockEntity.BAS / 100), by - 1, bx + Math.round(bw * BacBlockEntity.BAS / 100) + 1, by + 6, 0xFF7BD88F);
        g.fill(bx + Math.round(bw * BacBlockEntity.HAUT / 100), by - 1, bx + Math.round(bw * BacBlockEntity.HAUT / 100) + 1, by + 6, 0xFF7BD88F);
        int l = be.lumiere(), va = p == null ? 0 : be.convient(p);
        ligne(g, font, "Lumière", be.nuit() ? "nuit" : l >= 4 ? "trop forte" : l >= 2 ? "forte" : l == 1 ? "moyenne" : "ombre", va != 0 ? 0xFFE57373 : p != null && be.vitesseLumiere(p) < 1 ? 0xFFE0B060 : 0xFF7BD88F, x, y + 41);
        if (terre) {
            float t = be.terreau();
            ligne(g, font, "Terreau", t >= 70 ? "riche" : t >= 25 ? "fatigué" : "épuisé", t >= 70 ? 0xFF7BD88F : t >= 25 ? 0xFFE0B060 : 0xFFE57373, x, y + 53);
            y += 12;
        }
        if (be.purin()) {
            ligne(g, font, "Purin", "protégé", 0xFF7BD88F, x, y + 53);
            y += 12;
        }
        if (p == null) return;
        g.fill(x + 8, y + 53, x + W - 8, y + 54, 0x20FFFFFF);
        ligne(g, font, p.plante.nom, p.mur() ? "mûr" : (int) (p.age * 100) + " %", p.mur() ? 0xFF7BD88F : Ui.TEXT, x, y + 57);
        Plant.Etat e = p.etat();
        g.drawString(font, Ui.modern(e == Plant.Etat.SAIN ? p.plante.etape(p.etape()) : e.texte), x + 8, y + 69, e == Plant.Etat.SAIN ? Ui.MUTED : e.couleur, false);
        if (p.engrais != null) ligne(g, font, "Engrais", p.engrais == Engrais.FUMIER ? "fumier" : p.engrais == Engrais.SEAU_DE_CENDRE ? "cendre" : "chimique", 0xFFD8B878, x, y + 81);
        if (p.genes != null) ligne(g, font, "OGM", p.genes.liste(), p.genes.traits().getFirst().couleur, x, y + (p.engrais == null ? 81 : 93));
    }

    private static void greffe(GuiGraphics g, Font font, GreffeBlockEntity b, int x, int y) {
        Genes genes = Genes.de(b.semence());
        boolean cours = b.etape() == GreffeBlockEntity.Etape.EN_COURS;
        x = Math.min(x, g.guiWidth() - W - 6);
        Ui.smoothRound(g, x, y, W, 58, 7, 0xC8141619);
        g.drawString(font, Ui.modernBold("Table de greffe"), x + 8, y + 6, Ui.TEXT, false);
        g.drawString(font, Ui.modern(b.conseil()), x + 8, y + 19, cours && !b.courant() ? 0xFFE57373 : 0xFF7BD88F, false);
        if (cours) {
            int bw = W - 16;
            g.fill(x + 8, y + 33, x + 8 + bw, y + 37, 0xFF2A302C);
            g.fill(x + 8, y + 33, x + 8 + Math.round(bw * b.avancee()), y + 37, 0xFF6FD8FF);
        } else {
            ligne(g, font, "Graines", b.semence().isEmpty() ? "aucune" : "" + b.semence().getCount(), b.semence().isEmpty() ? 0xFFB4B8BE : Ui.TEXT, x, y + 31);
        }
        boolean fini = b.etape() == GreffeBlockEntity.Etape.FINI;
        Trait t = Trait.deDonneur(b.donneur());
        ligne(g, font, fini ? "Résultat" : "Trait", fini ? genes == null ? "raté" : genes.liste() : t == null ? "aucun" : t.nom, fini && genes == null ? 0xFFE57373 : t != null ? t.couleur : fini ? genes.traits().getLast().couleur : 0xFFB4B8BE, x, y + 43);
    }

    /** Sous le nom d'un item : ses traits, ou ce qu'il apporte à une greffe. */
    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        Genes genes = Genes.de(event.getItemStack());
        if (genes != null) {
            for (Trait t : genes.traits()) event.getToolTip().add(Component.literal("OGM " + t.nom.toLowerCase() + " : " + t.texte.toLowerCase()).withColor(t.couleur & 0xFFFFFF));
            event.getToolTip().add(Component.literal(genes.stabilite() >= 100 ? "Lignée stable" + (genes.nom().isEmpty() ? ", à nommer d’un clic droit" : "") : "Stabilité " + genes.stabilite() + " %, " + genes.perte() + " % de pertes au semis").withStyle(ChatFormatting.GRAY));
            if (!genes.auteur().isEmpty()) event.getToolTip().add(Component.literal("Fait par : " + genes.auteur()).withStyle(ChatFormatting.GOLD));
            return;
        }
        Trait t = Trait.deDonneur(event.getItemStack());
        if (t != null && t.v("actif") > 0) event.getToolTip().add(Component.literal("Greffe : " + t.nom.toLowerCase()).withColor(t.couleur & 0xFFFFFF));
    }

    private static void engrais(GuiGraphics g, Font font, EngraisBlockEntity b, int x, int y) {
        Engrais e = b.engrais();
        boolean seFait = e.v("minutes") > 0;
        x = Math.min(x, g.guiWidth() - W - 6);
        Ui.smoothRound(g, x, y, W, seFait ? 70 : 58, 7, 0xC8141619);
        g.drawString(font, Ui.modernBold(e.nom), x + 8, y + 6, Ui.TEXT, false);
        ligne(g, font, "Doses", b.doses() + " / " + e.v("doses"), b.doses() > 0 ? 0xFF7BD88F : 0xFFE0B060, x, y + 19);
        y += 31;
        if (seFait) {
            ligne(g, font, "Prochaine", b.travaille() ? b.reste() + " min" : b.doses() >= e.v("doses") ? "plein" : "en attente", b.travaille() ? Ui.TEXT : 0xFFB4B8BE, x, y);
            y += 12;
        }
        g.drawString(font, Ui.modern("Se remplit avec :"), x + 8, y, 0xFF8A9097, false);
        g.drawString(font, Ui.modern(e.entree), x + 8, y + 11, Ui.TEXT, false);
    }

    private static void materiel(GuiGraphics g, Font font, MaterielBlockEntity m, int x, int y) {
        Materiel mat = m.materiel();
        boolean lampe = mat.genre == Materiel.Genre.LAMPE, solaire = mat == Materiel.REFLECTEUR_SOLAIRE, cuve = mat == Materiel.CUVE_A_POMPE;
        float niveau = m.niveau();
        x = Math.min(x, g.guiWidth() - W - 6);
        Ui.smoothRound(g, x, y, W, (niveau < 0 || cuve ? 46 : 58) + (m.fuites() > 0 && cuve ? 12 : 0), 7, 0xC8141619);
        g.drawString(font, Ui.modernBold(mat.nom), x + 8, y + 6, Ui.TEXT, false);
        String etat = m.grille() ? "grillée" : !m.marche() ? lampe ? "éteinte" : "arrêt" : !m.courant() ? solaire ? "pas de soleil" : "pas de courant"
                : m.sansCuve() ? m.source() == null ? "aucun tuyau" : "cuve à l’arrêt" : niveau == 0 ? "réserve vide" : solaire ? "au soleil" : lampe ? "allumée" : "en marche";
        boolean bien = m.marche() && m.courant() && !m.grille() && !m.sansCuve() && niveau != 0;
        ligne(g, font, "État", etat, bien ? 0xFF7BD88F : 0xFFE0B060, x, y + 19);
        y += 31;
        if (mat == Materiel.ROBINET_D_ARROSAGE) ligne(g, font, "Tuyau à eau", m.porteur() >= 0 ? "utilisé" : "main vide", Ui.TEXT, x, y);
        else if (!cuve) {
            ligne(g, font, m.grille() ? "À changer" : lampe ? "Bacs éclairés" : "Bacs arrosés", m.grille() ? "ampoule neuve" : m.servis() + " / " + mat.v("bacs"), Ui.TEXT, x, y);
            y += 12;
        }
        if (cuve && m.fuites() > 0) ligne(g, font, "Tuyaux", m.fuites() + (m.fuites() > 1 ? " fuites" : " fuite"), 0xFFE57373, x, y + 12);
        if (niveau >= 0) ligne(g, font, m.sale() ? "Eau non filtrée" : "Eau propre", Math.round(niveau * 100) + " %", m.sale() ? 0xFFB9C27A : 0xFF7CC4FF, x, y);
    }

    public static void ligne(GuiGraphics g, Font font, String nom, String valeur, int couleur, int x, int y) {
        g.drawString(font, Ui.modern(nom), x + 8, y, 0xFFB4B8BE, false);
        Component v = Ui.modern(valeur);
        g.drawString(font, v, x + W - 8 - font.width(v), y, couleur, false);
    }
}
