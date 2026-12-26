# Dying Light 2 Combat

First-person melee combat and finishers for **Minecraft Java 1.20.1** with **Forge**. The mod adds 66 weapons, timed parries, stamina, hit reactions and temporary ragdolls. It also works with vanilla swords and axes.

**Content warning** — Graphic stylized violence, blood, dismemberment, exposed organs, camera shake and screen rotation.

## Installation

Use Java 17 and Forge for Minecraft 1.20.1. The development target is Forge 47.4.4. Place one copy of the mod JAR in `mods`. On a server, install the same version on both the server and each client. Replace any previous version of Dying Light 2 Execution. The mod ID remains `dyinglight2_execution`.

No additional mod is required. Selected weapons from [Spartan Weaponry](https://www.curseforge.com/minecraft/mc-mods/spartan-weaponry) have optional support.

## Controls

| Input | Action |
| --- | --- |
| Tap attack | Chain up to three light strikes |
| Hold attack, release on gold | Power attack |
| Hold attack, release on orange | Spinning sweep |
| Hold R | Guard. Raise it just before impact to parry |
| Right-click a marked target | Perform a finisher |
| Sneak or change weapons before contact | Cancel a finisher |
| V in first person | Start or stop a preview |

Finishers require a supported target at **40% health or less**, a clear line of sight, a distance of at most three blocks and an elevation difference of at most 0.8 blocks. Two-handed weapons marked as such require a free offhand. Switch to an unmapped tool to mine blocks.

Find the weapons in the **Execution Weapons** creative tab. Enable **处决武器 3D · Forged** in Resource Packs for the optional 3D appearance. Ragdolls are simulated locally, so their final positions may differ between players.

## Build from source

Set `JAVA_HOME` to a JDK 17 installation. The Gradle wrapper downloads build dependencies on the first run.

| Platform | Command |
| --- | --- |
| Windows PowerShell | `.\gradlew.bat build` |
| Linux or macOS | `./gradlew build` |

The reobfuscated mod JAR is written to `build/libs/`. Run the `runClient` Gradle task for a development client. The optional test harness under `tools/smoke` is excluded from release builds. The textures, animations and effects under `src/main/resources` are already built, so the scripts in `tools` are optional.

## 消逝的光芒2战斗

适用于 Minecraft Java 版 1.20.1、Forge 和 Java 17。联机时客户端与服务端应使用同一版本，升级时移走旧版 JAR。模组包含明显的风格化暴力和镜头震动效果。

点按攻击键打出轻击连段。蓄力条变金时松开可重击，变橙时松开可旋身横扫。按住 R 格挡，准星对准带骷髅标记的虚弱目标后右键处决，第一人称下按 V 可预览。挖掘方块前请更换工具。

## License

Project code and original assets are available under the [MIT License](LICENSE). The Gradle wrapper and Forge development kit retain their respective licenses and notices. Minecraft and other third-party names and assets belong to their owners.

This is an unofficial Minecraft mod. Mojang, Microsoft and Techland are unaffiliated with this independent fan project and have not approved it.
