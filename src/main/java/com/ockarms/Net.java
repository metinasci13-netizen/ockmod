package com.ockarms;

import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

public final class Net {
    public static final int GRAB = 0, THROW = 1, STRIKE = 2, GRAB_NEAR = 3, GRAB_FAR = 4;
    private static final SimpleChannel CH = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(OckArms.ID, "main"), () -> "9", "9"::equals, "9"::equals);

    /** Istemci -> sunucu: tus eylemi */
    public record Action(int type) {
        void write(FriendlyByteBuf b) { b.writeVarInt(type); }
        static Action read(FriendlyByteBuf b) { return new Action(b.readVarInt()); }
        void handle(Supplier<NetworkEvent.Context> c) {
            ServerPlayer p = c.get().getSender();
            if (p != null) ServerLogic.action(p, type);
        }
    }

    /** Istemci -> sunucu: yurume modu ve cekilme noktasi */
    public record Move(boolean deployed, boolean walk, Vec3 zip) {
        void write(FriendlyByteBuf b) { b.writeBoolean(deployed); b.writeBoolean(walk); writeVec(b, zip); }
        static Move read(FriendlyByteBuf b) { return new Move(b.readBoolean(), b.readBoolean(), readVec(b)); }
        void handle(Supplier<NetworkEvent.Context> c) {
            ServerPlayer p = c.get().getSender();
            if (p != null) ServerLogic.move(p, deployed, walk, zip);
        }
    }

    public record HoldView(Vec3 eye, Vec3 look) {
        void write(FriendlyByteBuf b) { writeVec(b, eye); writeVec(b, look); }
        static HoldView read(FriendlyByteBuf b) { return new HoldView(readVec(b), readVec(b)); }
        void handle(Supplier<NetworkEvent.Context> c) {
            ServerPlayer p = c.get().getSender();
            if (p != null) ServerLogic.holdView(p, eye, look);
        }
    }

    /** Sunucu -> istemciler: animasyon durumu */
    public record State(int player, boolean deployed, boolean walk, Vec3 zip, int held, int strike, int strikeSeq, int throwSeq, Vec3 emptyTarget, boolean emptyGrab, int clawMask, int manualMask, int bladeMask, int strikeArm, int strikeMode, int holdMask, int attackMask, int emergency, int held2, int holdMask2) {
        void write(FriendlyByteBuf b) {
            b.writeInt(player); b.writeBoolean(deployed); b.writeBoolean(walk); writeVec(b, zip);
            b.writeInt(held); b.writeInt(strike); b.writeInt(strikeSeq); b.writeInt(throwSeq); writeVec(b, emptyTarget); b.writeBoolean(emptyGrab); b.writeVarInt(clawMask); b.writeVarInt(manualMask); b.writeVarInt(bladeMask); b.writeVarInt(strikeArm); b.writeVarInt(strikeMode); b.writeVarInt(holdMask); b.writeVarInt(attackMask); b.writeVarInt(emergency); b.writeInt(held2); b.writeVarInt(holdMask2);
        }
        static State read(FriendlyByteBuf b) {
            return new State(b.readInt(), b.readBoolean(), b.readBoolean(), readVec(b), b.readInt(), b.readInt(), b.readInt(), b.readInt(), readVec(b), b.readBoolean(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readInt(), b.readVarInt());
        }
        void handle(Supplier<NetworkEvent.Context> c) {
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.ockarms.client.ClientLogic.receive(this));
        }
    }

    private static void writeVec(FriendlyByteBuf b, Vec3 v) {
        b.writeBoolean(v != null);
        if (v != null) { b.writeDouble(v.x); b.writeDouble(v.y); b.writeDouble(v.z); }
    }

    private static Vec3 readVec(FriendlyByteBuf b) {
        return b.readBoolean() ? new Vec3(b.readDouble(), b.readDouble(), b.readDouble()) : null;
    }

    static void register() {
        CH.messageBuilder(Action.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder(Action::write).decoder(Action::read).consumerMainThread(Action::handle).add();
        CH.messageBuilder(Move.class, 1, NetworkDirection.PLAY_TO_SERVER)
                .encoder(Move::write).decoder(Move::read).consumerMainThread(Move::handle).add();
        CH.messageBuilder(HoldView.class, 3, NetworkDirection.PLAY_TO_SERVER)
                .encoder(HoldView::write).decoder(HoldView::read).consumerMainThread(HoldView::handle).add();
        CH.messageBuilder(State.class, 2, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(State::write).decoder(State::read).consumerMainThread(State::handle).add();
    }

    public static void toServer(Object msg) { CH.sendToServer(msg); }

    static void broadcast(ServerPlayer p, State s) {
        CH.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> p), s);
    }
}
