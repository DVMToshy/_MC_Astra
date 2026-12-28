package fr.pandoramc.carte;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

import org.tukaani.xz.XZInputStream;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;

/**
 * Le fichier compact d'une carte. Chaque région (32 × 32 chunks) y est rangée à part : la liste de ses blocs, puis un
 * octet par bloc, colonne par colonne, le tout compressé en xz. {@link #ecrire} en refait un vrai fichier de région.
 */
final class Paquet implements Closeable {
    private static final byte[] ENTETE = "HARLAN1\n".getBytes(StandardCharsets.US_ASCII);
    private static final int CHUNKS = 1024, TRANCHES = 24, BLOCS = 4096;
    /** Numéro de bloc d'une tranche qui n'est pas faite d'un seul bloc. */
    private static final int MELANGE = 0xFFFF;
    private static final int VERSION_DONNEES = 3955;   // Minecraft 1.21.1

    record Region(int x, int z, long debut, int taille, int brut, int crc) {
        String fichier() {
            return "r." + x + "." + z + ".mca";
        }
    }

    private final FileChannel canal;
    private final Map<String, String> remplace;
    final List<Region> regions = new ArrayList<>();

    /** {@code remplace} : les blocs à remplacer par d'autres, sans le « minecraft: » du début. */
    Paquet(Path fichier, Map<String, String> remplace) throws IOException {
        this.remplace = remplace;
        canal = FileChannel.open(fichier, StandardOpenOption.READ);
        try {
            ByteBuffer b = lire(0, 12);
            byte[] debut = new byte[8];
            b.get(debut);
            int n = b.getInt();
            if (!Arrays.equals(debut, ENTETE) || n < 1 || n > 100_000) throw new IOException("Ce fichier n'est pas une carte : " + fichier);
            b = lire(12, n * 32);
            for (int i = 0; i < n; i++) {
                int x = b.getInt(), z = b.getInt();
                long position = b.getLong();
                int taille = b.getInt(), brut = b.getInt();
                b.getInt();
                regions.add(new Region(x, z, position, taille, brut, b.getInt()));
            }
        } catch (IOException | RuntimeException e) {
            canal.close();
            throw e;
        }
    }

    @Override
    public void close() throws IOException {
        canal.close();
    }

