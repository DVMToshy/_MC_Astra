package fr.pandoramc.station;

import java.util.EnumSet;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;

/**
 * Réaction d'un PNJ marchand quand un monstre approche (réglage « Face aux monstres ») :
 * rien, il s'enfuit, ou il se défend avec l'arme qu'on lui a donnée (sortie seulement pendant le combat).
 * Le danger passé, il revient à sa place et reprend son orientation.
 */
public final class MerchantDanger {
    public static final int NOTHING = 0, FLEE = 1, DEFEND = 2;
    public static final String[] NAMES = {"rien", "fuit", "defend"};
    /** Vitesse de marche (attribut) : il ne bouge que pour fuir, se battre ou revenir. */
    public static final double SPEED = 0.3;
    /** Distance à laquelle un monstre le fait fuir. */
    private static final float FLEE_RANGE = 10F;
    /** Retour à sa place bloqué depuis ce temps (ticks) : il y est remis directement. */
    private static final int RETURN_TIMEOUT = 60 * 20;

    private final MerchantNpc npc;
    /** Sa place et son orientation avant le danger, ou null s'il est chez lui. */
    private BlockPos home;
    private float homeYaw;
    private int returnTicks;

    /** Joueur qui l'a frappé (il riposte s'il « se défend ») et jusqu'à quand (temps du monde) il lui en veut. */
    private java.util.UUID aggressor;
    private long aggressorUntil;
    /** Il lui en veut 30 s après le dernier coup, et le lâche au-delà de 24 blocs. */
    private static final int GRUDGE_TICKS = 30 * 20;
    private static final double GRUDGE_RANGE = 24;

    MerchantDanger(MerchantNpc npc) {
        this.npc = npc;
    }

    private int reaction() {
        return npc.config().reaction;
    }

    /** Un monstre hostile (un neutre seulement s'il est en colère). */
    public static boolean threat(LivingEntity e) {
        if (e == null || !e.isAlive() || !(e instanceof Mob) || !(e instanceof Enemy)) return false;
        return !(e instanceof NeutralMob neutral) || neutral.isAngry();
    }

    /** Une menace pour CE marchand : un bandit qui épargne sa faction n'en est pas une. */
    private boolean threatHere(LivingEntity e) {
        return threat(e) && !(e instanceof fr.pandoramc.mob.Bandit b && b.spares(npc));
    }

    /** Un joueur vient de le frapper : s'il se défend, il le prend pour cible (jamais un joueur en créatif). */
    void hitBy(net.minecraft.world.entity.player.Player player) {
        if (player.isCreative() || player.isSpectator()) return;
        aggressor = player.getUUID();
        aggressorUntil = npc.level().getGameTime() + GRUDGE_TICKS;
        if (reaction() == DEFEND && !threatHere(npc.getTarget())) npc.setTarget(player);
    }

    /** Le joueur qui l'a frappé récemment, toujours là, proche, ni en créatif ni spectateur. */
    private boolean aggressor(LivingEntity e) {
        if (!(e instanceof net.minecraft.world.entity.player.Player p) || aggressor == null) return false;
        if (!p.getUUID().equals(aggressor) || npc.level().getGameTime() > aggressorUntil) return false;
        return p.isAlive() && !p.isCreative() && !p.isSpectator() && npc.distanceToSqr(p) <= GRUDGE_RANGE * GRUDGE_RANGE;
    }

    /** Une arme : un item qui donne des dégâts d'attaque en main (épée, hache, trident, masse…). */
    public static boolean weapon(Item item) {
        ItemAttributeModifiers mods = item.components().getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        for (ItemAttributeModifiers.Entry entry : mods.modifiers()) {
            if (entry.attribute().equals(Attributes.ATTACK_DAMAGE)) return true;
        }
        return false;
    }

