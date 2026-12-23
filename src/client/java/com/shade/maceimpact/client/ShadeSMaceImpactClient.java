package com.shade.maceimpact.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

public class ShadeSMaceImpactClient implements ClientModInitializer {
    private static KeyMapping openGuiKey;
    private static final List<Shockwave> ACTIVE = new ArrayList<>();

    @Override
    public void onInitializeClient() {
        ModConfig.load();

        openGuiKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "Open Shade's Mace Impact GUI",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_M,
                "Shade's Mace Impact"
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openGuiKey.consumeClick()) {
                if (client.screen == null) {
                    client.setScreen(new ModernImpactScreen(null));
                }
            }
            Iterator<Shockwave> it = ACTIVE.iterator();
            while (it.hasNext()) {
                Shockwave s = it.next();
                s.progress += 0.04f * s.speed;
                if (s.progress >= 1.0f) it.remove();
            }
        });

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (world.isClientSide() && ModConfig.INSTANCE.enabled && player.getItemInHand(hand).is(Items.MACE)) {
                boolean isSmash = player.fallDistance > 1.5f;
                if (!ModConfig.INSTANCE.onlyOnFallSmash || isSmash) {
                    ModConfig c = ModConfig.INSTANCE;
                    ACTIVE.add(new Shockwave(
                            entity.position().add(0, 0.12, 0),
                            c.shockwaveSize * (isSmash ? 1.25f : 1.0f),
                            c.shockwaveOpacity, c.expansionSpeed,
                            c.ringThickness, c.colorHex, c.doubleRing
                    ));
                }
            }
            return InteractionResult.PASS;
        });

        WorldRenderEvents.AFTER_TRANSLUCENT.register(ShadeSMaceImpactClient::renderShockwaves);
    }

    private static void renderShockwaves(WorldRenderContext context) {
        if (ACTIVE.isEmpty() || context.matrixStack() == null || context.consumers() == null) return;

        Vec3 camPos = context.camera().getPosition();
        PoseStack poseStack = context.matrixStack();
        VertexConsumer consumer = context.consumers().getBuffer(RenderType.debugQuads());

        for (Shockwave s : ACTIVE) {
            float eased = 1.0f - (float) Math.pow(1.0f - s.progress, 3);
            float radius = 0.25f + (s.maxRadius * eased);
            float alpha = s.opacity * (1.0f - s.progress);

            poseStack.pushPose();
            poseStack.translate(s.pos.x - camPos.x, s.pos.y - camPos.y, s.pos.z - camPos.z);
            Matrix4f mat = poseStack.last().pose();

            drawRing(consumer, mat, radius, s.thickness, s.colorHex, alpha);
            if (s.doubleRing && s.progress > 0.08f) {
                drawRing(consumer, mat, Math.max(0.15f, radius * 0.62f), s.thickness * 0.65f, s.colorHex, alpha * 0.7f);
            }
            poseStack.popPose();
        }
    }

    private static void drawRing(VertexConsumer consumer, Matrix4f mat, float outerR, float thickness, int rgb, float alpha) {
        float innerR = Math.max(0.05f, outerR - thickness);
        int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
        int a = Math.max(0, Math.min(255, (int) (alpha * 255.0f)));
        int segments = 48;
        double step = (Math.PI * 2.0) / segments;

        for (int i = 0; i < segments; i++) {
            float c0 = (float) Math.cos(i * step), s0 = (float) Math.sin(i * step);
            float c1 = (float) Math.cos((i + 1) * step), s1 = (float) Math.sin((i + 1) * step);
            consumer.addVertex(mat, c0 * innerR, 0, s0 * innerR).setColor(r, g, b, 0);
            consumer.addVertex(mat, c0 * outerR, 0, s0 * outerR).setColor(r, g, b, a);
            consumer.addVertex(mat, c1 * outerR, 0, s1 * outerR).setColor(r, g, b, a);
            consumer.addVertex(mat, c1 * innerR, 0, s1 * innerR).setColor(r, g, b, 0);
        }
    }

    private static class Shockwave {
        final Vec3 pos;
        final float maxRadius, opacity, speed, thickness;
        final int colorHex;
        final boolean doubleRing;
        float progress = 0f;

        Shockwave(Vec3 pos, float maxRadius, float opacity, float speed, float thickness, int colorHex, boolean doubleRing) {
            this.pos = pos; this.maxRadius = maxRadius; this.opacity = opacity;
            this.speed = speed; this.thickness = thickness; this.colorHex = colorHex; this.doubleRing = doubleRing;
        }
    }

    public static class ModConfig {
        private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
        private static final File FILE = FabricLoader.getInstance().getConfigDir().resolve("shades_mace_impact.json").toFile();
        public static ModConfig INSTANCE = new ModConfig();

        public boolean enabled = true, onlyOnFallSmash = false, doubleRing = true;
        public float shockwaveSize = 3.5f, shockwaveOpacity = 0.85f, expansionSpeed = 1.6f, ringThickness = 0.35f;
        public int colorHex = 0x9B4DFF;

        public static void load() {
            if (FILE.exists()) {
                try (FileReader r = new FileReader(FILE)) {
                    ModConfig l = GSON.fromJson(r, ModConfig.class);
                    if (l != null) INSTANCE = l;
                } catch (IOException ignored) {}
            } else save();
        }

        public static void save() {
            try (FileWriter w = new FileWriter(FILE)) { GSON.toJson(INSTANCE, w); } catch (IOException ignored) {}
        }
    }

    private static void fillRoundedRect(GuiGraphics g, int x, int y, int w, int h, int radius, int color) {
        int r = Math.min(radius, Math.min(w / 2, h / 2));
        if (r <= 0) {
            g.fill(x, y, x + w, y + h, color);
            return;
        }
        g.fill(x + r, y, x + w - r, y + h, color);
        g.fill(x, y + r, x + r, y + h - r, color);
        g.fill(x + w - r, y + r, x + w, y + h - r, color);

        for (int dy = 0; dy < r; dy++) {
            double yOff = r - dy - 0.5;
            int xOff = (int) Math.ceil(r - Math.sqrt(Math.max(0.0, r * r - yOff * yOff)));
            g.fill(x + xOff, y + dy, x + r, y + dy + 1, color);
            g.fill(x + w - r, y + dy, x + w - xOff, y + dy + 1, color);
            g.fill(x + xOff, y + h - 1 - dy, x + r, y + h - dy, color);
            g.fill(x + w - r, y + h - 1 - dy, x + w - xOff, y + h - dy, color);
        }
    }

    private static void drawAnimatedText(GuiGraphics g, Font f, String text, int x, int y, double time, int baseColor, int highlightColor) {
        int curX = x;
        for (int i = 0; i < text.length(); i++) {
            String ch = String.valueOf(text.charAt(i));
            float wave = (float) (0.5 + 0.5 * Math.sin(time * 3.8 - i * 0.42));
            int col = lerpColor(baseColor, highlightColor, wave);
            float yBob = (float) Math.sin(time * 2.8 - i * 0.35) * 0.8f;
            g.drawString(f, ch, curX, Math.round(y + yBob), 0xFF000000 | col, false);
            curX += f.width(ch);
        }
    }

    private static int lerpColor(int c1, int c2, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int r1 = (c1 >> 16) & 0xFF, g1 = (c1 >> 8) & 0xFF, b1 = c1 & 0xFF;
        int r2 = (c2 >> 16) & 0xFF, g2 = (c2 >> 8) & 0xFF, b2 = c2 & 0xFF;
        int r = Math.round(r1 + (r2 - r1) * t);
        int g = Math.round(g1 + (g2 - g1) * t);
        int b = Math.round(b1 + (b2 - b1) * t);
        return (r << 16) | (g << 8) | b;
    }

    public static class ModernImpactScreen extends Screen {
        private final Screen parent;
        private int px, py, pw = 344, ph = 248;
        private final List<Slider> sliders = new ArrayList<>();
        private final List<Toggle> toggles = new ArrayList<>();
        private final int[] presets = {0x9B4DFF, 0xC084FC, 0x6D28D9, 0x00E5FF, 0xFF2E93, 0xFFFFFF};
        private Slider dragging = null;
        private long openTime;

        public ModernImpactScreen(Screen parent) {
            super(Component.literal("Shade's Mace Impact"));
            this.parent = parent;
        }

        @Override
        protected void init() {
            openTime = System.currentTimeMillis();
            px = (this.width - pw) / 2;
            py = (this.height - ph) / 2;
            sliders.clear();
            toggles.clear();

            ModConfig c = ModConfig.INSTANCE;
            int x = px + 22, w = pw - 44, y = py + 46;

            sliders.add(new Slider(x, y, w, "Shockwave Size", 1f, 12f, () -> c.shockwaveSize, v -> c.shockwaveSize = v, v -> String.format("%.1f Blocks", v)));
            sliders.add(new Slider(x, y + 32, w, "Shockwave Capacity", 0.1f, 1f, () -> c.shockwaveOpacity, v -> c.shockwaveOpacity = v, v -> Math.round(v * 100) + "%"));
            sliders.add(new Slider(x, y + 64, w, "Expansion Speed", 0.5f, 4f, () -> c.expansionSpeed, v -> c.expansionSpeed = v, v -> String.format("%.1fx", v)));
            sliders.add(new Slider(x, y + 96, w, "Ring Thickness", 0.1f, 1.2f, () -> c.ringThickness, v -> c.ringThickness = v, v -> String.format("%.2f", v)));

            int tw = (w - 10) / 3;
            toggles.add(new Toggle(x, y + 132, tw, "Enabled", () -> c.enabled, v -> c.enabled = v));
            toggles.add(new Toggle(x + tw + 5, y + 132, tw, "Double Ring", () -> c.doubleRing, v -> c.doubleRing = v));
            toggles.add(new Toggle(x + (tw + 5) * 2, y + 132, tw, "Smash Only", () -> c.onlyOnFallSmash, v -> c.onlyOnFallSmash = v));
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float delta) {
            double t = (System.currentTimeMillis() - openTime) / 1000.0;
            int accent = ModConfig.INSTANCE.colorHex;

            g.fill(0, 0, this.width, this.height, 0xA607040E);
            fillRoundedRect(g, px - 2, py - 2, pw + 4, ph + 4, 14, 0x26000000 | accent);
            fillRoundedRect(g, px, py, pw, ph, 12, 0xF20B0714);

            float pulse = (float) (0.5 + 0.5 * Math.sin(t * 2.5));
            int glowAccent = lerpColor(accent, 0xE9D5FF, pulse * 0.45f);
            fillRoundedRect(g, px + 22, py + 31, pw - 44, 2, 1, 0x80000000 | glowAccent);

            drawAnimatedText(g, this.font, "SHADE'S MACE IMPACT", px + 22, py + 15, t, accent, 0xF3E8FF);

            int hintAlpha = (int) (130 + 65 * Math.sin(t * 2.2));
            String hint = "ESC to save";
            g.drawString(this.font, hint, px + pw - 22 - this.font.width(hint), py + 15, (hintAlpha << 24) | 0xA78BFA, false);

            for (Slider s : sliders) s.render(g, this.font, accent, t, mx, my);
            for (Toggle tog : toggles) tog.render(g, this.font, accent, t, mx, my);

            int cy = py + ph - 32;
            g.drawString(this.font, "Void Color", px + 22, cy + 4, 0xFFC4B5FD, false);
            int sx = px + 96;
            for (int col : presets) {
                if (accent == col) {
                    fillRoundedRect(g, sx - 2, cy - 2, 20, 20, 6, 0xFFF3E8FF);
                }
                fillRoundedRect(g, sx, cy, 16, 16, 5, 0xFF000000 | col);
                sx += 26;
            }
        }

        @Override
        public boolean mouseClicked(double mx, double my, int btn) {
            if (btn != 0) return super.mouseClicked(mx, my, btn);
            for (Slider s : sliders) if (s.hit(mx, my)) { dragging = s; s.update(mx); return true; }
            for (Toggle tog : toggles) if (tog.hit(mx, my)) { tog.setter.accept(!tog.getter.get()); return true; }
            int cy = py + ph - 32, sx = px + 96;
            for (int col : presets) {
                if (mx >= sx && mx <= sx + 16 && my >= cy && my <= cy + 16) { ModConfig.INSTANCE.colorHex = col; return true; }
                sx += 26;
            }
            return super.mouseClicked(mx, my, btn);
        }

        @Override public boolean mouseDragged(double mx, double my, int btn, double dx, double dy) { if (dragging != null) { dragging.update(mx); return true; } return super.mouseDragged(mx, my, btn, dx, dy); }
        @Override public boolean mouseReleased(double mx, double my, int btn) { dragging = null; return super.mouseReleased(mx, my, btn); }
        @Override public void onClose() { ModConfig.save(); if (this.minecraft != null) this.minecraft.setScreen(parent); }
        @Override public boolean isPauseScreen() { return false; }

        record Slider(int x, int y, int w, String lbl, float min, float max, Supplier<Float> get, Consumer<Float> set, Function<Float, String> fmt) {
            void render(GuiGraphics g, Font f, int col, double time, int mx, int my) {
                float v = get.get(), pct = Math.max(0f, Math.min(1f, (v - min) / (max - min)));
                int fw = Math.max(6, (int) (w * pct));
                boolean hovered = hit(mx, my);

                g.drawString(f, lbl, x, y, hovered ? 0xFFF5F3FF : 0xFFD8D0E8, false);
                String s = fmt.apply(v);
                int valCol = hovered ? lerpColor(col, 0xFFFFFF, 0.5f) : col;
                g.drawString(f, s, x + w - f.width(s), y, 0xFF000000 | valCol, false);

                fillRoundedRect(g, x, y + 13, w, 6, 3, 0xFF1A122B);
                fillRoundedRect(g, x, y + 13, fw, 6, 3, 0xFF000000 | col);
                int kx = Math.max(x, Math.min(x + w - 8, x + fw - 4));
                fillRoundedRect(g, kx, y + 11, 8, 10, 4, 0xFFF5F3FF);
            }
            boolean hit(double mx, double my) { return mx >= x && mx <= x + w && my >= y + 9 && my <= y + 23; }
            void update(double mx) { set.accept(min + (float) Math.max(0, Math.min(1, (mx - x) / w)) * (max - min)); }
        }

        record Toggle(int x, int y, int w, String lbl, Supplier<Boolean> getter, Consumer<Boolean> setter) {
            void render(GuiGraphics g, Font f, int col, double time, int mx, int my) {
                boolean on = getter.get();
                boolean hovered = hit(mx, my);
                int bg = on ? (hovered ? 0xFF281945 : 0xFF201438) : (hovered ? 0xFF1A112A : 0xFF140D21);
                fillRoundedRect(g, x, y, w, 22, 6, bg);

                fillRoundedRect(g, x + 7, y + 8, 6, 6, 3, on ? (0xFF000000 | col) : 0xFF3E3057);
                int tx = x + 17;
                g.drawString(f, lbl, tx, y + 7, on ? 0xFFF5F3FF : 0xFF8B7DA8, false);
            }
            boolean hit(double mx, double my) { return mx >= x && mx <= x + w && my >= y && my <= y + 22; }
        }
    }
}
