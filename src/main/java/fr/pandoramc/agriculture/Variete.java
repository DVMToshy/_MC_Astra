package fr.pandoramc.agriculture;

import fr.pandoramc.PandoraMC;
import io.netty.buffer.ByteBuf;
import java.util.function.Consumer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.StringUtil;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.AnvilUpdateEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Le nom d'une lignée stable : le jeu le demande dès qu'un joueur reçoit une semence à 100 % sans nom, et de nouveau d'un clic droit
 * avec elle s'il a refermé. Le nom, et la signature s'il en veut une, vont sur toutes ses semences et ses récoltes de cette lignée.
 * Une fois donné, le nom est définitif, même à l'enclume.
 */
public final class Variete {
    public static final int LONGUEUR = 32, SIGNATURE = 24;
    /** Côté client : ouvre l'étiquette (branché par AgricultureClient). */
    public static Consumer<Ouvre> ouvreur = o -> {};

    private Variete() {}

    private static boolean sansNom(ItemStack s, Genes g) {
        return g != null && g.stabilite() >= 100 && g.nom().isEmpty() && !s.has(DataComponents.CUSTOM_NAME);
    }

    /** Une semence stable que personne n'a encore nommée. */
    static boolean aNommer(ItemStack s) {
        return Plante.deSemence(s) != null && sansNom(s, Genes.de(s));
    }

    /** Demande son nom au joueur ; les autres le voient travailler sur le sachet. */
    static void demander(ServerPlayer p, ItemStack semence) {
        Gestes.montrer(p, Gestes.Type.TABLE, true);
        PacketDistributor.sendToPlayer(p, new Ouvre(Plante.deSemence(semence).ordinal(), Genes.de(semence)));
    }

    private static void nommer(ServerPlayer p, Nomme n) {
        Gestes.montrer(p, Gestes.Type.TABLE, false);
        String nom = StringUtil.filterText(n.nom).strip(), auteur = StringUtil.filterText(n.auteur).strip();
        if (nom.isEmpty() || nom.length() > LONGUEUR || auteur.length() > SIGNATURE || !p.isAlive()) return;
        Plante plante = Plante.values()[Math.clamp(n.plante, 0, Plante.values().length - 1)];
        int fait = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            Genes g = Genes.de(s);
            if (Plante.deSemence(s) != plante && Plante.deRecolte(s) != plante || !sansNom(s, g) || !g.traits().equals(n.genes.traits())) continue;
            Genes.mettre(s, new Genes(g.traits(), 100, nom, auteur));
            fait++;
        }
        if (fait == 0) {
            p.displayClientMessage(Component.literal("Tu n’as plus de graines de cette lignée à nommer"), true);
            return;
        }
        p.level().playSound(null, p.blockPosition(), SoundEvents.VILLAGER_WORK_CARTOGRAPHER, SoundSource.PLAYERS, 0.7F, 1.2F);
        p.displayClientMessage(Component.literal("Nouvelle variété : " + nom), true);
    }

    /** Une variété stable qui a déjà un nom, graine ou récolte, ne se renomme plus. */
    @SubscribeEvent
    public static void onEnclume(AnvilUpdateEvent event) {
        ItemStack s = event.getLeft();
        Genes g = Genes.de(s);
        if (g != null && g.stabilite() >= 100 && !sansNom(s, g)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onClic(PlayerInteractEvent.RightClickItem event) {
        if (event.getEntity() instanceof ServerPlayer p && aNommer(event.getItemStack())) demander(p, event.getItemStack());
    }

    /** Serveur → client : donne un nom à cette lignée. */
    public record Ouvre(int plante, Genes genes) implements CustomPacketPayload {
        public static final Type<Ouvre> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "agriculture_variete"));
        public static final StreamCodec<ByteBuf, Ouvre> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Ouvre::plante, Genes.STREAM_CODEC, Ouvre::genes, Ouvre::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : le nom choisi, vide si le joueur a refermé, et sa signature, vide s'il ne signe pas. */
    public record Nomme(int plante, Genes genes, String nom, String auteur) implements CustomPacketPayload {
        public static final Type<Nomme> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "agriculture_variete_nom"));
        public static final StreamCodec<ByteBuf, Nomme> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Nomme::plante, Genes.STREAM_CODEC, Nomme::genes,
                ByteBufCodecs.stringUtf8(LONGUEUR), Nomme::nom, ByteBufCodecs.stringUtf8(SIGNATURE), Nomme::auteur, Nomme::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Ouvre.TYPE, Ouvre.STREAM_CODEC, (o, ctx) -> ctx.enqueueWork(() -> ouvreur.accept(o)))
                .playToServer(Nomme.TYPE, Nomme.STREAM_CODEC, (n, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer p) nommer(p, n);
                }));
    }
}
