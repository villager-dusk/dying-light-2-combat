package mods.dyinglight2execution.client;

import java.util.ArrayList;
import java.util.List;
import mods.dyinglight2execution.Arsenal;
import mods.dyinglight2execution.Arsenal.Kind;
import mods.dyinglight2execution.Arsenal.Material;
import mods.dyinglight2execution.DyingLight2Execution;
import mods.dyinglight2execution.Melee;
import mods.dyinglight2execution.MeleeCombat;
import mods.dyinglight2execution.Finisher;
import mods.dyinglight2execution.SwordExecution;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.common.ToolActions;
import net.minecraftforge.registries.ForgeRegistries;

/** Development source set only. Exercise the loaded registries, real recipe manager and baked models. */
final class ArsenalChecks {
    private static final Minecraft MC = Minecraft.getInstance();
    private static final String MOD = DyingLight2Execution.MOD_ID;
    private static final List<ItemStack> gallery = new ArrayList<>();

    private static ResourceLocation id(String name) {
        return ResourceLocation.fromNamespaceAndPath(MOD, name);
    }

    static ItemStack stack(Kind kind, Material material) {
        return new ItemStack(ForgeRegistries.ITEMS.getValue(id(material.prefix + "_" + kind.id)));
    }

    private static double bonus(ItemStack stack, Attribute attribute) {
        return stack.getAttributeModifiers(EquipmentSlot.MAINHAND).get(attribute).stream()
                .mapToDouble(modifier -> modifier.getAmount()).sum();
    }

    static void server(ServerPlayer player) {
        var covered = java.util.EnumSet.noneOf(Finisher.class);
        for (var item : ForgeRegistries.ITEMS.getValues()) {
            var stack = item.getDefaultInstance();
            var move = Finisher.forItem(stack);
            if (move == null) continue;
            ExecutionSmoke.check(Melee.style(stack) != null, "melee mapping " + stack);
            covered.add(move);
        }
        ExecutionSmoke.check(covered.size() == Finisher.values().length && Melee.style(ItemStack.EMPTY) == Melee.Style.FIST
                && Melee.style(new ItemStack(Items.BOW)) == null, "all finishers and fists");
        var level = player.serverLevel();
        var recipes = level.getRecipeManager();
        for (Kind kind : Kind.values()) for (Material material : Material.values()) {
            String name = material.prefix + "_" + kind.id;
            var item = stack(kind, material);
            ExecutionSmoke.check(item.getItem() instanceof Arsenal.Weapon && SwordExecution.sword(item)
                    && item.getMaxStackSize() == 1 && item.getMaxDamage() == material.tier.getUses()
                    && item.getItem().isFireResistant() == (material == Material.NETHERITE)
                    && item.getItem().isValidRepairItem(item, material.tier.getRepairIngredient().getItems()[0])
                    && item.isEnchantable() && item.getAttributeModifiers(EquipmentSlot.OFFHAND).isEmpty()
                    && Math.abs(1 + bonus(item, Attributes.ATTACK_DAMAGE) - kind.damage(material)) < .001
                    && Math.abs(4 + bonus(item, Attributes.ATTACK_SPEED) - kind.speed) < .001
                    && Math.abs(bonus(item, ForgeMod.ENTITY_REACH.get()) - kind.reach) < .001
                    && Math.abs(bonus(item, Attributes.ATTACK_KNOCKBACK) - kind.knockback) < .001,
                    "attributes " + name);
            ExecutionSmoke.check(item.getItem().canPerformAction(item, ToolActions.SWORD_SWEEP)
                    == (kind == Kind.MACHETE || kind == Kind.LONGSWORD)
                    && item.getItem().canDisableShield(item, new ItemStack(Items.SHIELD), player, player)
                    == (kind == Kind.LONG_AXE || kind == Kind.GREATAXE), "combat actions " + name);
            boolean unlocked = player.server.getAdvancements().getAdvancement(id("recipes/combat/" + name)) != null;
            if (material == Material.NETHERITE) {
                var diamond = stack(kind, Material.DIAMOND);
                diamond.enchant(Enchantments.UNBREAKING, 2);
                diamond.setDamageValue(12);
                var slots = new SimpleContainer(new ItemStack(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE),
                        diamond, new ItemStack(Items.NETHERITE_INGOT));
                var matches = recipes.getRecipesFor(RecipeType.SMITHING, slots, level);
                ItemStack result = matches.size() == 1 ? matches.get(0).assemble(slots, level.registryAccess()) : ItemStack.EMPTY;
                ExecutionSmoke.check(unlocked && result.is(item.getItem()) && result.isEnchanted()
                        && result.getDamageValue() == 12, "smithing " + name);
            } else {
                var recipe = (ShapedRecipe) recipes.byKey(id(name)).orElseThrow();
                var grid = new TransientCraftingContainer(player.inventoryMenu, 3, 3);
                boolean unique = true;
                for (var materialStack : material.tier.getRepairIngredient().getItems()) {
                    for (int i = 0; i < recipe.getIngredients().size(); i++) {
                        var ingredient = recipe.getIngredients().get(i);
                        ItemStack input = ingredient.isEmpty() ? ItemStack.EMPTY :
                                ingredient.test(materialStack) ? materialStack.copy() : ingredient.getItems()[0].copy();
                        grid.setItem(i / recipe.getWidth() * 3 + i % recipe.getWidth(), input);
                    }
                    var matches = recipes.getRecipesFor(RecipeType.CRAFTING, grid, level);
                    unique &= matches.size() == 1 && matches.get(0).assemble(grid, level.registryAccess()).is(item.getItem());
                }
                ExecutionSmoke.check(unlocked && unique, "crafting " + name);
            }
        }
    }

