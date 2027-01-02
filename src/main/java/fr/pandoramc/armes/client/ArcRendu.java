package fr.pandoramc.armes.client;

import java.util.Map;
import java.util.WeakHashMap;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.agriculture.client.BacModel;
import fr.pandoramc.armes.Arc;
import fr.pandoramc.armes.ArcItem;
import fr.pandoramc.articulation.client.Genou;
import fr.pandoramc.coma.client.ComaClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ComputeFovModifierEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Dessin de l'arc à poulies : branches qui plient, poulies qui tournent de la longueur de corde qu'elles déroulent, câbles croisés,
 * viseur dont les points tombent là où va la flèche. Tenu par la main gauche d'un droitier, la droite tire la corde à la joue.
 * Les cotes viennent de arc.py (repère de l'arc : poignée en 0, haut +y, archer du côté +z).
 */
public final class ArcRendu {
    static final float FLECHE = 26.5F;
    /** Hauteur de la flèche, avancée du repose-flèche, hauteur du viseur et son plan, rayon des poulies et décalage de leur axe. */
    private static final float YA = 2, ZR = -1.7F, YV = 5.6F, ZV = -6.35F, RAYON = 2.1F, EXCENTRE = 0.6F;
    /** Corde au repos, chemin jusqu'à la joue, hauteur de la main sur la poignée. */
    private static final float Z0 = 6.1F, COURSE = 15.8F, PAUME = -2.4F;
    /** Taille d'une unité : 1re personne en blocs, vue des autres en pixels du joueur. */
    private static final float ECH1 = 0.043F, ECH3 = 0.64F;
    /** Vue des autres : les bras du joueur sont courts, la corde va moins loin et la flèche est plus courte. */
    private static final float COURSE3 = 13, FLECHE1 = 0.89F, FLECHE3 = 0.8F;
    private static final float DEG = Mth.DEG_TO_RAD, PX = 1 / 16F;
    private static final int[] COULEURS = {0xFF6CFF3A, 0xFFFFE03A, 0xFFFF3A2A};

    /** Ce qu'on voit de l'arc d'un joueur, suivi à chaque tick. */
    private static final class Vue {
        /** Arc levé, allonge, avancée de l'encochage : avant et maintenant. */
        float leve, leveO, d, dO, encoche = 1, encocheO = 1;
        /** Tick du dernier lâcher, et allonge à cet instant. */
        int lache = -1000;
        float force;
        /** Place de l'arc sur le modèle du joueur, calculée avec ses bras. */
        @Nullable Matrix4f place;
    }

    private static final Map<LivingEntity, Vue> VUES = new WeakHashMap<>();
    /** Champ de vision du monde (celui des mains ne bouge pas). */
    private static double champ = 70;
    static float grosseur = 1;
    /** Chemin de la corde et longueur de la flèche pour l'arc qu'on dessine. */
    private static float course = COURSE, fleche = FLECHE1;
    /** On a détendu au clic gauche : il faut relâcher les boutons avant de recommencer. */
    private static boolean bloque;
    private static float decalX, decalY;

    private ArcRendu() {}

    public static void register(IEventBus bus) {
        Arc.lache = (id, d) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null && mc.level.getEntity(id) instanceof Player p) {
                Vue v = vue(p);
                v.lache = p.tickCount;
                v.force = d;
                v.d = v.dO = 0;
            }
        };
        bus.addListener((ModelEvent.ModifyBakingResult e) -> BuiltInRegistries.ITEM.stream().filter(i -> i instanceof ArcItem).forEach(i ->
                e.getModels().computeIfPresent(ModelResourceLocation.inventory(BuiltInRegistries.ITEM.getKey(i)), (k, m) -> new Modele(m))));
        bus.addListener((RegisterClientExtensionsEvent e) -> {
            Item[] arcs = BuiltInRegistries.ITEM.stream().filter(i -> i instanceof ArcItem).toArray(Item[]::new);
            if (arcs.length > 0) e.registerItem(new IClientItemExtensions() {
                private Objet objet;

                @Override
                public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                    if (objet == null) objet = new Objet();
                    return objet;
                }
            }, arcs);
        });
        NeoForge.EVENT_BUS.register(ArcRendu.class);
    }

    static final class Modele extends BakedModelWrapper<BakedModel> {
        Modele(BakedModel m) {
            super(m);
        }

        @Override
        public boolean isCustomRenderer() {
            return true;
        }

        @Override
        public BakedModel applyTransform(ItemDisplayContext context, PoseStack pose, boolean gauche) {
            super.applyTransform(context, pose, gauche);
            return this;
        }
    }

    private static final class Objet extends BlockEntityWithoutLevelRenderer {
        Objet() {
            super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        }

        @Override
        public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
            pose.pushPose();
            pose.translate(0.5F, 0.5F, 0.5F);
            pose.scale(PX, PX, PX);
            // Dans l'inventaire, des fils à leur vraie taille ne se verraient pas.
            grosseur = context == ItemDisplayContext.GUI ? 2.6F : 1;
            dessiner(stack, 0, 0, null, 0, 0, null, pose, buffers, light, overlay);
            grosseur = 1;
            pose.popPose();
        }
    }

    // ---------------------------------------------------------------- pièces

    /** Une pièce de content/cultures ; {@code m} la place dans le repère de l'arc, en unités, son milieu en 0. */
    public static void piece(String nom, Matrix4f m, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        BakedModel modele = BacModel.modele(nom);
        if (modele == null) return;
        pose.pushPose();
        pose.mulPose(m);
        pose.scale(16, 16, 16);
        pose.translate(-0.5F, -0.5F, -0.5F);
        Minecraft.getInstance().getItemRenderer().renderModelLists(modele, ItemStack.EMPTY, light, overlay, pose,
                buffers.getBuffer(RenderType.entityCutoutNoCull(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS)));
        pose.popPose();
    }

    /** Un fil tendu entre deux points. */
    static void fil(String nom, Vector3f a, Vector3f b, float epais, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        Vector3f d = new Vector3f(b).sub(a);
        float l = d.length();
        if (l < 0.01F) return;
        piece(nom, new Matrix4f().translation(new Vector3f(a).add(b).mul(0.5F)).rotate(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), d.div(l)))
                .scale(epais * grosseur, l, epais * grosseur), pose, buffers, light, overlay);
    }

    /** Un point lumineux du viseur : toujours vif, même dans le noir. */
    private static void point(int couleur, Vector3f p, PoseStack pose, MultiBufferSource buffers) {
        var v = buffers.getBuffer(RenderType.textBackground());
        PoseStack.Pose m = pose.last();
        float r = 0.12F;
        for (int s = -1; s <= 1; s += 2) for (int i = 0; i < 4; i++) {
            float x = i == 1 || i == 2 ? r : -r, y = i > 1 ? r : -r;
            v.addVertex(m, p.x + s * x, p.y + y, p.z + s * 0.08F).setColor(couleur).setLight(LightTexture.FULL_BRIGHT);
        }
    }

    public static float doux(float t) {
        t = Mth.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private static Vector3f axe(int s, float d) {
        return new Vector3f(0, s * Mth.lerp(d, 14.8F, 12.3F), Mth.lerp(d, 4.6F, 6.7F));
    }

    /** Milieu de la corde, là où s'encoche la flèche. */
    private static Vector3f encoche(float d, float cote) {
        return new Vector3f(cote * d, YA, Z0 + course * d);
    }

    /**
     * Branches, poulies, corde et câbles, dans le plan x = 0 : pour l'arc, et couchés pour l'arbalète.
     *
     * @param y0, z0  logement de la branche du haut
     * @param axes    axes des deux poulies
     * @param repos   longueur de corde entre l'encoche et chaque poulie quand la corde est au repos
     * @param ecarte  guide des câbles
     */
    static void mecanisme(String style, boolean corde, Vector3f n, float y0, float z0, Vector3f[] axes, float[] repos, Vector3f ecarte, float epais,
                          boolean oeilleton, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        Vector3f[] centres = new Vector3f[2];
        for (int k = 0; k < 2; k++) {
            int s = k == 0 ? 1 : -1;
            // La branche : une courbe de son logement à l'axe de la poulie, coupée en six morceaux.
            Vector3f p0 = new Vector3f(0, s * y0, z0), p1 = new Vector3f(p0).add(0, s * 0.74F * 4.1F, 0.67F * 4.1F), p2 = axes[k];
            for (int i = 0; i < 6; i++) {
                float t = (i + 0.5F) / 6, u = 1 - t;
                Vector3f q = new Vector3f(p0).mul(u * u).add(new Vector3f(p1).mul(2 * u * t)).add(new Vector3f(p2).mul(t * t));
                Vector3f dir = new Vector3f(p1).sub(p0).mul(u).add(new Vector3f(p2).sub(p1).mul(t)).normalize();
                Vector3f haut = new Vector3f(0, s * dir.z, -s * dir.y), droite = new Vector3f(haut).cross(dir);
                piece(style + "branche_" + i, new Matrix4f(droite.x, droite.y, droite.z, 0, haut.x, haut.y, haut.z, 0, dir.x, dir.y, dir.z, 0, q.x, q.y, q.z, 1),
                        pose, buffers, light, overlay);
            }
            // La poulie tourne de la longueur de corde qu'elle a déroulée.
            float bras = (float) Math.sqrt(Math.max(1, new Vector3f(axes[k]).sub(0, n.y, n.z).lengthSquared() - RAYON * RAYON));
            float angle = s * Math.max(-0.2F, (bras - repos[k]) / RAYON);
            piece(style + "came", new Matrix4f().translation(axes[k]).rotateX(angle), pose, buffers, light, overlay);
            centres[k] = new Vector3f(0, axes[k].y + EXCENTRE * Mth.sin(angle), axes[k].z - EXCENTRE * Mth.cos(angle));
            if (corde) {
                // La corde touche le disque du côté de l'archer.
                Vector3f v = new Vector3f(0, n.y, n.z).sub(centres[k]);
                float l = v.length(), a = (float) Math.acos(Mth.clamp(RAYON / l, 0, 1)), base = (float) Mth.atan2(v.z, v.y);
                float a1 = base + a, a2 = base - a, choix = Mth.sin(a1) > Mth.sin(a2) ? a1 : a2;
                Vector3f touche = new Vector3f(0, centres[k].y + RAYON * Mth.cos(choix), centres[k].z + RAYON * Mth.sin(choix));
                fil("arc_corde", n, touche, epais, pose, buffers, light, overlay);
                Vector3f sens = new Vector3f(touche).sub(n).normalize();
                fil(style + "tranche", n, new Vector3f(n).add(new Vector3f(sens).mul(1.7F)), 0.27F, pose, buffers, light, overlay);
                if (s > 0 && oeilleton) {
                    Vector3f o = new Vector3f(n).add(new Vector3f(sens).mul(3.9F));
                    fil("arc_corde", o, new Vector3f(o).add(sens.mul(0.5F)), 0.5F, pose, buffers, light, overlay);
                }
            }
        }
        if (corde) for (int k = 0; k < 2; k++) {
            // Chaque câble va d'une poulie à l'axe de l'autre ; le guide les écarte du passage de la flèche.
            float x = k == 0 ? 0.8F : 1.1F;
            Vector3f guide = new Vector3f(x + ecarte.x, ecarte.y, ecarte.z);
            fil("arc_corde", new Vector3f(x, centres[k].y, centres[k].z + 0.7F), guide, 0.15F, pose, buffers, light, overlay);
            fil("arc_corde", guide, new Vector3f(x, axes[1 - k].y, axes[1 - k].z), 0.15F, pose, buffers, light, overlay);
        }
    }

    /** Demi-hauteur des arcs en bois, corde au repos, et nombre de morceaux d'une branche (longs de 2). */
    private static final float BOUT = 22, BOUT_BRUT = 20, BOUT_FERRAILLE = 19.5F;
    private static final int MORCEAUX = 10;

    /** Les deux branches en bois : une seule courbe chacune, et une corde qui garde sa longueur. Celles de l'arc rudimentaire sont tordues. */
    private static void branches(Arc.Genre genre, String style, boolean corde, Vector3f n, float d, float epais, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        boolean brut = genre == Arc.Genre.BRUT, ferraille = genre == Arc.Genre.FERRAILLE;
        for (int s = 1; s >= -1; s -= 2) {
            float l = (brut ? BOUT_BRUT : ferraille ? BOUT_FERRAILLE : BOUT) - s * YA, z = Mth.lerp(d, Z0, Z0 + 3.9F), recul = Z0 + course * d - z;
            Vector3f p0 = new Vector3f(0, s * 4.6F, -0.7F), p3 = new Vector3f(0, YA + s * Mth.sqrt(Math.max(1, l * l - recul * recul)), z);
            Vector3f p1 = new Vector3f(p0).add(0, s * 6, -0.6F), p2 = new Vector3f(p3).sub(0, s * Mth.lerp(d, 5.8F, 5.4F), Mth.lerp(d, -1.5F, 2.6F));
            if (brut) {   // un simple arrondi, sans bouts recourbés
                p1.z = p0.z + Mth.lerp(d, 0.2F, 0.6F);
                p2 = new Vector3f(p3).sub(0, s * Mth.lerp(d, 5.5F, 4.6F), Mth.lerp(d, 3.2F, 5.4F));
            }
            if (ferraille) {   // des lames d'acier, presque droites au repos
                p1.z = p0.z + Mth.lerp(d, 0.7F, 0.9F);
                p2 = new Vector3f(p3).sub(0, s * 5.2F, Mth.lerp(d, 2.6F, 5));
            }
            branche(style, s, p0, p1, p2, p3, brut, pose, buffers, light, overlay);
            if (!corde) continue;
            fil(style + "corde", n, p3, (brut ? 0.3F * epais : ferraille ? 0.17F : 0.22F) * epais, pose, buffers, light, overlay);
            // La corde est entourée de fil à l'encoche, et porte un bout de laine qui étouffe le bruit.
            Vector3f sens = new Vector3f(p3).sub(n).normalize(), laine = new Vector3f(n).lerp(p3, 0.62F);
            fil(style + "laine", n, new Vector3f(n).add(new Vector3f(sens).mul(1.2F)), (brut ? 0.4F : 0.3F) * epais, pose, buffers, light, overlay);
            if (genre == Arc.Genre.BOIS) fil(style + "laine", laine, new Vector3f(laine).add(sens.mul(1.1F)), 0.75F, pose, buffers, light, overlay);
        }
    }

    /** Une branche faite de dix morceaux posés le long d'une courbe, du logement p0 au bout p3. {@code s} : 1 en haut, -1 en bas. */
    private static void branche(String style, int s, Vector3f p0, Vector3f p1, Vector3f p2, Vector3f p3, boolean brut,
                                PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        Vector3f avant = p0;
        for (int i = 0; i < MORCEAUX; i++) {
            float t = (i + 1F) / MORCEAUX, u = 1 - t;
            Vector3f apres = new Vector3f(p0).mul(u * u * u).add(new Vector3f(p1).mul(3 * u * u * t)).add(new Vector3f(p2).mul(3 * u * t * t)).add(new Vector3f(p3).mul(t * t * t));
            if (brut) apres.add(s > 0 ? 0.75F * Mth.sin(Mth.PI * t) : -0.5F * Mth.sin(2 * Mth.PI * t), 0, 0.3F * Mth.sin((s > 0 ? 3 : 2) * Mth.PI * t));
            Vector3f dir = new Vector3f(apres).sub(avant), q = new Vector3f(apres).add(avant).mul(0.5F);
            float longueur = dir.length();
            dir.div(longueur);
            Vector3f haut = new Vector3f(0, s * dir.z, -s * dir.y), droite = new Vector3f(haut).cross(dir);
            piece(style + "branche_" + i, new Matrix4f(droite.x, droite.y, droite.z, 0, haut.x, haut.y, haut.z, 0, dir.x, dir.y, dir.z, 0, q.x, q.y, q.z, 1)
                    .scale(1, 1, longueur / 2), pose, buffers, light, overlay);
            if (brut && s > 0 && i == 6) piece(style + "rameau", new Matrix4f().translation(q), pose, buffers, light, overlay);
            avant = apres;
        }
    }

    /** Les lames de ressort et le câble de l'arbalète de ferraille, dans le plan x = 0 comme {@link #mecanisme}. */
    static void lames(boolean corde, Vector3f n, float d, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        for (int s = 1; s >= -1; s -= 2) {
            float z = Mth.lerp(d, -10.2F, -6.8F), recul = n.z - z;
            Vector3f p0 = new Vector3f(0, s * 0.3F, -15.4F), p3 = new Vector3f(0, s * Mth.sqrt(Math.max(1, 13.2F * 13.2F - recul * recul)), z);
            Vector3f p1 = new Vector3f(p0).add(0, s * 4.4F, Mth.lerp(d, 0.2F, 0.4F)), p2 = new Vector3f(p3).sub(0, s * 3.8F, Mth.lerp(d, 2.4F, 4.2F));
            branche("arc_ferraille_", s, p0, p1, p2, p3, false, pose, buffers, light, overlay);
            if (corde) fil("arc_ferraille_corde", n, p3, 0.2F, pose, buffers, light, overlay);
        }
    }

    /**
     * L'arc entier, dans son repère en unités.
     *
     * @param d       allonge, 0 à 1 (un peu en dessous de 0 quand la corde claque)
     * @param cote    écart de la corde vers la droite à pleine allonge (1re personne : elle passe à côté de l'œil)
     * @param fleche  id de la flèche sur la corde, ou null
     * @param arrivee avancée de l'encochage, 0 à 1
     * @param points  place des trois points du viseur, ou null pour leur place habituelle
     */
    private static void dessiner(ItemStack arc, float d, float cote, @Nullable String fleche, float arrivee, float vibre, Vector3f @Nullable [] points,
                                 PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        String style = arc.getItem() instanceof ArcItem a ? a.pieces : "arc_";
        boolean bois = Arc.Genre.de(arc).simple();
        piece(style + "poignee", new Matrix4f(), pose, buffers, light, overlay);
        boolean corde = !Arc.cordeCassee(arc);
        Vector3f n = encoche(d, cote);
        n.x += vibre;
        if (bois) branches(Arc.Genre.de(arc), style, corde, n, d, cote == 0 ? 1 : 1 - 0.45F * Math.max(0, d), pose, buffers, light, overlay);
        else mecanisme(style, corde, n, 9.6F, -1.6F, new Vector3f[] {axe(1, d), axe(-1, d)}, new float[] {14.8F - YA, 14.8F + YA}, new Vector3f(0.9F, 3.8F, 5.2F),
                cote == 0 ? 0.2F : 0.2F - 0.09F * Math.max(0, d), cote == 0, pose, buffers, light, overlay);
        for (int i = 0; i < 3 && !bois; i++) {
            Vector3f p = points != null ? points[i] : new Vector3f(0, YV + 0.55F - 0.55F * i, ZV);
            float ecart = (float) Math.hypot(p.x, p.y - YV);
            if (ecart > 1.4F) continue;
            fil("arc_corde", new Vector3f(p.x + 0.07F, p.y, p.z), new Vector3f((float) Math.sqrt(2.2F - (p.y - YV) * (p.y - YV)), p.y, p.z), 0.06F, pose, buffers, light, overlay);
            point(COULEURS[i], p, pose, buffers);
        }
        int reste = bois ? 0 : arc.getOrDefault(Arc.CARQUOIS.get(), 0);   // celui en bois ne porte pas de carquois
        String rangee = fleche != null ? fleche : "arc_" + Arc.Type.CARBONE.id;
        for (int i = 0; i < reste; i++) {
            piece(rangee, new Matrix4f().translation(i % 2 == 0 ? 3.55F : 4.25F, 9.8F - FLECHE / 2 * ArcRendu.fleche, -3.2F + i * 0.72F).rotateY(i * 1.3F).scale(1, ArcRendu.fleche, 1), pose, buffers, light, overlay);
        }
        if (fleche != null && arrivee > 0) {
            Vector3f vers = new Vector3f(0, YA - 0.1F, ZR).sub(n).normalize();
            float k = 1 - doux(arrivee);
            piece(fleche, new Matrix4f().translation(n).translate(5.5F * k, -7 * k, 9 * k).rotate(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), vers))
                    .rotateX(-0.7F * k).rotateZ(-0.35F * k).translate(0, (FLECHE / 2 - 0.2F) * ArcRendu.fleche, 0).scale(1, ArcRendu.fleche, 1), pose, buffers, light, overlay);
        }
    }

    // ---------------------------------------------------------------- suivi

    private static Vue vue(LivingEntity e) {
        return VUES.computeIfAbsent(e, k -> new Vue());
    }

    public static float partiel() {
        return Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) return;
        for (AbstractClientPlayer p : mc.level.players()) {
            Vue v = VUES.get(p);
            if (!Arc.est(p.getMainHandItem())) {
                if (v != null) VUES.remove(p);
                continue;
            }
            if (v == null) v = vue(p);
            v.leveO = v.leve;
            v.dO = v.d;
            v.encocheO = v.encoche;
            boolean tend = Arc.utilise(p);
            v.leve = Mth.clamp(v.leve + (tend || p.tickCount - v.lache < 14 ? 0.16F : -0.1F), 0, 1);
            if (tend) {
                Arc.Genre genre = Arc.Genre.de(p.getUseItem());
                int t = Arc.tire(p);
                v.d = Arc.allonge(genre, t);
                v.encoche = t >= 0 ? 1 : Mth.clamp(1 + (t + 3F) / (genre.encocher - 3), 0, 1);
                if (v.d < v.dO) v.dO = v.d;
            } else {
                v.d = Math.max(0, v.d - 0.14F);
                v.encoche = 1;
            }
        }
        viser(mc);
    }

    /** Corde qui claque : elle dépasse un peu et vibre avant de s'arrêter. */
    private static float claque(Player p, Vue v) {
        float t = p.tickCount + partiel() - v.lache;
        return t < 0 || t > 9 ? 0 : v.force * Mth.cos(t * 2.6F) * (float) Math.exp(-t * 0.45F);
    }

    @Nullable
    private static String fleche(ItemStack arc) {
        Arc.Corde c = arc.get(Arc.CORDE.get());
        return c == null || c.fleche().isEmpty() ? null : "arc_" + c.fleche();
    }

    // ---------------------------------------------------------------- vue des autres

    /** Du coude au milieu de la main fermée sur la poignée ou sur la corde, en pixels. */
    public static final float AVANT_BRAS = 5.3F;

    private static Quaternionf rotation(ModelPart p) {
        return new Quaternionf().rotationZYX(p.zRot, p.yRot, p.xRot);
    }

    /** Tourne une partie du corps vers cette rotation, k de 0 (rien) à 1. */
    static void tourner(ModelPart p, Quaternionf vers, float k) {
        // Par une matrice : la version directe de JOML 1.10.5 se trompe sur l'angle x.
        Vector3f a = new Matrix3f().rotation(rotation(p).slerp(vers, k)).getEulerAnglesZYX(new Vector3f());
        p.setRotation(a.x, a.y, a.z);
    }

    /**
     * Bras au coude plié, la main sur un point, en pixels du modèle.
     *
     * @param epaule place de l'épaule ; elle ne bouge que si la main est hors de portée
     * @param coude  direction vers laquelle part le coude
     */
    public static void bras(ModelPart bras, boolean gauche, Vector3f epaule, Vector3f cible, Vector3f coude, float paume, float k) {
        float c = gauche ? paume : -paume, haut = Genou.COUDE, bas = AVANT_BRAS;
        // Le bras ne se tend pas tout à fait, et ne se replie pas sur lui-même.
        float max = (haut + bas) * 0.99F, min = (float) Math.sqrt(haut * haut + bas * bas - 2 * haut * bas * Mth.cos(70 * DEG));
        Vector3f x = new Vector3f(), y = new Vector3f(), z = new Vector3f(), e = new Vector3f(epaule);
        float angle = 0;
        // Le bras est dessiné à côté de l'axe de l'épaule : on s'en approche en quelques tours.
        for (int i = 0; i < 5; i++) {
            Vector3f o = new Vector3f(e).add(new Vector3f(x).mul(c)), v = new Vector3f(cible).sub(o);
            float l = v.length();
            v.div(l);
            float trop = l > max ? l - max : l < min ? l - min : 0;
            if (trop != 0) {
                e.add(new Vector3f(v).mul(trop));
                o.add(new Vector3f(v).mul(trop));
                l -= trop;
            }
            Vector3f p = new Vector3f(coude).sub(new Vector3f(v).mul(coude.dot(v))).normalize();
            float cos = Mth.clamp((haut * haut + l * l - bas * bas) / (2 * haut * l), -1, 1);
            y.set(v).mul(cos).add(p.mul(Mth.sqrt(1 - cos * cos)));
            Vector3f f = new Vector3f(cible).sub(new Vector3f(y).mul(haut).add(o)).normalize();
            float dans = Mth.clamp(f.dot(y), -1, 1);
            angle = (float) Math.acos(dans);
            z.set(y).mul(dans).sub(f).normalize();
            x.set(y).cross(z);
        }
        bras.setPos(Mth.lerp(k, bras.x, e.x), Mth.lerp(k, bras.y, e.y), Mth.lerp(k, bras.z, e.z));
        tourner(bras, new Quaternionf().setFromNormalized(new Matrix4f(x.x, x.y, x.z, 0, y.x, y.y, y.z, 0, z.x, z.y, z.z, 0, 0, 0, 0, 1)), k);
        Genou.coude(bras, angle * k);
    }

    /** Appelé à la fin de HumanoidModel.setupAnim : l'archer se met de profil, le bras de l'arc tendu, l'autre coude dans l'axe de la flèche. */
    public static void pose(HumanoidModel<?> model, LivingEntity e) {
        if (DeuxMainsClient.dessineBras() || !(e instanceof Player p) || !Arc.deuxMains(e)) return;
        Vue v = vue(e);
        boolean droitier = e.getMainArm() == HumanoidArm.RIGHT;
        float s = droitier ? 1 : -1, part = partiel();
        ModelPart arc = droitier ? model.leftArm : model.rightArm, tire = droitier ? model.rightArm : model.leftArm;
        boolean slim = e instanceof AbstractClientPlayer a && a.getSkin().model() == PlayerSkin.Model.SLIM;
        float paume = slim ? 0.5F : 1;
        boolean gene = model.swimAmount > 0 || e.isFallFlying() || e.isSleeping() || ComaClient.couche(e);
        float k = gene ? 0 : doux(Mth.lerp(part, v.leveO, v.leve)), d = Mth.lerp(part, v.dO, v.d);
        // Au repos : bras le long du corps.
        if (!gene) {
            arc.xRot *= 0.45F;
            arc.zRot = s * -(0.13F);
        }
        Quaternionf leve = new Quaternionf();
        if (k > 0) {
            // Épaules et hanches tournent ensemble quand on est arrêté ; en marchant, les jambes restent dans le sens de la marche.
            float arrete = model.riding || model.crouching ? 0 : 1 - doux(e.walkAnimation.speed(part) * 2.5F);
            float tour = (Mth.lerp(d, 66, 80) - 14 * (1 - arrete)) * DEG + s * model.head.yRot * 0.6F;
            float cos = Mth.cos(tour), sin = Mth.sin(tour), avance = 1.4F;
            Vector3f centre = new Vector3f(-0.9F * s, model.crouching ? 5.2F : 2, model.crouching ? -0.3F : -avance);
            Quaternionf buste = new Quaternionf().rotationX(model.body.xRot).rotateY(s * tour);
            tourner(model.body, buste, k);
            model.body.x = centre.x * k;
            model.body.z += centre.z * k;
            float hanches = tour * 0.85F;
            for (int i = -1; i <= 1; i += 2) {
                ModelPart jambe = i < 0 ? model.rightLeg : model.leftLeg;
                float q = k * arrete, pied = i * 1.9F;
                jambe.x = Mth.lerp(q, jambe.x, centre.x + pied * Mth.cos(hanches));
                jambe.z = Mth.lerp(q, jambe.z, centre.z - s * pied * Mth.sin(hanches));
                tourner(jambe, new Quaternionf().rotationY(s * hanches).rotateZ(-i * 0.17F).rotateX(0), q);
            }

            Quaternionf tete = new Quaternionf().rotationZYX(0, model.head.yRot, model.head.xRot);
            Vector3f devant = tete.transform(new Vector3f(0, 0, -1)), haut = tete.transform(new Vector3f(0, -1, 0)), cote = tete.transform(new Vector3f(-s, 0, 0));
            // La corde s'arrête contre la joue, du côté de la main qui tire.
            Vector3f joue = tete.transform(new Vector3f(-5.1F * s, -0.9F, -1.8F)).add(0, model.head.y, 0);
            float depuis = p.tickCount + part - v.lache, recul = depuis >= 0 && depuis < 14 ? Mth.sin(Mth.PI * Mth.sqrt(depuis / 14)) * v.force : 0;
            Vector3f corde = new Vector3f(joue).add(new Vector3f(devant).mul((1 - d) * COURSE3 * ECH3 - claque(p, v) * 0.3F));
            Vector3f poignee = new Vector3f(joue).add(new Vector3f(devant).mul((Z0 + COURSE3) * ECH3 - 0.5F * recul)).add(new Vector3f(haut).mul((PAUME - YA) * ECH3 - 0.8F * recul));
            // Celui qui tient depuis trop longtemps tremble.
            if (d > 0.9F && Arc.utilise(e)) {
                Arc.Genre genre = Arc.Genre.de(e.getUseItem());
                float fatigue = Mth.clamp((Arc.tire(e) + part) / 20F - genre.v("tenue") * 0.8F, 0, 4) * 0.07F * genre.v("tremble") / 100F, t = e.tickCount + part;
                poignee.add(fatigue * Mth.sin(t * 2.3F), fatigue * Mth.sin(t * 1.7F + 1), 0);
            }
            bras(arc, droitier, new Vector3f(s * 5 * cos, 0, -5 * sin).add(centre), poignee, new Vector3f(1.2F * s, 0.8F, 0.4F), paume, k);
            // Pendant qu'on prend la flèche, la main va au carquois, sur l'arc, puis à la corde.
            float n = 1 - doux(Mth.lerp(part, v.encocheO, v.encoche));
            Vector3f main = new Vector3f(corde).lerp(new Vector3f(poignee).add(-1.5F * s, 3, 2), n * 0.8F);
            // Le coude monte dans l'axe de la flèche à mesure qu'on tire.
            Vector3f arriere = new Vector3f(cote).mul(1.1F - 0.5F * d).add(new Vector3f(haut).mul(-0.9F + 1.25F * d)).sub(new Vector3f(devant).mul(0.2F + 0.8F * d));
            if (depuis >= 0 && depuis < 14) {   // après le tir, la main part en arrière
                float loin = doux(depuis / 4) * v.force;
                main = new Vector3f(joue).sub(new Vector3f(devant).mul(3.2F * loin)).add(new Vector3f(cote).mul(0.9F * loin)).add(0, 0.5F * loin, 0);
                arriere = new Vector3f(cote).mul(0.6F).add(new Vector3f(haut).mul(0.3F)).sub(devant);
            }
            bras(tire, !droitier, new Vector3f(-s * 5 * cos, 0, 5 * sin).add(centre), main, arriere, paume, k);
            // Après le tir, l'arc bascule vers l'avant.
            leve.rotationZYX(0, model.head.yRot, model.head.xRot).rotateZ(Mth.PI).rotateZ(-s * 0.05F).rotateX(-0.3F * recul);
        }
        v.place = place(arc, s, paume, k > 0 ? leve : null, k);
    }

    /** Place de l'arc baissé, dans la main qui le tient, pour PortClient (modèle brut, milieu en 0), même s'il n'est déjà plus l'objet tenu. */
    static Matrix4f enMain(Player p, PlayerModel<?> model) {
        boolean droitier = p.getMainArm() == HumanoidArm.RIGHT;
        boolean slim = p instanceof AbstractClientPlayer a && a.getSkin().model() == PlayerSkin.Model.SLIM;
        return new Matrix4f(place(droitier ? model.leftArm : model.rightArm, droitier ? 1 : -1, slim ? 0.5F : 1, null, 0)).scale(16);
    }

    /** L'arc dans la main de ce bras : au repos il est fixé à la main, levé il prend la direction du tir. */
    private static Matrix4f place(ModelPart bras, float s, float paume, @Nullable Quaternionf leve, float k) {
        PoseStack ps = new PoseStack();
        bras.translateAndRotate(ps);
        // Au repos : à l'horizontale, la corde vers l'extérieur.
        Quaternionf q = ps.last().pose().getUnnormalizedRotation(new Quaternionf())
                .mul(new Quaternionf().setFromNormalized(new Matrix4f(-1, 0, 0, 0, 0, 0, -1, 0, 0, -1, 0, 0, 0, 0, 0, 1)).rotateY(s * -0.95F));
        if (leve != null) q.slerp(leve, k);
        float a = Genou.angle(bras), l = Mth.lerp(k, 4.5F, AVANT_BRAS);
        Vector3f main = new Vector3f(s * paume, Genou.COUDE + l * Mth.cos(a), l * Mth.sin(a)).mul(PX);
        return new Matrix4f().translation(ps.last().pose().transformPosition(main)).rotate(q).scale(ECH3 * PX).translate(0, -PAUME, 0);
    }

    public static final class Couche extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        public Couche(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer p, float limbSwing, float limbSwingAmount,
                           float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            if (!Arc.deuxMains(p) || PortClient.mainOccupee(p) || ComaClient.couche(p) || p.isInvisible()) return;
            Vue v = VUES.get(p);
            if (v == null || v.place == null) return;
            float c = claque(p, v), d = Mth.lerp(partialTick, v.dO, v.d);
            pose.pushPose();
            pose.mulPose(v.place);
            course = COURSE3;
            fleche = FLECHE3;
            dessiner(p.getMainHandItem(), d - c * 0.05F, 0, p.tickCount - v.lache < 5 ? null : fleche(p.getMainHandItem()), Mth.lerp(partialTick, v.encocheO, v.encoche), c * 0.4F, null,
                    pose, buffers, light, OverlayTexture.NO_OVERLAY);
            course = COURSE;
            fleche = FLECHE1;
            pose.popPose();
        }
    }

    // ---------------------------------------------------------------- 1re personne

    private static Matrix4f place(float x, float y, float z, float rx, float ry, float rz) {
        return new Matrix4f().translation(x, y, z).rotateY(ry * DEG).rotateX(rx * DEG).rotateZ(rz * DEG).scale(ECH1);
    }

    private static Matrix4f entre(Matrix4f a, Matrix4f b, float k) {
        return new Matrix4f().translation(a.getTranslation(new Vector3f()).lerp(b.getTranslation(new Vector3f()), k))
                .rotate(a.getUnnormalizedRotation(new Quaternionf()).slerp(b.getUnnormalizedRotation(new Quaternionf()), k)).scale(ECH1);
    }

    /** Un angle vu dans le monde, ramené à l'image des mains, qui n'a pas le même champ de vision. */
    private static float ramener(double angle) {
        return (float) (Math.tan(angle) * Math.tan(35 * DEG) / Math.tan(champ * 0.5 * DEG));
    }

    @SubscribeEvent
    public static void onMain(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || !Arc.deuxMains(p) || p.isScoping()) return;
        ItemStack arc = event.getItemStack();
        if (event.getHand() != InteractionHand.MAIN_HAND || !Arc.est(arc)) return;
        event.setCanceled(true);
        if (p.isInvisible()) return;
        Vue v = vue(p);
        float part = event.getPartialTick(), k = doux(Mth.lerp(part, v.leveO, v.leve)), d = Mth.lerp(part, v.dO, v.d), c = claque(p, v);
        boolean droitier = p.getMainArm() == HumanoidArm.RIGHT;
        float s = droitier ? 1 : -1;
        Arc.Corde corde = arc.get(Arc.CORDE.get());
        Arc.Type type = corde == null ? null : Arc.Type.par(corde.fleche());
        if (type == null) type = Arc.Type.CARBONE;
        Arc.Genre genre = Arc.Genre.de(arc);
        boolean bois = genre.simple();

        // À pleine allonge, l'anneau du viseur entoure le point du milieu : on vise à travers.
        float zg = -0.92F, plan = zg + ZV * ECH1, milieu = ramener(Arc.chute(genre, type, Arc.POINTS[1]));
        Matrix4f repos = place(-0.40F * s, -0.42F, -0.80F, 8, -14 * s, 32 * s);
        Matrix4f leve = place(-0.16F * s, -0.30F, -0.86F, 0, -4 * s, 22 * s);
        Matrix4f vise = place(0, plan * milieu - YV * ECH1, zg, 0, 0, 0);
        // Sans viseur, l'œil est au-dessus de la flèche et sa pointe montre l'endroit touché à 20 m ; l'arc est penché.
        if (bois) vise = new Matrix4f().translation(0, (zg - 5.4F * ECH1) * ramener(Arc.chute(genre, type, Arc.POINTS[0])) - 0.012F, zg)
                .rotateZ(-14 * s * DEG).scale(ECH1).translate(0, -YA, 0);
        Matrix4f m = entre(entre(repos, leve, k), vise, k * doux(d * 1.15F));
        if (c != 0) m = new Matrix4f().translation(0, 0, -0.035F * Math.abs(c)).rotateX(-0.03F * c).mul(m);
        float equip = event.getEquipProgress();
        PoseStack geste = new PoseStack();
        if (PortClient.premierePersonne(geste, p, arc, (int) -s, equip)) m = new Matrix4f(geste.last().pose()).mul(m);
        else m = new Matrix4f().translation(0, -0.8F * equip, 0).mul(m);

        Vector3f[] points = null;
        if (!bois && d > 0.97F && k > 0.99F) {
            Matrix4f inverse = new Matrix4f(m).invert();
            Vector3f oeil = inverse.transformPosition(new Vector3f());
            points = new Vector3f[3];
            for (int i = 0; i < 3; i++) {
                Vector3f dir = inverse.transformDirection(new Vector3f(0, -ramener(Arc.chute(genre, type, Arc.POINTS[i])), -1));
                points[i] = new Vector3f(oeil).add(dir.mul((ZV - oeil.z) / dir.z));
            }
        }
        float encoche = Mth.lerp(part, v.encocheO, v.encoche), cote = 1.7F * s;
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.mulPose(m);
        ArcRendu.fleche = bois ? 1.03F : FLECHE1;   // sa pointe dépasse : c'est elle qui sert à viser
        dessiner(arc, d - c * 0.05F, cote, fleche(arc), encoche, c * 0.4F, points, pose, event.getMultiBufferSource(), event.getPackedLight(), OverlayTexture.NO_OVERLAY);
        ArcRendu.fleche = FLECHE1;
        pose.popPose();

        Vector3f gauche = m.transformPosition(new Vector3f(0, PAUME, 0.2F));
        DeuxMainsClient.bras(event, p, !droitier, gauche, new Vector3f(-0.66F * s, -1.05F - 0.8F * equip, -0.12F));
        // La main qui tire : du carquois à la corde, puis jusqu'à la joue, où on ne la voit plus.
        if (k > 0.02F) {
            Vector3f n = m.transformPosition(encoche(d, cote).add(0.6F * s, -0.6F, 1.2F));
            float loin = 1 - doux(encoche);
            n.lerp(new Vector3f(0.32F * s, -0.62F, -0.55F), Math.max(loin, 1 - k));
            float parti = p.tickCount + part - v.lache;
            if (parti >= 0 && parti < 14) n.set(0.35F * s, -0.4F, 0.1F);
            if (n.z < -0.24F) DeuxMainsClient.bras(event, p, droitier, n, new Vector3f(0.95F * s, -0.95F, -0.1F));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onChamp(ViewportEvent.ComputeFov event) {
        if (event.usedConfiguredFov()) champ = event.getFOV();
    }

    /** On se concentre sur la cible : léger rapprochement. */
    @SubscribeEvent
    public static void onZoom(ComputeFovModifierEvent event) {
        Vue v = Arc.utilise(event.getPlayer()) ? VUES.get(event.getPlayer()) : null;
        if (v != null) event.setNewFovModifier(event.getNewFovModifier() * (1 - 0.2F * doux((v.d - 0.4F) / 0.6F)));
    }

    /** Pas de croix au milieu de l'écran : on vise avec le viseur. */
    @SubscribeEvent
    public static void onCroix(RenderGuiLayerEvent.Pre event) {
        if (!event.getName().equals(VanillaGuiLayers.CROSSHAIR)) return;
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null && Arc.utilise(p) && Minecraft.getInstance().options.getCameraType().isFirstPerson()) event.setCanceled(true);
    }

    // ---------------------------------------------------------------- viser

    /** Clic gauche en tirant : on détend. */
    private static void viser(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null) return;
        if (bloque && !mc.options.keyAttack.isDown() && !mc.options.keyUse.isDown()) bloque = false;
        if (Arc.utilise(p) && mc.options.keyAttack.isDown() && mc.screen == null) {
            PacketDistributor.sendToServer(new Arc.Detendre());
            ArcItem.detendre(p);
            bloque = true;
        }
    }

    @SubscribeEvent
    public static void onClic(InputEvent.InteractionKeyMappingTriggered event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (!bloque || p == null || !Arc.est(p.getMainHandItem())) return;
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    /** Les bras ne sont jamais immobiles : la visée flotte, plus en marchant ou quand on tient trop longtemps, moins accroupi. */
    @SubscribeEvent
    public static void onImage(RenderFrameEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.isPaused()) return;
        float x = 0, y = 0;
        if (Arc.utilise(p)) {
            Arc.Genre genre = Arc.Genre.de(p.getUseItem());
            float part = partiel(), t = p.tickCount + part, tenu = Arc.tire(p) + part - genre.v("armer");
            float d = Arc.allonge(genre, Arc.tire(p) + part), repos = genre.simple() ? 0.2F : 1 - Arc.v("relache") / 100F;
            float fatigue = Mth.clamp((tenu / 20 - genre.v("tenue")) / (genre.v("tenue") * 1.5F), 0, 1);
            float ampleur = d * (0.10F + 0.25F * (Arc.force(genre, d) - repos) + 1.3F * fatigue * fatigue
                    + (float) Math.min(0.6, p.getDeltaMovement().horizontalDistance() * 6)) * (p.isCrouching() ? 0.5F : 1) * genre.v("tremble") / 100F;
            x = ampleur * (Mth.sin(t * 0.083F) + 0.6F * Mth.sin(t * 0.21F + 1) + (0.15F + fatigue) * 0.4F * Mth.sin(t * 1.7F));
            y = ampleur * (Mth.sin(t * 0.067F + 2) + 0.5F * Mth.sin(t * 0.19F) + (0.15F + fatigue) * 0.4F * Mth.sin(t * 1.9F + 1));
        }
        float dx = x - decalX, dy = y - decalY;
        decalX = x;
        decalY = y;
        if (!Arc.utilise(p) || dx == 0 && dy == 0) return;
        p.setYRot(p.getYRot() + dx);
        p.yRotO += dx;
        float haut = Mth.clamp(p.getXRot() + dy, -90, 90);
        p.xRotO += haut - p.getXRot();
        p.setXRot(haut);
    }
}
