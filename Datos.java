package com.ejemplo.paises;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

/** Todo lo que se guarda con el mundo. */
public class Datos extends SavedData {
    public static final int MAX_MIEMBROS = 4;
    public static final int CHUNKS_POR_MIEMBRO = 16;
    private static final int[] COLORES = {0xE53935, 0x1E88E5, 0x43A047, 0xFDD835, 0x8E24AA, 0xFB8C00, 0x00ACC1, 0xD81B60};

    public static class Pais {
        public final String nombre;
        public final int color;
        public final Set<UUID> miembros = new LinkedHashSet<>();
        Pais(String nombre, int color) { this.nombre = nombre; this.color = color; }
        public String id() { return nombre.toLowerCase(Locale.ROOT); }
    }

    public final Map<String, Pais> paises = new LinkedHashMap<>();
    public final Map<Long, String> territorios = new HashMap<>();

    public static Datos get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(Datos::cargar, Datos::new, "paises");
    }

    public Pais crear(String nombre, UUID jugador) {
        int color = COLORES[paises.size() % COLORES.length];
        for (int c : COLORES) {
            if (paises.values().stream().noneMatch(p -> p.color == c)) { color = c; break; }
        }
        Pais p = new Pais(nombre, color);
        p.miembros.add(jugador);
        paises.put(p.id(), p);
        setDirty();
        return p;
    }

    public Pais paisDe(UUID jugador) {
        return paises.values().stream().filter(p -> p.miembros.contains(jugador)).findFirst().orElse(null);
    }

    public Pais duenio(long chunk) {
        String id = territorios.get(chunk);
        return id == null ? null : paises.get(id);
    }

    public int cantidadChunks(Pais p) {
        return (int) territorios.values().stream().filter(p.id()::equals).count();
    }

    public static long[] vecinos(long chunk) {
        int x = ChunkPos.getX(chunk), z = ChunkPos.getZ(chunk);
        return new long[]{ChunkPos.asLong(x + 1, z), ChunkPos.asLong(x - 1, z), ChunkPos.asLong(x, z + 1), ChunkPos.asLong(x, z - 1)};
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag lista = new ListTag();
        for (Pais p : paises.values()) {
            CompoundTag t = new CompoundTag();
            t.putString("nombre", p.nombre);
            t.putInt("color", p.color);
            ListTag miembros = new ListTag();
            for (UUID u : p.miembros) {
                CompoundTag m = new CompoundTag();
                m.putUUID("id", u);
                miembros.add(m);
            }
            t.put("miembros", miembros);
            lista.add(t);
        }
        tag.put("paises", lista);
        ListTag tierras = new ListTag();
        territorios.forEach((chunk, id) -> {
            CompoundTag t = new CompoundTag();
            t.putLong("chunk", chunk);
            t.putString("pais", id);
            tierras.add(t);
        });
        tag.put("territorios", tierras);
        return tag;
    }

    public static Datos cargar(CompoundTag tag) {
        Datos d = new Datos();
        for (Tag raw : tag.getList("paises", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            Pais p = new Pais(t.getString("nombre"), t.getInt("color"));
            for (Tag m : t.getList("miembros", Tag.TAG_COMPOUND)) p.miembros.add(((CompoundTag) m).getUUID("id"));
            d.paises.put(p.id(), p);
        }
        for (Tag raw : tag.getList("territorios", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            d.territorios.put(t.getLong("chunk"), t.getString("pais"));
        }
        return d;
    }
}
