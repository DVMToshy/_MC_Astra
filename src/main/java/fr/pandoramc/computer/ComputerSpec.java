package fr.pandoramc.computer;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Description d'un ordinateur, lue dans computers.json (fabriqué par pcs_jeu.py) : écran rabattable ou non,
 * charnière, dalles de l'écran allumé (en pixels du modèle tourné vers le nord), famille d'images d'écran,
 * néons, formes de collision ; {@code terminal} : PC de faction (relié au générateur, connexion par compte) ; {@code admin} : PC administration de faction.
 */
public record ComputerSpec(String id, boolean lid, float pivotY, float pivotZ, String screenFamily, int screenW, int screenH,
                           boolean clock, boolean glowBase, boolean glowLid, List<Panel> panels, float[] shapeClosed, float[] shapeOpen,
                           boolean terminal, boolean admin) {

    /** Une dalle d'écran : rectangle face au nord, part de l'image (u0..u1), et rotation éventuelle autour de Y (écran incurvé). */
    public record Panel(float x0, float x1, float y0, float y1, float z, float u0, float u1, float rot, float ox, float oz) {}

    static ComputerSpec parse(JsonObject o) {
        List<Panel> panels = new ArrayList<>();
        for (JsonElement e : o.getAsJsonArray("screens")) {
            JsonObject p = e.getAsJsonObject();
            panels.add(new Panel(f(p, "x0"), f(p, "x1"), f(p, "y0"), f(p, "y1"), f(p, "z"), f(p, "u0"), f(p, "u1"),
                    f(p, "rot"), f(p, "ox"), f(p, "oz")));
        }
        boolean lid = o.get("lid").getAsBoolean();
        return new ComputerSpec(o.get("id").getAsString(), lid, lid ? f(o, "pivotY") : 0f, lid ? f(o, "pivotZ") : 0f,
                o.get("ecran").getAsString(), o.get("w").getAsInt(), o.get("h").getAsInt(), o.get("clock").getAsBoolean(),
                o.get("glowBase").getAsBoolean(), o.get("glowLid").getAsBoolean(), panels,
                floats(o.getAsJsonArray("shapeClosed")), o.has("shapeOpen") ? floats(o.getAsJsonArray("shapeOpen")) : null,
                o.has("terminal") && o.get("terminal").getAsBoolean(), o.has("admin") && o.get("admin").getAsBoolean());
    }

    private static float f(JsonObject o, String key) {
        return o.has(key) ? o.get(key).getAsFloat() : 0f;
    }

    private static float[] floats(JsonArray a) {
        float[] out = new float[a.size()];
        for (int i = 0; i < out.length; i++) out[i] = a.get(i).getAsFloat();
        return out;
    }
}
