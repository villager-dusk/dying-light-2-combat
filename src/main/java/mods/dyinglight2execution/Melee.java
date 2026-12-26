package mods.dyinglight2execution;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Common clock for the blade crossing the centre of the screen and server contact. */
public final class Melee {
    private Melee() {}

    public static final int HEAVY_TICKS = 7, SPIN_TICKS = 19, BUFFER = 4, PARRY = 4;
    public enum Input { PRESS, RELEASE, BLOCK, LOWER, CANCEL }
    public enum Action {
        READY, CHARGE, GUARD, LIGHT, POWER, SPIN, STAGGER;
        public boolean strike() { return this == LIGHT || this == POWER || this == SPIN; }
    }

    public enum Style {
        // Reference speed, half angle, light stamina, extra impulse, maximum targets.
        FIST(2.4f, 22, 6, .07f, 1),
        DAGGER(2, 26, 7, .04f, 1),
        THRUST(1.5f, 15, 10, .13f, 1),
        BLADE(1.65f, 52, 10, .07f, 3),
        HATCHET(1, 43, 13, .19f, 2),
        CLUB(1.3f, 48, 11, .12f, 2),
        MACE(1.24f, 42, 12, .16f, 2),
        HAMMER(1.06f, 37, 14, .21f, 2),
        STAFF(1.12f, 60, 14, .14f, 4),
        SWORD(1.3f, 58, 13, .10f, 4),
        POLEAXE(1.02f, 54, 16, .17f, 3),
        GREATAXE(.92f, 67, 19, .24f, 5),
        MAUL(.85f, 63, 20, .31f, 5);

        public final float speed, angle, impulse;
        public final int cost, targets;

        Style(float speed, float angle, int cost, float impulse, int targets) {
            this.speed = speed;
            this.angle = angle;
            this.cost = cost;
            this.impulse = impulse;
            this.targets = targets;
        }

        public boolean wide() { return this == GREATAXE || this == MAUL; }
        public boolean longGrip() { return this == STAFF || this == SWORD || this == POLEAXE; }
        public boolean blunt() { return this == CLUB || this == MACE || this == HAMMER; }
        public boolean point() { return this == THRUST || this == DAGGER; }

        public int period(Player player, Action action) {
            double rate = player.getAttributeValue(Attributes.ATTACK_SPEED);
            // Bound potion and external attack-speed modifiers. Never cut into hurt immunity.
            int light = Mth.clamp((int) Math.round(20 / Mth.clamp(rate, speed * .65, speed * 1.5)), 10, 30);
            return light + (action == Action.SPIN ? 14 : action == Action.POWER ? 5 : 0);
        }

        public int expense(Action action) {
            return cost + (action == Action.SPIN ? 23 : action == Action.POWER ? 10 : 0);
        }
    }

    public static Style style(ItemStack stack) {
        if (stack.isEmpty()) return Style.FIST;
        SpartanWeapon family = SpartanWeapon.of(stack);
        if (family != null && family.thrustExtension() > 0) return Style.THRUST;
        if (family == SpartanWeapon.KATANA) return Style.SWORD;
        Finisher move = family == null ? Finisher.forItem(stack) : family.move;
        if (move == null) return null;
        return switch (move) {
            case KNIFE -> Style.DAGGER;
            case KNUCKLES -> Style.FIST;
            case MACHETE -> Style.BLADE;
            case AXE -> Style.HATCHET;
            case CLUB -> Style.CLUB;
            case MACE -> Style.MACE;
            case HAMMER -> Style.HAMMER;
            case LONG_CLUB -> Style.STAFF;
            case LONGSWORD -> Style.SWORD;
            case LONG_AXE -> Style.POLEAXE;
            case GREATAXE -> Style.GREATAXE;
            case GREAT_MACE -> Style.MAUL;
        };
    }

    public static Action release(int held) {
        return held >= SPIN_TICKS ? Action.SPIN : held >= HEAVY_TICKS ? Action.POWER : Action.LIGHT;
    }

    public record Motion(Action action, long start, int duration, int combo, int held) {
        public Motion(Action action, long start, int duration, int combo) {
            this(action, start, duration, combo, 0);
        }
        public static final Motion IDLE = new Motion(Action.READY, 0, 0, 0);
        public int contact() { return Math.max(3, Math.round(duration * (action == Action.SPIN ? .23f : .36f))); }
        public int sweep() { return action == Action.SPIN ? Math.round(duration * .45f) : 0; }
        public boolean expired(long now) { return duration > 0 && now - start >= duration; }
        public float turn(float age) {
            return action == Action.SPIN ? Mth.clamp((age - contact()) / sweep(), 0f, 1f) : 0;
        }
        public float turnDegrees(float age, HumanoidArm arm) {
            return turn(age) * (arm == HumanoidArm.RIGHT ? 360f : -360f);
        }
    }
}
