package fr.pandoramc.labo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

import fr.pandoramc.dependance.Dependance;
import fr.pandoramc.guide.Guides;
import fr.pandoramc.guide.Guides.Ligne;
import fr.pandoramc.labo.LaboReglages.Cle;
import fr.pandoramc.labo.LaboReglages.Drogue;
import fr.pandoramc.labo.LaboReglages.Objet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

/** Ce que le guide du labo ({@code guides/drogue.json}) cite des réglages de ce serveur. */
final class GuideLabo {
    /** Ce qu'on voit avec chaque effet. */
    private static final Map<Effet, String> VUE = Map.of(
            Effet.LUEUR, "Le monde se met à briller et respire doucement. C'est l'effet de base, sans ingrédient.",
            Effet.ARC, "Les couleurs tournent et des traînées suivent tout ce qui bouge.",
            Effet.GEANT, "Les autres paraissent minuscules ou immenses.",
            Effet.BRAISE, "Tout devient chaud et orange, des braises montent du sol.",
            Effet.FLOTTEMENT, "La vue tangue et le corps devient léger.",
            Effet.MAUVAIS, "Tout s'assombrit et des silhouettes apparaissent.",
            Effet.FANTOMES, "Des fantômes se promènent. Personne d'autre ne les voit.");

    private GuideLabo() {}

    static void init() {
        for (Cle c : Cle.values()) {
            Guides.valeur(c.id(), () -> c.unite.contains("0,1") ? c.val() / 10 + "," + c.val() % 10 + " L/h" : c.val() + c.unite + (c == Cle.DEGATS && c.val() > 1 ? "s" : ""));
            Guides.condition(c.id(), c::oui);
        }
        for (Objet o : Objet.values()) {
            Guides.objets("labo." + o.id(), o::ids);
            Guides.valeur("objet." + o.id(), () -> o.noms(o == Objet.ALAMBIC_REPARER ? " + " : " ou ").getString());
            Guides.condition("objet." + o.id(), () -> !o.ids().isEmpty());
        }
        for (Effet e : Effet.values()) Guides.valeur("effet." + e.id(), e::nom);
        for (Qualite q : Qualite.values()) Guides.valeur("qualite." + q.id(), () -> q.nom().toLowerCase(Locale.ROOT));
        Guides.liste("labo.effets", () -> {
            List<Ligne> out = new ArrayList<>();
            for (Effet e : Effet.values()) if (e.actif()) out.add(new Ligne(LaboReglages.effet(e).ingredients, e.nom(), e.couleur(), VUE.get(e)));
            return out;
        });
        Guides.liste("labo.qualites", () -> {
            List<Ligne> out = new ArrayList<>();
            for (Qualite q : Qualite.values()) {
                int s = LaboReglages.qualite(q).seuil;
                out.add(new Ligne(List.of(), q.nom(), q.couleur(), (s == 0 ? "En dessous. " : "À partir de " + s / 100 + "," + (s % 100 < 10 ? "0" : "") + s % 100 + " de moyenne. ")
                        + "Durée des effets : " + Math.round(q.duree() * 100) + " %."));
            }
            return out;
        });
        Guides.liste("labo.drogues", () -> {
            List<Ligne> out = new ArrayList<>();
            for (Drogue d : LaboReglages.copie().drogues.values()) {
                ResourceLocation id = ResourceLocation.tryParse(d.item);
                if (!d.actif || id == null || !BuiltInRegistries.ITEM.containsKey(id)) continue;
                boolean labo = Objet.fini(d.item) || BuiltInRegistries.ITEM.get(id) instanceof LaboItem;
                String effets = !d.effets.isEmpty() || !labo ? Effet.noms(d.effets) : "ceux du produit";
                out.add(new Ligne(List.of(d.item), new net.minecraft.world.item.ItemStack(BuiltInRegistries.ITEM.get(id)).getHoverName().getString(),
                        labo ? 0x8E6BFF : 0xD9A441, d.minutes + " min. Effets : " + effets + "." + (d.points > 0 ? " Dépendance : +" + d.points + "." : "")));
            }
            return out;
        });
        Guides.condition("dependance", () -> kind() != null);
        dependance("dependance.seuil", k -> k.threshold() + " %");
        dependance("dependance.delai", k -> k.delayMin() + " min");
        dependance("dependance.doses", k -> k.doses() + (k.doses() > 1 ? " doses" : " dose"));
        dependance("dependance.pause", k -> k.doseMin() + " min");
    }

    private static Dependance.Kind kind() {
        Dependance.Kind k = Dependance.get().drug();
        return k == null || !k.active() ? null : k;
    }

    private static void dependance(String nom, Function<Dependance.Kind, String> f) {
        Guides.valeur(nom, () -> kind() == null ? "?" : f.apply(kind()));
    }
}
