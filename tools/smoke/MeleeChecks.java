package mods.dyinglight2execution.client;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.function.Consumer;
import mods.dyinglight2execution.Arsenal;
import mods.dyinglight2execution.Melee;
import mods.dyinglight2execution.ExecutionSync;
import mods.dyinglight2execution.Impact;
import net.minecraft.sounds.SoundSource;
import mods.dyinglight2execution.SpartanWeapon;
import net.minecraft.client.AttackIndicatorStatus;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;

/** DL2_FINISHERS=melee. This source set only runs in a fresh integrated smoke world. */
final class MeleeChecks {
    private static final Minecraft MC = Minecraft.getInstance();
    private static final java.util.Set<String> layers = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static int contacts, air, guards, primaries;
    private static boolean caught;
    private static Melee.Action expectedStrike;
    private static net.minecraft.world.entity.Mob hardTarget;
    private static Impact.Surface surface;
    static double beforeFov, zoom, roll;
    static void audio(String name, SoundSource source) {
        if (source == SoundSource.PLAYERS) layers.add(name.substring(7));
    }

    private static void observe(Impact hit) {
        if (hit.surface()==Impact.Surface.AIR) air++;
        else if (hit.surface().guard()) guards++;
        else {
            surface = hit.surface();
            contacts++;
            if (hit.primary()) primaries++;
        }
        ImpactEffects.accept(hit);
    }

    private static Zombie front, rear;
    private static Zombie west, east, firstSide;

    static void trackSpin(net.minecraft.world.entity.LivingEntity target) {
        if (firstSide == null && (target == west || target == east)) firstSide = (Zombie)target;
    }
    private static final List<ItemStack> grips = new ArrayList<>();
    private static final int GRIP_PERIOD = 42;

    // DL2_FINISHERS=grips. Capture each hand independently, with the active pack.
    static void collectGrips() {
        grips.clear();
        for (var kind : Arsenal.Kind.values()) grips.add(ArsenalChecks.stack(kind,Arsenal.Material.IRON));
        grips.add(new ItemStack(Items.IRON_AXE));
        grips.add(new ItemStack(Items.IRON_SWORD));
        if (!ModList.get().isLoaded("spartanweaponry")) return;
        var representatives = new EnumMap<SpartanWeapon,ItemStack>(SpartanWeapon.class);
        int count = 0;
        for (var item : ForgeRegistries.ITEMS.getValues()) {
            var stack = item.getDefaultInstance();
            var family = SpartanWeapon.of(stack);
            if (family == null) continue;
            ++count;
            ExecutionSmoke.check(Melee.style(stack) != null,"mapped "+stack);
            if (!representatives.containsKey(family) || ForgeRegistries.ITEMS.getKey(item).getPath().startsWith("iron_"))
                representatives.put(family,stack);
        }
        ExecutionSmoke.check(representatives.size() == SpartanWeapon.values().length,
                "Spartan families "+representatives.size()+" items "+count);
        grips.addAll(representatives.values());
    }

    static int gripDuration() { return grips.size()*GRIP_PERIOD; }

    static String grip(int time) {
        int t = time % GRIP_PERIOD;
        var stack = grips.get(time/GRIP_PERIOD);
        String name = ForgeRegistries.ITEMS.getKey(stack.getItem()).toString().replace(':','_');
        var attack = MC.options.keyAttack;
        MC.getToasts().clear();
        MC.gui.getChat().clearMessages(false);
        if (t == 0) {
            MC.player.setYRot(0);
            MC.player.setXRot(10);
            server(p -> {
                p.setMainArm(HumanoidArm.RIGHT);
                p.setItemSlot(EquipmentSlot.MAINHAND,stack.copy());
                p.inventoryMenu.broadcastChanges();
                front = dummy(p,1.90);
            });
        }
        if (t == 5) {
            ExecutionSmoke.check(MC.player.getMainHandItem().is(stack.getItem()) &&
                    MC.player.getMainArm() == HumanoidArm.RIGHT, "right "+name);
            return name+"-idle";
        }
        if (t == 6) CombatClient.GUARD.setDown(true);
        if (t == 10) return name+"-guard";
        if (t == 11) {
            CombatClient.GUARD.setDown(false);
            server(p -> p.setMainArm(HumanoidArm.LEFT));
        }
        if (t == 15) {
            ExecutionSmoke.check(MC.player.getMainArm() == HumanoidArm.LEFT, "left "+name);
            return name+"-left";
        }
        if (t == 16) { attack.setDown(true); KeyMapping.click(attack.getKey()); }
        if (t == 18) attack.setDown(false);
        if (t == 22) ExecutionSmoke.check(CombatClient.motion(MC.player).action() == Melee.Action.LIGHT,
                "left attack "+name);
        if (t == 37) server(p -> {
            ExecutionSmoke.check(front.getHealth()<100,"left damage "+name+" "+(100-front.getHealth()));
            front.discard();
        });
        var m = CombatClient.motion(MC.player);
        if (m.action() == Melee.Action.LIGHT && MC.level.getGameTime()-m.start() == m.contact()) return name+"-strike";
        return null;
    }

