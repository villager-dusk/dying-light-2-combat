package mods.dyinglight2execution.client;

import com.mojang.logging.LogUtils;
import mods.dyinglight2execution.Arsenal;
import mods.dyinglight2execution.Finisher;
import net.minecraft.client.CameraType;
import net.minecraftforge.client.event.RenderGuiEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ZombieModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.client.event.sound.PlaySoundSourceEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = "dyinglight2_execution", value = Dist.CLIENT)
public final class ExecutionSmoke {
    private static final String DIR = System.getenv("DL2_SMOKE");
    private static final String FILTER = System.getenv("DL2_FINISHERS");
    private static final boolean PHYSICS="physics".equals(FILTER);
    private static final boolean TORSO="torso".equals(FILTER);
    private static final boolean RAGDOLL="ragdoll".equals(FILTER);
    private static final boolean GRIPS = "grips".equals(FILTER);
    private static final boolean GUT = "gut".equals(FILTER);
    private static final boolean REPLAY = (GUT || PHYSICS) && "1".equals(System.getenv("DL2_IMPACT_REPLAY"));
    private static int lastFrame=-1;
    private static final boolean SCRIPT_INPUT = (PHYSICS || GUT || TORSO || RAGDOLL || "melee".equals(FILTER))
            && "1".equals(System.getenv("DL2_SCRIPT_INPUT"));
    private static boolean simulatedFocus;
    private static int backgroundTicks;
    private static final boolean MOTION = "motion".equals(FILTER);
    private static final boolean MELEE = PHYSICS || TORSO || RAGDOLL || MOTION || GUT || GRIPS || "melee".equals(FILTER);
    private static final boolean LONG_AXE = "long_axe".equals(FILTER);
    private static final boolean BLADES = LONG_AXE || "machete".equals(FILTER);
    private static final boolean MARKER = "marker".equals(FILTER);
    private static final boolean SKULL = "skull".equals(FILTER);
    private static final boolean FULL = SKULL || MARKER || BLADES || "1".equals(System.getenv("DL2_FINISHERS"));
    private static final int TAKES = SKULL ? 4 : BLADES ? Arsenal.Material.values().length : 13;
    private static final int RUN = 135;
    private static Vec3 range;
    private static volatile boolean rangeReady;
    private static int sprayBefore;
    private static int corpseSamples;
    private static boolean sawHeadArc;
    private static double headGap, shoulderError, rightGap;
    private static final String WORLD = "DL2Smoke_" + System.currentTimeMillis();
    private static boolean opening;
    private static final ExecutorService IMAGES = Executors.newFixedThreadPool(2);
    private static volatile int time;
    private static int recorded;
    private static PlayerInfo original;
    private static ZombieModel<?> originalModel;
    private static boolean sameModel;
    private static boolean sawTilt;
    private static boolean sawFall;
    private static boolean noDeathTint;
    private static Vec3 origin;
    private static double drift;
    private static final Set<String> audible = ConcurrentHashMap.newKeySet();
    private static volatile boolean lateSound;
    private static volatile boolean wrongChannel;
    private static boolean originalSleeves;
    private static boolean originalLeft;
    private static int extras;
    private static int samples;
    private static final Arsenal.Kind[] TEST_WEAPONS = Arsenal.Kind.values();
    private static boolean startedRecording;
    private static int wait;
    private static volatile int id = -1;
    private static volatile String failure;
    private static volatile boolean finished;
    private static Zombie target;
    private static Zombie blocker;
    private static ItemStack weapon;
    private static String photo;
    private static boolean galleryCaptured;
    private static int galleryWait, equipWait;
    private static final Minecraft MC = Minecraft.getInstance();

    static void check(boolean ok, String label) {
        LogUtils.getLogger().info("DL2 CHECK {} {}", ok ? "PASS" : "FAIL", label);
        if (!ok) failure = label;
    }

    @SubscribeEvent
    public static void damage(net.minecraftforge.event.entity.living.LivingDamageEvent event) {
        if (DIR != null && MELEE && !event.getEntity().level().isClientSide)
            MeleeChecks.trackSpin(event.getEntity());
    }

    // This fires after resolution and OpenAL source creation, not just on sound requests.
    @SubscribeEvent
    public static void audio(PlaySoundSourceEvent event) {
        if (DIR == null) return;
        var sound = event.getSound();
        var key = sound.getLocation();
        if (!key.getNamespace().equals("dyinglight2_execution")) return;
        if (key.getPath().startsWith("impact.")) {
            MeleeChecks.audio(key.getPath(),sound.getSource());
            if (GUT && sound.getSource()==SoundSource.PLAYERS) GutChecks.sound(key.getPath().substring(7));
            if (REPLAY) LogUtils.getLogger().info("DL2 TAKE {} {} {} {}",time-80+MC.getFrameTime(),
                    sound.getSound().getLocation(),sound.getVolume(),sound.getPitch());
            return;
        }
        if (time < 100) return;
        int t = time;
        if (t >= 144 && t < 165) lateSound = true;
        if (t < 165) return;
        audible.add(key.getPath());
        SoundSource expected = key.getPath().equals("grip") ? SoundSource.PLAYERS : SoundSource.HOSTILE;
        if (sound.getSource() != expected) wrongChannel = true;
        LogUtils.getLogger().info("DL2 AUDIO {} {} {} {}", t, key, sound.getSource(), sound.getSound().getLocation());
    }

