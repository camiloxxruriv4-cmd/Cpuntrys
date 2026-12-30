package com.ejemplo.paises;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import java.util.*;

public class Eventos {
    private static final int SEGUNDOS_CONQUISTA = 30;
    private static final int DURACION_GUERRA = 20 * 60 * 15; // 15 minutos en ticks

    private record Guerra(String a, String b, int fin) {
        boolean entre(String x, String y) { return (a.equals(x) && b.equals(y)) || (a.equals(y) && b.equals(x)); }
    }
    private static class Avance { String pais; int segundos; }

    private final List<Guerra> guerras = new ArrayList<>();
    private final Map<Long, Avance> avances = new HashMap<>();
    private final Map<UUID, String> zonaActual = new HashMap<>();

    // ---------- Comandos ----------

    @SubscribeEvent
    public void comandos(RegisterCommandsEvent e) {
        SuggestionProvider<CommandSourceStack> nombres = (c, b) -> SharedSuggestionProvider.suggest(
                Datos.get(c.getSource().getServer()).paises.values().stream().map(p -> p.nombre), b);
        e.getDispatcher().register(Commands.literal("pais")
            .then(Commands.literal("crear").then(Commands.argument("nombre", StringArgumentType.word())
                .executes(c -> crear(c.getSource(), StringArgumentType.getString(c, "nombre")))))
            .then(Commands.literal("unirse").then(Commands.argument("nombre", StringArgumentType.word()).suggests(nombres)
                .executes(c -> unirse(c.getSource(), StringArgumentType.getString(c, "nombre")))))
            .then(Commands.literal("salir").executes(c -> salir(c.getSource())))
            .then(Commands.literal("lista").executes(c -> lista(c.getSource())))
            .then(Commands.literal("reclamar").executes(c -> reclamar(c.getSource())))
            .then(Commands.literal("guerra").then(Commands.argument("nombre", StringArgumentType.word()).suggests(nombres)
                .executes(c -> guerra(c.getSource(), StringArgumentType.getString(c, "nombre")))))
            .then(Commands.literal("mapa").executes(c -> {
                Red.enviarMapa(c.getSource().getPlayerOrException());
                return 1;
            })));
    }

    private static int error(CommandSourceStack s, String texto) {
        s.sendFailure(Component.literal(texto));
        return 0;
    }

    private int crear(CommandSourceStack s, String nombre) throws CommandSyntaxException {
        ServerPlayer j = s.getPlayerOrException();
        Datos d = Datos.get(s.getServer());
        if (d.paisDe(j.getUUID()) != null) return error(s, "Ya estás en un país. Usa /pais salir");
        if (nombre.length() > 16) return error(s, "Máximo 16 letras");
        if (d.paises.containsKey(nombre.toLowerCase(Locale.ROOT))) return error(s, "Ese país ya existe");
        Datos.Pais p = d.crear(nombre, j.getUUID());
        anunciar(s.getServer(), j.getGameProfile().getName() + " fundó el país " + p.nombre, p.color);
        return 1;
    }

    private int unirse(CommandSourceStack s, String nombre) throws CommandSyntaxException {
        ServerPlayer j = s.getPlayerOrException();
        Datos d = Datos.get(s.getServer());
        Datos.Pais p = d.paises.get(nombre.toLowerCase(Locale.ROOT));
        if (d.paisDe(j.getUUID()) != null) return error(s, "Ya estás en un país. Usa /pais salir");
        if (p == null) return error(s, "Ese país no existe");
        if (p.miembros.size() >= Datos.MAX_MIEMBROS) return error(s, "Ese país está lleno (4 personas)");
        p.miembros.add(j.getUUID());
        d.setDirty();
        anunciar(s.getServer(), j.getGameProfile().getName() + " se unió a " + p.nombre, p.color);
        return 1;
    }

    private int salir(CommandSourceStack s) throws CommandSyntaxException {
        ServerPlayer j = s.getPlayerOrException();
        Datos d = Datos.get(s.getServer());
        Datos.Pais p = d.paisDe(j.getUUID());
        if (p == null) return error(s, "No estás en ningún país");
        if (guerras.stream().anyMatch(g -> g.a.equals(p.id()) || g.b.equals(p.id())))
            return error(s, "No puedes salir en plena guerra");
        p.miembros.remove(j.getUUID());
        anunciar(s.getServer(), j.getGameProfile().getName() + " salió de " + p.nombre, p.color);
        if (p.miembros.isEmpty()) {
            d.territorios.values().removeIf(p.id()::equals);
            d.paises.remove(p.id());
        }
        d.setDirty();
        return 1;
    }

