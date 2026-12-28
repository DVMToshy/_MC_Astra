package fr.pandoramc.carte.client;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.mojang.math.Axis;

import fr.pandoramc.carte.PositionsJoueurs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;

/** Les autres joueurs sur la carte ouverte, et le petit carré avec le visage qui représente chacun. */
final class JoueursCarte {
    private static final int VISAGE = 10, SOMBRE = 0xFF14181A;

    /** Un joueur là où on le dessine : il glisse vers sa dernière position connue. */
    static final class Marque {
        PositionsJoueurs.Joueur cible;
        double x, z;
    }

    private final Map<UUID, Marque> marques = new HashMap<>();
    private int tick;

    JoueursCarte() {
        PositionsJoueurs.recevoir = this::recevoir;
    }

    void tick() {
        if (tick++ % PositionsJoueurs.RYTHME == 0) PacketDistributor.sendToServer(new PositionsJoueurs.Demande());
    }

    void fermer() {
        PositionsJoueurs.recevoir = joueurs -> {};
    }

    private void recevoir(List<PositionsJoueurs.Joueur> joueurs) {
        Set<UUID> presents = new HashSet<>();
        for (PositionsJoueurs.Joueur j : joueurs) {
            presents.add(j.id());
            Marque m = marques.computeIfAbsent(j.id(), id -> new Marque());
            // arrivé, ou téléporté : pas de glissade à travers la carte
            if (m.cible == null || Mth.square(j.x() - m.x) + Mth.square(j.z() - m.z) > 100 * 100) {
                m.x = j.x();
                m.z = j.z();
            }
            m.cible = j;
        }
        marques.keySet().retainAll(presents);
    }

    /** Les joueurs à dessiner, à leur place de maintenant. */
    Iterable<Marque> avancer(float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        double part = 1 - Math.exp(-mc.getTimer().getRealtimeDeltaTicks() * 0.3);
        for (Marque m : marques.values()) {
            Player proche = mc.level.getPlayerByUUID(m.cible.id());
            if (proche != null) {
                m.x = Mth.lerp(partialTick, proche.xo, proche.getX());
                m.z = Mth.lerp(partialTick, proche.zo, proche.getZ());
            } else {
                m.x = Mth.lerp(part, m.x, m.cible.x());
                m.z = Mth.lerp(part, m.z, m.cible.z());
            }
        }
        return marques.values();
    }

    static PlayerSkin skin(UUID joueur) {
        var connexion = Minecraft.getInstance().getConnection();
        PlayerInfo info = connexion == null ? null : connexion.getPlayerInfo(joueur);
        return info != null ? info.getSkin() : DefaultPlayerSkin.get(joueur);
    }

    /** Visage dans un carré, avec une pointe du côté où le joueur regarde (0 = sud, donc vers le bas de la carte). */
    static void carre(GuiGraphics g, PlayerSkin skin, float x, float y, float angle, int bord) {
        int r = VISAGE / 2;
        g.pose().pushPose();
        g.pose().translate(Math.round(x), Math.round(y), 10);
        g.pose().pushPose();
        g.pose().mulPose(Axis.ZP.rotationDegrees(angle + 180));
        g.pose().scale(0.25F, 0.25F, 1);
        pointe(g, -78, 16, 40, SOMBRE);
        pointe(g, -69, 10, 28, bord);
        g.pose().popPose();
        g.fill(-r - 2, -r - 2, r + 2, r + 2, SOMBRE);
        g.fill(-r - 1, -r - 1, r + 1, r + 1, bord);
        PlayerFaceRenderer.draw(g, skin, -r, -r, VISAGE);
        g.pose().popPose();
    }

    /** Triangle, pointe en haut, dessiné ligne par ligne : il tourne autour du carré. */
    private static void pointe(GuiGraphics g, int haut, int large, int longueur, int couleur) {
        for (int i = 0; i < longueur; i++) {
            int demi = Math.max(1, i * large / longueur);
            g.fill(-demi, haut + i, demi, haut + i + 1, couleur);
        }
    }
}
