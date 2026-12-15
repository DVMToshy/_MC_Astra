package fr.pandoraedit.client;

import java.util.Locale;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.InputConstants;

import fr.pandoraedit.EditNetwork;
import fr.pandoraedit.Offsets;
import fr.pandoraedit.PandoraEdit;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Mode éditeur, côté joueur.
 *  - Touche K (réglable) : active / quitte le mode éditeur (OP, ou partie solo).
 *  - Clic droit sur un bloc : le sélectionne. Clic gauche : désélectionne (rien n'est cassé en mode éditeur).
 *  - Flèches : avancer / reculer / gauche / droite par rapport à où on regarde. Page haut / bas : monter / descendre.
 *  - Pas : 1 pixel (1/16 de bloc) ; Maj = 1/4 de pixel ; Ctrl = 4 pixels.
 *  - Suppr ou Retour arrière : remet le bloc à sa place.
 */
@Mod(value = PandoraEdit.MODID, dist = Dist.CLIENT)
public class EditorClient {
    static final KeyMapping MODE = new KeyMapping("key.pandoraedit.mode", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K,
            "key.categories.pandoraedit");

    private static boolean active;
    private static BlockPos selected;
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
            if (active) {
                stop(mc, "Mode éditeur désactivé.");
            } else if (!EditNetwork.canEdit(mc.player)) {
                mc.player.displayClientMessage(Component.literal("Mode éditeur : réservé aux OP (en solo, ça marche toujours).").withStyle(ChatFormatting.RED), true);
            } else {
                active = true;
                selected = null;
                pending = null;
                mc.player.displayClientMessage(Component.literal("Mode éditeur : clic droit sur un bloc pour le sélectionner.").withStyle(ChatFormatting.GOLD), true);
            }
        }
        if (active && !EditNetwork.canEdit(mc.player)) stop(mc, "Mode éditeur désactivé.");
    }

    private static void stop(Minecraft mc, String message) {
        active = false;
        selected = null;
        pending = null;
        if (mc.player != null) mc.player.displayClientMessage(Component.literal(message).withStyle(ChatFormatting.GRAY), true);
    }

    /** En mode éditeur, le clic droit sélectionne au lieu de poser / utiliser ; le clic gauche ne casse rien. */
    @SubscribeEvent
    public static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        if (!active) return;
        Minecraft mc = Minecraft.getInstance();
        if (event.isUseItem()) {
            event.setCanceled(true);
            event.setSwingHand(false);
            HitResult hit = mc.hitResult;
            if (hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK) {
                selected = block.getBlockPos();
                pending = null;
                status(mc);
            }
        } else if (event.isAttack()) {
            event.setCanceled(true);
            event.setSwingHand(false);
            if (selected != null) {
                selected = null;
                pending = null;
                mc.player.displayClientMessage(Component.literal("Bloc désélectionné.").withStyle(ChatFormatting.GRAY), true);
            }
        }
    }

    @SubscribeEvent
    public static void onKey(InputEvent.Key event) {
        Minecraft mc = Minecraft.getInstance();
        if (!active || selected == null || mc.screen != null || mc.player == null || mc.level == null) return;
        if (event.getAction() == GLFW.GLFW_RELEASE) return;
        if (mc.level.getBlockState(selected).isAir()) {
            selected = null;
            pending = null;
            return;
        }
        int mods = event.getModifiers();
        double step = (mods & GLFW.GLFW_MOD_SHIFT) != 0 ? 1 / 64d : (mods & GLFW.GLFW_MOD_CONTROL) != 0 ? 4 / 16d : 1 / 16d;
        Direction facing = mc.player.getDirection();
        Direction move = switch (event.getKey()) {
            case GLFW.GLFW_KEY_UP -> facing;
            case GLFW.GLFW_KEY_DOWN -> facing.getOpposite();
            case GLFW.GLFW_KEY_LEFT -> facing.getCounterClockWise();
            case GLFW.GLFW_KEY_RIGHT -> facing.getClockWise();
            case GLFW.GLFW_KEY_PAGE_UP -> Direction.UP;
            case GLFW.GLFW_KEY_PAGE_DOWN -> Direction.DOWN;
            default -> null;
        };
        Vec3 now = current(mc);
        Vec3 next;
        if (event.getKey() == GLFW.GLFW_KEY_DELETE || event.getKey() == GLFW.GLFW_KEY_BACKSPACE) {
            next = Vec3.ZERO;
        } else if (move != null) {
            next = now.add(move.getStepX() * step, move.getStepY() * step, move.getStepZ() * step);
            double max = PandoraEdit.MAX_OFFSET;
            next = new Vec3(Math.max(-max, Math.min(max, next.x)), Math.max(-max, Math.min(max, next.y)), Math.max(-max, Math.min(max, next.z)));
        } else {
            return;
        }
        pending = next;
        PacketDistributor.sendToServer(new EditNetwork.MovePayload(selected, (float) next.x, (float) next.y, (float) next.z));
        status(mc);
    }

    private static Vec3 current(Minecraft mc) {
        if (pending != null) return pending;
        Vec3 o = Offsets.offset(mc.level, selected, mc.level.getBlockState(selected));
        return o == null ? Vec3.ZERO : o;
    }

    private static void status(Minecraft mc) {
        BlockState state = mc.level.getBlockState(selected);
        Vec3 o = current(mc);
        mc.player.displayClientMessage(Component.empty()
                .append(Component.literal("Éditeur · ").withStyle(ChatFormatting.GOLD))
                .append(state.getBlock().getName().withStyle(ChatFormatting.WHITE))
                .append(Component.literal("  X " + px(o.x) + "  Y " + px(o.y) + "  Z " + px(o.z) + "  (pixels)").withStyle(ChatFormatting.GRAY)), true);
    }

    /** Décalage en pixels (1/16 de bloc), signé. */
    private static String px(double blocks) {
        double p = blocks * 16;
        String s = Math.abs(p - Math.rint(p)) < 1e-6 ? String.valueOf((long) Math.rint(p)) : String.format(Locale.FRANCE, "%.2f", p);
        return p > 0 ? "+" + s : s;
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            Offsets.CLIENT.clear();
            active = false;
            selected = null;
            pending = null;
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        Offsets.CLIENT.clear();
    }
}
