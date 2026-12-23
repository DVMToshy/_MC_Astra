package fr.pandoramc.immobilier.client;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.ref.SoftReference;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

import javax.imageio.ImageIO;

import com.mojang.blaze3d.platform.NativeImage;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.immobilier.Immobilier.Etat;
import fr.pandoramc.immobilier.ImmobilierNetwork;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Ce que le joueur a reçu du catalogue immobilier : la liste des biens et les photos. Une photo n'est demandée au serveur que
 * lorsqu'on la regarde ; elle est alors salie (couleurs passées, crasse, plis, bords arrachés) selon le réglage du F6.
 */
public final class ClientImmo {
    public static Etat etat = new Etat();
    private static final int CALQUES = 5, MAX_GRANDES = 10, MAX_MINIS = 150;
    private static final long RETENTE_MS = 2500;

    private static final class Image {
        ResourceLocation texture;
        long demandee = -RETENTE_MS, vue;
        boolean enCours, absente;
    }

    private static final Map<Integer, Image> GRANDES = new HashMap<>(), MINIS = new HashMap<>();
    @SuppressWarnings("unchecked")
    private static final SoftReference<BufferedImage>[] SALISSURES = new SoftReference[CALQUES];
    /** Change quand on oublie tout : une photo encore en préparation est alors jetée. */
    private static int epoque;

    private ClientImmo() {}

    public static void init() {
        ImmobilierNetwork.surEtat = ClientImmo::recu;
        ImmobilierNetwork.surImage = ClientImmo::photo;
        ImmobilierNetwork.surViser = Viseur::ouvrir;
        fr.pandoramc.immobilier.Logement.surAcces = AccesScreen::recu;
        ImmobilierNetwork.surChange = () -> {
            fr.pandoramc.laptop.client.ImmobilierApp.changement();
            if (Minecraft.getInstance().screen instanceof Vue || Viseur.actif()) lire();
        };
    }

    /** Écran qui montre le catalogue : il est prévenu quand la liste change. */
    public interface Vue {
        void rafraichir();
    }

    public static void action(int action, int id, CompoundTag data) {
        // L'agence que l'on regarde.
        if (!data.contains("Agence")) data.putString("Agence", etat.cle);
        PacketDistributor.sendToServer(new ImmobilierNetwork.ActionPayload(action, id, data));
    }

    public static void action(int action, int id) {
        action(action, id, new CompoundTag());
    }

    public static void lire() {
        action(ImmobilierNetwork.LIRE, 0);
    }

    /** Montre une autre agence (staff). */
    public static void lire(String cle) {
        CompoundTag t = new CompoundTag();
        t.putString("Agence", cle);
        action(ImmobilierNetwork.LIRE, 0, t);
    }

    /** L'agence de sa faction, ou celle du serveur. */
    public static void lireSienne() {
        CompoundTag t = new CompoundTag();
        t.putBoolean("Sienne", true);
        action(ImmobilierNetwork.LIRE, 0, t);
    }

    private static void recu(ImmobilierNetwork.EtatPayload p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        int sale = etat.reglages.sale();
        etat = Etat.load(p.etat(), mc.level.registryAccess());
        if (etat.reglages.sale() != sale) oublier();
        if (p.mode() == ImmobilierNetwork.LIVRE) mc.setScreen(new ImmobilierScreen(0));
        else if (p.mode() == ImmobilierNetwork.FICHE) mc.setScreen(new ImmobilierScreen(p.bien()));
        else if (mc.screen instanceof Vue v) v.rafraichir();
    }

    // ---------------------------------------------------------------- photos

    /** L'image d'une photo, ou null tant qu'elle n'est pas arrivée. */
    public static ResourceLocation image(int id, boolean mini) {
        Image i = (mini ? MINIS : GRANDES).computeIfAbsent(id, k -> new Image());
        long now = Util.getMillis();
        i.vue = now;
        if (i.texture == null && !i.enCours && !i.absente && now - i.demandee > RETENTE_MS) {
            i.demandee = now;
            PacketDistributor.sendToServer(new ImmobilierNetwork.DemandePayload(id, mini));
        }
        return i.texture;
    }

