package mods.dyinglight2execution;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public enum Finisher {
    // First contact, follow-up, horizontal impulse and working length from the centre of the hand.
    KNIFE(1.385f, 2.425f, -.7f, .46f),
    KNUCKLES(1.46f, 0, -1.2f, 0.125f),
    MACHETE(1.97f, 0, 1.8f, 0.741f),
    AXE(1.68f, 0, 1.55f, 0.697f),
    CLUB(1.73f, 0, 1.8f, 0.611f),
    MACE(1.64f, 0, 1.35f, 0.655f),
    HAMMER(1.52f, 0, 1.2f, 0.623f),
    LONG_CLUB(1.43f, 0, -.76f, 1.18f),
    LONGSWORD(1.54f, 0, -.9f, 1.245f),
    LONG_AXE(.25f, 1.45f, -.62f, 1.285f),
    GREATAXE(.84f, 2.14f, -1.63f, 1.313f),
    GREAT_MACE(.84f, 2.14f, -1.15f, 1.344f);

    public final float first, second, push, length;

    Finisher(float first, float second, float push, float length) {
        this.first = first;
        this.second = second;
        this.push = push;
        this.length = length;
    }

    // Only the final neck cuts separate the head. The long axe continues
    // diagonally through the victim's right shoulder (screen left).
    public boolean decapitates() {
        return this == MACHETE || this == AXE || this == LONG_AXE;
    }

    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    public boolean kick() { return this == GREATAXE || this == GREAT_MACE; }
    public boolean overhead() { return this == LONG_CLUB || this == LONGSWORD; }
    public boolean edge() {
        return this == KNIFE || this == MACHETE || this == LONGSWORD || this == AXE || this == LONG_AXE || this == GREATAXE;
    }

    public static Finisher forItem(ItemStack stack) {
        if (stack.getItem() instanceof Arsenal.Weapon weapon) return valueOf(weapon.kind.name());
        if (stack.is(Items.WOODEN_AXE) || stack.is(Items.STONE_AXE) || stack.is(Items.IRON_AXE)
                || stack.is(Items.GOLDEN_AXE) || stack.is(Items.DIAMOND_AXE) || stack.is(Items.NETHERITE_AXE)) return AXE;
        if (stack.is(Items.WOODEN_SWORD) || stack.is(Items.STONE_SWORD) || stack.is(Items.IRON_SWORD)
                || stack.is(Items.GOLDEN_SWORD) || stack.is(Items.DIAMOND_SWORD) || stack.is(Items.NETHERITE_SWORD)) return LONGSWORD;
        SpartanWeapon spartan = SpartanWeapon.of(stack);
        return spartan == null ? null : spartan.move;
    }
}