    private static net.minecraft.world.entity.monster.Zombie dummy;

    static void strike(ServerPlayer player, Kind kind) {
        var level = player.serverLevel();
        dummy = EntityType.ZOMBIE.create(level);
        var pos = player.position().add(player.getLookAngle().multiply(1,0,1).normalize().scale(1.65));
        dummy.moveTo(pos.x, pos.y, pos.z);
        dummy.setNoAi(true);
        dummy.setBaby(false);
        dummy.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.CARVED_PUMPKIN));
        dummy.getAttribute(Attributes.ARMOR).setBaseValue(0);
        level.addFreshEntity(dummy);
        if (kind.twoHanded()) {
            player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
            MeleeCombat.input(player, Melee.Input.PRESS);
            MeleeCombat.input(player, Melee.Input.RELEASE);
            player.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
        }
        player.attack(dummy);
        ExecutionSmoke.check(dummy.getHealth() == 20 && player.getMainHandItem().getDamageValue() == 0,
                "no instant vanilla damage " + kind.id);
        MeleeCombat.input(player, Melee.Input.PRESS);
        MeleeCombat.input(player, Melee.Input.RELEASE);
        ExecutionSmoke.check(dummy.getHealth() == 20, "windup " + kind.id);
    }

    static void afterStrike(ServerPlayer player, Kind kind) {
        try {
            float damage = 20 - dummy.getHealth();
            ExecutionSmoke.check(Math.abs(damage - kind.damage(Material.DIAMOND)) < .01f
                    && player.getMainHandItem().getDamageValue() == 1, "melee " + kind.id + " damage " + damage);
        } finally {
            dummy.discard();
        }
    }

    static void client() {
        boolean solid = MC.getResourcePackRepository().getSelectedIds().contains(ForgedPack.ID);
        ExecutionSmoke.check(MC.getResourcePackRepository().getAvailableIds().contains(ForgedPack.ID)
                && solid == "1".equals(System.getenv("DL2_SOLID")), "forged pack selected " + solid);
        CreativeModeTabs.tryRebuildTabContents(MC.level.enabledFeatures(), true, MC.level.registryAccess());
        var tab = BuiltInRegistries.CREATIVE_MODE_TAB.get(id("weapons"));
        ExecutionSmoke.check(tab != null && tab.getDisplayItems().size() == 66, "creative tab 66 stacks");
        for (Kind kind : Kind.values()) for (Material material : Material.values()) {
            var item = stack(kind, material);
            var model = MC.getItemRenderer().getModel(item, MC.level, MC.player, 0);
            int quads = model.getQuads(null, null, MC.level.random).size();
            ExecutionSmoke.check(I18n.exists(item.getDescriptionId()) && quads >= 6
                    && model != MC.getModelManager().getMissingModel()
                    && model.getParticleIcon().contents().name().equals(id(solid ? "item/forged/" + material.prefix
                            : "item/" + material.prefix + "_" + kind.id)) && (!solid || quads >= 36),
                    "baked " + material.prefix + "_" + kind.id + " faces " + quads);
            gallery.add(item);
        }
    }

    static void draw(GuiGraphics gui) {
        gui.flush();
        gui.pose().pushPose();
        gui.pose().translate(0, 0, 400);
        int x = (gui.guiWidth() - 572) / 2;
        int y = (gui.guiHeight() - 346) / 2;
        gui.fill(0, 0, gui.guiWidth(), gui.guiHeight(), 0xff15171c);
        gui.drawString(MC.font, "处决武器", x + 4, y - 11, 0xfff5d595);
        String[] categories = {"小刀", "指虎", "砍刀", "短棍", "权杖", "战锤", "长棍", "长剑", "长斧", "双手斧", "双手权杖"};
        String[] materials = {"木", "石", "铁", "金", "钻石", "下界合金"};
        for (int i = 0; i < gallery.size(); i++) {
            int col = i / 6, row = i % 6;
            int left = x + 42 + col * 48, top = y + 29 + row * 52;
            if (row == 0) gui.drawCenteredString(MC.font, categories[col], left + 22, y + 10, 0xfff4ede1);
            if (col == 0) gui.drawString(MC.font, materials[row], x + 2, top + 19, 0xffe3dac7);
            gui.fill(left, top, left + 45, top + 47, row % 2 == 0 ? 0xff777879 : 0xff848586);
            gui.pose().pushPose();
            gui.pose().translate(left + 2, top + 3, 0);
            gui.pose().scale(2.5f, 2.5f, 1);
            gui.renderItem(gallery.get(i), 0, 0);
            gui.pose().popPose();
        }
        gui.flush();
        gui.pose().popPose();
    }
}
