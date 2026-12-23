package fr.pandoramc.agriculture;

import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/** Un plant dans un bac : son âge (0 à 1), ce dont il a souffert (en secondes) et ses notes. */
public final class Plant {
    /** Ce qui se voit ; l'ordre est celui des noms de modèles. */
    public enum Etat {
        SAIN("sain", "En pleine forme", 0xFF7BD88F), SEC("sec", "Trop sec : arrose-le", 0xFFE0B060), NOYE("noye", "Trop d’eau : laisse sécher", 0xFF6FB3E0),
        PALE("pale", "Manque de lumière", 0xFFE6E7B0), BRULE("brule", "Brûlé (soleil ou engrais)", 0xFFFF9A5A), MALADE("noye", "Moisissure : à soigner", 0xFFB9D08A), MORT("mort", "Mort : à arracher", 0xFFE57373);

        public final String modele, texte;
        public final int couleur;

        Etat(String modele, String texte, int couleur) {
            this.modele = modele;
            this.texte = texte;
            this.couleur = couleur;
        }
    }

    /** Un défaut se voit après ce temps, en secondes. */
    static final float VISIBLE = 20;

    public final Plante plante;
    public float age;
    float sec, noye, pale, brule, malade;
    /** Temps passé avec la bonne quantité d'eau, et temps total. */
    float bon, total;
    /** A déjà souffert : la récolte sera moins belle. */
    boolean abime, estMalade, mort;
    /** Arrosé par une machine : bien, mais jamais parfait. */
    boolean auto;
    /** Engrais reçu pendant cette pousse. */
    @Nullable
    public Engrais engrais;
    /** Traits de cette plante greffée. */
    @Nullable
    public Genes genes;

    Plant(Plante plante) {
        this.plante = plante;
    }

    public boolean mur() {
        return age >= 1 && !mort;
    }

    /** Effet d'un trait en proportion (0,5 pour 50 %), 0 sans ce trait. */
    float trait(Trait t) {
        return Genes.effet(genes, t) / 100F;
    }

    public int etape() {
        return age >= 1 ? 3 : age >= 0.6F ? 2 : age >= 0.25F ? 1 : 0;
    }

    /** Taille dans l'étape, par petits pas : le plant grandit un peu entre deux modèles. */
    public float taille() {
        float[] debut = {0, 0.25F, 0.6F, 1, 1.4F};
        int e = etape();
        if (e == 3) return 1;
        int pas = (int) ((age - debut[e]) / (debut[e + 1] - debut[e]) * 4);
        return 0.72F + 0.09F * Math.clamp(pas, 0, 3);
    }

    public Etat etat() {
        if (mort) return Etat.MORT;
        if (estMalade) return Etat.MALADE;
        float pire = Math.max(Math.max(sec, noye), Math.max(pale, brule));
        if (pire < VISIBLE) return Etat.SAIN;
        return pire == sec ? Etat.SEC : pire == noye ? Etat.NOYE : pire == brule ? Etat.BRULE : Etat.PALE;
    }

    public String modele() {
        int e = etape();
        return (plante.champignon && e == 0 ? "mycelium" : plante.id()) + "_" + e + "_" + (plante.champignon && etat() == Etat.PALE ? "sain" : etat().modele);
    }

    /** Note de l'eau : 1 à 3, selon le temps passé dans la zone verte de la jauge. */
    float noteEau() {
        float n = total <= 0 ? 2 : 1 + 2 * Math.min(1, bon / total * 1.15F);
        return auto && AgriReglages.oui("auto_note") ? Math.min(2, n) : n;
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putString("Plante", plante.id());
        t.putFloat("Age", age);
        t.putFloat("Sec", sec);
        t.putFloat("Noye", noye);
        t.putFloat("Pale", pale);
        t.putFloat("Brule", brule);
        t.putFloat("Malade", malade);
        t.putFloat("Bon", bon);
        t.putFloat("Total", total);
        t.putBoolean("Abime", abime);
        t.putBoolean("EstMalade", estMalade);
        t.putBoolean("Mort", mort);
        t.putBoolean("Auto", auto);
        if (genes != null) t.put("Genes", genes.save());
        if (engrais != null) t.putString("Engrais", engrais.id());
        return t;
    }

    static Plant load(CompoundTag t) {
        Plante p = Plante.parId(t.getString("Plante"));
        if (p == null) return null;
        Plant x = new Plant(p);
        x.age = t.getFloat("Age");
        x.sec = t.getFloat("Sec");
        x.noye = t.getFloat("Noye");
        x.pale = t.getFloat("Pale");
        x.brule = t.getFloat("Brule");
        x.malade = t.getFloat("Malade");
        x.bon = t.getFloat("Bon");
        x.total = t.getFloat("Total");
        x.abime = t.getBoolean("Abime");
        x.estMalade = t.getBoolean("EstMalade");
        x.mort = t.getBoolean("Mort");
        x.auto = t.getBoolean("Auto");
        x.genes = t.contains("Genes") ? Genes.load(t.getCompound("Genes")) : null;
        x.engrais = Engrais.parId(t.getString("Engrais"));
        return x;
    }
}
