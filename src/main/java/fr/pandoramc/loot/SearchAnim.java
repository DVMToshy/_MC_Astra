package fr.pandoramc.loot;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.world.item.ItemStack;

/**
 * Animation de fouille (mélange choisi par Ethan) : tant que le joueur fouille une case voilée, ses deux mains
 * fouillent lentement chacune son tour ; quand la case se dévoile, la main droite sort l'objet trouvé,
 * le regarde et le repose. Calculs purs + état côté client (aucune classe client ici : le serveur dédié la charge aussi).
 */
public final class SearchAnim {
    public static final int STOP = 0, RUMMAGE = 1, INSPECT = 2;
    /** Une main plonge et remonte en 32 ticks (1,6 s) ; l'autre est décalée d'une demi-période. */
    public static final float PERIOD = 32F;
    /** Durée de l'inspection de l'objet trouvé. */
    public static final float INSPECT_TICKS = 56F;

    public record Anim(long startMs, int mode, ItemStack shown) {
        public float ticks() {
            return (System.currentTimeMillis() - startMs) / 50F;
        }

        /** Avancée de l'inspection (0 à 1), ou -1 pendant la fouille à deux mains. */
        public float inspect() {
            return mode == INSPECT ? Math.min(1F, ticks() / INSPECT_TICKS) : -1F;
        }
    }

    /** Joueurs en train de fouiller, par id d'entité (côté client). */
    private static final Map<Integer, Anim> ACTIVE = new ConcurrentHashMap<>();

    private SearchAnim() {}

    static void set(int entityId, int mode, ItemStack shown) {
        if (mode == STOP) ACTIVE.remove(entityId);
        else ACTIVE.put(entityId, new Anim(System.currentTimeMillis(), mode, shown));
    }

    public static void clear() {
        ACTIVE.clear();
    }

    /** Animation en cours du joueur, ou null (une inspection finie s'arrête d'elle-même). */
    public static Anim get(int entityId) {
        Anim a = ACTIVE.get(entityId);
        if (a != null && a.mode() == INSPECT && a.ticks() >= INSPECT_TICKS) {
            ACTIVE.remove(entityId, a);
            return null;
        }
        return a;
    }

    public static float ease(float p) {
        return 0.5F - 0.5F * (float) Math.cos(Math.PI * 2 * p);
    }

    /** Plongée d'une main dans le bloc, 0 (en haut) à 1 (au fond). */
    public static float dip(float t, boolean right) {
        return ease(t / PERIOD + (right ? 0F : 0.5F));
    }

    /** Main qui plonge attraper l'objet (début de l'inspection). */
    public static float reach(float p) {
        return p < 0.2F ? ease(p / 0.2F * 0.5F) : 0F;
    }

    /** Main levée vers le visage, 0 à 1. */
    public static float lift(float p) {
        if (p < 0.2F) return 0F;
        if (p < 0.4F) return ease((p - 0.2F) / 0.4F);
        if (p < 0.7F) return 1F;
        return 1F - ease((p - 0.7F) / 0.6F);
    }

    public static boolean holding(float p) {
        return p > 0.24F && p < 0.88F;
    }
}
