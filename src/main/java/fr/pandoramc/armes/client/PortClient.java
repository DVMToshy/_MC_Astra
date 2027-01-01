package fr.pandoramc.armes.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.armes.ArmesPortees;
import fr.pandoramc.armes.ArmesPortees.Arme;
import fr.pandoramc.armes.ArmesPortees.Portees;
import fr.pandoramc.armes.TaczGuns;
import fr.pandoramc.coma.client.ComaClient;
import fr.pandoramc.outfit.client.Ajustement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Les armes rangées sur les joueurs : les longues dans le dos (deux au plus, croisées), les petites à la ceinture
 * (une sur chaque hanche). Elles se balancent avec les mouvements, et la main va les chercher et les remettre en place.
 * La place d'une arme sortie reste libre : les autres ne bougent pas.
 *
 * Tout est mesuré sur le modèle de l'arme (celui de TaCZ ou le nôtre) : une nouvelle arme n'a rien à régler ici.
 */
public final class PortClient {
    private static final float DEG = Mth.DEG_TO_RAD, PX = 1 / 16F;
    /** À partir de cette longueur, en pixels, une arme blanche va dans le dos. */
    private static final float LONGUE = 15;
    /** Moments du geste, en ticks : l'arme rangée est lâchée, la main revient (ou va à l'autre arme), la nouvelle est devant. */
    private static final float RANGER = 6, PRENDRE = 5, REVENIR = 7;

    /** Longueur voulue sur le corps, en pixels, des armes dont l'affichage en main est minuscule. */
    private static final Map<ResourceLocation, Float> TAILLES = Map.of(id("marteau"), 9F, id("scie"), 11F, id("planche_cloutee"), 20F, id("faucille"), 14.5F);
    /** Armes à retourner : le marteau pend la tête en haut, et la scie est modélisée le manche en haut. */
    private static final List<ResourceLocation> A_RETOURNER = List.of(id("marteau"), id("scie"));

    /**
     * Une arme mesurée sur son modèle brut (affichage NONE).
     * @param centre  milieu de l'arme, en blocs
     * @param repere  axes de l'arme : x = dessus, y = du manche vers la pointe, z = côté plat
     * @param echelle taille une fois portée
     * @param longueur, largeur, epaisseur en pixels, une fois portée
     */
    private record Mesure(Vector3f centre, Matrix3f repere, float echelle, float longueur, float largeur, float epaisseur) {}

    /** Une arme et sa place : dans le dos ou à la ceinture, 0 ou 1, -1 si elle ne tient plus sur le corps. */
    private record Rangee(Arme arme, boolean dos, int rang) {}

    /** La main range une arme, en sort une autre, ou les deux. */
    private record Geste(@Nullable Rangee range, @Nullable Rangee sort, float debut, float[] bras) {
        float lache() {
            return range == null ? 0 : RANGER;
        }

        float prise() {
            return sort == null ? lache() : lache() + PRENDRE;
        }

        float fin() {
            return prise() + REVENIR;
        }
    }

    private static final class Etat {
        List<Rangee> armes = List.of();
        Portees vues = Portees.RIEN;
        int main = -1, choisie = -1;
        boolean connu;
        @Nullable Geste geste;
        /** Position des bras et du buste à la dernière image : le geste part de là. */
        final float[] bras = new float[13];
        Vec3 vitesse = Vec3.ZERO;
        /** Balancement : côté, écart du corps, avant-arrière. Valeur, valeur d'avant, vitesse. */
        final float[] angle = new float[3], avant = new float[3], elan = new float[3];
    }

    private static final Map<Player, Etat> ETATS = new WeakHashMap<>();
    private static final Map<Object, Mesure> MESURES = new WeakHashMap<>();

    private PortClient() {}

