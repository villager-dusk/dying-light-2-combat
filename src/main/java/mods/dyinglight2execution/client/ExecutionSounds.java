package mods.dyinglight2execution.client;

import java.util.ArrayList;
import java.util.List;
import mods.dyinglight2execution.Finisher;
import mods.dyinglight2execution.DyingLight2Execution;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

/** Cues share the animation clock. Each layer resolves through the active resource pack. */
final class ExecutionSounds {
    private record Cue(float at, SoundEvent event, float volume, float pitch, Vec3 position) {}
    private final RandomSource random = RandomSource.create();
    private final List<SimpleSoundInstance> playing = new ArrayList<>();
    private final Cue[] cues;
    private int next;

    private static SoundEvent effect(String name) {
        return SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(
                DyingLight2Execution.MOD_ID, name));
    }

    private static SoundType surface(Minecraft mc, Vec3 feet) {
        BlockPos pos = BlockPos.containing(feet.x, feet.y - .05, feet.z);
        return mc.level.getBlockState(pos).getSoundType(mc.level, pos, mc.player);
    }

    private static SoundEvent hurtSound(LivingEntity target) {
        var type = ForgeRegistries.ENTITY_TYPES.getKey(target.getType());
        if (type == null) return SoundEvents.GENERIC_HURT;
        var key = ResourceLocation.fromNamespaceAndPath(type.getNamespace(), "entity." + type.getPath() + ".hurt");
        SoundEvent sound = ForgeRegistries.SOUND_EVENTS.getValue(key);
        return sound == null ? SoundEvents.GENERIC_HURT : sound;
    }

    ExecutionSounds(Minecraft mc, Vec3 anchor, Finisher move, LivingEntity target) {
        SoundEvent hurt = hurtSound(target);
        SoundType approach = surface(mc, mc.player.position());
        SoundType ground = surface(mc, anchor);
        Vec3 neck = anchor.add(0, (1.36 + VictimRig.lift(target)) * VictimRig.scale(target), 0);
        Vec3 head = anchor.add(0, (1.62 + VictimRig.lift(target)) * VictimRig.scale(target), 0);
        Vec3 floor = anchor.add(0, .14, 0);
        if (move != Finisher.KNIFE) {
            List<Cue> score = new ArrayList<>();
            score.add(new Cue(.17f, effect("grip"), .23f, .92f, null));
            score.add(new Cue(move == Finisher.LONG_AXE ? .07f : .38f, approach.getStepSound(), .54f, .89f, null));
            if (move.kick()) {
                score.add(new Cue(.79f, SoundEvents.ARMOR_EQUIP_LEATHER, .52f, .72f, null));
                score.add(new Cue(.84f, SoundEvents.PLAYER_ATTACK_KNOCKBACK, .87f, .82f, null));
                score.add(new Cue(.87f, hurt, .76f, .78f, neck));
                score.add(new Cue(1.24f, ground.getStepSound(), .65f, .84f, floor));
            }
            if (move == Finisher.KNUCKLES) score.add(new Cue(.61f, effect("grip"), .55f, .68f, null));
            if (move == Finisher.LONG_AXE) {
                score.add(new Cue(.83f, approach.getStepSound(), .49f, .91f, null));
                score.add(new Cue(1.22f, effect("grip"), .42f, .84f, null));
                score.add(new Cue(move.second-.09f, SoundEvents.PLAYER_ATTACK_SWEEP, .38f, 1.34f, null));
                score.add(new Cue(move.second, effect("crack"), .95f, .89f, head));
                score.add(new Cue(move.second+.03f, SoundEvents.PLAYER_ATTACK_KNOCKBACK, .72f, .74f, null));
                score.add(new Cue(move.second+.12f, effect("splash"), .56f, .92f, head));
                score.add(new Cue(2.53f, effect("grip"), .52f, .75f, null));
                score.add(new Cue(3.27f, effect("splash"), .78f, .69f, neck));
                score.add(new Cue(3.92f, effect("pull"), .45f, .8f, null));
            }
            float pitch = move == Finisher.LONG_AXE ? .80f : move.kick() ? .74f : move.overhead() ? .86f : move.edge() ? 1.12f : .94f;
            for (float at : new float[]{move.kick() ? move.second : move.first, 3.05f}) {
                boolean last = at > 3;
                score.add(new Cue(at - .19f, SoundEvents.ARMOR_EQUIP_LEATHER, .41f, pitch, null));
                score.add(new Cue(at - .12f, last && move.kick() ? effect("pull") : SoundEvents.PLAYER_ATTACK_SWEEP,
                        .78f, pitch, null));
                score.add(new Cue(at, move.edge() ? effect(last ? "tear" : "pierce") : effect("crack"), .98f, pitch, head));
                score.add(new Cue(at + .01f, SoundEvents.PLAYER_ATTACK_STRONG, .74f, pitch, null));
                score.add(new Cue(at + .025f, effect("splash"), last ? 1 : .74f, pitch, head));
                score.add(new Cue(at + .065f, last ? effect("crack") : hurt, .65f, pitch * .86f, neck));
                score.add(new Cue(at + .23f, effect("drip"), .48f, pitch, neck));
            }
            float delay=move == Finisher.MACHETE ? .306f : move == Finisher.LONG_AXE ? .97f : 0;
            score.add(new Cue(3.58f+delay, ground.getFallSound(), .68f, .8f, floor));
            score.add(new Cue(3.79f+delay, effect("land"), .82f, .76f, floor));
            score.add(new Cue(4.33f, effect("grip"), .21f, 1.1f, null));
            score.sort(java.util.Comparator.comparingDouble(Cue::at));
            cues = score.toArray(Cue[]::new);
            return;
        }
        // Null position means a close, listener-relative sound in the player channel.
        cues = new Cue[] {
                new Cue(.08f, SoundEvents.ARMOR_EQUIP_LEATHER, .28f, 1.15f, null),
                new Cue(.25f, effect("grip"), .14f, 1.24f, null),
                new Cue(.68f, approach.getStepSound(), .36f, .92f, null),
                new Cue(.97f, approach.getStepSound(), .48f, .86f, null),
                new Cue(1.14f, SoundEvents.ARMOR_EQUIP_LEATHER, .32f, .89f, null),
                new Cue(1.24f, SoundEvents.PLAYER_ATTACK_SWEEP, .63f, 1.19f, null),
                new Cue(1.385f, effect("pierce"), .91f, 1.08f, neck),
                new Cue(1.40f, SoundEvents.PLAYER_ATTACK_STRONG, .63f, .81f, null),
                new Cue(1.43f, effect("splash"), .85f, 1.10f, neck),
                new Cue(1.49f, hurt, .58f, .83f, neck),
                new Cue(1.73f, effect("drip"), .38f, 1.32f, neck),
                new Cue(2.11f, SoundEvents.ARMOR_EQUIP_LEATHER, .26f, .85f, null),
                new Cue(2.32f, SoundEvents.PLAYER_ATTACK_SWEEP, .41f, .92f, null),
                new Cue(2.425f, effect("crack"), .79f, .76f, head),
                new Cue(2.45f, SoundEvents.PLAYER_ATTACK_CRIT, .79f, .80f, null),
                new Cue(2.47f, effect("splash"), 1f, .79f, head),
                new Cue(2.53f, hurt, .52f, 1.13f, head),
                new Cue(2.76f, effect("drip"), .32f, 1.11f, neck),
                new Cue(2.98f, effect("pull"), .52f, 1.22f, neck),
                new Cue(3.045f, effect("tear"), .88f, 1.12f, neck),
                new Cue(3.07f, SoundEvents.PLAYER_ATTACK_SWEEP, .82f, .84f, null),
                new Cue(3.10f, effect("splash"), .90f, 1.25f, neck),
                new Cue(3.28f, effect("drip"), .53f, .90f, neck),
                new Cue(3.51f, approach.getStepSound(), .42f, .89f, null),
                new Cue(3.77f, ground.getFallSound(), .48f, .81f, floor),
                new Cue(3.83f, SoundEvents.ARMOR_EQUIP_LEATHER, .37f, .79f, floor),
                new Cue(4.295f, effect("land"), .52f, .70f, floor),
                new Cue(4.31f, ground.getFallSound(), .61f, .79f, floor),
                new Cue(4.39f, ground.getStepSound(), .33f, .86f, floor),
                new Cue(4.54f, SoundEvents.ARMOR_EQUIP_LEATHER, .22f, 1.12f, null),
                new Cue(4.80f, effect("grip"), .12f, .89f, null)
        };
    }

    void advance(Minecraft mc, float time) {
        while (next < cues.length && cues[next].at <= time) {
            Cue cue = cues[next++];
            if (time - cue.at > .18f) continue; // Never replay a backlog after a stall.
            float pitch = cue.pitch * (.97f + .06f * random.nextFloat());
            Vec3 p = cue.position;
            SimpleSoundInstance sound = p == null
                    ? new SimpleSoundInstance(cue.event.getLocation(), SoundSource.PLAYERS, cue.volume, pitch,
                            random, false, 0, SoundInstance.Attenuation.NONE, 0, 0, 0, true)
                    : new SimpleSoundInstance(cue.event, SoundSource.HOSTILE, cue.volume, pitch, random, p.x, p.y, p.z);
            mc.getSoundManager().play(sound);
            playing.add(sound);
        }
    }

    void cancel(Minecraft mc) {
        playing.forEach(mc.getSoundManager()::stop);
        playing.clear();
    }
}
