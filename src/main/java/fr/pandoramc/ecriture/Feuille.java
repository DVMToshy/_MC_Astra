package fr.pandoramc.ecriture;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * Ce qui est écrit / dessiné sur une feuille :
 * - une image de {@link #W}×{@link #H} points (0 = rien, 1 = crayon, 2 = encre du stylo), gardée compressée ;
 * - des lignes de texte posées où l'on a cliqué (x, y = coin haut-gauche en points de l'image).
 */
public final class Feuille {
    public static final int W = 100, H = 130;
    public static final int MAX_NOTES = 80, MAX_LEN = 64;
    public static final byte VIDE = 0, CRAYON = 1, STYLO = 2;

    public record Note(int x, int y, int ink, String text) {
        public static final Codec<Note> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.fieldOf("x").forGetter(Note::x),
                Codec.INT.fieldOf("y").forGetter(Note::y),
                Codec.INT.fieldOf("encre").forGetter(Note::ink),
                Codec.STRING.fieldOf("texte").forGetter(Note::text)).apply(i, Note::new));
        public static final StreamCodec<ByteBuf, Note> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Note::x,
                ByteBufCodecs.VAR_INT, Note::y,
                ByteBufCodecs.VAR_INT, Note::ink,
                ByteBufCodecs.stringUtf8(MAX_LEN * 4), Note::text,
                Note::new);
    }

    private final byte[] packed;
    private final List<Note> notes;
    /** Usure : graine = aspect propre à la feuille (0 = pas encore tirée) ; usure = nombre de fois qu'on a réécrit dessus. */
    private final int seed, usure;
    private byte[] pixels;

    private Feuille(byte[] packed, List<Note> notes, int seed, int usure) {
        this.packed = packed;
        this.notes = List.copyOf(notes);
        this.seed = seed;
        this.usure = usure;
    }

    public static final Codec<Feuille> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.BYTE_BUFFER.xmap(Feuille::bytes, ByteBuffer::wrap).fieldOf("encre").forGetter(f -> f.packed),
            Note.CODEC.listOf().fieldOf("textes").forGetter(Feuille::notes),
            Codec.INT.optionalFieldOf("graine", 0).forGetter(Feuille::seed),
            Codec.INT.optionalFieldOf("usure", 0).forGetter(Feuille::usure)).apply(i, Feuille::new));
    public static final StreamCodec<ByteBuf, Feuille> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.byteArray(W * H + 1024), f -> f.packed,
            Note.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_NOTES)), Feuille::notes,
            ByteBufCodecs.INT, Feuille::seed,
            ByteBufCodecs.VAR_INT, Feuille::usure,
            Feuille::new);

    private static byte[] bytes(ByteBuffer buffer) {
        byte[] out = new byte[buffer.remaining()];
        buffer.duplicate().get(out);
        return out;
    }

    public static Feuille of(byte[] pixels, List<Note> notes) {
        return of(pixels, notes, 0, 0);
    }

    public static Feuille of(byte[] pixels, List<Note> notes, int seed, int usure) {
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
        deflater.setInput(pixels);
        deflater.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf));
        deflater.end();
        Feuille f = new Feuille(out.toByteArray(), notes, seed, usure);
        f.pixels = pixels.clone();
        return f;
    }

    public List<Note> notes() {
        return notes;
    }

    public int seed() {
        return seed;
    }

    public int usure() {
        return usure;
    }

    /** Même chose écrite / dessinée (sans regarder l'usure). */
    public boolean sameContent(Feuille o) {
        return o != null && Arrays.equals(packed, o.packed) && notes.equals(o.notes);
    }

    /** L'image décompressée (ne pas modifier : faire une copie). Image vide si les données sont abîmées. */
    public byte[] pixels() {
        if (pixels == null) {
            byte[] out = new byte[W * H];
            Inflater inflater = new Inflater();
            try {
                inflater.setInput(packed);
                int n = 0;
                while (n < out.length && !inflater.finished()) {
                    int k = inflater.inflate(out, n, out.length - n);
                    if (k == 0 && (inflater.needsInput() || inflater.needsDictionary())) break;
                    n += k;
                }
                if (n != out.length) Arrays.fill(out, VIDE);
            } catch (DataFormatException e) {
                Arrays.fill(out, VIDE);
            } finally {
                inflater.end();
            }
            pixels = out;
        }
        return pixels;
    }

    public boolean hasDrawing() {
        for (byte b : pixels()) if (b != VIDE) return true;
        return false;
    }

    public boolean isEmpty() {
        return notes.isEmpty() && !hasDrawing();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Feuille f && sameContent(f) && seed == f.seed && usure == f.usure;
    }

    @Override
    public int hashCode() {
        return (31 * Arrays.hashCode(packed) + notes.hashCode()) * 31 + seed * 17 + usure;
    }
}
