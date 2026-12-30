package com.ejemplo.paises;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;

@Mod("paises")
public class PaisesMod {
    public PaisesMod() {
        Red.registrar();
        MinecraftForge.EVENT_BUS.register(new Eventos());
    }
}
