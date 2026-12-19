package fr.pandoramc.ecriture;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.StringUtil;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Écrire et dessiner sur les feuilles avec un crayon (gris, s'efface à la gomme) ou un stylo (encre bleue, ne s'efface pas).
 * Clic droit avec la feuille (ou avec le crayon / stylo quand la feuille est dans l'autre main) = elle s'ouvre en grand.
 * Le client renvoie le contenu en fermant ; une feuille prise dans une pile est séparée des feuilles blanches.
 */
public final class Ecriture {
    public static final ResourceLocation FEUILLE = id("feuille"), CRAYON = id("crayon"), STYLO = id("stylo");

    public static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, PandoraMC.MODID);

    /** Ce qui est écrit sur la feuille (absent = feuille blanche). */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Feuille>> CONTENU =
            COMPONENTS.registerComponentType("feuille_contenu", builder -> builder
                    .persistent(Feuille.CODEC)
                    .networkSynchronized(Feuille.STREAM_CODEC));

    /** Côté client : ouvre la feuille tenue dans cette main (branché par le client). */
    public static Consumer<InteractionHand> open = hand -> {};

    private Ecriture() {}

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, path);
    }

    public static void register(IEventBus modEventBus) {
        COMPONENTS.register(modEventBus);
        modEventBus.addListener(Ecriture::registerPayloads);
    }

    public static boolean is(ItemStack stack, ResourceLocation id) {
        return !stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(id);
    }

    /** Le joueur a-t-il cet outil sur lui (n'importe où dans l'inventaire) ? */
    public static boolean has(Player player, ResourceLocation tool) {
        if (player.getAbilities().instabuild) return true;
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) if (is(inv.getItem(i), tool)) return true;
        return false;
    }

    /** Client → serveur : nouveau contenu de la feuille tenue dans la main (offhand = main gauche). */
    public record Save(boolean offhand, Feuille content) implements CustomPacketPayload {
        public static final Type<Save> TYPE = new Type<>(id("feuille_ecrire"));
        public static final StreamCodec<ByteBuf, Save> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, Save::offhand,
                Feuille.STREAM_CODEC, Save::content,
                Save::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(Save.TYPE, Save.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) save(sp, p);
        }));
    }

    private static void save(ServerPlayer player, Save p) {
        InteractionHand hand = p.offhand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        ItemStack stack = player.getItemInHand(hand);
        if (!is(stack, FEUILLE)) return;
        boolean crayon = has(player, CRAYON), stylo = has(player, STYLO);
        if (!crayon && !stylo) return;
        Feuille old = stack.get(CONTENU.get());
        Feuille clean = clean(p.content());
        if (clean.sameContent(old) || (clean.isEmpty() && old == null)) return;
        // Usure : la feuille garde son aspect (graine), et se salit un peu plus à chaque fois qu'on y réécrit.
        int seed = old != null && old.seed() != 0 ? old.seed() : p.content().seed() != 0 ? p.content().seed() : player.getRandom().nextInt() | 1;
        int usure = old == null ? 0 : Math.min(8, old.usure() + 1);
        clean = Feuille.of(clean.pixels(), clean.notes(), seed, usure);

        ItemStack sheet = stack.getCount() > 1 ? stack.copyWithCount(1) : stack;
        sheet.set(CONTENU.get(), clean);   // même effacée, une feuille qui a servi reste usée
        if (sheet != stack) {
            stack.shrink(1);
            if (!player.getInventory().add(sheet)) player.drop(sheet, false);
        }
        player.level().playSound(null, player.blockPosition(), SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 0.6F, 1.2F);
    }

    /** Garde seulement des données valides (tailles, encres connues, caractères autorisés). */
    private static Feuille clean(Feuille in) {
        byte[] px = in.pixels().clone();
        for (int i = 0; i < px.length; i++) if (px[i] != Feuille.CRAYON && px[i] != Feuille.STYLO) px[i] = Feuille.VIDE;
        List<Feuille.Note> notes = new ArrayList<>();
        for (Feuille.Note n : in.notes()) {
            if (notes.size() >= Feuille.MAX_NOTES) break;
            if (n.ink() != Feuille.CRAYON && n.ink() != Feuille.STYLO) continue;
            String text = StringUtil.filterText(n.text());
            if (text.length() > Feuille.MAX_LEN) text = text.substring(0, Feuille.MAX_LEN);
            if (text.isBlank()) continue;
            int x = Math.max(0, Math.min(Feuille.W - 2, n.x())), y = Math.max(0, Math.min(Feuille.H - 4, n.y()));
            notes.add(new Feuille.Note(x, y, n.ink(), text));
        }
        return Feuille.of(px, notes);
    }
}