    private static void server(Consumer<ServerPlayer> run) {
        var host = MC.getSingleplayerServer();
        var uuid = MC.player.getUUID();
        host.execute(() -> run.accept(host.getPlayerList().getPlayer(uuid)));
    }

    private static Zombie dummy(ServerPlayer p, double dz) {
        var z = EntityType.ZOMBIE.create(p.serverLevel());
        z.moveTo(p.getX(),p.getY(),p.getZ()+dz);
        z.setNoAi(true);
        z.setBaby(false);
        z.setItemSlot(EquipmentSlot.HEAD,new ItemStack(Items.CARVED_PUMPKIN));
        z.getAttribute(Attributes.ARMOR).setBaseValue(0);
        z.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        z.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        z.setHealth(100);
        p.serverLevel().addFreshEntity(z);
        return z;
    }

    static String material(int index, int tick) {
        var expected = switch (index) {
            case 0 -> Impact.Surface.BONE;
            case 1 -> Impact.Surface.METAL;
            default -> Impact.Surface.STONE;
        };
        String name = expected.name().toLowerCase(java.util.Locale.ROOT);
        if (tick==0) {
            ExecutionSync.contacts = MeleeChecks::observe;
            contacts = air = primaries = 0;
            zoom = roll = 0;
            surface = null;
            layers.clear();
            MC.player.setYRot(0);
            MC.player.setXRot(10);
            server(p -> {
                p.setItemSlot(EquipmentSlot.MAINHAND,ArsenalChecks.stack(Arsenal.Kind.HAMMER,Arsenal.Material.IRON));
                p.inventoryMenu.broadcastChanges();
                hardTarget = switch (index) {
                    case 0 -> EntityType.SKELETON.create(p.serverLevel());
                    case 1 -> EntityType.IRON_GOLEM.create(p.serverLevel());
                    default -> EntityType.BLAZE.create(p.serverLevel());
                };
                hardTarget.setNoAi(true);
                hardTarget.moveTo(p.getX(),p.getY(),p.getZ()+1.9,180,0);
                if (index==0) hardTarget.setItemSlot(EquipmentSlot.HEAD,new ItemStack(Items.IRON_HELMET));
                p.serverLevel().addFreshEntity(hardTarget);
            });
        }
        if (tick==8) server(p -> {
            mods.dyinglight2execution.MeleeCombat.input(p,Melee.Input.PRESS);
            mods.dyinglight2execution.MeleeCombat.input(p,Melee.Input.RELEASE);
        });
        if (tick==32) {
            ExecutionSmoke.check(air==1 && contacts==1 && surface==expected && layers.contains(name)
                    && java.util.Collections.disjoint(layers,java.util.Set.of("wet","body","extract","rip","fall"))
                    && !Blood.visible() && !Blood.lensVisible() && !Residue.bloody(),
                    "dry contact "+name+" "+surface+" "+layers);
            ExecutionSmoke.check(roll>.1 && zoom>.02,"rendered roll and FOV "+name+" "+roll+" "+zoom);
            server(p -> hardTarget.discard());
        }
        var motion = CombatClient.motion(MC.player);
        if (motion.action().strike()) {
            long offset = MC.level.getGameTime()-motion.start()-motion.contact();
            if (offset>=0 && offset<=4) return name+"-impact"+offset;
        }
        return null;
    }

