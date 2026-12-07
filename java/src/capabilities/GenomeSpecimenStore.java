package capabilities;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import shared.Json;

public final class GenomeSpecimenStore {

    private static final String VERSION = "1";

    private GenomeSpecimenStore() {}

    public static void save(GenomeLineage lineage, Path path) throws IOException {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("version", VERSION);
        List<Map<String, Object>> specimensList = new ArrayList<>();
        for (GenomeLineage.Specimen spec : lineage.all()) {
            Map<String, Object> sm = new LinkedHashMap<>();
            sm.put("id", spec.id());
            sm.put("bytesHex", HexFormat.of().formatHex(spec.bytes()));
            sm.put("bytesLength", spec.bytes().length);
            sm.put("parentIds", spec.parentIds());
            sm.put("source", spec.source() != null ? spec.source() : "");
            sm.put("recipe", spec.recipe());
            sm.put("seed", spec.seed());
            specimensList.add(sm);
        }
        root.put("specimens", specimensList);

        String json = Json.write(root);

        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        Files.writeString(tmp, json, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        try {
            Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public static GenomeLineage load(Path path) throws IOException {
        if (!Files.exists(path)) {
            throw new IOException("File not found: " + path);
        }
        String json = Files.readString(path, StandardCharsets.UTF_8);
        Object parsed;
        try {
            parsed = Json.read(json);
        } catch (IllegalArgumentException e) {
            throw new IOException("Malformed JSON: " + e.getMessage());
        }
        if (!(parsed instanceof Map<?,?> root)) {
            throw new IOException("Root must be a JSON object");
        }
        Map<String, Object> rootMap = (Map<String, Object>) parsed;

        String version = (String) rootMap.get("version");
        if (!VERSION.equals(version)) {
            throw new IOException("Unsupported version: " + version);
        }

        Object specimensObj = rootMap.get("specimens");
        if (!(specimensObj instanceof List<?> specimensList)) {
            throw new IOException("Missing or invalid 'specimens' array");
        }

        List<Map<String, Object>> specMaps = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (Object item : specimensList) {
            if (!(item instanceof Map<?,?> sm)) {
                throw new IOException("Each specimen must be a JSON object");
            }
            Map<String, Object> specMap = (Map<String, Object>) sm;
            String id = (String) specMap.get("id");
            if (id == null || id.isEmpty()) throw new IOException("Missing 'id'");
            if (!ids.add(id)) throw new IOException("Duplicate id: " + id);
            specMaps.add(specMap);
        }

        GenomeLineage lineage = new GenomeLineage(specMaps.size());
        for (Map<String, Object> sm : specMaps) {
            String id = (String) sm.get("id");
            String bytesHex = (String) sm.get("bytesHex");
            Object bytesLenObj = sm.get("bytesLength");
            if (bytesHex == null || bytesLenObj == null) {
                throw new IOException("Missing bytes data for specimen " + id);
            }
            int bytesLength;
            try {
                bytesLength = ((Number) bytesLenObj).intValue();
            } catch (ClassCastException e) {
                throw new IOException("bytesLength must be a number for " + id);
            }
            byte[] bytes;
            try {
                bytes = HexFormat.of().parseHex(bytesHex);
            } catch (IllegalArgumentException e) {
                throw new IOException("Invalid hex bytes for " + id);
            }
            if (bytes.length != bytesLength) {
                throw new IOException("Byte length mismatch for " + id + ": expected " + bytesLength + " got " + bytes.length);
            }

            Object parentIdsObj = sm.get("parentIds");
            List<String> parentIds;
            if (parentIdsObj instanceof List<?> pidList) {
                parentIds = new ArrayList<>();
                for (Object p : pidList) {
                    if (!(p instanceof String)) throw new IOException("parentId must be string for " + id);
                    String pid = (String) p;
                    if (!pid.isEmpty() && !ids.contains(pid)) {
                        throw new IOException("Parent id not found: " + pid + " for specimen " + id);
                    }
                    parentIds.add(pid);
                }
            } else {
                parentIds = Collections.emptyList();
            }

            String source = (String) sm.getOrDefault("source", null);
            if (source != null && source.isEmpty()) source = null;

            String recipe = (String) sm.get("recipe");
            if (recipe == null) throw new IOException("Missing recipe for " + id);

            int seed;
            try {
                seed = ((Number) sm.get("seed")).intValue();
            } catch (Exception e) {
                throw new IOException("Missing or invalid seed for " + id);
            }

            String computedId = GenomeLineage.Specimen.create(bytes, parentIds, source, recipe, seed).id();
            if (!computedId.equals(id)) {
                throw new IOException("Hash mismatch for specimen " + id + " (computed: " + computedId + ")");
            }

            lineage.addSpecimen(bytes, parentIds, source, recipe, seed);
        }

        return lineage;
    }
}
