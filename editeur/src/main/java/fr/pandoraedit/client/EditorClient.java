package fr.pandoraedit.client;

import java.util.Locale;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.InputConstants;

import fr.pandoraedit.EditNetwork;
import fr.pandoraedit.Hitboxes;
import fr.pandoraedit.Offsets;
import fr.pandoraedit.PandoraEdit;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Éditeur, côté joueur : on vise un bloc et on appuie sur K (réglable) pour ouvrir l'éditeur de ce bloc
 * (position au pixel près, hitbox recalculée depuis le modèle). OP, ou toujours en solo.
 */
@Mod(value = PandoraEdit.MODID, dist = Dist.CLIENT)
public class EditorClient {
    static final KeyMapping MODE = new KeyMapping("key.pandoraedit.mode", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K,
            "key.categories.pandoraedit");

    /** Pas de déplacement, en blocs : 1/64 (¼ de pixel), 1/16 (1 pixel) ou 4/16 (4 pixels). */
    static double step = 1 / 16d;
    static BlockPos selected;
    /** Décalage visé pour le bloc sélectionné (avant même la réponse du serveur, pour les appuis rapides). */
    private static Vec3 pending;

    public EditorClient(IEventBus modEventBus) {
        modEventBus.addListener(EditorClient::registerKeys);
        NeoForge.EVENT_BUS.register(EditorClient.class);
        Offsets.clientRegion = g -> g instanceof RenderChunkRegion;
        EditNetwork.soloClient = () -> Minecraft.getInstance().hasSingleplayerServer();
        EditNetwork.refresh = pos -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.levelRenderer != null) {
                mc.levelRenderer.setBlocksDirty(pos.getX() - 1, pos.getY() - 1, pos.getZ() - 1, pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1);
            }
        };
    }

    private static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(MODE);
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        while (MODE.consumeClick()) {
            if (mc.screen != null) continue;
            if (!EditNetwork.canEdit(mc.player)) {
                mc.player.displayClientMessage(Component.literal("Éditeur : réservé aux OP (en solo, ça marche toujours).").withStyle(ChatFormatting.RED), true);
            } else if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
                if (!hit.getBlockPos().equals(selected)) pending = null;
                selected = hit.getBlockPos();
                mc.setScreen(new EditorScreen(selected));
            } else {
                mc.player.displayClientMessage(Component.literal("Éditeur : vise un bloc puis appuie sur K.").withStyle(ChatFormatting.GOLD), true);
            }
        }
    }

    /** Touches du clavier dans l'éditeur. Renvoie vrai si la touche a servi. */
    static boolean key(int key, int mods) {
        Minecraft mc = Minecraft.getInstance();
        if (selected == null || mc.player == null) return false;
        double s = (mods & GLFW.GLFW_MOD_SHIFT) != 0 ? 1 / 64d : (mods & GLFW.GLFW_MOD_CONTROL) != 0 ? 4 / 16d : step;
        Direction facing = mc.player.getDirection();
        Direction move = switch (key) {
            case GLFW.GLFW_KEY_UP -> facing;
            case GLFW.GLFW_KEY_DOWN -> facing.getOpposite();
            case GLFW.GLFW_KEY_LEFT -> facing.getCounterClockWise();
            case GLFW.GLFW_KEY_RIGHT -> facing.getClockWise();
            case GLFW.GLFW_KEY_PAGE_UP -> Direction.UP;
            case GLFW.GLFW_KEY_PAGE_DOWN -> Direction.DOWN;
            default -> null;
        };
        if (key == GLFW.GLFW_KEY_DELETE || key == GLFW.GLFW_KEY_BACKSPACE) {
            set(Vec3.ZERO);
            return true;
        }
        if (move == null) return false;
        nudge(move, s);
        return true;
    }

    static void nudge(Direction d, double s) {
        set(current().add(d.getStepX() * s, d.getStepY() * s, d.getStepZ() * s));
    }

    static void set(Vec3 next) {
        Minecraft mc = Minecraft.getInstance();
        if (selected == null || mc.level == null || mc.level.getBlockState(selected).isAir()) return;
        double max = PandoraEdit.MAX_OFFSET;
        next = new Vec3(Math.max(-max, Math.min(max, next.x)), Math.max(-max, Math.min(max, next.y)), Math.max(-max, Math.min(max, next.z)));
        pending = next;
        PacketDistributor.sendToServer(new EditNetwork.MovePayload(selected, (float) next.x, (float) next.y, (float) next.z));
    }

    static Vec3 current() {
        Minecraft mc = Minecraft.getInstance();
        if (pending != null) return pending;
        if (selected == null || mc.level == null) return Vec3.ZERO;
        Vec3 o = Offsets.offset(mc.level, selected, mc.level.getBlockState(selected));
        return o == null ? Vec3.ZERO : o;
    }

    /** Décalage en pixels (1/16 de bloc), signé. */
    static String px(double blocks) {
        double p = blocks * 16;
        String s = Math.abs(p - Math.rint(p)) < 1e-6 ? String.valueOf((long) Math.rint(p)) : String.format(Locale.FRANCE, "%.2f", p);
        return (p > 0 ? "+" : "") + s + " px";
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            Offsets.CLIENT.clear();
            selected = null;
            pending = null;
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        Offsets.CLIENT.clear();
        // En solo, le serveur intégré garde sa propre copie : on peut vider sans risque.
        Hitboxes.clear();
    }
}
