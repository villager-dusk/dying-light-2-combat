package mods.dyinglight2execution;

import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/** Vanilla interaction packets request an execution. Only the server can start a take. */
public final class ExecutionSync {
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(DyingLight2Execution.MOD_ID, "execution"),
            () -> "6", "6"::equals, "6"::equals);
    public static Consumer<CombatPose> combat = pose -> {};
    public static Consumer<Feedback> feedback = hit -> {};
    public record CombatPose(int id, Melee.Motion motion) {}
    public record Feedback(int stamina) {}
    public static Consumer<Impact> contacts = hit -> {};
    public record Trace(int source,int slot,long swing,Melee.Style style,Melee.Action action,
                        int combo,int side,Vec3 from,Vec3 to) {
        private void encode(FriendlyByteBuf buf) {
            buf.writeVarInt(source).writeByte(slot).writeLong(swing);
            buf.writeEnum(style).writeEnum(action).writeByte(combo).writeByte(side);
            buf.writeDouble(from.x).writeDouble(from.y).writeDouble(from.z);
            buf.writeDouble(to.x).writeDouble(to.y).writeDouble(to.z);
        }

        private static Trace decode(FriendlyByteBuf buf) {
            return new Trace(buf.readVarInt(),buf.readUnsignedByte(),buf.readLong(),buf.readEnum(Melee.Style.class),
                    buf.readEnum(Melee.Action.class),buf.readUnsignedByte(),buf.readByte(),
                    new Vec3(buf.readDouble(),buf.readDouble(),buf.readDouble()),
                    new Vec3(buf.readDouble(),buf.readDouble(),buf.readDouble()));
        }
    }
    public static Consumer<Trace> traces = trace -> {};
    private record Command(Melee.Input input, int slot) {}
    public static Consumer<Cue> receiver = cue -> {};
    public static Consumer<Boolean> restraint = held -> {};
    static boolean clientPvp;
    private record Pvp(boolean allowed) {}
    private record Hold(boolean held) {}

    public record Cue(int id, UUID target, Vec3 anchor, float yaw, boolean start) {
        private static Cue decode(FriendlyByteBuf buf) {
            return new Cue(buf.readVarInt(), buf.readUUID(),
                    new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                    buf.readFloat(), buf.readBoolean());
        }

        private void encode(FriendlyByteBuf buf) {
            buf.writeVarInt(id).writeUUID(target);
            buf.writeDouble(anchor.x).writeDouble(anchor.y).writeDouble(anchor.z);
            buf.writeFloat(yaw).writeBoolean(start);
        }
    }

    static void register() {
        CHANNEL.messageBuilder(Cue.class, 0, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Cue::encode).decoder(Cue::decode)
                .consumerMainThread((cue, context) -> { receiver.accept(cue); })
                .add();
        CHANNEL.messageBuilder(Pvp.class, 1, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((msg, buf) -> buf.writeBoolean(msg.allowed()))
                .decoder(buf -> new Pvp(buf.readBoolean()))
                .consumerMainThread((msg, context) -> { clientPvp = msg.allowed(); }).add();
        CHANNEL.messageBuilder(Hold.class, 2, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((msg, buf) -> buf.writeBoolean(msg.held()))
                .decoder(buf -> new Hold(buf.readBoolean()))
                .consumerMainThread((msg, context) -> { restraint.accept(msg.held()); }).add();
        CHANNEL.messageBuilder(Command.class, 3, NetworkDirection.PLAY_TO_SERVER)
                .encoder((msg, buf) -> buf.writeEnum(msg.input()).writeByte(msg.slot()))
                .decoder(buf -> new Command(buf.readEnum(Melee.Input.class), buf.readByte()))
                .consumerMainThread((msg, context) -> {
                    ServerPlayer player = context.get().getSender();
                    if (player != null && player.getInventory().selected == msg.slot())
                        MeleeCombat.input(player, msg.input());
                }).add();
        CHANNEL.messageBuilder(CombatPose.class, 4, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((msg, buf) -> {
                    var m = msg.motion();
                    buf.writeVarInt(msg.id()).writeEnum(m.action()).writeLong(m.start());
                    buf.writeByte(m.duration()).writeByte(m.combo()).writeByte(m.held());
                })
                .decoder(buf -> new CombatPose(buf.readVarInt(), new Melee.Motion(buf.readEnum(Melee.Action.class),
                        buf.readLong(), buf.readUnsignedByte(), buf.readUnsignedByte(), buf.readUnsignedByte())))
                .consumerMainThread((msg, context) -> { combat.accept(msg); }).add();
        CHANNEL.messageBuilder(Feedback.class, 5, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((msg, buf) -> buf.writeByte(msg.stamina()))
                .decoder(buf -> new Feedback(buf.readUnsignedByte()))
                .consumerMainThread((msg, context) -> { feedback.accept(msg); }).add();
        CHANNEL.messageBuilder(Impact.class, 6, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Impact::encode).decoder(Impact::decode)
                .consumerMainThread((msg, context) -> { contacts.accept(msg); }).add();
        CHANNEL.messageBuilder(Trace.class, 7, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Trace::encode).decoder(Trace::decode)
                .consumerMainThread((msg, context) -> { traces.accept(msg); }).add();
    }

    public static void input(Melee.Input input, int slot) {
        CHANNEL.sendToServer(new Command(input, slot));
    }

    static void motion(ServerPlayer player, Melee.Motion motion) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new CombatPose(player.getId(), motion));
    }

    static void impact(ServerPlayer player, Impact hit) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), hit);
    }

    static void trace(ServerPlayer player, Trace trace) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),trace);
    }

    static void stamina(ServerPlayer player, int value) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new Feedback(value));
    }

    static void rules(ServerPlayer player) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new Pvp(player.serverLevel().getServer().isPvpAllowed()));
    }

    static void hold(ServerPlayer player, boolean held) {
        if (!player.hasDisconnected()) CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new Hold(held));
    }

    static void send(ServerPlayer player, LivingEntity target, float yaw, boolean start) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new Cue(target.getId(), target.getUUID(), target.position(), yaw, start));
    }
}
