package fr.pandoramc.laptop;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Bloc-entité du PC portable : son contenu ({@link LaptopData}, envoyé aux joueurs proches pour l'interface et
 * l'écran 3D), son mot de passe (gardé sur le serveur) et l'animation de l'écran (côté client).
 */
public class LaptopBlockEntity extends BlockEntity {
    /** Angle de l'écran autour de la charnière : rabattu à plat, ou ouvert (un peu penché vers l'arrière). */
    public static final float CLOSED = -90f, OPEN = 22.5f;
    /** Durée de l'ouverture / fermeture, en ticks (20 ticks = 1 seconde). */
    private static final float ANIMATION_TICKS = 14f;

    private LaptopData data = new LaptopData();
    /** Empreinte du mot de passe (vide = pas de mot de passe). Jamais envoyée aux joueurs. */
    private String password = "";
    /** Joueurs connectés depuis que le PC est allumé (oubliés quand il s'éteint). */
    private final Set<UUID> session = new HashSet<>();
    /** Après un mauvais mot de passe, une demi-seconde avant le prochain essai. */
    long lockedUntil;

    private int lastEtat = -1;
    private double animStart;
    private float animFrom, animTo;
    private boolean animating;

    public LaptopBlockEntity(BlockPos pos, BlockState state) {
        this(Laptop.BLOCK_ENTITY.get(), pos, state);
    }

    /** Pour les autres ordinateurs ({@link fr.pandoramc.computer.ComputerBlockEntity}), qui marchent pareil. */
    protected LaptopBlockEntity(net.minecraft.world.level.block.entity.BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public LaptopData data() {
        return data;
    }

    /** Contenu de départ d'un nouveau PC (avant le chargement de sa sauvegarde). */
    protected void useData(LaptopData d) {
        data = d;
    }

    // --- Serveur : mot de passe et session ------------------------------------------------

    static String hash(String text) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(("pandoramc-pc:" + text).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(h);
        } catch (NoSuchAlgorithmException e) {
            return text;
        }
    }

    void setPassword(String plain) {
        password = plain.isEmpty() ? "" : hash(plain);
        data.hasPassword = !password.isEmpty();
    }

    boolean checkPassword(String plain) {
        return password.isEmpty() || password.equals(hash(plain));
    }

    boolean inSession(UUID player) {
        return session.contains(player);
    }

    void join(UUID player) {
        session.add(player);
    }

    void endSession() {
        session.clear();
        fr.pandoramc.generateur.Comptes.logout(worldPosition);
    }

    /** Enregistre et envoie le nouveau contenu aux joueurs proches. */
    void changed() {
        setChanged();
        if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("PC", data.save());
        if (!password.isEmpty()) tag.putString("MotDePasse", password);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("PC")) data = LaptopData.load(tag.getCompound("PC"));
        if (tag.contains("MotDePasse")) password = tag.getString("MotDePasse");
    }

    /** Ce que voient les joueurs : tout sauf le mot de passe. */
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.put("PC", data.save());
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    // --- Client : animation de l'écran ----------------------------------------------------

    /** Angle actuel de l'écran ; lance l'animation quand le PC vient d'être ouvert ou fermé. */
    public float lidAngle(float partialTick) {
        int etat = getBlockState().getValue(LaptopBlock.ETAT);
        float target = etat == LaptopBlock.FERME ? CLOSED : OPEN;
        double now = level == null ? 0 : level.getGameTime() + partialTick;
        if (lastEtat < 0) {
            lastEtat = etat;   // posé ou chargé avec le monde : déjà à sa place
            return target;
        }
        if ((lastEtat == LaptopBlock.FERME) != (etat == LaptopBlock.FERME)) {
            animFrom = current(now, lastEtat == LaptopBlock.FERME ? CLOSED : OPEN);
            animTo = target;
            animStart = now;
            animating = true;
        }
        lastEtat = etat;
        return current(now, target);
    }

    private float current(double now, float target) {
        if (!animating) return target;
        float t = (float) ((now - animStart) / ANIMATION_TICKS);
        if (t >= 1f) {
            animating = false;
            return animTo;
        }
        if (t <= 0f) return animFrom;
        float smooth = t * t * (3f - 2f * t);
        return animFrom + (animTo - animFrom) * smooth;
    }
}