    private ByteBuffer lire(long position, int taille) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(taille);
        while (b.hasRemaining()) {
            int lu = canal.read(b, position + b.position());
            if (lu < 0) throw new IOException("Carte incomplète");
        }
        return b.flip();
    }

    /** Écrit le fichier de région dans {@code dossier}. Plusieurs régions peuvent être écrites en même temps. */
    void ecrire(Region r, Path dossier) throws IOException {
        byte[] brut = new byte[r.brut];
        try (DataInputStream xz = new DataInputStream(new XZInputStream(new ByteArrayInputStream(lire(r.debut, r.taille).array())))) {
            xz.readFully(brut);
        }
        CRC32 crc = new CRC32();
        crc.update(brut);
        if ((int) crc.getValue() != r.crc) throw new IOException("Région abîmée dans la carte : " + r.fichier());

        DataInputStream in = new DataInputStream(new BufferedInputStream(new ByteArrayInputStream(brut)));
        CompoundTag[] blocs = new CompoundTag[in.readUnsignedShort()];
        for (int i = 0; i < blocs.length; i++) blocs[i] = bloc(in.readUTF());
        // deux blocs remplacés par le même ne font plus qu'une entrée de palette
        int[] unique = new int[blocs.length];
        Map<CompoundTag, Integer> vus = new HashMap<>();
        for (int i = 0; i < blocs.length; i++) {
            Integer deja = vus.putIfAbsent(blocs[i], i);
            unique[i] = deja == null ? i : deja;
        }
        CompoundTag[] biomes = new CompoundTag[in.readUnsignedShort()];
        for (int i = 0; i < biomes.length; i++) biomes[i] = biome(in);
        int[] biomeDe = numeros(in), blocDe = numeros(in);
        int melanges = 0;
        for (int b : blocDe) if (b == MELANGE) melanges++;
        byte[] bas = in.readNBytes(melanges * BLOCS);
        byte[] haut = blocs.length > 256 ? in.readNBytes(melanges * BLOCS) : null;

        Sortie region = new Sortie(4 << 20);
        region.write(new byte[8192]);
        ByteBuffer table = ByteBuffer.allocate(8192);
        int heure = (int) (System.currentTimeMillis() / 1000);
        Deflater deflater = new Deflater(4);
        try {
            int melange = 0;
            int[] local = new int[blocs.length], tranche = new int[BLOCS];
            for (int c = 0; c < CHUNKS; c++) {
                ListTag sections = new ListTag();
                for (int t = 0; t < TRANCHES; t++) {
                    int n = c * TRANCHES + t;
                    CompoundTag section = new CompoundTag();
                    section.putByte("Y", (byte) (t - 4));
                    if (blocDe[n] == MELANGE) {
                        int p = melange++ * BLOCS;
                        // rangés z, x, y dans le paquet ; le jeu les veut y, z, x
                        for (int i = 0; i < BLOCS; i++) {
                            int de = p + ((i >> 4 & 15) << 8 | (i & 15) << 4 | i >> 8);
                            tranche[i] = unique[bas[de] & 255 | (haut == null ? 0 : (haut[de] & 255) << 8)];
                        }
                        section.put("block_states", etats(tranche, blocs, local));
                    } else {
                        CompoundTag etats = new CompoundTag();
                        ListTag palette = new ListTag();
                        palette.add(blocs[unique[blocDe[n]]]);
                        etats.put("palette", palette);
                        section.put("block_states", etats);
                    }
                    section.put("biomes", biomes[biomeDe[n]]);
                    sections.add(section);
                }
                int debut = region.size();
                region.write(new byte[5]);
                deflater.reset();
                DeflaterOutputStream zlib = new DeflaterOutputStream(region, deflater, 8192);
                DataOutputStream out = new DataOutputStream(new BufferedOutputStream(zlib, 16384));
                NbtIo.write(chunk(r.x * 32 + c % 32, r.z * 32 + c / 32, sections), out);
                out.flush();
                zlib.finish();
                int longueur = region.size() - debut - 4;
                region.entier(debut, longueur);
                region.octets()[debut + 4] = 2;   // zlib
                int secteurs = (longueur + 4 + 4095) / 4096;
                region.write(new byte[debut + secteurs * 4096 - region.size()]);
                table.putInt(c * 4, debut / 4096 << 8 | secteurs);
                table.putInt(4096 + c * 4, heure);
            }
        } finally {
            deflater.end();
        }
        System.arraycopy(table.array(), 0, region.octets(), 0, 8192);
        try (FileChannel f = FileChannel.open(dossier.resolve(r.fichier()), StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
            ByteBuffer b = ByteBuffer.wrap(region.octets(), 0, region.size());
            while (b.hasRemaining()) f.write(b);
        }
    }

    private static CompoundTag etats(int[] tranche, CompoundTag[] blocs, int[] local) {
        ListTag palette = new ListTag();
        Arrays.fill(local, -1);
        for (int b : tranche) {
            if (local[b] >= 0) continue;
            local[b] = palette.size();
            palette.add(blocs[b]);
        }
        CompoundTag etats = new CompoundTag();
        etats.put("palette", palette);
        if (palette.size() == 1) return etats;
        int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(palette.size() - 1)), parLong = 64 / bits;
        long[] data = new long[(BLOCS + parLong - 1) / parLong];
        for (int i = 0; i < BLOCS; i++) data[i / parLong] |= (long) local[tranche[i]] << i % parLong * bits;
        etats.put("data", new LongArrayTag(data));
        return etats;
    }

    private static CompoundTag chunk(int x, int z, ListTag sections) {
        CompoundTag c = new CompoundTag();
        c.putInt("DataVersion", VERSION_DONNEES);
        c.putInt("xPos", x);
        c.putInt("yPos", -4);
        c.putInt("zPos", z);
        c.putString("Status", "minecraft:full");
        c.putLong("LastUpdate", 0);
        c.putLong("InhabitedTime", 0);
        c.putBoolean("isLightOn", false);   // le jeu calcule la lumière au premier passage
        c.put("sections", sections);
        c.put("Heightmaps", new CompoundTag());
        for (String vide : new String[] { "block_entities", "block_ticks", "fluid_ticks", "PostProcessing" }) c.put(vide, new ListTag());
        CompoundTag structures = new CompoundTag();
        structures.put("References", new CompoundTag());
        structures.put("starts", new CompoundTag());
        c.put("structures", structures);
        return c;
    }

    /** {@code minecraft:oak_log[axis=y]} comme le jeu l'enregistre. */
    private CompoundTag bloc(String nom) {
        CompoundTag bloc = new CompoundTag();
        int crochet = nom.indexOf('[');
        String id = (crochet < 0 ? nom : nom.substring(0, crochet)).substring("minecraft:".length());
        bloc.putString("Name", "minecraft:" + remplace.getOrDefault(id, id));
        if (crochet >= 0) {
            CompoundTag proprietes = new CompoundTag();
            for (String p : nom.substring(crochet + 1, nom.length() - 1).split(",")) {
                int egal = p.indexOf('=');
                proprietes.putString(p.substring(0, egal), p.substring(egal + 1));
            }
            bloc.put("Properties", proprietes);
        }
        return bloc;
    }

    private static CompoundTag biome(DataInputStream in) throws IOException {
        ListTag palette = new ListTag();
        int n = in.readUnsignedByte();
        for (int i = 0; i < n; i++) palette.add(StringTag.valueOf(in.readUTF()));
        long[] data = new long[in.readUnsignedByte()];
        for (int i = 0; i < data.length; i++) data[i] = in.readLong();
        CompoundTag biome = new CompoundTag();
        biome.put("palette", palette);
        if (data.length > 0) biome.put("data", new LongArrayTag(data));
        return biome;
    }

    private static int[] numeros(DataInputStream in) throws IOException {
        int[] n = new int[CHUNKS * TRANCHES];
        for (int i = 0; i < n.length; i++) n[i] = in.readUnsignedShort();
        return n;
    }

    /** Un tableau d'octets qui grandit et qu'on peut corriger sans le recopier. */
    private static final class Sortie extends ByteArrayOutputStream {
        Sortie(int taille) {
            super(taille);
        }

        byte[] octets() {
            return buf;
        }

        void entier(int position, int valeur) {
            ByteBuffer.wrap(buf).putInt(position, valeur);
        }

        @Override
        public void write(byte[] b) {
            write(b, 0, b.length);
        }
    }
}
