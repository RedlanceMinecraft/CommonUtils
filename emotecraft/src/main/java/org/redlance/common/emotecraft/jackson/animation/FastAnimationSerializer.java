package org.redlance.common.emotecraft.jackson.animation;

import com.zigythebird.playeranimcore.animation.Animation;
import com.zigythebird.playeranimcore.network.AnimationBinary;
import com.zigythebird.playeranimcore.network.LegacyAnimationBinary;
import io.github.kosmx.emotes.common.network.EmotePacket;
import io.github.kosmx.emotes.common.network.PacketBound;
import io.github.kosmx.emotes.common.network.PacketConfig;
import io.github.kosmx.emotes.common.network.PacketTask;
import io.github.kosmx.emotes.common.tools.MathHelper;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufAllocator;
import org.redlance.common.emotecraft.KeyframeUtils;
import org.redlance.common.emotecraft.jackson.EmotecraftModule;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;

import java.util.*;

public class FastAnimationSerializer extends ValueSerializer<Animation> {
    protected static final ByteBufAllocator ALLOC = ByteBufAllocator.DEFAULT;

    private final PacketTask packetTask;
    private final boolean downgradable;
    private final PlayerAnimatorStatus playerAnimatorStatus;

    public FastAnimationSerializer(PacketTask packetTask, boolean downgradable, PlayerAnimatorStatus playerAnimatorStatus) {
        if (packetTask != PacketTask.FILE && packetTask != PacketTask.STREAM) throw new UnsupportedOperationException();
        this.packetTask = packetTask;

        this.downgradable = downgradable;
        this.playerAnimatorStatus = playerAnimatorStatus;
    }

    @Override
    public void serialize(Animation src, JsonGenerator gen, SerializationContext ctx) throws JacksonException {
        if (src == null) {
            gen.writeNull();
            return;
        }

        try {
            gen.writeBinary(serializeToBytes(src, this.packetTask, this.downgradable, this.playerAnimatorStatus));
        } catch (Throwable e) {
            EmotecraftModule.LOGGER.error("Failed to serialize animation {}!", src, e);
            gen.writeNull();
        }
    }

    @SuppressWarnings("unused")
    public static String serializeToString(Animation src, PacketTask task, boolean downgradable, PlayerAnimatorStatus playerAnimatorStatus) {
        return Base64.getEncoder().encodeToString(serializeToBytes(src, task, downgradable, playerAnimatorStatus));
    }

    public static byte[] serializeToBytes(Animation src, PacketTask task, boolean downgradable, PlayerAnimatorStatus playerAnimatorStatus) {
        if (task != PacketTask.FILE && task != PacketTask.STREAM) throw new UnsupportedOperationException();

        ByteBuf buf = ALLOC.buffer();

        try {
            EmotePacket packet = new EmotePacket.Builder()
                    .configureToSaveEmote(src)
                    .setVersion(downgradable ? getDowngradedHashMap(src, playerAnimatorStatus) : Collections.emptyMap())
                    .build(Integer.MAX_VALUE, false);

            packet.data.purpose = task;
            packet.write(buf, PacketBound.CLIENT);
            return MathHelper.readBytes(buf);
        } finally {
            buf.release();
        }
    }

    @SuppressWarnings("unused")
    public static HashMap<Byte, Byte> getDowngradedHashMap(Animation animation, PlayerAnimatorStatus playerAnimatorStatus) {
        HashMap<Byte, Byte> version = new HashMap<>(EmotePacket.defaultVersions);

        if (playerAnimatorStatus.apply(animation)) {
            version.remove(PacketConfig.NEW_ANIMATION_FORMAT);

            int maxVer = LegacyAnimationBinary.getCurrentVersion();
            if (maxVer > 4) {
                version.put(PacketConfig.LEGACY_ANIMATION_FORMAT, (byte) maxVer);
            } else if (KeyframeUtils.hasEasingArgs(animation)) {
                version.put(PacketConfig.LEGACY_ANIMATION_FORMAT, (byte) 4);
            } else if (KeyframeUtils.hasScaling(animation)) {
                version.put(PacketConfig.LEGACY_ANIMATION_FORMAT, (byte) 3);
            } else if (KeyframeUtils.hasDynamicParts(animation)) {
                version.put(PacketConfig.LEGACY_ANIMATION_FORMAT, (byte) 2);
            } else {
                version.put(PacketConfig.LEGACY_ANIMATION_FORMAT, (byte) 1);
            }
        } else {
            version.remove(PacketConfig.LEGACY_ANIMATION_FORMAT);

            int maxVer = AnimationBinary.getCurrentVersion();
            if (maxVer > 7) {
                version.put(PacketConfig.NEW_ANIMATION_FORMAT, (byte) maxVer);
            } else if (KeyframeUtils.hasCustomModels(animation)) {
                version.put(PacketConfig.NEW_ANIMATION_FORMAT, (byte) 7);
            } else {
                version.put(PacketConfig.NEW_ANIMATION_FORMAT, (byte) 5);
            }
        }

        byte headerVersion = EmotePacket.defaultVersions.get(PacketConfig.HEADER_PACKET);
        if (headerVersion > 2) {
            version.put(PacketConfig.HEADER_PACKET, headerVersion);
        } else if (animation.data().getRaw("bages") instanceof List<?> tags && !tags.isEmpty()) {
            version.put(PacketConfig.HEADER_PACKET, (byte) 2);
        } else {
            version.put(PacketConfig.HEADER_PACKET, (byte) 1);
        }

        byte iconVersion = EmotePacket.defaultVersions.get(PacketConfig.ICON_PACKET);
        if (iconVersion > 0x13) {
            version.put(PacketConfig.ICON_PACKET, iconVersion);
        } else if (version.getOrDefault(PacketConfig.NEW_ANIMATION_FORMAT, (byte) 0) >= 7) {
            version.put(PacketConfig.ICON_PACKET, (byte) 0x13);
        } else {
            version.put(PacketConfig.ICON_PACKET, (byte) 0x12);
        }

        return version;
    }
}