    private static double distance(ModelPart a, ModelPart b) {
        double x=a.x-b.x, y=a.y-b.y, z=a.z-b.z;
        return Math.sqrt(x*x+y*y+z*z);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void inspect(RenderLivingEvent.Post<?, ?> event) {
        if (DIR == null || event.getEntity().getId() != id
                || !(event.getRenderer().getModel() instanceof ZombieModel<?> model)) return;
        if (originalModel == null && !KnifePreview.executing()) originalModel = model;
        if (FULL && Remains.of(event.getEntity()) != null) {
            // Inspect the actual model before its poses are restored. Neck and torso
            // share a pivot. Shoulder radii are 5.35–5.39 model pixels on these rigs.
            corpseSamples++;
            sawHeadArc |= model.head.x-model.body.x>5 && model.body.y-model.head.y>3;
            headGap=Math.max(headGap,distance(model.head,model.body));
            rightGap=Math.max(rightGap,Math.abs(distance(model.rightArm,model.body)-5.37));
            shoulderError=Math.max(shoulderError,Math.abs(distance(model.leftArm,model.body)-5.37));
        }
        if (KnifePreview.executing() && time > 175 && time < 224) {
            sameModel |= model == originalModel && event.getEntity() == MC.level.getEntity(id);
            sawTilt |= Math.abs(model.head.zRot) > .15 && Math.abs(model.body.zRot) > .10
                    && Math.abs(model.leftLeg.xRot - model.rightLeg.xRot) > .01;
        }
        if (time >= 251 && time <= 261 && event.getEntity().isRemoved()) {
            sawFall |= model == originalModel && Remains.of(event.getEntity()) != null
                    && model.body.y > 14 && (Math.abs(model.body.zRot) > 1 || Math.abs(model.body.xRot) > 1);
            noDeathTint |= net.minecraft.client.renderer.entity.LivingEntityRenderer
                    .getOverlayCoords(event.getEntity(), 0) == net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;
        }
    }

    // Dev-only local skin fixtures. No account or on-disk player texture is changed.
    private static void skin(int index) {
        try {
            var info = AbstractClientPlayer.class.getDeclaredField("playerInfo");
            info.setAccessible(true);
            if (index == 0) {
                MC.player.getSkinTextureLocation();
                original = (PlayerInfo) info.get(MC.player);
                originalSleeves = MC.options.isModelPartEnabled(PlayerModelPart.RIGHT_SLEEVE);
                originalLeft = MC.options.isModelPartEnabled(PlayerModelPart.LEFT_SLEEVE);
            }
            if (index == 4) {
                info.set(MC.player, original);
            } else {
                boolean slim = index == 1 || index == 2;
                String path = slim ? "slim/kai" : index == 0 ? "wide/steve" : "wide/makena";
                info.set(MC.player, new PlayerInfo(MC.player.getGameProfile(), false) {
                    @Override public String getModelName() { return slim ? "slim" : "default"; }
                    @Override public ResourceLocation getSkinLocation() {
                        return ResourceLocation.fromNamespaceAndPath("minecraft", "textures/entity/player/" + path + ".png");
                    }
                });
            }
            MC.options.toggleModelPart(PlayerModelPart.RIGHT_SLEEVE, index == 4 ? originalSleeves : index != 1);
            MC.options.toggleModelPart(PlayerModelPart.LEFT_SLEEVE, index == 4 ? originalLeft : index != 1);
        } catch (ReflectiveOperationException e) {
            failure = e.toString();
        }
    }

    private static void setup(ServerPlayer p) {
        var level = p.serverLevel();
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.setDayTime(2000);
        int x = p.getBlockX();
        int z = p.getBlockZ();
        int y = p.getBlockY() + 2;
        for (int i=-9; i<=9; i++) for (int j=-8; j<=12; j++) {
            var floor = new BlockPos(x+i, y-1, z+j);
            if (FULL && i%4==0 && j%4==0) level.setBlockAndUpdate(floor.above(6), Blocks.SEA_LANTERN.defaultBlockState());
            if (FULL) level.setBlockAndUpdate(floor.above(7), Blocks.OAK_PLANKS.defaultBlockState());
            level.setBlockAndUpdate(floor, ((i+j)%3==0 ? Blocks.STONE_BRICKS : Blocks.ANDESITE).defaultBlockState());
            if (Math.abs(i)==7 || j==9) {
                for (int h=1; h<=5; h++) level.setBlockAndUpdate(floor.above(h),
                        (i%4==0 ? Blocks.OAK_LOG : h==3 ? Blocks.GLASS : Blocks.BRICKS).defaultBlockState());
            }
        }
        p.teleportTo(level, x+.5, y, z+.5, Set.of(), 0, 10);
        p.getInventory().selected = 0;
        weapon = ArsenalChecks.stack(Arsenal.Kind.KNIFE, Arsenal.Material.DIAMOND);
        weapon.enchant(Enchantments.SHARPNESS, 1);
        p.getInventory().setItem(0, weapon);
        p.getInventory().setItem(1, new ItemStack(Items.STICK));
        p.getInventory().setItem(2, new ItemStack(Items.IRON_SWORD));
        p.getInventory().setItem(3, new ItemStack(Items.WOODEN_SWORD));
        p.getInventory().setItem(4, new ItemStack(Items.STONE_SWORD));
        p.getInventory().setItem(5, new ItemStack(Items.GOLDEN_SWORD));
        p.getInventory().setItem(6, new ItemStack(Items.NETHERITE_SWORD));
        target = EntityType.ZOMBIE.create(level);
        target.moveTo(x+.5, y, z+2.94, 180, 0);
        target.setBaby(false);
        if (MARKER) {
            target.setNoAi(true);
            target.setYHeadRot(180);
            target.setYBodyRot(180);
        } else target.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
        target.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0);
        target.setPersistenceRequired();
        level.addFreshEntity(target);
        id = target.getId();
        LogUtils.getLogger().info("DL2 setup {}", id);
    }

    private static void use() {
        var z = MC.level.getEntity(id);
        if (z == null) {
            failure = "missing client zombie";
            return;
        }
        LogUtils.getLogger().info("DL2 interaction {} {}", time, MC.player.getMainHandItem());
        MC.gameMode.interact(MC.player, z, InteractionHand.MAIN_HAND);
    }

    private static void movement(boolean pressed) {
        MC.options.keyUp.setDown(pressed);
        MC.options.keyLeft.setDown(pressed);
        MC.options.keySprint.setDown(pressed);
        MC.options.keyJump.setDown(pressed);
    }

