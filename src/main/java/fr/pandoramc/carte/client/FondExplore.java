package fr.pandoramc.carte.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;

/**
 * Carte d'un monde normal : elle se dessine là où le joueur passe (en créatif), un point par bloc, avec les couleurs des
 * cartes de Minecraft. Gardée sur le disque par images de 512 blocs.
 */
final class FondExplore implements Fond {
    private static final int COTE = 512;
    private static final int GARDEES = 160, LECTURES = 2;
    /** Un chunk déjà dessiné est regardé à nouveau après ce temps, pour suivre les constructions. */
    private static final long FRAICHEUR = 15_000, SAUVEGARDE = 30_000;
    /** Écritures en cours, l'une après l'autre. */
    private static CompletableFuture<Void> ecritures = CompletableFuture.completedFuture(null);

    private final ClientLevel monde;
    private final Path dossier;
    private final Map<Long, Region> regions = new LinkedHashMap<>(64, 0.75F, true);
    private final Set<Long> absentes = new HashSet<>();
    private final Long2LongOpenHashMap vus = new Long2LongOpenHashMap();
    private int pas;
    private long image, sauve = Util.getMillis();

    private static final class Region {
        final DynamicTexture texture;
        boolean modifiee;
        long vue;

        Region(NativeImage pixels) {
            texture = new DynamicTexture(pixels);
        }
    }

    FondExplore(ClientLevel monde, Path dossier) {
        this.monde = monde;
        this.dossier = dossier;
    }

    boolean estPour(ClientLevel autre) {
        return monde == autre;
    }

    // --- Exploration ---------------------------------------------------------------------------

