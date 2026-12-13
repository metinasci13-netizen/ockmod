package com.ockarms.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.ockarms.OckArms;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

@Mod.EventBusSubscriber(modid = OckArms.ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ClientSetup {
    static final KeyMapping SELECT = key("select_arm", GLFW.GLFW_KEY_K);
    static final KeyMapping CLAW = key("toggle_claw", GLFW.GLFW_KEY_H);
    static final KeyMapping BLADE = key("toggle_blade", GLFW.GLFW_KEY_N);
    static final KeyMapping LEAP = key("leap", GLFW.GLFW_KEY_J);
    static final KeyMapping WALK = key("deploy", GLFW.GLFW_KEY_G);
    static final KeyMapping POINT = key("point", GLFW.GLFW_KEY_B);
    static final KeyMapping ZIP = key("zip", GLFW.GLFW_KEY_V);
    static final KeyMapping GRAB = key("grab", GLFW.GLFW_KEY_R);
    static final KeyMapping THROW = key("throw", GLFW.GLFW_KEY_Z);
    static final KeyMapping STRIKE = key("strike", GLFW.GLFW_KEY_X);

    private static KeyMapping key(String name, int code) {
        return new KeyMapping("key.ockarms." + name, InputConstants.Type.KEYSYM, code, "key.categories.ockarms");
    }

    @SubscribeEvent
    public static void keys(RegisterKeyMappingsEvent e) {
        e.register(WALK); e.register(SELECT); e.register(CLAW); e.register(BLADE);
        e.register(LEAP);
        e.register(POINT);
        e.register(ZIP);
        e.register(GRAB);
        e.register(THROW);
        e.register(STRIKE);
    }
}