    private static void photo(ImmobilierNetwork.ImagePayload p) {
        Image i = (p.mini() ? MINIS : GRANDES).get(p.photo());
        if (i == null || i.enCours || i.texture != null) return;
        if (p.octets().length == 0) {
            i.absente = true;
            return;
        }
        i.enCours = true;
        int sale = etat.reglages.sale(), ep = epoque;
        Util.backgroundExecutor().execute(() -> {
            NativeImage image = null;
            try {
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(p.octets()));
                if (img != null) image = salir(img, p.photo(), sale);
            } catch (Exception e) {
                PandoraMC.LOGGER.warn("PandoraMC : photo {} illisible", p.photo(), e);
            }
            NativeImage prete = image;
            Minecraft.getInstance().execute(() -> {
                if (ep != epoque || prete == null) {
                    if (prete != null) prete.close();
                    else i.absente = true;
                    i.enCours = false;
                    return;
                }
                DynamicTexture t = new DynamicTexture(prete);
                t.setFilter(true, false);
                i.texture = Minecraft.getInstance().getTextureManager().register("pandoramc_immobilier", t);
                i.enCours = false;
            });
        });
    }

    private static BufferedImage calque(int n) throws java.io.IOException {
        synchronized (SALISSURES) {
            BufferedImage c = SALISSURES[n] == null ? null : SALISSURES[n].get();
            if (c != null) return c;
            ResourceLocation at = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/gui/immobilier/salissure_" + n + ".png");
            try (InputStream in = Minecraft.getInstance().getResourceManager().open(at)) {
                c = ImageIO.read(in);
            }
            SALISSURES[n] = new SoftReference<>(c);
            return c;
        }
    }

    /** Vieillit la photo ; {@code sale} : 0 = propre, 1 = un peu, 2 = très sale. Le numéro de la photo choisit ses taches. */
    private static NativeImage salir(BufferedImage img, int id, int sale) throws java.io.IOException {
        int w = img.getWidth(), h = img.getHeight();
        int[] src = img.getRGB(0, 0, w, h, null, 0, w);
        NativeImage out = new NativeImage(w, h, false);
        float force = sale * 0.5F;
        BufferedImage calque = sale == 0 ? null : calque(Math.floorMod(id, CALQUES));
        int cw = calque == null ? 0 : calque.getWidth(), ch = calque == null ? 0 : calque.getHeight();
        int[] taches = calque == null ? null : calque.getRGB(0, 0, cw, ch, null, 0, cw);
        boolean tete = id / CALQUES % 2 == 1, miroir = id / (2 * CALQUES) % 2 == 1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = src[y * w + x];
                float r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
                if (sale > 0) {
                    // Couleurs passées : moins vives, noirs délavés, papier jauni.
                    float gris = 0.3F * r + 0.59F * g + 0.11F * b;
                    r += ((26 + (gris + (r - gris) * 0.55F) * 0.84F) * 1.03F - r) * force;
                    g += ((26 + (gris + (g - gris) * 0.55F) * 0.84F) * 0.97F - g) * force;
                    b += ((26 + (gris + (b - gris) * 0.55F) * 0.84F) * 0.80F - b) * force;
                    int u = x * cw / w, v = y * ch / h;
                    if (tete != miroir) u = cw - 1 - u;
                    if (tete) v = ch - 1 - v;
                    int t = taches[v * cw + u];
                    float a = (t >>> 24) / 255F * (sale == 1 ? 0.6F : 1F);
                    r += ((t >> 16 & 255) - r) * a;
                    g += ((t >> 8 & 255) - g) * a;
                    b += ((t & 255) - b) * a;
                }
                out.setPixelRGBA(x, y, FastColor.ABGR32.color(255, borne(b), borne(g), borne(r)));
            }
        }
        return out;
    }

    private static int borne(float v) {
        return Math.clamp(Math.round(v), 0, 255);
    }

    private static void liberer(Image i) {
        if (i.texture != null) Minecraft.getInstance().getTextureManager().release(i.texture);
        i.texture = null;
    }

    /** Oublie toutes les photos (réglage changé, serveur quitté). */
    private static void oublier() {
        epoque++;
        for (Map<Integer, Image> m : java.util.List.of(GRANDES, MINIS)) {
            m.values().forEach(ClientImmo::liberer);
            m.clear();
        }
    }

    /** Garde en mémoire les photos regardées en dernier. */
    private static void trier(Map<Integer, Image> images, int max) {
        if (images.size() <= max) return;
        long limite = images.values().stream().mapToLong(i -> i.vue).sorted().skip(images.size() - max).findFirst().orElse(0);
        for (Iterator<Image> it = images.values().iterator(); it.hasNext();) {
            Image i = it.next();
            if (i.vue >= limite || i.enCours) continue;
            liberer(i);
            it.remove();
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        trier(GRANDES, MAX_GRANDES);
        trier(MINIS, MAX_MINIS);
    }

    @SubscribeEvent
    public static void depart(ClientPlayerNetworkEvent.LoggingOut event) {
        oublier();
        etat = new Etat();
        fr.pandoramc.immobilier.Metre.encours = null;
        ImmobilierNetwork.metiers = new ImmobilierNetwork.MetierPayload(false, java.util.List.of());
    }
}