    private static ResourceLocation id(String nom) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, nom);
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(PortClient::couches);
        NeoForge.EVENT_BUS.register(PortClient.class);
    }

    private static void couches(EntityRenderersEvent.AddLayers event) {
        for (PlayerSkin.Model skin : event.getSkins()) {
            EntityRenderer<? extends Player> renderer = event.getSkin(skin);
            if (renderer instanceof PlayerRenderer player) player.addLayer(new Couche(player));
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ArmesPortees.CLIENT.clear();
        ETATS.clear();
    }

    // ---------------------------------------------------------------- suivi des joueurs

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) return;
        for (AbstractClientPlayer player : mc.level.players()) {
            Portees portees = player == mc.player ? ArmesPortees.lire(player) : ArmesPortees.CLIENT.getOrDefault(player.getId(), Portees.RIEN);
            suivre(player, ETATS.computeIfAbsent(player, p -> new Etat()), portees);
        }
    }

    /** Dès l'image où l'arme en main change, sinon elle apparaîtrait un instant dans la main avant le geste. */
    @SubscribeEvent
    public static void onFrame(RenderFrameEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) return;
        for (AbstractClientPlayer player : mc.level.players()) {
            Etat etat = ETATS.get(player);
            if (etat == null) continue;
            if (player != mc.player) actualiser(player, etat, ArmesPortees.CLIENT.getOrDefault(player.getId(), Portees.RIEN));
            else if (player.getInventory().selected != etat.choisie) actualiser(player, etat, ArmesPortees.lire(player));
        }
    }

    private static void suivre(Player player, Etat etat, Portees portees) {
        actualiser(player, etat, portees);
        etat.connu = true;
        Geste g = etat.geste;
        // Un coup ou une chute au sol coupent le geste.
        if (g != null && (player.tickCount - g.debut > g.fin() || player.swinging && g.sort != null || empeche(player))) etat.geste = null;
        balancer(player, etat);
    }

    private static void actualiser(Player player, Etat etat, Portees portees) {
        etat.choisie = player.getInventory().selected;
        if (portees != etat.vues) {
            List<Rangee> armes = ranger(portees);
            if (etat.connu && portees.main() != etat.main) geste(player, etat, armes, portees.main());
            etat.vues = portees;
            etat.armes = armes;
            etat.main = portees.main();
        }
    }

    private static boolean empeche(LivingEntity e) {
        return e.isSleeping() || e.isFallFlying() || e.isVisuallySwimming() || !e.isAlive() || ComaClient.couche(e);
    }

    /** Donne sa place à chaque arme, dans l'ordre de l'inventaire. */
    private static List<Rangee> ranger(Portees portees) {
        List<Rangee> out = new ArrayList<>();
        boolean[] dos = new boolean[2], ceinture = new boolean[2];
        for (Arme arme : portees.armes()) {
            boolean longue = longue(arme.stack());
            boolean[] places = longue ? dos : ceinture;
            // Le pistolet du côté de la main, la lame ou l'outil de l'autre.
            int prefere = longue || ArmesPortees.estFeu(arme.stack()) ? 0 : 1;
            int rang = !places[prefere] ? prefere : !places[1 - prefere] ? 1 - prefere : -1;
            if (rang >= 0) places[rang] = true;
            out.add(new Rangee(arme, longue, rang));
        }
        return out;
    }

    private static boolean longue(ItemStack stack) {
        if (ArmesPortees.estFeu(stack)) return !TaczGuns.estPoing(stack);
        Mesure m = mesure(stack);
        return m != null && m.longueur > LONGUE;
    }

    private static @Nullable Rangee trouver(List<Rangee> armes, int place) {
        for (Rangee r : armes) if (r.arme.place() == place) return r;
        return null;
    }

    /** L'arme tenue a changé : si l'ancienne est toujours sur le joueur il la range, si la nouvelle y était déjà il la sort. */
    private static void geste(Player player, Etat etat, List<Rangee> armes, int main) {
        Rangee ancienne = trouver(etat.armes, etat.main), la = trouver(armes, etat.main);
        Rangee range = ancienne != null && la != null && ArmesPortees.pareille(ancienne.arme.stack(), la.arme.stack()) ? la : null;
        Rangee nouvelle = trouver(armes, main), avant = trouver(etat.armes, main);
        Rangee sort = nouvelle != null && avant != null && ArmesPortees.pareille(nouvelle.arme.stack(), avant.arme.stack()) ? nouvelle : null;
        if (range == null && sort == null || empeche(player)) {
            etat.geste = null;
            return;
        }
        Geste g = etat.geste;
        // L'arme qu'on n'avait pas encore attrapée est restée dans son étui.
        if (g != null && range != null && player.tickCount - g.debut < g.prise() && g.sort != null) range = null;
        etat.geste = range == null && sort == null ? null : new Geste(range, sort, player.tickCount + partiel(), etat.bras.clone());
    }

    /** Un petit pendule, poussé par les départs, les arrêts, les virages, les sauts et les chutes. */
    private static void balancer(Player player, Etat etat) {
        Vec3 v = new Vec3(player.getX() - player.xo, player.getY() - player.yo, player.getZ() - player.zo);
        if (v.lengthSqr() > 9) v = Vec3.ZERO;   // téléportation
        Vec3 a = v.subtract(etat.vitesse);
        etat.vitesse = v;
        float yaw = player.yBodyRot * DEG, sin = Mth.sin(yaw), cos = Mth.cos(yaw);
        float devant = (float) (a.z * cos - a.x * sin), gauche = (float) (a.x * cos + a.z * sin), haut = (float) a.y;
        float tour = Mth.wrapDegrees(player.yBodyRot - player.yBodyRotO) * DEG;
        float chute = (float) Mth.clamp(-v.y - 0.25, 0, 1);
        float[] pousse = {-gauche * 0.9F + tour * 0.35F, devant * 0.7F + haut * 0.35F + chute * 0.09F + Math.abs(tour) * 0.15F, devant * 1.3F + haut * 0.4F};
        for (int i = 0; i < 3; i++) {
            etat.avant[i] = etat.angle[i];
            etat.elan[i] = (etat.elan[i] + pousse[i] - etat.angle[i] * 0.22F) * 0.78F;
            etat.angle[i] = Mth.clamp(etat.angle[i] + etat.elan[i], -0.6F, 0.6F);
        }
    }

    // ---------------------------------------------------------------- geste des bras

    private static float partiel() {
        return Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
    }

    private static @Nullable Geste gesteDe(LivingEntity entity) {
        Etat etat = entity instanceof Player ? ETATS.get(entity) : null;
        return etat == null ? null : etat.geste;
    }

    private static float temps(LivingEntity entity, Geste g) {
        return Math.max(0, entity.tickCount + partiel() - g.debut);
    }

    /** La main principale tient une arme entre deux places : l'objet tenu n'est pas dessiné comme d'habitude. */
    public static boolean mainOccupee(LivingEntity entity) {
        Geste g = gesteDe(entity);
        if (g == null) return false;
        float t = temps(entity, g);
        // Un autre objet n'apparaît qu'une fois la main redescendue.
        return t < (g.sort != null ? g.fin() : g.lache() + 4);
    }

    private static float doux(float t) {
        t = Mth.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** Appelé à la fin de HumanoidModel.setupAnim, une fois les bras posés pour l'arme tenue. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        Etat etat = entity instanceof Player ? ETATS.get(entity) : null;
        if (etat == null) return;
        Geste g = etat.geste;
        if (g != null) {
            float t = temps(entity, g);
            boolean droitier = entity.getMainArm() == HumanoidArm.RIGHT;
            float[] fin = lire(model), a, b;
            float k;
            if (t < g.lache()) {
                a = g.bras;
                b = vers(model, g.range, droitier);
                k = t / g.lache();
            } else if (t < g.prise()) {
                a = g.range == null ? g.bras : vers(model, g.range, droitier);
                b = vers(model, g.sort, droitier);
                k = (t - g.lache()) / PRENDRE;
            } else {
                a = vers(model, g.sort == null ? g.range : g.sort, droitier);
                b = fin;
                k = (t - g.prise()) / REVENIR;
            }
            k = doux(k);
            for (int i = 0; i < fin.length; i++) fin[i] = Mth.lerp(k, a[i], b[i]);
            ecrire(model, fin);
        }
        ecrireDans(model, etat.bras);
    }

    /** Bras et buste quand la main touche l'arme rangée. */
    private static float[] vers(HumanoidModel<?> model, Rangee r, boolean droitier) {
        float s = droitier ? 1 : -1, y = model.crouching ? 5.2F : 2;
        float x, ry, rz, buste;
        if (r.dos) {   // par-dessus l'épaule
            x = -200;
            ry = 0;
            rz = r.rang == 1 ? -14 : 4;
            buste = 8;
        } else if (r.rang == 1) {   // la hanche opposée, en passant devant le ventre
            x = -42;
            ry = -62;
            rz = 0;
            buste = -10;
        } else {
            x = 28;
            ry = 0;
            rz = 7;
            buste = 6;
        }
        float[] main = {-5 * s, y, 0, x * DEG, ry * s * DEG, rz * s * DEG}, autre = {5 * s, y, 0, 0.05F, 0, -0.08F * s};
        float[] out = new float[13];
        System.arraycopy(droitier ? main : autre, 0, out, 0, 6);
        System.arraycopy(droitier ? autre : main, 0, out, 6, 6);
        out[12] = buste * s * DEG;
        return out;
    }

    private static float[] lire(HumanoidModel<?> model) {
        float[] out = new float[13];
        ecrireDans(model, out);
        return out;
    }

    private static void ecrireDans(HumanoidModel<?> model, float[] out) {
        int i = 0;
        for (ModelPart p : new ModelPart[]{model.rightArm, model.leftArm}) {
            for (float f : new float[]{p.x, p.y, p.z, p.xRot, p.yRot, p.zRot}) out[i++] = f;
        }
        out[i] = model.body.yRot;
    }

    private static void ecrire(HumanoidModel<?> model, float[] v) {
        model.rightArm.setPos(v[0], v[1], v[2]);
        model.rightArm.setRotation(v[3], v[4], v[5]);
        model.leftArm.setPos(v[6], v[7], v[8]);
        model.leftArm.setRotation(v[9], v[10], v[11]);
        model.body.yRot = v[12];
    }

    // ---------------------------------------------------------------- mesure des armes

    private static final class Releve implements VertexConsumer {
        float[] p = new float[3000];
        int n;

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            if (n + 3 > p.length) p = Arrays.copyOf(p, p.length * 2);
            p[n++] = x;
            p[n++] = y;
            p[n++] = z;
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            return this;
        }
    }

    private static @Nullable Mesure mesure(ItemStack stack) {
        TaczPort.Pose feu = ArmesPortees.estFeu(stack) ? TaczPort.pose(stack) : null;
        if (feu == null && ArmesPortees.estFeu(stack)) return null;
        BakedModel baked = feu == null ? Minecraft.getInstance().getItemRenderer().getModel(stack, null, null, 0) : null;
        Object cle = feu == null ? baked : feu.modele();
        Mesure m = MESURES.get(cle);
        if (m == null && !MESURES.containsKey(cle)) {
            m = mesurer(stack, baked, feu);
            MESURES.put(cle, m);
        }
        return m;
    }

    /** Dessine l'arme dans le vide, une seule fois, pour savoir où sont son manche, sa pointe et son côté plat. */
    private static @Nullable Mesure mesurer(ItemStack stack, @Nullable BakedModel baked, TaczPort.@Nullable Pose feu) {
        Releve r = new Releve();
        dessinerBrut(stack, ItemDisplayContext.NONE, new PoseStack(), type -> r, LightTexture.FULL_BRIGHT);
        if (r.n == 0) return null;
        Matrix3f repere;
        float echelle;
        if (feu != null) {
            repere = repere(new Vector3f(0, 1, 0), new Vector3f(0, 0, -1));
            echelle = feu.taille();
        } else {
            echelle = baked.getTransforms().getTransform(ItemDisplayContext.THIRD_PERSON_RIGHT_HAND).scale.y();
            if (!baked.isGui3d()) {   // image à plat, en diagonale
                repere = repere(new Vector3f(-1, 1, 0).normalize(), new Vector3f(1, 1, 0).normalize());
            } else {
                float[] t = new float[3];
                for (int i = 0; i < 3; i++) t[i] = etendue(r, axe(i), 100)[1];
                int pointe = t[1] >= t[0] && t[1] >= t[2] ? 1 : t[2] >= t[0] ? 2 : 0;
                int a = (pointe + 1) % 3, b = (pointe + 2) % 3;
                repere = repere(axe(t[a] >= t[b] ? a : b), axe(pointe));
            }
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (A_RETOURNER.contains(id)) repere = repere(repere.getColumn(0, new Vector3f()), repere.getColumn(1, new Vector3f()).negate());
        Vector3f centre = new Vector3f();
        float[] taille = new float[3];
        for (int i = 0; i < 3; i++) {
            Vector3f axe = repere.getColumn(i, new Vector3f());
            // Des armes TaCZ ont des morceaux cachés loin au-dessus, au-dessous ou à côté.
            float[] e = etendue(r, axe, feu == null || i == 1 ? 100 : (i == 0 ? 6.5F : 3.5F) / 16 / echelle);
            centre.add(axe.mul(e[0]));
            taille[i] = e[1] * 16;
        }
        Float voulue = TAILLES.get(id);
        if (voulue != null && taille[1] > 0) echelle = voulue / taille[1];
        return new Mesure(centre, repere, echelle, taille[1] * echelle, taille[0] * echelle, taille[2] * echelle);
    }

    private static Vector3f axe(int i) {
        return new Vector3f(i == 0 ? 1 : 0, i == 1 ? 1 : 0, i == 2 ? 1 : 0);
    }

    private static Matrix3f repere(Vector3f dessus, Vector3f pointe) {
        return new Matrix3f(dessus, pointe, new Vector3f(dessus).cross(pointe));
    }

    /** Milieu et longueur du modèle le long d'un axe, sans les quelques points isolés qui dépassent ni ceux à plus de {@code loin} du gros de l'arme. */
    private static float[] etendue(Releve r, Vector3f axe, float loin) {
        float[] d = new float[r.n / 3];
        for (int i = 0; i < d.length; i++) d[i] = r.p[i * 3] * axe.x + r.p[i * 3 + 1] * axe.y + r.p[i * 3 + 2] * axe.z;
        Arrays.sort(d);
        int bord = d.length / 400, i = bord, j = d.length - 1 - bord;
        float milieu = d[d.length / 2];
        while (d[i] < milieu - loin) i++;
        while (d[j] > milieu + loin) j--;
        float a = d[i], b = d[j];
        return new float[]{(a + b) / 2, b - a};
    }

    // ---------------------------------------------------------------- dessin

    private static void dessinerBrut(ItemStack stack, ItemDisplayContext contexte, PoseStack pose, MultiBufferSource buffers, int light) {
        Minecraft mc = Minecraft.getInstance();
        mc.getItemRenderer().renderStatic(stack, contexte, light, OverlayTexture.NO_OVERLAY, pose, buffers, mc.level, 0);
    }

    /** L'arme avec son modèle brut dans cette pose. TaCZ dessine plus vite en FIXED : on annule alors son placement. */
    private static void dessiner(ItemStack stack, Matrix4f m, PoseStack pose, MultiBufferSource buffers, int light) {
        TaczPort.Pose feu = ArmesPortees.estFeu(stack) ? TaczPort.pose(stack) : null;
        pose.pushPose();
        pose.mulPose(m);
        if (feu != null) pose.mulPose(new Matrix4f(feu.fixe()).invert());
        dessinerBrut(stack, feu != null ? ItemDisplayContext.FIXED : ItemDisplayContext.NONE, pose, buffers, light);
        pose.popPose();
    }

    private static Matrix4f partie(ModelPart part) {
        PoseStack p = new PoseStack();
        part.translateAndRotate(p);
        return p.last().pose();
    }

    /** Place une arme mesurée : son milieu en (x, y, z) pixels, sa pointe et son dessus dans ces directions. */
    private static Matrix4f placer(Matrix4f m, Mesure a, float x, float y, float z, Vector3f dessus, Vector3f pointe) {
        Matrix3f tourne = repere(dessus, pointe).mul(new Matrix3f(a.repere).transpose());
        return m.translate(x * PX, y * PX, z * PX).mul(new Matrix4f(tourne)).scale(a.echelle)
                .translate(-a.centre.x, -a.centre.y, -a.centre.z);
    }

    private static float vetement(LivingEntity entity, EquipmentSlot slot) {
        return entity.getItemBySlot(slot).getItem() instanceof ArmorItem ? 1 : 0;
    }

    private static final class Couche extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        Couche(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player, float limbSwing,
                           float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            Etat etat = ETATS.get(player);
            if (etat == null || etat.armes.isEmpty() || player.isInvisible() || player.isSpectator()) return;
            PlayerModel<AbstractClientPlayer> model = getParentModel();
            Geste g = etat.geste;
            float t = g == null ? 0 : temps(player, g);
            float pas = Mth.sin(limbSwing * 0.6662F * 2) * Math.min(1, limbSwingAmount);
            boolean feuEnMain = ArmesPortees.estFeu(player.getMainHandItem());
            boolean depece = fr.pandoramc.mob.client.DepeceurClient.active(player) || fr.pandoramc.flore.client.CueilleurClient.active(player);
            for (Rangee r : etat.armes) {
                // À genoux devant un corps ou une plante, l'outil est déjà dans sa main.
                if (depece && r.arme.place() == etat.main) continue;
                float main = 0;   // 1 = dans la main, 0 = à sa place
                if (g != null && r.arme.place() == etat.main && g.sort != null) {
                    main = t < g.prise() ? 0 : doux((t - g.prise()) / 3.5F);
                } else if (g != null && g.range != null && !depece && r.arme.place() == g.range.arme.place()) {
                    main = t < g.lache() ? 1 - doux((t - g.lache() + 3) / 3) : 0;
                } else if (r.arme.place() == etat.main) {
                    continue;
                } else if (r.arme.place() == ArmesPortees.SECONDE_MAIN && !feuEnMain && !ArmesPortees.estFeu(r.arme.stack())) {
                    continue;   // dessinée dans la main par le jeu ; TaCZ, lui, n'y dessine pas les armes à feu, ni rien à côté d'une arme à feu
                }
                if (r.rang < 0 && main == 0) continue;
                Mesure a = mesure(r.arme.stack());
                if (a == null) continue;
                Matrix4f place = r.dos ? dos(player, model, etat, r, a, pas, partialTick) : hanche(player, model, etat, r, a, pas, partialTick);
                if (main > 0) place = melange(place, enMain(player, model, r.arme.stack()), main);
                dessiner(r.arme.stack(), place, pose, buffers, light);
            }
        }

        private static float balance(Etat etat, int i, float partiel) {
            return Mth.lerp(partiel, etat.avant[i], etat.angle[i]);
        }

        /** En travers du dos, par-dessus la tenue et le sac, le manche derrière l'épaule. */
        private static Matrix4f dos(Player player, PlayerModel<?> model, Etat etat, Rangee r, Mesure a, float pas, float partiel) {
            float s = (player.getMainArm() == HumanoidArm.RIGHT ? 1 : -1) * (r.rang == 1 ? -1 : 1);
            float penche = (a.longueur > 26 ? 20 : 32) * DEG, sin = Mth.sin(penche), cos = Mth.cos(penche);
            float y = Math.min(5.5F, 21 - a.longueur / 2 * cos);
            float tenue = Math.max(Ajustement.epaisseur(player).dos(), vetement(player, EquipmentSlot.CHEST));
            float z = 2.2F + tenue + a.epaisseur / 2;
            // L'arrière de la tête dépasse de 2 pixels du dos : sans sac, le haut de l'arme s'écarte pour passer derrière.
            float ecart = Math.max(0, 2 - tenue), incline = (float) Math.atan2(ecart, y + a.longueur / 2 * cos);
            if (r.rang == 1) for (Rangee autre : etat.armes) {
                if (!autre.dos || autre.rang != 0 || autre.arme.place() == etat.main) continue;
                Mesure b = mesure(autre.arme.stack());
                if (b != null) z += b.epaisseur + 0.2F;
            }
            Matrix4f m = partie(model.body).translate(0, 0, (z + ecart) * PX)
                    .rotateZ(balance(etat, 0, partiel) * 0.6F + pas * 0.06F)
                    .rotateX(Math.max(0, balance(etat, 1, partiel)) + Math.abs(pas) * 0.05F - incline);
            return placer(m, a, 0, y, 0, new Vector3f(s * cos, -sin, 0), new Vector3f(s * sin, cos, 0));
        }

        /** Le long de la hanche, accrochée en haut de la cuisse. */
        private static Matrix4f hanche(Player player, PlayerModel<?> model, Etat etat, Rangee r, Mesure a, float pas, float partiel) {
            boolean droite = (player.getMainArm() == HumanoidArm.RIGHT) == (r.rang != 1);
            float s = droite ? -1 : 1;
            Ajustement.Epaisseur tenue = Ajustement.epaisseur(player);
            float x = 2.1F + Math.max(droite ? tenue.droite() : tenue.gauche(), vetement(player, EquipmentSlot.LEGS)) + a.epaisseur / 2;
            float monte = Mth.clamp((a.longueur - 7) * 0.5F, 0, 4);   // une longue lame ne traîne pas au sol
            ModelPart jambe = droite ? model.rightLeg : model.leftLeg;
            // Assis, la cuisse est à plat et l'arme avec ; en marchant, elle suit la jambe sans aller aussi loin.
            Matrix4f m = partie(jambe).rotateX(player.isPassenger() ? 0 : -0.45F * jambe.xRot).translate(s * x * PX, -(1 + monte) * PX, 0.5F * PX)
                    .rotateX(balance(etat, 2, partiel) * 0.7F + pas * 0.05F)
                    .rotateZ(-s * (Math.max(0, balance(etat, 1, partiel)) * 0.6F + 0.03F));
            float sin = Mth.sin(8 * DEG), cos = Mth.cos(8 * DEG);
            return placer(m, a, 0, a.longueur / 2 * cos, a.longueur / 2 * sin, new Vector3f(0, sin, -cos), new Vector3f(0, cos, sin));
        }

        /** Là où le jeu dessinerait l'arme dans la main (voir ItemInHandLayer). */
        private static Matrix4f enMain(Player player, PlayerModel<?> model, ItemStack stack) {
            if (fr.pandoramc.armes.Arc.est(stack) && player.getOffhandItem().isEmpty()) return ArcRendu.enMain(player, model);
            if (fr.pandoramc.armes.Arbalete.est(stack) && player.getOffhandItem().isEmpty()) return ArbaleteRendu.enMain(player, model);
            if (fr.pandoramc.armes.Javelot.est(stack)) return JavelotRendu.enMain(player, model);
            if (fr.pandoramc.armes.Melee.de(stack) != null && player.getMainHandItem().getItem() == stack.getItem()) return MeleeRendu.enMain(player, model);
            boolean gauche = player.getMainArm() == HumanoidArm.LEFT;
            PoseStack p = new PoseStack();
            model.translateToHand(player.getMainArm(), p);
            p.mulPose(Axis.XP.rotationDegrees(-90));
            p.mulPose(Axis.YP.rotationDegrees(180));
            p.translate((gauche ? -1 : 1) * PX, 0.125F, -0.625F);
            if (ArmesPortees.estFeu(stack)) {
                TaczPort.Pose feu = TaczPort.pose(stack);
                if (feu != null) p.mulPose(feu.tenue());
            } else {
                Minecraft.getInstance().getItemRenderer().getModel(stack, player.level(), player, 0).getTransforms()
                        .getTransform(gauche ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND).apply(gauche, p);
            }
            return p.last().pose();
        }

        private static Matrix4f melange(Matrix4f a, Matrix4f b, float k) {
            Vector3f ta = a.getTranslation(new Vector3f()), tb = b.getTranslation(new Vector3f());
            Quaternionf qa = a.getUnnormalizedRotation(new Quaternionf()), qb = b.getUnnormalizedRotation(new Quaternionf());
            float ea = a.getScale(new Vector3f()).y, eb = b.getScale(new Vector3f()).y;
            return new Matrix4f().translation(ta.lerp(tb, k)).rotate(qa.slerp(qb, k)).scale(Mth.lerp(k, ea, eb));
        }
    }

    // ---------------------------------------------------------------- 1re personne

    /** La dernière arme sortie, tant qu'elle n'a pas servi. */
    private static @Nullable Item sortie;

    /** Avancée du geste en 1re personne pour l'arme affichée : 1 à sa place sur le corps, 0 devant nous ; -1 hors d'un geste. */
    private static float sortie(LocalPlayer player, ItemStack stack, float equip) {
        Geste g = gesteDe(player);
        boolean enMain = stack.getItem() == player.getMainHandItem().getItem();
        if (g == null) {
            // Une arme lente à recharger remonterait encore du bas de l'écran une fois sortie : on la garde devant.
            if (sortie == null || !enMain || sortie != stack.getItem()) return -1;
            if (!player.swinging && player.getAttackStrengthScale(1) < 1) return 0;
            sortie = null;
            return -1;
        }
        // Minecraft montre l'ancienne arme le temps qu'elle descende, puis la nouvelle.
        if (g.range != null && !enMain && stack.getItem() == g.range.arme.stack().getItem()) return Mth.clamp(equip, 0, 1);
        if (g.sort == null || stack.getItem() != g.sort.arme.stack().getItem()) return -1;
        sortie = stack.getItem();
        return 1 - doux((temps(player, g) - 2) / 7);
    }

    /**
     * Déplace l'arme de 1re personne pendant qu'on la sort ou qu'on la range : par-dessus l'épaule, ou depuis la hanche.
     * Rend false s'il n'y a pas de geste ; sinon la descente habituelle ne doit pas s'ajouter.
     */
    static boolean premierePersonne(PoseStack pose, LocalPlayer player, ItemStack stack, int cote, float equip) {
        float k = sortie(player, stack, equip);
        if (k < 0) return false;
        if (longue(stack)) {
            pose.translate(cote * 0.35F * k, 1.0F * Mth.sin(k * Mth.HALF_PI), 0.75F * k * k);
            pose.mulPose(Axis.XP.rotationDegrees(75 * k));
            pose.mulPose(Axis.ZP.rotationDegrees(-cote * 25 * k));
        } else {
            pose.translate(cote * 0.1F * k, -0.75F * k, 0.3F * k);
            pose.mulPose(Axis.XP.rotationDegrees(-70 * k));
        }
        return true;
    }

    /** Pour nos armes à une main : la pose habituelle de Minecraft, avec le geste à la place de la montée. */
    static boolean uneMain(PoseStack pose, LocalPlayer player, ItemStack stack, HumanoidArm bras, float equip, float coup) {
        int i = bras == HumanoidArm.RIGHT ? 1 : -1;
        PoseStack geste = new PoseStack();
        if (bras != player.getMainArm() || !premierePersonne(geste, player, stack, i, equip)) return false;
        float racine = Mth.sqrt(coup), a = Mth.sin(coup * coup * Mth.PI), b = Mth.sin(racine * Mth.PI);
        pose.translate(i * -0.4F * b, 0.2F * Mth.sin(racine * Mth.TWO_PI), -0.2F * Mth.sin(coup * Mth.PI));
        pose.translate(i * 0.56F, -0.52F, -0.72F);
        pose.mulPose(geste.last().pose());
        pose.mulPose(Axis.YP.rotationDegrees(i * (45 + a * -20)));
        pose.mulPose(Axis.ZP.rotationDegrees(i * b * -20));
        pose.mulPose(Axis.XP.rotationDegrees(b * -80));
        pose.mulPose(Axis.YP.rotationDegrees(i * -45));
        return true;
    }
}