    static String combo(int tick) {
        var attack = MC.options.keyAttack;
        if (tick == 0) {
            contacts = air = guards = primaries = 0;
            MC.player.setYRot(0);
            MC.player.setXRot(14);
        }
        if (tick == 0) server(p -> {
            p.setMainArm(HumanoidArm.RIGHT);
            p.setItemSlot(EquipmentSlot.MAINHAND,ArsenalChecks.stack(Arsenal.Kind.MACHETE,Arsenal.Material.IRON));
            p.inventoryMenu.broadcastChanges();
            front = dummy(p,1.9);
        });
        if (tick == 10 || tick == 22 || tick == 34) {
            attack.setDown(true);
            KeyMapping.click(attack.getKey());
        }
        if (tick == 12 || tick == 24 || tick == 36) attack.setDown(false);
        if (tick == 16 || tick == 28 || tick == 40) {
            var m = CombatClient.motion(MC.player);
            ExecutionSmoke.check(m.action() == Melee.Action.LIGHT && m.combo() == (tick-16)/12, "combo "+m);
            return "combo-"+m.combo();
        }
        if (tick == 50) zoom = 0;
        if (tick == 51) server(p -> {
            ExecutionSmoke.check(Math.abs(front.getHealth()-(100-6*3.22f)) < .02f &&
                    p.getMainHandItem().getDamageValue() == 3,"three impacts "+front.getHealth());
            p.serverLevel().setBlockAndUpdate(p.blockPosition().south().above(),
                    net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            front.setHealth(100);
            mods.dyinglight2execution.MeleeCombat.input(p,Melee.Input.PRESS);
            mods.dyinglight2execution.MeleeCombat.input(p,Melee.Input.RELEASE);
        });
        if (tick == 62) server(p -> {
            ExecutionSmoke.check(front.getHealth() == 100,"wall blocks contact");
            p.serverLevel().removeBlock(p.blockPosition().south().above(), false);
            front.setHealth(44);
        });
        if (tick == 67) ExecutionSmoke.check(contacts==3 && primaries==3 && air==4 && zoom==0,
                "three hits plus one dry swing at wall: contacts="+contacts+" air="+air+" zoom="+zoom);
        if (tick == 70) { attack.setDown(true); KeyMapping.click(attack.getKey()); }
        if (tick == 72) attack.setDown(false);
        if (tick == 85) {
            ExecutionSmoke.check(ExecutionMarker.coversCrosshair(),"melee unlocks execution");
            return "combo-marker";
        }
        if (tick == 87) KeyMapping.click(MC.options.keyUse.getKey());
        if (tick == 101) {
            ExecutionSmoke.check(KnifePreview.executing() && CombatClient.motion(MC.player) == Melee.Motion.IDLE,
                    "handoff to finisher");
            return "combo-execution";
        }
        if (tick == 113) MC.options.keyShift.setDown(true);
        if (tick == 119) MC.options.keyShift.setDown(false);
        if (tick == 130) ExecutionSmoke.check(!KnifePreview.executing(), "cancel execution");
        return null;
    }

    static String openAir(int tick) {
        var attack=MC.options.keyAttack;
        if (tick==0) {
            // The reticle may miss while the blade still sweeps over the combo target.
            // Remove it and turn away before testing a completely empty attack volume.
            server(p -> { if (front!=null && !front.isRemoved()) front.discard(); });
            MC.player.setYRot(180);
            MC.player.setXRot(-43);
            contacts=air=primaries=0;
            zoom=0;
        }
        if (tick==9) {
            ExecutionSmoke.check(MC.hitResult.getType()==net.minecraft.world.phys.HitResult.Type.MISS
                    && MC.isWindowActive(),"air test aimed clear, input "+ExecutionSmoke.inputMode());
            attack.setDown(true);
            KeyMapping.click(attack.getKey());
        }
        if (tick==11) attack.setDown(false);
        if (tick==16) {
            ExecutionSmoke.check(CombatClient.motion(MC.player).action()==Melee.Action.LIGHT,"air press reaches light");
            return "dry-light";
        }
        if (tick==42) {
            MC.player.setXRot(0);
            MC.player.setYRot(0);
            MC.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
        }
        if (tick==50) { attack.setDown(true); KeyMapping.click(attack.getKey()); }
        if (tick==52) attack.setDown(false);
        if (tick==54) return "observer-load";
        if (tick==57) {
            ExecutionSmoke.check(CombatClient.motion(MC.player).action()==Melee.Action.LIGHT
                    && !MC.options.getCameraType().isFirstPerson(),"third person light");
            return "observer-contact";
        }
        if (tick==60) return "observer-brake";
        if (tick==79) {
            ExecutionSmoke.check(CombatClient.motion(MC.player)==Melee.Motion.IDLE,"third person released");
            return "observer-return";
        }
        if (tick==82) MC.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
        if (tick==40) ExecutionSmoke.check(contacts==0 && air==1 && zoom==0,
                "open air plays one swing without hit or impact zoom, hits="+contacts+" air="+air+" zoom="+zoom);
        return null;
    }

    static String step(int n, int tick) {
        var attack = MC.options.keyAttack;
        MC.getToasts().clear();
        MC.gui.getChat().clearMessages(false);
        // Each strike gets the same test aim. Camera transforms still run normally
        // and there is no correction between pressing and resolving an attack.
        if (tick==14 || tick==41 || tick==83) {
            com.mojang.logging.LogUtils.getLogger().info("DL2 AIM before {} {} yaw={} pitch={}",
                    n,tick,MC.player.getYRot(),MC.player.getXRot());
            MC.player.setYRot(0);
            MC.player.setXRot(10);
        }
        boolean left = n == 14;
        var kind = left ? Arsenal.Kind.LONG_AXE : n < 11 ? Arsenal.Kind.values()[n] : null;
        String name = left ? "left_long_axe" : kind != null ? kind.id : n == 11 ? "axe" : n == 12 ? "sword" : "fists";
        if (tick == 0) {
            contacts = air = guards = primaries = 0;
            caught = false;
            layers.clear();
            MC.options.attackIndicator().set(n == 13 ? AttackIndicatorStatus.HOTBAR : AttackIndicatorStatus.CROSSHAIR);
            MC.player.setYRot(0);
            MC.player.setXRot(10);
            server(p -> {
                p.setMainArm(left ? HumanoidArm.LEFT : HumanoidArm.RIGHT);
                var stack = kind != null ? ArsenalChecks.stack(kind,Arsenal.Material.IRON)
                        : n == 11 ? new ItemStack(Items.IRON_AXE) : n == 12 ? new ItemStack(Items.IRON_SWORD) : ItemStack.EMPTY;
                p.setItemSlot(EquipmentSlot.MAINHAND,stack);
                p.inventoryMenu.broadcastChanges();
                front = dummy(p,1.9);
                rear = dummy(p,-1.9);
                if (kind == Arsenal.Kind.LONG_AXE) {
                    firstSide = null;
                    west = dummy(p,0);
                    east = dummy(p,0);
                    west.moveTo(p.getX()-1.9,p.getY(),p.getZ());
                    east.moveTo(p.getX()+1.9,p.getY(),p.getZ());
                }
            });
        }
        if (tick == 6) return name+"-idle";
        if (tick == 7) {
            MC.player.resetAttackStrengthTicker();
            CombatClient.GUARD.setDown(true);
        }
        if (tick == 10) {
            ExecutionSmoke.check(CombatClient.motion(MC.player).action() == Melee.Action.GUARD, "guard " + name+" input="+ExecutionSmoke.inputMode()+" action="+CombatClient.motion(MC.player).action());
            server(p -> {
                float before = p.getHealth();
                p.hurt(p.damageSources().mobAttack(front),4);
                ExecutionSmoke.check(before == p.getHealth(), "blocked " + name);
            });
            return name+"-guard";
        }
        if (tick == 12) return name+"-spark";
        if (tick == 13) CombatClient.GUARD.setDown(false);
        if (tick == 16) ExecutionSmoke.check(guards==1 && contacts==0,"guard feedback "+name+" guards="+guards+" contacts="+contacts);
        if (tick == 38) {
            ExecutionSmoke.check(caught && contacts==1 && Blood.visible() && Residue.bloody(),
                    "one hit, weapon dwell and blood "+name+" caught="+caught+" hits="+contacts);
            String expectedLayer=switch (Melee.style(MC.player.getMainHandItem())) {
                case DAGGER, THRUST -> "extract";
                case HATCHET, BLADE, SWORD, POLEAXE, GREATAXE -> "rip";
                default -> "body";
            };
            ExecutionSmoke.check(layers.contains(expectedLayer) && !layers.contains("fall"),
                    "light contact mix "+name+" expected "+expectedLayer+" actual "+layers);
        }
        if (tick == 141) {
            com.mojang.logging.LogUtils.getLogger().info("DL2 FEEDBACK {} contacts={} primary={} layers={}",
                    name, contacts, primaries, layers);
            ExecutionSmoke.check(air==3 && primaries==3 && contacts==(kind==Arsenal.Kind.LONG_AXE?6:4),
                    "one strong impulse per swing "+name+" air="+air+" contacts="+contacts+" primary="+primaries);
            ExecutionSmoke.check(layers.contains("wet") && layers.contains("effort") &&
                    layers.stream().anyMatch(s -> s.startsWith("air_")) &&
                    (layers.contains("parry") || layers.contains("block")), "impact layers "+name+" "+layers);
        }
        if (tick == 17 || tick == 44 || tick == 86) {
            com.mojang.logging.LogUtils.getLogger().info("DL2 PRESS {} t={} input={} aim={} motion={} slot={}",
                    name, tick, ExecutionSmoke.inputMode(), MC.hitResult, CombatClient.motion(MC.player),
                    MC.player.getInventory().selected);
            attack.setDown(true);
            KeyMapping.click(attack.getKey());
        }
        if (tick == 19 || tick == 54 || tick == 108) {
            attack.setDown(false);
            expectedStrike = tick==19 ? Melee.Action.LIGHT : tick==54 ? Melee.Action.POWER : Melee.Action.SPIN;
        }
        if (expectedStrike!=null) {
            // A client catching up several ticks in one frame may not have the release reply yet.
            // Check the first attack received, including its exact class, with a finite deadline.
            var observed = CombatClient.motion(MC.player);
            if (observed.action().strike() || tick==27 || tick==62 || tick==116) {
                var expected = expectedStrike;
                expectedStrike = null;
                ExecutionSmoke.check(observed.action()==expected, expected+" "+name
                        +" observed="+observed+" tick="+tick+" input="+ExecutionSmoke.inputMode());
                return name+"-"+expected;
            }
        }
        if (tick == 35 || tick == 73) server(p -> {
            float base = (float)p.getAttributeValue(Attributes.ATTACK_DAMAGE);
            ExecutionSmoke.check(Math.abs(100 - front.getHealth() - base*(tick == 35 ? 1 : 1.7f)) < .02f
                    && rear.getHealth() == 100, "direction and damage "+name+" "+tick
                    +" front="+front.getHealth()+" rear="+rear.getHealth()
                    +" yaw="+p.getYRot()+" pitch="+p.getXRot());
            front.setHealth(100);
        });
        if (tick == 52) return name+"-wind";
        if (tick == 103) return name+"-charged";
        if (tick == 107) return name+"-spinReady";
        if (tick == 119) return name+"-turn";
        var motion = CombatClient.motion(MC.player);
        if (motion.action().strike()) {
            long offset = MC.level.getGameTime() - motion.start() - motion.contact();
            float raw = MC.level.getGameTime()-motion.start()+.5f;
            if (motion.action()==Melee.Action.LIGHT && ImpactEffects.poseAge(MC.player,motion,raw,.5f)<raw-.01f)
                caught = true;
            if (offset == 3 || offset == 5) return name+"-"+motion.action()+"-spray"+offset;
            if (offset >= -1 && offset <= 1) return name+"-"+motion.action()+"-contact"+offset;
        }
        if (tick == 135) server(p -> {
            float expected = 100 - (float)p.getAttributeValue(Attributes.ATTACK_DAMAGE)*1.22f;
            ExecutionSmoke.check(Math.abs(front.getHealth()-expected)<.02f && Math.abs(rear.getHealth()-expected)<.02f,
                    "one hit per body in spin "+name);
            if (kind == Arsenal.Kind.LONG_AXE) {
                ExecutionSmoke.check(firstSide == (left ? west : east)
                        && Math.abs(west.getHealth()-expected)<.02f && Math.abs(east.getHealth()-expected)<.02f,
                        "spin order and side damage "+name);
                east.discard();
                west.discard();
                firstSide = west = east = null;
            }
            front.discard();
            rear.discard();
        });
        return null;
    }
}
