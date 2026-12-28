package fr.pandoramc.mob;

import java.util.List;

import fr.pandoramc.mob.Espece.Accouplement;
import fr.pandoramc.mob.Espece.Etape;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/** Chat mutant : sans poils, trois yeux et deux queues, hostile. La lumière le rend fou : il ne s'approche en paix que dans le noir. */
public class ChatMutant extends Chat implements Enemy {
    public static final String ID = "chat_mutant";
    public static final String[] COLORS = {"mutant"};
    public static final Espece ESPECE = new Espece("Chat mutant", "Chatte mutante", "Chaton mutant", Espece.aliments("repas_mutant"),
            "de la chair ou de la viande crue",
            List.of(
                    Etape.patienter(15, Espece.ACCROUPI_IMMOBILE.et(Espece.DANS_LE_NOIR),
                            "La lumière le rend fou. Dans le noir, accroupis-toi à moins de 7 blocs et ne bouge plus."),
                    Etape.donner(Espece.aliments("rongeur"), 4, 5, Espece.ACCROUPI.et(Espece.DANS_LE_NOIR),
                            "Sans lumière et accroupi, tends-lui de la viande de rat ou de mulot.", "Accroupis-toi, et sans lumière."),
                    Etape.caresser(2, 8, Espece.ACCROUPI.et(Espece.DANS_LE_NOIR), "Toujours accroupi dans le noir, touche-le, main vide.",
                            "Accroupis-toi, et sans lumière.")),
            new Accouplement(Espece.aliments("rongeur"), Espece.DANS_LE_NOIR.et(Espece.NUIT), "Il leur faut la nuit et le noir complet.", false, 1,
                    "Rassasiés, la nuit et sans lumière, donne de la viande de rat ou de mulot au mâle et à la femelle."),
            true);
    private static final Geste[] GESTES = {new Geste("renifle", 80), new Geste("mange", 50), new Geste("content", 50), new Geste("morsure", 20),
            new Geste("griffe", 20)};

    public ChatMutant(EntityType<? extends ChatMutant> type, Level level) {
        super(type, level);
        xpReward = 6;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 22.0)
                .add(Attributes.ATTACK_DAMAGE, 5.0)
                .add(Attributes.MOVEMENT_SPEED, 0.36)
                .add(Attributes.STEP_HEIGHT, 1.0);
    }

    @Override
    public Espece espece() {
        return ESPECE;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String[] colors() {
        return COLORS;
    }

    @Override
    public Geste[] gestes() {
        return GESTES;
    }

    @Override
    protected int gestesLibres() {
        return 1;
    }

    /** Il griffe le plus souvent, et mord parfois. */
    @Override
    protected int gesteAttaque() {
        return geste(random.nextInt(3) == 0 ? "morsure" : "griffe");
    }

    @Override
    public float grandeur() {
        return 2.2F;
    }

    @Override
    protected @Nullable SoundEvent getAmbientSound() {
        return estApprivoise() ? SoundEvents.CAT_PURREOW : SoundEvents.CAT_HISS;
    }

    @Override
    public float getVoicePitch() {
        return 0.55F + 0.3F * enfance() + (random.nextFloat() - 0.5F) * 0.1F;
    }
}
