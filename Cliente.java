package com.ejemplo.paises;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

public class Cliente {
    static final KeyMapping TECLA = new KeyMapping("key.paises.mapa", GLFW.GLFW_KEY_M, "key.categories.paises");

    public static void abrir(Red.Mapa mapa) {
        Minecraft.getInstance().setScreen(new PantallaMapa(mapa));
    }

    @Mod.EventBusSubscriber(modid = "paises", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static class Registro {
        @SubscribeEvent
        public static void teclas(RegisterKeyMappingsEvent e) { e.register(TECLA); }
    }

    @Mod.EventBusSubscriber(modid = "paises", value = Dist.CLIENT)
    public static class Teclado {
        @SubscribeEvent
        public static void tick(TickEvent.ClientTickEvent e) {
            if (e.phase != TickEvent.Phase.END) return;
            while (TECLA.consumeClick()) {
                if (Minecraft.getInstance().player != null) Red.CANAL.sendToServer(new Red.PedirMapa());
            }
        }
    }

    static class PantallaMapa extends Screen {
        private final Red.Mapa mapa;

        PantallaMapa(Red.Mapa mapa) {
            super(Component.literal("Mapa de países (norte arriba)"));
            this.mapa = mapa;
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float delta) {
            renderBackground(g);
            int lado = Red.LADO;
            int t = Math.max(3, Math.min(width - 20, height - 50) / lado);
            int x0 = (width - t * lado) / 2, y0 = 30;
            String hover = null;
            for (int z = 0; z < lado; z++) {
                for (int x = 0; x < lado; x++) {
                    int i = mapa.celdas()[z * lado + x];
                    int px = x0 + x * t, py = y0 + z * t;
                    g.fill(px, py, px + t - 1, py + t - 1, 0xFF000000 | (i < 0 ? 0x3A3A3A : mapa.colores()[i]));
                    if (mx >= px && mx < px + t && my >= py && my < py + t)
                        hover = i < 0 ? "Sin conquistar" : mapa.nombres().get(i);
                }
            }
            int c = x0 + Red.RADIO * t;
            g.fill(c + 1, y0 + Red.RADIO * t + 1, c + t - 2, y0 + Red.RADIO * t + t - 2, 0xFFFFFFFF);
            g.drawCenteredString(font, title, width / 2, 12, 0xFFFFFF);
            for (int i = 0; i < mapa.nombres().size(); i++)
                g.drawString(font, mapa.nombres().get(i), 6, 30 + i * 11, mapa.colores()[i]);
            if (hover != null) g.renderTooltip(font, Component.literal(hover), mx, my);
            super.render(g, mx, my, delta);
        }

        @Override
        public boolean isPauseScreen() { return false; }
    }
}