    private static void preview() {
        net.minecraft.client.KeyMapping.click(com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM
                .getOrCreate(org.lwjgl.glfw.GLFW.GLFW_KEY_V));
    }

    // DL2_FINISHERS=marker. Capture actual HUD pixels, including frames without a crosshair target.
    private static void marker(int tick) {
        var server = MC.getSingleplayerServer();
        var player = MC.player;
        var wall = player.blockPosition().offset(0, 1, 1);
        if (photo != null) {
            --time;
            return;
        }
        MC.getToasts().clear();
        MC.gui.getChat().clearMessages(false);
        switch (tick) {
            case 0 -> {
                // Ignore real mouse motion while the test drives the camera in this temporary world.
                MC.mouseHandler.releaseMouse();
                player.setYRot(0);
                player.setXRot(10);
                range = player.position();
            }
            case 3 -> photo = "healthy";
            case 5 -> server.execute(() -> target.setHealth(8));
            case 14 -> {
                check(MC.level.getEntity(id) instanceof Zombie z && z.getHealth() == 8
                        && MC.crosshairPickEntity == z && ExecutionMarker.coversCrosshair(), "marker at 40 percent");
                photo = "ready";
            }
            case 16 -> {
                player.setYRot(23);
                player.setXRot(3);
            }
            case 22 -> {
                check(MC.crosshairPickEntity == null && !ExecutionMarker.coversCrosshair(), "marker away from crosshair");
                photo = "tracking";
            }
            case 24 -> {
                player.setYRot(0);
                player.setXRot(10);
                player.getInventory().selected = 1;
            }
            case 30 -> photo = "stick";
            case 32 -> {
                player.getInventory().selected = 0;
                MC.options.hideGui = true;
            }
            case 38 -> photo = "hidden";
            case 40 -> {
                MC.options.hideGui = false;
                server.execute(() -> target.level().setBlockAndUpdate(wall, Blocks.STONE_SLAB.defaultBlockState()));
            }
            case 50 -> {
                check(player.hasLineOfSight(MC.level.getEntity(id)) && !ExecutionMarker.coversCrosshair(),
                        "marker blocked at chest while eyes visible");
                photo = "cover";
            }
            case 52 -> server.execute(() -> {
                target.level().removeBlock(wall, false);
                target.teleportTo(range.x, range.y, range.z + 3.6);
            });
            case 65 -> {
                check(player.distanceTo(MC.level.getEntity(id)) > 3 && !ExecutionMarker.coversCrosshair(),
                        "marker out of reach");
                photo = "far";
            }
            case 67 -> server.execute(() -> target.teleportTo(range.x, range.y, range.z + 2.44));
            case 78 -> player.getCooldowns().addCooldown(player.getMainHandItem().getItem(), 10);
            case 83 -> photo = "cooldown";
            case 90 -> {
                player.getInventory().selected = 2;
                MC.options.keyUse.setKey(com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM
                        .getOrCreate(org.lwjgl.glfw.GLFW.GLFW_KEY_F));
                player.setXRot(3);
            }
            case 102 -> photo = "rebound";
            case 104 -> {
                MC.options.keyUse.setKey(MC.options.keyUse.getDefaultKey());
                player.setXRot(10);
            }
            case 111 -> {
                check(ExecutionMarker.coversCrosshair() && MC.crosshairPickEntity == MC.level.getEntity(id),
                        "marker restored for vanilla sword");
                photo = "restored";
            }
            case 114 -> net.minecraft.client.KeyMapping.click(MC.options.keyUse.getDefaultKey());
            case 123 -> {
                check(KnifePreview.executing() && !ExecutionMarker.coversCrosshair(), "marker cleared on use");
                photo = "executing";
            }
            case 126 -> MC.options.keyShift.setDown(true);
            case 131 -> MC.options.keyShift.setDown(false);
            case 144 -> {
                check(!KnifePreview.executing(), "marker test interrupted before impact");
                photo = "interrupted";
            }
            case 147 -> {
                player.setXRot(6);
                server.execute(() -> {
                    blocker = EntityType.ZOMBIE.create(target.level());
                    blocker.moveTo(range.x, range.y, range.z + 1.65, 180, 0);
                    blocker.setNoAi(true);
                    blocker.setYHeadRot(180);
                    blocker.setYBodyRot(180);
                    blocker.level().addFreshEntity(blocker);
                });
            }
            case 160 -> photo = "blocked";
            case 162 -> server.execute(() -> {
                blocker.teleportTo(range.x + 1.25, range.y, range.z + 2.2);
                blocker.setHealth(6);
            });
            case 175 -> photo = "pair";
            case 177 -> {
                MC.options.fov().set(90);
                player.setYRot(-17);
                server.execute(() -> blocker.discard());
            }
            case 193 -> photo = "fov";
            case 197 -> close();
        }
    }

