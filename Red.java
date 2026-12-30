package com.ejemplo.paises;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import java.util.*;
import java.util.function.Supplier;

public class Red {
    public static final int RADIO = 12;
    public static final int LADO = RADIO * 2 + 1;
    private static final String V = "1";
    public static final SimpleChannel CANAL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation("paises", "main"), () -> V, V::equals, V::equals);

    public record PedirMapa() {}
    public record Mapa(List<String> nombres, int[] colores, int[] celdas) {}

    public static void registrar() {
        CANAL.registerMessage(0, PedirMapa.class, (m, b) -> {}, b -> new PedirMapa(), Red::alPedir,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CANAL.registerMessage(1, Mapa.class, Red::escribir, Red::leer, Red::alRecibir,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    public static void enviarMapa(ServerPlayer j) {
        Datos d = Datos.get(j.server);
        List<Datos.Pais> paises = new ArrayList<>(d.paises.values());
        int[] celdas = new int[LADO * LADO];
        ChunkPos centro = j.chunkPosition();
        boolean normal = j.level().dimension() == Level.OVERWORLD;
        for (int z = 0; z < LADO; z++) {
            for (int x = 0; x < LADO; x++) {
                Datos.Pais p = normal ? d.duenio(ChunkPos.asLong(centro.x + x - RADIO, centro.z + z - RADIO)) : null;
                celdas[z * LADO + x] = p == null ? -1 : paises.indexOf(p);
            }
        }
        Mapa mapa = new Mapa(paises.stream().map(p -> p.nombre).toList(),
                paises.stream().mapToInt(p -> p.color).toArray(), celdas);
        CANAL.send(PacketDistributor.PLAYER.with(() -> j), mapa);
    }

    private static void escribir(Mapa m, FriendlyByteBuf b) {
        b.writeVarInt(m.nombres.size());
        m.nombres.forEach(b::writeUtf);
        b.writeVarIntArray(m.colores);
        b.writeVarIntArray(m.celdas);
    }

    private static Mapa leer(FriendlyByteBuf b) {
        int n = b.readVarInt();
        List<String> nombres = new ArrayList<>();
        for (int i = 0; i < n; i++) nombres.add(b.readUtf());
        return new Mapa(nombres, b.readVarIntArray(), b.readVarIntArray());
    }

    private static void alPedir(PedirMapa m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer j = ctx.get().getSender();
            if (j != null) enviarMapa(j);
        });
        ctx.get().setPacketHandled(true);
    }

    private static void alRecibir(Mapa m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> Cliente.abrir(m)));
        ctx.get().setPacketHandled(true);
    }
}
