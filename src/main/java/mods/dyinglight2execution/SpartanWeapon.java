package mods.dyinglight2execution;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

/** Spartan Weaponry 3.x item tags work on both sides without loading its classes. */
public enum SpartanWeapon {
    // Hand and contact positions along the upright sprite, relative to its centre.
    DAGGER("daggers", Finisher.KNIFE, false, -.30f, .49f, .57f),
    PARRYING_DAGGER("parrying_daggers", Finisher.KNIFE, false, -.31f, .40f, .56f),
    THROWING_KNIFE("throwing_knives", Finisher.KNIFE, false, -.31f, .49f, .62f),
    RAPIER("rapiers", Finisher.KNIFE, false, -.43f, .66f, .64f),
    SABER("sabers", Finisher.MACHETE, false, -.43f, .51f, .82f),
    KATANA("katanas", Finisher.MACHETE, true, -.40f, .53f, .83f),
    LONGSWORD("longswords", Finisher.LONGSWORD, true, -.43f, .59f, 1.03f),
    GREATSWORD("greatswords", Finisher.LONGSWORD, true, -.44f, .59f, 1.21f),
    CESTUS("cestusae", Finisher.KNUCKLES, false, 0, .28125f, .85f),
    CLUB("clubs", Finisher.CLUB, false, -.38f, .43f, .78f),
    MACE("flanged_maces", Finisher.MACE, false, -.44f, .41f, .77f),
    BATTLE_HAMMER("battle_hammers", Finisher.HAMMER, false, -.36f, .28f, .79f),
    WARHAMMER("warhammers", Finisher.GREAT_MACE, true, -.44f, .45f, 1.12f),
    TOMAHAWK("tomahawks", Finisher.AXE, false, -.33f, .27f, .89f),
    BATTLEAXE("battleaxes", Finisher.GREATAXE, true, -.44f, .42f, 1.10f),
    HALBERD("halberds", Finisher.LONG_AXE, true, -.30f, .49f, 1.38f),
    GLAIVE("glaives", Finisher.LONG_AXE, true, -.31f, .54f, 1.35f),
    SCYTHE("scythes", Finisher.AXE, false, -.20f, .46f, 1.03f),
    STAFF("quarterstaves", Finisher.LONG_CLUB, true, -.25f, .51f, 1.45f),
    SPEAR("spears", Finisher.KNIFE, false, .04f, .65f, 1.08f),
    PIKE("pikes", Finisher.KNIFE, true, .12f, .50f, 2.02f),
    LANCE("lances", Finisher.KNIFE, false, .06f, .69f, 1.10f),
    JAVELIN("javelins", Finisher.KNIFE, false, .02f, .64f, 1.17f),
    BOOMERANG("boomerangs", Finisher.CLUB, false, -.32f, .43f, .72f),
    LONGBOW("longbows", Finisher.CLUB, false, 0, .60f, .97f),
    CROSSBOW("heavy_crossbows", Finisher.CLUB, false, -.29f, .51f, .60f);

    private static final SpartanWeapon[] FAMILIES = values();
    private final TagKey<Item> tag;
    public final Finisher move;
    final boolean twoHanded;
    public final float grip, contact, width;

    SpartanWeapon(String path, Finisher move, boolean twoHanded, float grip, float contact, float width) {
        tag = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("spartanweaponry", path));
        this.move = move;
        this.twoHanded = twoHanded;
        this.grip = grip;
        this.contact = contact;
        this.width = width;
    }

    public static SpartanWeapon of(ItemStack stack) {
        if (stack.isEmpty()) return null;
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        if (id == null || !id.getNamespace().equals("spartanweaponry")) return null;
        for (SpartanWeapon family : FAMILIES) if (stack.is(family.tag)) return family;
        return null;
    }

    public static boolean ranged(ItemStack stack) {
        SpartanWeapon family = of(stack);
        return family == LONGBOW || family == CROSSBOW;
    }

    public float thrustExtension() {
        return switch (this) {
            case RAPIER -> .20f;
            case SPEAR, JAVELIN, LANCE -> .27f;
            case PIKE -> .32f;
            default -> 0;
        };
    }
}