    private int lista(CommandSourceStack s) {
        Datos d = Datos.get(s.getServer());
        if (d.paises.isEmpty()) return error(s, "Todavía no hay países");
        for (Datos.Pais p : d.paises.values()) {
            String linea = p.nombre + ": " + p.miembros.size() + "/4 personas, " + d.cantidadChunks(p) + " chunks";
            s.sendSuccess(() -> color(linea, p.color), false);
        }
        return 1;
    }

    private int reclamar(CommandSourceStack s) throws CommandSyntaxException {
        ServerPlayer j = s.getPlayerOrException();
        Datos d = Datos.get(s.getServer());
        Datos.Pais p = d.paisDe(j.getUUID());
        if (p == null) return error(s, "Primero crea o únete a un país");
        if (j.level().dimension() != Level.OVERWORLD) return error(s, "Solo se puede reclamar en el mundo normal");
        long chunk = j.chunkPosition().toLong();
        if (d.duenio(chunk) != null) return error(s, "Este territorio ya tiene dueño");
        int tiene = d.cantidadChunks(p);
        if (tiene >= p.miembros.size() * Datos.CHUNKS_POR_MIEMBRO) return error(s, "Llegaron al límite. Sumen gente");
        if (tiene > 0 && Arrays.stream(Datos.vecinos(chunk)).noneMatch(v -> d.duenio(v) == p))
            return error(s, "Tiene que estar pegado a tu territorio");
        d.territorios.put(chunk, p.id());
        d.setDirty();
        s.sendSuccess(() -> color("Territorio reclamado para " + p.nombre, p.color), false);
        return 1;
    }

    private int guerra(CommandSourceStack s, String nombre) throws CommandSyntaxException {
        ServerPlayer j = s.getPlayerOrException();
        MinecraftServer server = s.getServer();
        Datos d = Datos.get(server);
        Datos.Pais mio = d.paisDe(j.getUUID());
        Datos.Pais otro = d.paises.get(nombre.toLowerCase(Locale.ROOT));
        if (mio == null) return error(s, "No estás en ningún país");
        if (otro == null || otro == mio) return error(s, "País no válido");
        if (d.cantidadChunks(otro) == 0) return error(s, "Ese país no tiene territorio");
        if (!conectado(server, otro)) return error(s, "Nadie de ese país está conectado");
        if (enGuerra(mio.id(), otro.id())) return error(s, "Ya están en guerra");
        guerras.add(new Guerra(mio.id(), otro.id(), server.getTickCount() + DURACION_GUERRA));
        anunciar(server, "¡GUERRA! " + mio.nombre + " contra " + otro.nombre + " (15 minutos)", 0xFF5555);
        return 1;
    }

    // ---------- Utilidades ----------

    private boolean enGuerra(String a, String b) { return guerras.stream().anyMatch(g -> g.entre(a, b)); }

    private static boolean conectado(MinecraftServer server, Datos.Pais p) {
        return p.miembros.stream().anyMatch(u -> server.getPlayerList().getPlayer(u) != null);
    }

    private static MutableComponent color(String texto, int rgb) {
        return Component.literal(texto).withStyle(st -> st.withColor(rgb));
    }

    private static void anunciar(MinecraftServer server, String texto, int rgb) {
        server.getPlayerList().broadcastSystemMessage(color(texto, rgb), false);
    }

    // ---------- Eventos del juego ----------

