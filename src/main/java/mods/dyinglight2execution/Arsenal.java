package mods.dyinglight2execution;

import com.google.common.base.Suppliers;
import com.google.common.collect.ImmutableMultimap;
import com.google.common.collect.Multimap;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.common.ToolAction;
import net.minecraftforge.common.ToolActions;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;

public final class Arsenal {
    private static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, DyingLight2Execution.MOD_ID);
    private static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, DyingLight2Execution.MOD_ID);

    public enum Material {
        WOOD("wooden", Tiers.WOOD), STONE("stone", Tiers.STONE), IRON("iron", Tiers.IRON),
        GOLD("golden", Tiers.GOLD), DIAMOND("diamond", Tiers.DIAMOND), NETHERITE("netherite", Tiers.NETHERITE);

        public final String prefix;
        public final Tiers tier;

        Material(String prefix, Tiers tier) {
            this.prefix = prefix;
            this.tier = tier;
        }
    }

    public enum Kind {
        // Full damage in tier order (including the player's base 1), attacks/s, extra reach, knockback.
        KNIFE        ("knife",         3, 4, 4, 3,  5,  6, 2.00f, -.25, 0),
        KNUCKLES     ("knuckles",      2, 3, 4, 2,  4,  5, 2.40f, -.50, 0),
        MACHETE      ("machete",       4, 5, 6, 4,  7,  8, 1.65f, -.10, 0),
        CLUB         ("club",          5, 6, 7, 5,  8,  9, 1.30f, 0, .35),
        MACE         ("mace",          5, 6, 7, 5,  8,  9, 1.24f, 0, .55),
        HAMMER       ("hammer",        6, 7, 8, 6,  9, 10, 1.06f, 0, .75),
        LONG_CLUB    ("long_club",     5, 6, 7, 5,  8,  9, 1.12f, .65, .40),
        LONGSWORD    ("longsword",     5, 6, 7, 5,  8,  9, 1.30f, .40, 0),
        LONG_AXE     ("long_axe",      6, 7, 8, 6,  9, 10, 1.02f, .50, 0),
        GREATAXE     ("greataxe",      8, 9,10, 8, 11, 12,  .92f, .50, .25),
        GREAT_MACE   ("great_mace",    8, 9,10, 8, 11, 12,  .85f, .60, .90);

        public final String id;
        private final int[] damage;
        public final float speed;
        public final double reach;
        public final double knockback;

        Kind(String id, int wood, int stone, int iron, int gold, int diamond, int netherite,
             float speed, double reach, double knockback) {
            this.id = id;
            this.damage = new int[]{wood, stone, iron, gold, diamond, netherite};
            this.speed = speed;
            this.reach = reach;
            this.knockback = knockback;
        }

        public int damage(Material material) {
            return damage[material.ordinal()];
        }

        public boolean twoHanded() {
            return this == GREATAXE || this == GREAT_MACE;
        }
    }

    public static final class Weapon extends SwordItem {
        private static final UUID REACH = UUID.fromString("c67a8337-5ae2-4d98-8281-a41863a9bd25");
        private static final UUID PUSH = UUID.fromString("6bfbf5ec-07ec-4a05-b0b4-226d23847f07");
        public final Kind kind;
        private final Supplier<Multimap<Attribute, AttributeModifier>> modifiers;

        Weapon(Material material, Kind kind) {
            super(material.tier, kind.damage(material) - 1 - (int) material.tier.getAttackDamageBonus(),
                    kind.speed - 4f, material == Material.NETHERITE ? new Properties().fireResistant() : new Properties());
            this.kind = kind;
            // Forge's reach attribute is available after registry setup.
            modifiers = Suppliers.memoize(() -> {
                var builder = ImmutableMultimap.<Attribute, AttributeModifier>builder()
                        .putAll(super.getDefaultAttributeModifiers(EquipmentSlot.MAINHAND));
                if (kind.reach != 0) builder.put(ForgeMod.ENTITY_REACH.get(), new AttributeModifier(
                        REACH, "Weapon reach", kind.reach, AttributeModifier.Operation.ADDITION));
                if (kind.knockback != 0) builder.put(Attributes.ATTACK_KNOCKBACK, new AttributeModifier(
                        PUSH, "Weapon knockback", kind.knockback, AttributeModifier.Operation.ADDITION));
                return builder.build();
            });
        }

        @Override
        public Multimap<Attribute, AttributeModifier> getDefaultAttributeModifiers(EquipmentSlot slot) {
            return slot == EquipmentSlot.MAINHAND ? modifiers.get() : super.getDefaultAttributeModifiers(slot);
        }

        @Override
        public boolean canAttackBlock(net.minecraft.world.level.block.state.BlockState state, Level level,
                                      net.minecraft.core.BlockPos pos, Player player) {
            return false;
        }

        @Override
        public boolean canPerformAction(ItemStack stack, ToolAction action) {
            if (action == ToolActions.SWORD_SWEEP) return kind == Kind.LONGSWORD || kind == Kind.MACHETE;
            return super.canPerformAction(stack, action);
        }

        @Override
        public boolean canDisableShield(ItemStack stack, ItemStack shield, LivingEntity target, LivingEntity attacker) {
            return kind == Kind.LONG_AXE || kind == Kind.GREATAXE;
        }

        @Override
        public boolean onLeftClickEntity(ItemStack stack, Player player, Entity entity) {
            if (hasFreeHands(player)) return false;
            if (player.level().isClientSide) player.displayClientMessage(twoHandedHint(), true);
            return true;
        }

        @Override
        public void appendHoverText(ItemStack stack, Level level, List<Component> lines, TooltipFlag flag) {
            if (kind.twoHanded()) lines.add(twoHandedHint());
        }
    }

    public static Component twoHandedHint() {
        return Component.translatable("dyinglight2_execution.two_handed").withStyle(ChatFormatting.GOLD);
    }

    public static boolean hasFreeHands(Player player) {
        if (player.getOffhandItem().isEmpty()) return true;
        ItemStack held = player.getMainHandItem();
        if (held.getItem() instanceof Weapon weapon) return !weapon.kind.twoHanded();
        SpartanWeapon spartan = SpartanWeapon.of(held);
        return spartan == null || !spartan.twoHanded;
    }

    static void register(IEventBus bus) {
        for (Kind kind : Kind.values()) {
            for (Material material : Material.values()) {
                ITEMS.register(material.prefix + "_" + kind.id, () -> new Weapon(material, kind));
            }
        }
        TABS.register("weapons", () -> CreativeModeTab.builder()
                .title(Component.translatable("itemGroup.dyinglight2_execution.weapons"))
                .icon(() -> ITEMS.getEntries().stream().filter(entry -> entry.getId().getPath().equals("diamond_machete"))
                        .findFirst().orElseThrow().get().getDefaultInstance())
                .displayItems((params, output) -> ITEMS.getEntries().forEach(entry -> output.accept(entry.get())))
                .build());
        ITEMS.register(bus);
        TABS.register(bus);
    }
}