    // Check the red slashes in the captured framebuffer, independent of crosshair and camera pitch.
    // The fixed test arena has no other saturated red surfaces above the health bar.
    private static void markerPixels(com.mojang.blaze3d.platform.NativeImage image, String shot) {
        boolean expected = switch (shot) {
            case "ready", "tracking", "rebound", "restored", "interrupted", "pair", "fov" -> true;
            default -> false;
        };
        int left = image.getWidth(), right = 0, n = 0;
        for (int y = image.getHeight() / 6; y < image.getHeight() * 5 / 6; y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int pixel = image.getPixelRGBA(x, y);
                if ((pixel & 255) > 115 && (pixel >> 8 & 255) < 35 && (pixel >> 16 & 255) < 40) {
                    n++;
                    left = Math.min(x, left);
                    right = Math.max(x, right);
                }
            }
        }
        boolean location = switch (shot) {
            case "tracking" -> right < image.getWidth() * .4;
            case "fov" -> left > image.getWidth() * .55;
            case "pair" -> right - left > image.getWidth() * .15;
            default -> true;
        };
        check((expected ? n > 45 : n == 0) && location, "marker pixels " + shot + " n=" + n + " x=" + left + ".." + right);
    }

    private static void finishers(int tick) {
        var mc = MC;
        var server = mc.getSingleplayerServer();
        var uuid = mc.player.getUUID();
        int index=tick/RUN, phase=tick%RUN;
        if (index==TAKES) {
            close();
            return;
        }
        if (tick==0) range=mc.player.position();
        // Shoot the iron axe first while the range is empty.
        int material=LONG_AXE ? (index+Arsenal.Material.IRON.ordinal())%TAKES : index;
        Arsenal.Material tier=BLADES ? Arsenal.Material.values()[material] : Arsenal.Material.IRON;
        Finisher style=SKULL ? index==3?Finisher.LONG_CLUB:Finisher.LONGSWORD : BLADES ? Finisher.valueOf(FILTER.toUpperCase(java.util.Locale.ROOT)) : index==11 ? Finisher.AXE : index==12 ? Finisher.LONGSWORD :
                Finisher.valueOf(TEST_WEAPONS[index].name());
        String key=SKULL ? new String[]{"longsword","vanilla","helmet","long_club"}[index] : BLADES ? tier.prefix+"_"+FILTER : index==12 ? "sword" : style.id();
        if (phase==0) {
            if (SKULL) {
                mc.options.hideGui=false;
                mc.options.fov().set(70);
                Blood.clearScene();
            }
            mc.player.getInventory().selected=0;
            sprayBefore=Blood.bursts;
            corpseSamples=0;
            sawHeadArc=false;
            headGap=shoulderError=rightGap=0;
            Vec3 pos=range.add((index%3-1)*3.9,0,index%2==0 ? -3 : 2);
            id=-1;
            server.execute(() -> {
                ServerPlayer p=server.getPlayerList().getPlayer(uuid);
                if (target.isAlive()) target.discard();
                p.teleportTo(p.serverLevel(),pos.x,pos.y,pos.z,Set.of(),0,9);
                weapon=SKULL ? (index==1?new ItemStack(Items.IRON_SWORD):
                        ArsenalChecks.stack(Arsenal.Kind.valueOf(style.name()),tier)) : index==11 ? new ItemStack(Items.IRON_AXE) : index==12 ? new ItemStack(Items.IRON_SWORD)
                        : ArsenalChecks.stack(BLADES ? Arsenal.Kind.valueOf(style.name()) : TEST_WEAPONS[index],tier);
                p.getInventory().setItem(0,weapon);
                p.inventoryMenu.broadcastChanges();
                target=EntityType.ZOMBIE.create(p.serverLevel());
                target.moveTo(pos.x,pos.y,pos.z+2.35,180,0);
                target.setYHeadRot(180);
                target.setYBodyRot(180);
                target.setNoAi(true);
                target.setHealth(6);
                if (SKULL && index==2) target.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD,
                        new ItemStack(Items.IRON_HELMET));
                target.setBaby(false);
                target.setPersistenceRequired();
                p.serverLevel().addFreshEntity(target);
                id=target.getId();
            });
        }
        // Never click the previous target if the integrated server is catching up.
        if (phase==8 && (id<0 || mc.level.getEntity(id)==null)) {
            --time;
            return;
        }
        // Slow weapons lower the hand while the vanilla attack meter refills.
        // For appearance checks wait for the actual resting pose before "ready".
        if (phase==12 && "1".equals(System.getenv("DL2_MODELS")) && equipWait++<21) {
            --time;
            return;
        }
        if (phase==13) {
            equipWait=0;
            mc.gui.getChat().clearMessages(false);
            mc.getToasts().clear();
            check(mc.player.getMainHandItem().is(weapon.getItem())
                    && Finisher.forItem(mc.player.getMainHandItem())==style,"loadout "+key);
            photo=key+"-ready";
        }
        if (phase==18) use();
        int dt=phase-18;
        if (dt>56 && dt<110) {
            mc.gui.getChat().clearMessages(false);
            mc.getToasts().clear();
        }
        if (dt==8) check(KnifePreview.executing() && KnifePreview.movementLocked(mc.player),"lock "+key);
        if (dt==Math.round(style.first*20)+1) photo=key+"-first";
        if (dt==Math.round(style.first*20)+4) photo=key+"-recoil";
        if (style==Finisher.LONG_AXE) {
            if (dt==14) photo=key+"-turn";
            if (dt==30) photo=key+"-cap";
            if (dt==32) photo=key+"-chin";
            if (dt==44) check(Blood.bursts-sprayBefore==2 && target.isAlive()
                    && Remains.of(mc.level.getEntity(id))==null,"two nonlethal impacts "+key);
            if (dt==61) photo=key+"-edge";
            if (dt==79) photo=key+"-shoulder";
        }
        if (dt==45) photo=key+"-hold";
        if (dt==56) photo=key+"-windup";
        if (SKULL && dt==56) check(Remains.of(mc.level.getEntity(id))==null,key+" intact before final strike");
        if (SKULL && (dt==64 || dt==69 || dt==77 || dt==82)) photo=key+"-split"+dt;
        if (SKULL && dt==72) {
            var body=Remains.bodies.stream().filter(b->b.actor.getId()==id).findFirst().orElse(null);
            check(body!=null && (body.skull!=null)==(index!=3),key+" correct finisher");
            if (index==3) check(!Blood.pulpVisible(),key+" no brain matter for a blunt execution");
            if (body!=null && body.skull!=null) {
                var skull=body.skull;
                check(skull.visible() && skull.spread()>.39,key+" two rendered halves spread "+skull.spread());
                check(skull.armored()==(index==2),key+" helmet follows halves "+skull.armored());
                check(Blood.pulpVisible(),key+" visible pulp streaks or decals");
                check(skull.fragments()==12 && skull.fragmentCenter().distanceTo(body.point(0))>.19,
                        key+" moving tissue fragments "+skull.fragments());
            }
        }
        if (SKULL && dt==111 && index<3) {
            var body=Remains.bodies.stream().filter(b->b.actor.getId()==id).findFirst().orElseThrow();
            var head=body.skull.midpoint();
            server.execute(()->{
                ServerPlayer p=server.getPlayerList().getPlayer(uuid);
                p.teleportTo(head.x,p.getY(),head.z-(head.y-p.getY()<.62?.59:1.25));
            });
        }
        if (SKULL && dt>=115 && dt<=116 && index<3) {
            var body=Remains.bodies.stream().filter(b->b.actor.getId()==id).findFirst().orElseThrow();
            var d=body.skull.midpoint().subtract(mc.player.getEyePosition());
            mc.player.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));
            mc.player.setXRot((float)-Math.toDegrees(Math.atan2(d.y,d.horizontalDistance())));
            mc.options.hideGui=true;
            mc.options.fov().set(35);
        }
        if (SKULL && dt==116 && index<3) photo=key+"-close";
        if (style==Finisher.MACHETE && dt==61) photo=key+"-slice";
        if (dt==62) photo=key+"-hit";
        if (dt==66) photo=key+"-release";
        if (dt==72) photo=key+"-fall";
        if (style==Finisher.MACHETE && dt==76) photo=key+"-arc";
        if (dt==86) photo=key+"-ground";
        if (dt==94) photo=key+"-recovery";
        if (dt==75) server.execute(() -> check(target.isDeadOrDying()
                && target.getKillCredit()==server.getPlayerList().getPlayer(uuid)
                && weapon.getDamageValue()==(index==11 ? 2 : 1),"kill credit and durability "+key+" wear "+weapon.getDamageValue()));
        if (dt==104) {
            mc.player.setXRot(29);
            check(!KnifePreview.executing() && !KnifePreview.movementLocked(mc.player),"released "+key);
        }
        if (dt==110) {
            photo=key+"-after";
            check(Residue.bloody() && Blood.visible() && Blood.bursts-sprayBefore==(style==Finisher.KNIFE || style==Finisher.LONG_AXE ? 3 : 2),
                    "stains and contact count "+key);
            var remains=Remains.bodies.stream().filter(b->b.actor.getId()==id).findFirst().orElseThrow();
            check((remains.skull!=null)==(style==Finisher.LONGSWORD),key+" split only on longsword");
            if (remains.skull!=null)
                check(remains.skull.visible() && remains.skull.spread()>.36 && !remains.cut(0),
                        key+" persists after vanilla removal "+remains.skull.spread());
            double dy=remains.point(1).y-remains.anchor.y;
            check(remains.actor.isRemoved() && dy>-.05 && dy<.55,"corpse hip height "+key+" "+dy);
            // Expectations must not come from the production detachment rule.
            boolean shoulderCut=style==Finisher.LONG_AXE;
            boolean neckCut=shoulderCut || style==Finisher.MACHETE || key.equals("axe");
            if (style==Finisher.MACHETE) check(sawHeadArc,"upward right head arc "+key);
            check(corpseSamples>0 && !remains.cut(3) && shoulderError<.1,
                    "left arm attached "+key+" samples "+corpseSamples+" max radius error px "+shoulderError);
            check(corpseSamples>0 && remains.cut(2)==shoulderCut
                            && (shoulderCut ? rightGap>5 && rightGap<192 : rightGap<.1),
                    "right arm "+(shoulderCut ? "detached " : "attached ")+key+" max radius change px "+rightGap);
            check(corpseSamples>0 && remains.cut(0)==neckCut
                            && (neckCut ? headGap>4 && headGap<192 : headGap<.01),
                    "head "+(neckCut ? "detached " : "attached ")+key+" max pivot gap px "+headGap);
        }
    }

    // Optional background test driver. Only the test JVM's input tick sees the
    // synthetic focus condition. Do not foreground the window or move the OS cursor.
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void beginInput(TickEvent.ClientTickEvent event) {
        if (!SCRIPT_INPUT || DIR==null || event.phase!=TickEvent.Phase.START || finished
                || MC.player==null || MC.screen!=null || MC.isWindowActive()) return;
        simulatedFocus=true;
        backgroundTicks++;
        MC.setWindowActive(true);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void endInput(TickEvent.ClientTickEvent event) {
        if (!simulatedFocus || event.phase!=TickEvent.Phase.END) return;
        MC.setWindowActive(false);
        simulatedFocus=false;
    }

    static String inputMode() {
        return simulatedFocus ? "scripted" : MC.isWindowActive() ? "focused" : "inactive";
    }

    @SubscribeEvent
    public static void step(TickEvent.ClientTickEvent e) {
        if (DIR == null || e.phase != TickEvent.Phase.END || finished) return;
        MC.options.pauseOnLostFocus = false;
        if (failure != null || ++wait > (MELEE ? 3300 : 2950)) {
            IMAGES.shutdown();
            LogUtils.getLogger().error("DL2 FAILED {} time {} screen {}", failure, time, MC.screen);
            finished = true;
            MC.stop();
            return;
        }
        if (!opening && MC.screen instanceof TitleScreen && MC.getOverlay() == null) {
            opening = true;
            MC.options.renderDistance().set(5);
            MC.options.guiScale().set(2);
            MC.getTutorial().setStep(TutorialSteps.NONE);
            MC.createWorldOpenFlows().createFreshLevel(WORLD, new LevelSettings(WORLD, GameType.SURVIVAL,
                    false, Difficulty.NORMAL, true, new GameRules(), WorldDataConfiguration.DEFAULT),
                    new WorldOptions(158L, false, false),
                    access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                            .value().createWorldDimensions());
        }
        if (!opening || MC.player == null || MC.level == null || MC.screen != null || MC.getOverlay() != null) return;
        var server = MC.getSingleplayerServer();
        if (server == null) return;
        var uuid = MC.player.getUUID();
        int t = ++time;
        if (MELEE) {
            if (t == 20) server.execute(() -> {
                setup(server.getPlayerList().getPlayer(uuid));
                target.discard();
                rangeReady = true;
            });
            if (t < 40) return;
            if (!rangeReady) { --time; return; }
            if (GRIPS) {
                if (t == 40) MeleeChecks.collectGrips();
                if (t - 40 == MeleeChecks.gripDuration()) { close(); return; }
                photo = MeleeChecks.grip(t - 40);
                return;
            }
            // Use the pre-combat setup window to check the installed vanilla renderer catalogue.
            if (t==52 && ("melee".equals(FILTER) || RAGDOLL)) RagdollChecks.catalogue();
            // A freshly joined ServerPlayer ignores incoming damage for 60 ticks.
            if (t < 80) return;
            if (MOTION) {
                if (MotionChecks.step(t-80)) close();
                return;
            }
            if (PHYSICS) {
                if (t-80>=PhysicsChecks.duration()) { PhysicsChecks.finish(); close(); return; }
                if (PhysicsChecks.waitingForRest(t-80)) { --time; return; }
                photo=PhysicsChecks.step(t-80);
                return;
            }
            if (TORSO) {
                if (t-80>=TorsoChecks.duration()) { TorsoChecks.finish(); close(); return; }
                photo=TorsoChecks.step(t-80);
                return;
            }
            if (RAGDOLL) {
                if (t-80>=RagdollChecks.duration()) { RagdollChecks.finish(); close(); return; }
                photo=RagdollChecks.step(t-80);
                return;
            }
            if (GUT) {
                if (t-80 >= GutChecks.duration()) { close(); return; }
                photo=GutChecks.step(t-80);
                return;
            }
            if (t < 200) {
                photo = MeleeChecks.material((t-80)/40,(t-80)%40);
                return;
            }
            int index = (t - 200) / 148;
            if (index == 16) {
                int extra=(t-200)%148;
                if (extra==86) { close(); return; }
                photo=MeleeChecks.openAir(extra);
                return;
            }
            photo = index == 15 ? MeleeChecks.combo((t - 200) % 148)
                    : MeleeChecks.step(index, (t - 200) % 148);
            return;
        }
        if (t == 32) server.execute(() -> {
            ArsenalChecks.server(server.getPlayerList().getPlayer(uuid));
            rangeReady = true;
        });
        if (FULL && t == 38 && (!rangeReady || MC.level.getEntity(id) == null
                || !MC.player.getMainHandItem().is(weapon.getItem()))) {
            --time;
            return;
        }
        if (t == 39) {
            ArsenalChecks.client();
            if (!FULL) MotionChecks.testImpacts();
        }
        if (t == 42) {
            MC.getToasts().clear();
        }
        if (t==43 && !galleryCaptured) {
            if (++galleryWait>200) failure="gallery render timeout";
            --time;
            return;
        }
        if (t==44 && "1".equals(System.getenv("DL2_GALLERY"))) {
            close();
            return;
        }
        if (FULL && t>=48) {
            if (MARKER) marker(t-48);
            else finishers(t-48);
            return;
        }
        if (t == 66) check(!KnifePreview.executing(), "full health rejected");
        if (t == 86) check(!KnifePreview.executing(), "stick rejected");
        if (t == 89 && extras < 144) {
            int turn = extras / 36;
            int offset = extras++ % 36;
            if (offset == 0) {
                MC.player.getInventory().selected = 3 + turn;
                skin(turn);
            }
            if (offset == 17) {
                photo = new String[]{"10-wide-steve","11-slim-kai-base","12-slim-kai-sleeves","13-wide-makena"}[turn];
                check(MC.player.isModelPartShown(PlayerModelPart.RIGHT_SLEEVE) == (turn != 1)
                        && MC.player.isModelPartShown(PlayerModelPart.LEFT_SLEEVE) == (turn != 1)
                        && MC.player.getModelName().equals(turn == 1 || turn == 2 ? "slim" : "default"),
                        photo + " " + MC.player.getSkinTextureLocation());
            }
            if (offset == 6) use();
            if (offset == 16) check(KnifePreview.executing(), "weapon " + MC.player.getMainHandItem());
            if (offset == 19) MC.options.keyShift.setDown(true);
            if (offset == 24) MC.options.keyShift.setDown(false);
            if (offset == 31) check(!KnifePreview.executing(), "sneak interrupt " + turn);
            if (offset == 33) MC.player.getInventory().selected = 2;
            if (offset == 35 && turn == 3) skin(4);
            --time;
            return;
        }
        if (t == 89 && samples < TEST_WEAPONS.length * 65) {
            int turn = samples / 65;
            int phase = samples++ % 65;
            var kind = TEST_WEAPONS[turn];
            if (phase == 0) {
                MC.player.getInventory().selected = 7;
                server.execute(() -> {
                    var p = server.getPlayerList().getPlayer(uuid);
                    p.getInventory().setItem(7, ArsenalChecks.stack(kind, Arsenal.Material.IRON));
                    if (kind.twoHanded()) p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
                    p.inventoryMenu.broadcastChanges();
                });
            }
            if (kind.twoHanded() && phase == 7) {
                check(!Arsenal.hasFreeHands(MC.player) && MC.player.getMainHandItem().getItem()
                        .onLeftClickEntity(MC.player.getMainHandItem(), MC.player, MC.level.getEntity(id)),
                        "offhand blocks attack " + kind.id);
                use();
            }
            if (kind.twoHanded() && phase == 13) {
                check(!KnifePreview.executing(), "offhand blocks execution " + kind.id);
                server.execute(() -> {
                    var p = server.getPlayerList().getPlayer(uuid);
                    p.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
                    p.inventoryMenu.broadcastChanges();
                });
            }
            if (phase == 19) use();
            if (phase == 30) check(KnifePreview.executing() && Arsenal.hasFreeHands(MC.player),
                    "custom execution " + kind.id);
            if (phase == 37) photo = "approach-" + kind.id;
            if (phase == 50) photo = "hit-" + kind.id;
            if (phase == 53) MC.options.keyShift.setDown(true);
            if (phase == 57) MC.options.keyShift.setDown(false);
            if (phase == 61) {
                check(!KnifePreview.executing(), "cancel custom " + kind.id);
                MC.player.getInventory().selected = 2;
            }
            --time;
            return;
        }
        if (t == 20) server.execute(() -> setup(server.getPlayerList().getPlayer(uuid)));
        if (t == 58) use();
        if (t == 68) server.execute(() -> {
            check(target.getHealth() == 20 && !target.isNoAi(), "full health preserved");
            target.setHealth(6);
        });
        // Wait for the actual health packet before testing ineligible items and
        // weapons. A delayed server tick must not turn these into full-HP trials.
        if (t == 72 && (!(MC.level.getEntity(id) instanceof Zombie z) || z.getHealth() != 6)) {
            --time;
            return;
        }
        if (t == 73) MC.player.getInventory().selected = 1;
        if (t == 79) use();
        if (t == 87) MC.player.getInventory().selected = 2;
        if (t == 95) photo = "01-ready";
        if (t == 100) use();
        if (t == 130) check(KnifePreview.executing(), "iron active");
        if (t == 132) photo = "02-iron";
        if (t == 138) MC.player.getInventory().selected = 0;
        if (t == 151) server.execute(() -> check(target.isAlive() && !target.isNoAi() && target.getHealth() == 6
                && server.getPlayerList().getPlayer(uuid).getInventory().getItem(2).getDamageValue() == 0, "interrupt without damage"));
        if (t == 153) check(!KnifePreview.executing(), "cancel restored");
        if (t == 153) check(!KnifePreview.movementLocked(MC.player), "movement released on interruption");
        if (t == 155) photo = "03-interrupted";
        if (t == 165) {
            LogUtils.getLogger().info("DL2 actual player {} {}", MC.player.getModelName(), MC.player.getSkinTextureLocation());
            use();
        }
        if (t == 188) photo = "14-actual-skin";
        if (t == 174) check(KnifePreview.executing(), "diamond active");
        if (t == 174) {
            origin = MC.player.position();
            movement(true);
        }
        if (t == 185 || t == 240) {
            MC.player.setDeltaMovement(.3, .35, -.25);
            MC.player.move(MoverType.PISTON, new Vec3(.20, .20, .20));
            server.execute(() -> {
                ServerPlayer p = server.getPlayerList().getPlayer(uuid);
                p.knockback(1, .8, .2);
                check(p.getDeltaMovement().horizontalDistanceSqr() < 1e-10, "knockback suppressed at " + t);
                p.setPos(p.getX() + .125, p.getY(), p.getZ());
            });
        }
        if (t > 174 && t <= 259) {
            drift = Math.max(drift, MC.player.position().distanceTo(origin));
            if (t == 203 || t == 253) server.execute(() -> check(
                    server.getPlayerList().getPlayer(uuid).position().distanceToSqr(origin) < 1e-10,
                    "server restored anchor at " + t));
        }
        if (t == 259) {
            movement(false);
            check(KnifePreview.executing() && !MC.player.isSprinting() && drift < 1e-6,
                    "movement, jump, sprint and push blocked through recovery, max drift " + drift);
        }
        if (t == 179) photo = "04-approach";
        if (t == 199) photo = "05-contact";
        if (t == 217) photo = "06-lift";
        if (t == 221) server.execute(() -> check(target.isAlive() && target.getHealth() == 6, "alive before impact"));
        if (t == 230) photo = "07-withdraw";
        if (t == 238) server.execute(() -> {
            check(target.isDeadOrDying() && target.getKillCredit() == server.getPlayerList().getPlayer(uuid), "server kill credit");
            check(weapon.getDamageValue() == 1, "one durability");
        });
        if (t == 259) photo = "08-fall";
        if (t == 254) photo = "15-ground";
        if (t == 261) photo = "16-handoff";
        if (t == 264) photo = "17-return";
        if (t == 276) photo = "09-restored";
        if (t == 281) {
            check(!KnifePreview.movementLocked(MC.player), "movement released after finish");
            MC.options.keyUp.setDown(true);
        }
        if (t == 287) {
            MC.options.keyUp.setDown(false);
            check(MC.player.position().distanceTo(origin) > .1, "walking works after finish");
            preview();
        }
        if (t == 290) {
            check(KnifePreview.movementLocked(MC.player) && !KnifePreview.executing(), "V rehearsal locked");
            origin = MC.player.position();
            movement(true);
        }
        if (t == 302) {
            movement(false);
            check(MC.player.position().distanceToSqr(origin) < 1e-10, "V rehearsal holds position");
            preview();
        }
        if (t == 308) {
            check(!KnifePreview.movementLocked(MC.player), "V rehearsal released");
            check(sameModel, "same vanilla zombie entity and renderer model");
            check(sawTilt, "animated vanilla head body and legs");
            check(sawFall, "same vanilla model completes the fall in the level");
            check(noDeathTint, "death red cleared after hurt flash");
            check(!lateSound, "no delayed cues after interruption");
            check(audible.containsAll(Set.of("grip", "pierce", "splash", "drip", "crack", "pull", "tear", "land")),
                    "all eight sound events resolved on audio sources");
            check(!wrongChannel, "player and hostile sound channels");
            check(!KnifePreview.executing(), "clip released");
            check(MC.level.getEntity(id) == null, "removed in client");
            check(MC.player.getMainHandItem().getDamageValue() == 1, "synced durability");
            check(MC.options.getCameraType().isFirstPerson(), "first person restored");
        }
        if (t >= 312 && t < 312 + Arsenal.Kind.values().length * 34) {
            int index = (t - 312) / 34;
            int phase = (t - 312) % 34;
            var kind = Arsenal.Kind.values()[index];
            if (phase == 0) {
                MC.options.setCameraType(CameraType.FIRST_PERSON);
                MC.player.getInventory().selected = 7;
                server.execute(() -> {
                    var p = server.getPlayerList().getPlayer(uuid);
                    p.getInventory().setItem(7, ArsenalChecks.stack(kind, Arsenal.Material.DIAMOND));
                    p.inventoryMenu.broadcastChanges();
                });
            }
            if (phase == 4) server.execute(() -> ArsenalChecks.strike(server.getPlayerList().getPlayer(uuid), kind));
            if (phase == 10) photo = "strike-" + kind.id;
            if (phase == 22) server.execute(() -> ArsenalChecks.afterStrike(server.getPlayerList().getPlayer(uuid), kind));
            if (phase == 28) {
                MC.getToasts().clear();
                MC.gui.getChat().clearMessages(false);
                check(MC.player.getMainHandItem().is(ArsenalChecks.stack(kind, Arsenal.Material.DIAMOND).getItem()),
                        "equipped " + kind.id);
                photo = "hand-" + kind.id;
            }
            if (phase == 30) MC.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
            if (phase == 32) photo = "third-" + kind.id;
        }
        if (t == 795) {
            MC.options.setCameraType(CameraType.FIRST_PERSON);
            check(Remains.bodies.isEmpty() && !Blood.lensVisible(),"corpse and lens expired");
        }
        if (t == 1100) {
            check(!Residue.bloody() && !Blood.visible(),"weapon and ground clean after timeout");
            preview();
        }
        if (t == 1118) photo="preview-kick";
        if (t == 1167) {
            check(Residue.preview && Blood.visible() && Remains.bodies.size()==1
                    && Remains.bodies.get(0).move==Finisher.GREAT_MACE
                    && !Remains.bodies.get(0).cut(0) && !Remains.bodies.get(0).cut(2)
                    && !Remains.bodies.get(0).cut(3),"V preview uses intact heavy weapon victim and temporary rig");
            photo="preview-fall";
        }
        if (t == 1209) {
            check(!KnifePreview.movementLocked(MC.player) && !Residue.bloody() && !Blood.visible()
                    && !Blood.lensVisible() && Remains.bodies.isEmpty(),"preview and temporary effects released");
            close();
        }
    }

    private static void close() {
            MC.options.setCameraType(CameraType.FIRST_PERSON);
            finished = true;
            IMAGES.shutdown();
            try {
                check(IMAGES.awaitTermination(45, TimeUnit.SECONDS), "frame writer completed");
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                failure = "interrupted writing frames";
            }
            if (SCRIPT_INPUT) LogUtils.getLogger().info("DL2 SCRIPTED BACKGROUND TICKS {}",backgroundTicks);
            LogUtils.getLogger().info("DL2 RESULT {} world {}", failure == null ? "PASS" : failure, WORLD);
            MC.stop();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void beforeFov(net.minecraftforge.client.event.ViewportEvent.ComputeFov event) {
        if (MELEE && event.usedConfiguredFov()) MeleeChecks.beforeFov = event.getFOV();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void afterFov(net.minecraftforge.client.event.ViewportEvent.ComputeFov event) {
        if (MELEE && event.usedConfiguredFov())
            MeleeChecks.zoom = Math.max(MeleeChecks.zoom,Math.abs(event.getFOV()-MeleeChecks.beforeFov));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void angles(net.minecraftforge.client.event.ViewportEvent.ComputeCameraAngles event) {
        if (MELEE) MeleeChecks.roll = Math.max(MeleeChecks.roll,Math.abs(event.getRoll()));
    }

    @SubscribeEvent
    public static void gallery(RenderGuiEvent.Post event) {
        if (DIR != null && !MELEE && time == 42 && !galleryCaptured) {
            ArsenalChecks.draw(event.getGuiGraphics());
            photo="weapons";
        }
    }

    @SubscribeEvent
    public static void capture(TickEvent.RenderTickEvent event) throws Exception {
        if (DIR == null || finished || event.phase != TickEvent.Phase.END) return;
        int sample=MOTION ? MotionChecks.capture(time-80,event.renderTickTime) : -1;
        if (REPLAY && (PHYSICS ? PhysicsChecks.capture(time-80) : GutChecks.capture(time-80))) {
            int frame=Math.round((time-80+event.renderTickTime)*3);
            if (frame>lastFrame) sample=lastFrame=frame;
        }
        boolean record = sample>=0 || !MELEE && !MARKER &&
                (FULL ? time>=48 && time<48+TAKES*RUN : time>=155 && time<=280) && recorded != time;
        if (photo == null && !record) return;
        if (record && !MOTION && !REPLAY) {
            recorded = time;
            if (!startedRecording && KnifePreview.executing()) {
                startedRecording = true;
                LogUtils.getLogger().info("DL2 FIRST FRAME {}", time);
            }
        }
        String shot = photo;
        photo = null;
        Path dir = Files.createDirectories(Path.of(DIR));
        Path frames = Files.createDirectories(dir.resolve("frames"));
        final int tick = MOTION || REPLAY ? sample : time;
        if (record && LONG_AXE && (tick-48)%RUN==19) {
            Path wave=dir.resolve("game.wav");
            if (Files.isRegularFile(wave)) LogUtils.getLogger().info("DL2 WAVE {} {}",tick,Files.size(wave));
        }
        var img = Screenshot.takeScreenshot(MC.getMainRenderTarget());
        if ("weapons".equals(shot)) galleryCaptured=true;
        IMAGES.submit(() -> {
            try (img) {
                if (shot != null) img.writeToFile(dir.resolve(shot + ".png"));
                if (MARKER && shot != null && !shot.equals("weapons")) markerPixels(img, shot);
                if (record && (FULL || MOTION || REPLAY)) {
                    var pixels=org.lwjgl.system.MemoryUtil.memAlloc(img.getWidth()*img.getHeight()*4);
                    try {
                        pixels.asIntBuffer().put(img.getPixelsRGBA());
                        if (!org.lwjgl.stb.STBImageWrite.stbi_write_jpg(frames.resolve(tick+".jpg").toString(),
                                img.getWidth(),img.getHeight(),4,pixels,94)) failure="screenshot "+tick;
                    } finally {
                        org.lwjgl.system.MemoryUtil.memFree(pixels);
                    }
                } else if (record) img.writeToFile(frames.resolve(tick + ".png"));
            } catch (Exception ex) {
                failure = ex.toString();
            }
        });
    }
}