    @SubscribeEvent
    public void alEntrar(PlayerEvent.PlayerLoggedInEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer j) || Datos.get(j.server).paisDe(j.getUUID()) != null) return;
        j.sendSystemMessage(Component.literal("¡Bienvenido! Elige tu camino:").withStyle(ChatFormatting.GOLD));
        j.sendSystemMessage(boton("[Crear un país]", "/pais crear "));
        j.sendSystemMessage(boton("[Unirme a un país]", "/pais unirse "));
    }

    private static Component boton(String texto, String comando) {
        return Component.literal(texto).withStyle(st -> st.withColor(ChatFormatting.GREEN)
                .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, comando)));
    }

    @SubscribeEvent
    public void alSalir(PlayerEvent.PlayerLoggedOutEvent e) { zonaActual.remove(e.getEntity().getUUID()); }

    @SubscribeEvent
    public void alApagar(ServerStoppedEvent e) {
        guerras.clear();
        avances.clear();
        zonaActual.clear();
    }

    @SubscribeEvent
    public void tick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        MinecraftServer server = e.getServer();
        int t = server.getTickCount();
        if (t % 10 == 0) avisarZonas(server);
        if (t % 20 == 0) {
            guerras.removeIf(g -> {
                if (t < g.fin) return false;
                anunciar(server, "Terminó la guerra entre " + g.a + " y " + g.b, 0xAAAAAA);
                return true;
            });
            conquistar(server);
        }
    }

    private void avisarZonas(MinecraftServer server) {
        Datos d = Datos.get(server);
        for (ServerPlayer j : server.getPlayerList().getPlayers()) {
            if (j.level().dimension() != Level.OVERWORLD) continue;
            Datos.Pais p = d.duenio(j.chunkPosition().toLong());
            String ahora = p == null ? "" : p.id();
            String antes = zonaActual.put(j.getUUID(), ahora);
            if (ahora.equals(antes) || (antes == null && p == null)) continue;
            j.connection.send(new ClientboundSetTitlesAnimationPacket(5, 40, 10));
            j.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(
                    p == null ? "Territorio sin conquistar" : "Entraste a su territorio")));
            j.connection.send(new ClientboundSetTitleTextPacket(
                    p == null ? color("Zona libre", 0xAAAAAA) : color(p.nombre, p.color)));
        }
    }

    private void conquistar(MinecraftServer server) {
        Datos d = Datos.get(server);
        Set<Long> atacados = new HashSet<>();
        for (ServerPlayer j : server.getPlayerList().getPlayers()) {
            if (j.level().dimension() != Level.OVERWORLD || !j.isAlive() || j.isSpectator()) continue;
            long chunk = j.chunkPosition().toLong();
            Datos.Pais atacante = d.paisDe(j.getUUID());
            Datos.Pais defensor = d.duenio(chunk);
            if (atacante == null || defensor == null || !enGuerra(atacante.id(), defensor.id())) continue;
            if (!conectado(server, defensor)) continue;
            // Solo se conquista desde los bordes
            if (Arrays.stream(Datos.vecinos(chunk)).allMatch(v -> d.duenio(v) == defensor)) {
                j.displayClientMessage(Component.literal("Conquista primero los bordes"), true);
                continue;
            }
            if (!atacados.add(chunk)) continue;
            Avance a = avances.computeIfAbsent(chunk, c -> new Avance());
            if (!atacante.id().equals(a.pais)) { a.pais = atacante.id(); a.segundos = 0; }
            boolean defendido = server.getPlayerList().getPlayers().stream().anyMatch(o ->
                    o.isAlive() && !o.isSpectator() && o.level().dimension() == Level.OVERWORLD
                    && o.chunkPosition().toLong() == chunk && defensor.miembros.contains(o.getUUID()));
            if (defendido) {
                j.displayClientMessage(Component.literal("¡Hay un defensor! Conquista en pausa"), true);
                continue;
            }
            a.segundos++;
            j.displayClientMessage(color("Conquistando " + a.segundos + "/" + SEGUNDOS_CONQUISTA, atacante.color), true);
            if (a.segundos < SEGUNDOS_CONQUISTA) continue;
            d.territorios.put(chunk, atacante.id());
            d.setDirty();
            atacados.remove(chunk);
            anunciar(server, atacante.nombre + " conquistó territorio de " + defensor.nombre, atacante.color);
            if (d.cantidadChunks(defensor) == 0) {
                anunciar(server, "¡" + atacante.nombre + " ganó la guerra contra " + defensor.nombre + "!", atacante.color);
                guerras.removeIf(g -> g.entre(atacante.id(), defensor.id()));
            }
        }
        avances.keySet().retainAll(atacados);
    }
}