    /** À chaque tick : quelques chunks autour du joueur, du plus proche au plus loin. */
    void explorer(ChunkPos centre, int rayon, int chunks) {
        long maintenant = Util.getMillis();
        int total = (2 * rayon + 1) * (2 * rayon + 1);
        for (int essais = 0; essais < 80 && chunks > 0; essais++) {
            if (pas >= total) pas = 0;
            long c = spirale(pas++);
            int cx = centre.x + ChunkPos.getX(c), cz = centre.z + ChunkPos.getZ(c);
            long cle = ChunkPos.asLong(cx, cz);
            if (maintenant - vus.getOrDefault(cle, -FRAICHEUR) < FRAICHEUR) continue;
            if (!(monde.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false) instanceof LevelChunk chunk)) continue;
            vus.put(cle, maintenant);
            dessinerChunk(chunk);
            chunks--;
        }
        if (vus.size() > 20_000) vus.clear();
        if (maintenant - sauve > SAUVEGARDE) sauver();
    }

    /** Le n-ième chunk en partant du centre et en tournant autour. */
    private static long spirale(int n) {
        if (n == 0) return ChunkPos.asLong(0, 0);
        int r = (int) Math.ceil((Math.sqrt(n + 1) - 1) / 2), cote = 2 * r, i = n - (cote - 1) * (cote - 1), d = i % cote;
        return switch (i / cote) {
            case 0 -> ChunkPos.asLong(-r + d, -r);
            case 1 -> ChunkPos.asLong(r, -r + d);
            case 2 -> ChunkPos.asLong(r - d, r);
            default -> ChunkPos.asLong(-r, r - d);
        };
    }

    private void dessinerChunk(LevelChunk chunk) {
        ChunkPos pos = chunk.getPos();
        Region region = region(Math.floorDiv(pos.x, 32), Math.floorDiv(pos.z, 32), true, true);
        NativeImage pixels = region.texture.getPixels();
        int px = Math.floorMod(pos.x, 32) * 16, pz = Math.floorMod(pos.z, 32) * 16;
        boolean nord = monde.hasChunk(pos.x, pos.z - 1), change = false;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = 0; x < 16; x++) {
            int dessus = nord ? monde.getHeight(Heightmap.Types.WORLD_SURFACE, pos.getMinBlockX() + x, pos.getMinBlockZ() - 1) - 1 : Integer.MIN_VALUE;
            for (int z = 0; z < 16; z++) {
                int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                MapColor couleur = MapColor.NONE;
                BlockState bloc = null;
                for (; y >= monde.getMinBuildHeight(); y--) {
                    bloc = chunk.getBlockState(p.set(pos.getMinBlockX() + x, y, pos.getMinBlockZ() + z));
                    couleur = bloc.getMapColor(monde, p);
                    if (couleur != MapColor.NONE) break;
                }
                int c = 0;
                if (couleur != MapColor.NONE) {
                    float lumiere;
                    if (!bloc.getFluidState().isEmpty()) {
                        int fond = y;
                        while (fond > monde.getMinBuildHeight() && y - fond < 12 && !chunk.getFluidState(p.setY(fond)).isEmpty()) fond--;
                        lumiere = 1 - (y - fond) * 0.035F;
                    } else {
                        lumiere = 0.86F + (dessus == Integer.MIN_VALUE ? 0 : Mth.clamp((y - dessus) * 0.07F, -0.2F, 0.14F));
                    }
                    c = 0xFF000000 | (int) ((couleur.col & 255) * lumiere) << 16 | (int) ((couleur.col >> 8 & 255) * lumiere) << 8
                            | (int) ((couleur.col >> 16 & 255) * lumiere);
                }
                dessus = y;
                if (pixels.getPixelRGBA(px + x, pz + z) != c) {
                    pixels.setPixelRGBA(px + x, pz + z, c);
                    change = true;
                }
            }
        }
        if (!change) return;
        region.modifiee = true;
        region.texture.bind();
        pixels.upload(0, px, pz, px, pz, 16, 16, false, false);
    }

    // --- Images de 512 blocs -------------------------------------------------------------------

    private Path fichier(long cle) {
        return dossier.resolve(ChunkPos.getX(cle) + "." + ChunkPos.getZ(cle) + ".png");
    }

    private Region region(int rx, int rz, boolean lire, boolean creer) {
        long cle = ChunkPos.asLong(rx, rz);
        Region r = regions.get(cle);
        if (r == null && lire && !absentes.contains(cle)) {
            ecritures.join();
            Path f = fichier(cle);
            if (Files.exists(f)) {
                try (var in = Files.newInputStream(f)) {
                    NativeImage n = NativeImage.read(in);
                    if (n.getWidth() == COTE && n.getHeight() == COTE) r = new Region(n);
                    else n.close();
                } catch (IOException e) {
                    LogUtils.getLogger().warn("Morceau de carte illisible : {}", f, e);
                }
            }
            if (r == null) absentes.add(cle);
            else ajouter(cle, r);
        }
        if (r == null && creer) {
            absentes.remove(cle);
            r = new Region(new NativeImage(COTE, COTE, true));
            ajouter(cle, r);
        }
        if (r != null) r.vue = image;
        return r;
    }

    private void ajouter(long cle, Region r) {
        r.vue = image;
        regions.put(cle, r);
        if (regions.size() <= GARDEES) return;
        var i = regions.values().iterator();
        while (i.hasNext() && regions.size() > GARDEES) {
            Region vieille = i.next();
            if (vieille == r || vieille.modifiee || image - vieille.vue < 2) continue;
            vieille.texture.close();
            i.remove();
        }
    }

    private void sauver() {
        sauve = Util.getMillis();
        regions.forEach((cle, r) -> {
            if (!r.modifiee) return;
            r.modifiee = false;
            NativeImage copie = new NativeImage(COTE, COTE, false);
            copie.copyFrom(r.texture.getPixels());
            Path f = fichier(cle), temporaire = f.resolveSibling(f.getFileName() + ".tmp");
            ecritures = ecritures.thenRunAsync(() -> {
                try (copie) {
                    Files.createDirectories(dossier);
                    copie.writeToFile(temporaire);
                    Files.move(temporaire, f, StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e) {
                    LogUtils.getLogger().warn("Carte non enregistrée : {}", f, e);
                }
            }, Util.ioPool());
        });
    }

    /** On quitte ce monde. */
    void fermer() {
        sauver();
        regions.values().forEach(r -> r.texture.close());
        regions.clear();
    }

    // --- Dessin --------------------------------------------------------------------------------

    @Override
    public void dessiner(GuiGraphics g, Vue vue, double pixels) {
        image++;
        int lectures = LECTURES;
        int i0 = Mth.floor(vue.blocX(0) / COTE), i1 = Mth.floor(vue.blocX(vue.largeur()) / COTE);
        int j0 = Mth.floor(vue.blocZ(0) / COTE), j1 = Mth.floor(vue.blocZ(vue.hauteur()) / COTE);
        for (int j = j0; j <= j1; j++) {
            for (int i = i0; i <= i1; i++) {
                boolean nouvelle = !regions.containsKey(ChunkPos.asLong(i, j)) && !absentes.contains(ChunkPos.asLong(i, j));
                Region r = region(i, j, lectures > 0, false);
                if (nouvelle && r != null) lectures--;
                if (r == null) continue;
                r.texture.setFilter(pixels < 1, false);
                Fond.carre(g, vue, r.texture.getId(), (double) i * COTE, (double) j * COTE, COTE);
            }
        }
    }

    @Override
    public void ranger() {
        sauver();
    }
}
