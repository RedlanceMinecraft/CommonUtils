package org.redlance.common.tests;

import com.zigythebird.playeranimcore.animation.Animation;
import com.zigythebird.playeranimcore.animation.AnimationImage;
import com.zigythebird.playeranimcore.animation.CustomModelBone;
import com.zigythebird.playeranimcore.animation.ExtraAnimationData;
import com.zigythebird.playeranimcore.animation.keyframe.event.data.CustomInstructionKeyframeData;
import com.zigythebird.playeranimcore.animation.keyframe.event.data.ParticleKeyframeData;
import com.zigythebird.playeranimcore.animation.keyframe.event.data.SoundKeyframeData;
import com.zigythebird.playeranimcore.math.Vec3f;
import io.github.kosmx.emotes.common.network.PacketConfig;
import io.github.kosmx.emotes.common.network.PacketTask;
import io.github.kosmx.emotes.common.serializer.gson.AnimationTypeAdapter;
import io.github.kosmx.emotes.server.config.CommonConfig;
import io.github.kosmx.emotes.server.serializer.UniversalEmoteSerializer;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.redlance.common.emotecraft.EmoteCraftInstance;
import org.redlance.common.emotecraft.jackson.animation.FastAnimationSerializer;
import org.redlance.common.emotecraft.jackson.animation.PlayerAnimatorStatus;
import org.redlance.common.jackson.JacksonMappers;

import java.io.IOException;
import java.io.InputStream;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public class FastAnimationSerializerTest {
    private static final Map<String, Animation> ANIMATION_MAP = new HashMap<>();

    @BeforeAll
    public static void initEmotecraft() throws IOException {
        EmoteCraftInstance.tryInitializeInstance(CommonConfig::new, CommonConfig.staticConfigVersion, CommonConfig.class);

        try (InputStream is = FastAnimationSerializerTest.class.getResourceAsStream("/test_test_cape_axes.json")) {
            ANIMATION_MAP.putAll(UniversalEmoteSerializer.readData(is, "emote.json"));
        }
    }

    @Test
    public void test() {
        String str = JacksonMappers.OBJECT_MAPPER.writeValueAsString(ANIMATION_MAP);
        Map<String, Animation> deserializedMap = JacksonMappers.OBJECT_MAPPER.readValue(str,
                JacksonMappers.OBJECT_MAPPER.getTypeFactory().constructMapType(Map.class, String.class, Animation.class)
        );

        Assertions.assertEquals(
                ANIMATION_MAP.values().iterator().next().boneAnimations(),
                deserializedMap.values().iterator().next().boneAnimations()
        );
    }

    @Test
    public void testStream() {
        Animation animation = ANIMATION_MAP.values().iterator().next();

        byte[] bytes = FastAnimationSerializer.serializeToBytes(animation, PacketTask.STREAM, false, PlayerAnimatorStatus.FALSE);
        Animation deserialized = AnimationTypeAdapter.fromBytes(bytes);

        Assertions.assertEquals(animation.boneAnimations(), deserialized.boneAnimations());
    }

    @Test
    public void testDowngradeWithoutCustomModelsLowersAnimationAndIcon() {
        AnimationImage icon = onePixelPng();
        ExtraAnimationData extra = new ExtraAnimationData();
        extra.put("iconData", icon);
        Animation animation = new Animation(
                extra,
                20f,
                Animation.LoopType.PLAY_ONCE,
                Collections.emptyMap(),
                new Animation.Keyframes(
                        new SoundKeyframeData[0],
                        new ParticleKeyframeData[0],
                        new CustomInstructionKeyframeData[0]
                ),
                Map.of("pivot_only", new CustomModelBone(Vec3f.ZERO, null, null, null)),
                Collections.emptyMap()
        );

        HashMap<Byte, Byte> versions = FastAnimationSerializer.getDowngradedHashMap(animation, PlayerAnimatorStatus.FALSE);
        Assertions.assertEquals((byte) 5, versions.get(PacketConfig.NEW_ANIMATION_FORMAT));
        Assertions.assertEquals((byte) 0x12, versions.get(PacketConfig.ICON_PACKET));

        byte[] file = FastAnimationSerializer.serializeToBytes(animation, PacketTask.FILE, true, PlayerAnimatorStatus.FALSE);
        Assertions.assertTrue(iconPacketSize(file) > 0);
        Animation roundTripped = AnimationTypeAdapter.fromBytes(file);
        Assertions.assertEquals(icon, roundTripped.data().getImage("iconData"));
    }

    @Test
    public void testDowngradeWithCustomModelsKeepsV7AndJxlIcon() {
        AnimationImage icon = onePixelPng();
        ExtraAnimationData extra = new ExtraAnimationData();
        extra.put("iconData", icon);
        CustomModelBone customBone = new CustomModelBone(Vec3f.ZERO, icon, null, "minecraft:item/diamond_sword");
        Animation animation = new Animation(
                extra,
                20f,
                Animation.LoopType.PLAY_ONCE,
                Collections.emptyMap(),
                new Animation.Keyframes(
                        new SoundKeyframeData[0],
                        new ParticleKeyframeData[0],
                        new CustomInstructionKeyframeData[0]
                ),
                Map.of("prop", customBone),
                Collections.emptyMap()
        );

        HashMap<Byte, Byte> versions = FastAnimationSerializer.getDowngradedHashMap(animation, PlayerAnimatorStatus.FALSE);
        Assertions.assertEquals((byte) 7, versions.get(PacketConfig.NEW_ANIMATION_FORMAT));
        Assertions.assertEquals((byte) 0x13, versions.get(PacketConfig.ICON_PACKET));

        byte[] file = FastAnimationSerializer.serializeToBytes(animation, PacketTask.FILE, true, PlayerAnimatorStatus.FALSE);
        Assertions.assertTrue(iconPacketSize(file) < 0);
        Animation roundTripped = AnimationTypeAdapter.fromBytes(file);
        Assertions.assertEquals(customBone, roundTripped.bones().get("prop"));
        Assertions.assertEquals(icon, roundTripped.data().getImage("iconData"));
    }

    private static AnimationImage onePixelPng() {
        return AnimationImage.decode(Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
        ));
    }

    private static int iconPacketSize(byte[] packetBytes) {
        ByteBuf buf = Unpooled.wrappedBuffer(packetBytes);
        try {
            buf.skipBytes(Integer.BYTES + 1);
            int count = buf.readUnsignedByte();
            for (int i = 0; i < count; i++) {
                byte id = buf.readByte();
                buf.readByte();
                int size = buf.readInt();
                if (id == PacketConfig.ICON_PACKET) {
                    return buf.readInt();
                }
                buf.skipBytes(size);
            }
            throw new AssertionError("No icon sub-packet written");
        } finally {
            buf.release();
        }
    }
}
