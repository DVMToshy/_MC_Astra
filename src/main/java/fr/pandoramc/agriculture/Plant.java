package fr.pandoramc.agriculture;

import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/** Un plant dans un bac : son âge (0 à 1), ce dont il a souffert (en secondes) et ses notes. */
public final class Plant {
    /** Ce qui se voit ; l'ordre est celui des noms de modèles. */
    public enum Etat {
        SAIN("sain", "En pleine forme", 0xFF7BD88F), SEC("sec", "Trop sec : arrose-le", 0xFFE0B060), NOYE("noye", "Trop d’eau : laisse sécher", 0xFF6FB3E0),
        PALE("pale", "Manque de lumière", 0xFFE6E7B0), BRULE("brule", "Brûlé (soleil ou engrais)", 0xFFFF9A5A), MALADE("noye", "Moisissure : à soigner", 0xFFB9D08A), MORT("mort", "Mort : à arracher", 0xFFE57373),
        TREMPE("noye", "Trop de pluie : mets un toit", 0xFF6FB3E0), GEL("gel", "Gelé par la neige : mets un toit", 0xFF9FDCF5),
        GRIGNOTE("mange", "Grignoté par une chenille", 0xFFE0B060), MANGE("mange", "Mangé par une chenille : à arracher", 0xFFE57373);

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
    /** À partir de cette part mangée, il ne reste presque que les tiges. */
    static final float MOITIE = 0.45F;

    public final Plante plante;
    public float age;
    float sec, noye, pale, brule, malade;
    /** Temps passé sous la pluie et sous la neige. */
    float pluie, gel;
    /** Temps passé avec la bonne quantité d'eau, et temps total. */
    float bon, total;
    /** Part mangée par les chenilles, 0 à 1 ; à 1 il ne reste que le trognon. */
    float mange;
    /** Heure du monde de la dernière bouchée. */
    long mordu = -1000;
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
        if (mort) return mange >= 1 ? Etat.MANGE : Etat.MORT;
        if (gel >= VISIBLE) return Etat.GEL;
        if (estMalade) return Etat.MALADE;
        if (trempe()) return Etat.TREMPE;
        float pire = Math.max(Math.max(sec, noye), Math.max(pale, brule));
        if (pire < VISIBLE) return mange > 0.03F ? Etat.GRIGNOTE : Etat.SAIN;
        return pire == sec ? Etat.SEC : pire == noye ? Etat.NOYE : pire == brule ? Etat.BRULE : Etat.PALE;
    }

    /** La pluie fait du bien ; elle ne noie que si elle dure, et cela se voit à la moitié du délai réglé. */
    boolean trempe() {
        int max = AgriReglages.g("mort_pluie") * 60;
        return max > 0 && pluie >= max / 2F;
    }

    public String modele() {
        int e = etape();
        String nom = (plante.champignon && e == 0 ? "mycelium" : plante.id()) + "_" + e + "_";
        Etat etat = etat();
        // Bien entamée, une plante montre surtout ses morsures, même si elle souffre d'autre chose.
        if (etat == Etat.GRIGNOTE || etat == Etat.MANGE || !mort && mange >= MOITIE) return nom + "mange" + (mange >= 1 ? 3 : mange >= MOITIE ? 2 : 1);
        if (luit()) return nom + "lumi";
        return nom + (plante.champignon && etat == Etat.PALE ? "sain" : etat.modele);
    }

    /** Note de l'eau : 1 à 3, selon le temps passé dans la zone verte de la jauge. */
    /** OGM lumineux vivant : il éclaire. */
    boolean brille() {
        return !mort && etape() > 0 && trait(Trait.LUMINEUX) > 0;
    }

    /** OGM lumineux en bonne santé : il a ses propres modèles. S'il souffre, il perd ses couleurs. */
    boolean luit() {
        return trait(Trait.LUMINEUX) > 0 && etat() == Etat.SAIN;
    }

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
        t.putFloat("Pluie", pluie);
        t.putFloat("Gel", gel);
        t.putFloat("Bon", bon);
        t.putFloat("Total", total);
        t.putFloat("Mange", mange);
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
        x.pluie = t.getFloat("Pluie");
        x.gel = t.getFloat("Gel");
        x.bon = t.getFloat("Bon");
        x.total = t.getFloat("Total");
        x.mange = t.getFloat("Mange");
        x.abime = t.getBoolean("Abime");
        x.estMalade = t.getBoolean("EstMalade");
        x.mort = t.getBoolean("Mort");
        x.auto = t.getBoolean("Auto");
        x.genes = t.contains("Genes") ? Genes.load(t.getCompound("Genes")) : null;
        x.engrais = Engrais.parId(t.getString("Engrais"));
        return x;
    }
}
