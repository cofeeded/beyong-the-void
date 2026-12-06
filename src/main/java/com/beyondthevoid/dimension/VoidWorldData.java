package com.beyondthevoid.dimension;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import com.beyondthevoid.worldgen.RealityStyles;
import com.beyondthevoid.worldgen.RealityComposition;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

public class VoidWorldData extends SavedData {
    public static final String DATA_NAME = "beyondthevoid_worlds";
    private final Map<Integer, Entry> worlds = new LinkedHashMap<>();
    private int nextId = 1;

    public static class Entry {
        public final int id;
        public String name;
        public final long seed;
        /** Stable visual/architectural style selected from this world seed. */
        public final int styleId;
        /** Legacy marker retained for reading old save files. */
        public boolean generated;
        /** Whether the starter structure has been generated in this world's private dimension. */
        public boolean dimensionCreated;
        /** High-level macro layout, independent from the material/geometry style. */
        public final int compositionId;
        /** Landmark architecture selected once for landmark-layout worlds. */
        public final int landmarkTypeId;

        public Entry(int id, String name, long seed) {
            this(id, name, seed, false, RealityStyles.chooseForSeed(seed),
                    RealityComposition.chooseForSeed(seed), RealityComposition.chooseLandmarkType(seed));
        }

        public Entry(int id, String name, long seed, boolean generated) {
            this(id, name, seed, generated, RealityStyles.chooseForSeed(seed),
                    RealityComposition.chooseForSeed(seed), RealityComposition.chooseLandmarkType(seed));
        }

        public Entry(int id, String name, long seed, boolean generated, int styleId) {
            this(id, name, seed, generated, styleId,
                    RealityComposition.chooseForSeed(seed), RealityComposition.chooseLandmarkType(seed));
        }

        public Entry(int id, String name, long seed, boolean generated, int styleId,
                     int compositionId, int landmarkTypeId) {
            this.id = id;
            this.name = name;
            this.seed = seed;
            this.generated = generated;
            this.dimensionCreated = false;
            this.styleId = Math.floorMod(styleId, RealityStyles.size());
            this.compositionId = compositionId == RealityComposition.DISTANT_LANDMARK
                    ? RealityComposition.DISTANT_LANDMARK : RealityComposition.DISTRIBUTED;
            this.landmarkTypeId = Math.floorMod(landmarkTypeId, 4);
        }
    }

    public static VoidWorldData get(ServerLevel overworld) {
        return overworld.getDataStorage().computeIfAbsent(
                VoidWorldData::load, VoidWorldData::new, DATA_NAME);
    }

    public Entry create(String name, long seed) {
        int id = nextId++;
        Entry entry = new Entry(id, name == null || name.isBlank() ? "World-" + id : name, seed);
        worlds.put(id, entry);
        setDirty();
        return entry;
    }

    public Entry createLandmark(String name, long seed) {
        return createLandmark(name, seed, RealityComposition.chooseLandmarkType(seed));
    }

    public Entry createLandmark(String name, long seed, int landmarkTypeId) {
        int id = nextId++;
        Entry entry = new Entry(id, name == null || name.isBlank() ? "Landmark-" + id : name,
                seed, false, RealityStyles.chooseForSeed(seed), RealityComposition.DISTANT_LANDMARK,
                Math.floorMod(landmarkTypeId, 4));
        worlds.put(id, entry);
        setDirty();
        return entry;
    }

    public Entry getWorld(int id) {
        return worlds.get(id);
    }

    public Collection<Entry> all() {
        return worlds.values();
    }

    public void markDimensionCreated(int id) {
        Entry entry = worlds.get(id);
        if (entry != null && !entry.dimensionCreated) {
            entry.dimensionCreated = true;
            setDirty();
        }
    }

    public boolean rename(int id, String name) {
        Entry entry = worlds.get(id);
        if (entry == null || name == null || name.isBlank()) return false;
        entry.name = name;
        setDirty();
        return true;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putInt("NextId", nextId);
        ListTag list = new ListTag();
        for (Entry entry : worlds.values()) {
            CompoundTag item = new CompoundTag();
            item.putInt("Id", entry.id);
            item.putString("Name", entry.name);
            item.putLong("Seed", entry.seed);
            item.putInt("StyleId", entry.styleId);
            item.putInt("CompositionId", entry.compositionId);
            item.putInt("LandmarkTypeId", entry.landmarkTypeId);
            item.putBoolean("Generated", entry.generated);
            item.putBoolean("DimensionCreated", entry.dimensionCreated);
            list.add(item);
        }
        tag.put("Worlds", list);
        return tag;
    }

    public static VoidWorldData load(CompoundTag tag) {
        VoidWorldData data = new VoidWorldData();
        data.nextId = Math.max(1, tag.getInt("NextId"));
        ListTag list = tag.getList("Worlds", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag item = list.getCompound(i);
            int id = item.getInt("Id");
            long seed = item.getLong("Seed");
            // Old Alpha 5/6 saves did not store StyleId. Derive it deterministically
            // from the existing seed so those worlds keep one stable identity.
            int styleId = item.contains("StyleId", Tag.TAG_INT)
                    ? item.getInt("StyleId") : RealityStyles.chooseForSeed(seed);
            // Legacy worlds keep the old distributed layout. A new macro layout is
            // assigned only to worlds created after this field was introduced.
            int compositionId = item.contains("CompositionId", Tag.TAG_INT)
                    ? item.getInt("CompositionId") : RealityComposition.DISTRIBUTED;
            int landmarkTypeId = item.contains("LandmarkTypeId", Tag.TAG_INT)
                    ? item.getInt("LandmarkTypeId") : RealityComposition.chooseLandmarkType(seed);
            Entry entry = new Entry(id, item.getString("Name"), seed,
                    item.getBoolean("Generated"), styleId, compositionId, landmarkTypeId);
            // Old entries have no private dimension yet. Their old shared terrain is preserved.
            entry.dimensionCreated = item.getBoolean("DimensionCreated");
            data.worlds.put(id, entry);
        }
        if (!data.worlds.isEmpty()) {
            data.nextId = Math.max(data.nextId,
                    data.worlds.keySet().stream().mapToInt(Integer::intValue).max().orElse(0) + 1);
        }
        return data;
    }
}