    void install(GoalSelector goals, GoalSelector targets) {
        goals.addGoal(0, new AvoidEntityGoal<>(npc, Mob.class, FLEE_RANGE, 1.0, 1.4, this::threatHere) {
            @Override
            public boolean canUse() {
                return reaction() == FLEE && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return reaction() == FLEE && super.canContinueToUse();
            }

            @Override
            public void start() {
                leaveHome();
                super.start();
            }
        });
        goals.addGoal(0, new MeleeAttackGoal(npc, 1.25, true) {
            @Override
            public boolean canUse() {
                return reaction() == DEFEND && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                LivingEntity target = npc.getTarget();
                if (reaction() != DEFEND || !(threatHere(target) || aggressor(target)) || !super.canContinueToUse()) {
                    // Joueur lâché (créatif, trop loin, rancune passée) : il n'est plus sa cible.
                    if (target instanceof net.minecraft.world.entity.player.Player) npc.setTarget(null);
                    return false;
                }
                return true;
            }

            @Override
            public void start() {
                leaveHome();
                ItemStack weapon = npc.weapon();
                if (!weapon.isEmpty()) {
                    npc.setItemSlot(EquipmentSlot.MAINHAND, weapon.copy());
                    npc.setDropChance(EquipmentSlot.MAINHAND, 0F);
                }
                super.start();
            }

            @Override
            public void stop() {
                super.stop();
                ItemStack hand = npc.getItemBySlot(EquipmentSlot.MAINHAND);
                if (!hand.isEmpty() && ItemStack.isSameItem(hand, npc.weapon())) {
                    npc.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                }
            }
        });
        goals.addGoal(1, new ReturnGoal());
        targets.addGoal(0, new NearestAttackableTargetGoal<>(npc, Mob.class, 5, true, false, this::threatHere) {
            @Override
            public boolean canUse() {
                return reaction() == DEFEND && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return reaction() == DEFEND && super.canContinueToUse();
            }
        });
    }

    /** Il quitte sa place à cause d'un monstre : on retient où il était (la première fois seulement). */
    private void leaveHome() {
        if (home != null) return;
        home = npc.blockPosition();
        homeYaw = npc.getYRot();
        returnTicks = 0;
    }

    /** Sa place (là où il réapparaît s'il meurt loin de chez lui). */
    BlockPos homePos() {
        return home != null ? home : npc.blockPosition();
    }

    float homeYaw() {
        return home != null ? homeYaw : npc.getYRot();
    }

    /** Remis à sa place : il est chez lui. */
    private void arrive() {
        npc.getNavigation().stop();
        npc.moveTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5, homeYaw, 0F);
        npc.setYHeadRot(homeYaw);
        npc.setYBodyRot(homeYaw);
        home = null;
    }

    /** Le danger est passé (personne à fuir ni à combattre) : il rentre. */
    private class ReturnGoal extends Goal {
        ReturnGoal() {
            setFlags(EnumSet.of(Goal.Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            return home != null && npc.getTarget() == null;
        }

        @Override
        public boolean canContinueToUse() {
            return home != null && npc.getTarget() == null;
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            // Sa place a pu être effacée entre-temps (arrivée, PNJ déplacé…) : plus rien à faire.
            if (home == null) return;
            returnTicks++;
            double d = npc.position().distanceToSqr(home.getX() + 0.5, home.getY(), home.getZ() + 0.5);
            if (d < 0.6 * 0.6 || returnTicks > RETURN_TIMEOUT) {
                arrive();
                return;
            }
            if (d < 1.5 * 1.5 && npc.getNavigation().isDone()) {
                // Les derniers centimètres : il se recale pile au centre de son bloc.
                arrive();
                return;
            }
            if (npc.getNavigation().isDone() && returnTicks % 20 == 1) {
                npc.getNavigation().moveTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5, 1.0);
            }
        }
    }

    void save(CompoundTag tag) {
        if (home == null) return;
        CompoundTag t = new CompoundTag();
        t.putLong("Pos", home.asLong());
        t.putFloat("Yaw", homeYaw);
        tag.put("Danger", t);
    }

    void load(CompoundTag tag) {
        if (!tag.contains("Danger")) return;
        CompoundTag t = tag.getCompound("Danger");
        home = BlockPos.of(t.getLong("Pos"));
        homeYaw = t.getFloat("Yaw");
        returnTicks = 0;
    }
}
