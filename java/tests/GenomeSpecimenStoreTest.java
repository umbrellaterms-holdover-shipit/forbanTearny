package tests;

import capabilities.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class GenomeSpecimenStoreTest {

    public static void main(String[] args) throws Exception {
        testRoundtrip();
        testMalformedJson();
        testVersionMismatch();
        testHashMismatch();
        testMissingParent();
        testInterruptedSave();
        System.out.println("All GenomeSpecimenStore tests passed.");
    }

    static void testRoundtrip() throws Exception {
        GenomeLineage lineage = new GenomeLineage(10);
        byte[] bytes1 = "root".getBytes(StandardCharsets.UTF_8);
        GenomeLineage.Specimen root = lineage.addRoot(bytes1, "source1", "recipe1", 42);
        GenomeLineage.Specimen child = lineage.branch("recipe2", 99);

        Path tmp = Files.createTempFile("store_roundtrip", ".json");
        try {
            GenomeSpecimenStore.save(lineage, tmp);
            GenomeLineage loaded = GenomeSpecimenStore.load(tmp);

            if (loaded.size() != 2) throw new AssertionError("size mismatch");
            List<GenomeLineage.Specimen> all = loaded.all();
            GenomeLineage.Specimen loadedRoot = all.get(0);
            GenomeLineage.Specimen loadedChild = all.get(1);

            if (!loadedRoot.id().equals(root.id())) throw new AssertionError("root id mismatch");
            if (!loadedChild.id().equals(child.id())) throw new AssertionError("child id mismatch");
            if (!Arrays.equals(loadedRoot.bytes(), root.bytes())) throw new AssertionError("root bytes mismatch");
            if (!Arrays.equals(loadedChild.bytes(), child.bytes())) throw new AssertionError("child bytes mismatch");
            if (!loadedRoot.parentIds().equals(root.parentIds())) throw new AssertionError("root parents mismatch");
            if (!loadedChild.parentIds().equals(child.parentIds())) throw new AssertionError("child parents mismatch");
            if (!loadedRoot.source().equals(root.source())) throw new AssertionError("root source mismatch");
            if (!loadedChild.source().equals(child.source())) throw new AssertionError("child source mismatch");
            if (!loadedRoot.recipe().equals(root.recipe())) throw new AssertionError("root recipe mismatch");
            if (!loadedChild.recipe().equals(child.recipe())) throw new AssertionError("child recipe mismatch");
            if (loadedRoot.seed() != root.seed()) throw new AssertionError("root seed mismatch");
            if (loadedChild.seed() != child.seed()) throw new AssertionError("child seed mismatch");

        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    static void testMalformedJson() throws Exception {
        Path tmp = Files.createTempFile("store_malformed", ".json");
        try {
            Files.writeString(tmp, "not json", StandardCharsets.UTF_8);
            try {
                GenomeSpecimenStore.load(tmp);
                throw new AssertionError("expected IOException for malformed JSON");
            } catch (IOException e) {
                // expected
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    static void testVersionMismatch() throws Exception {
        Path tmp = Files.createTempFile("store_version", ".json");
        try {
            Files.writeString(tmp, "{\"version\":\"2\",\"specimens\":[]}", StandardCharsets.UTF_8);
            try {
                GenomeSpecimenStore.load(tmp);
                throw new AssertionError("expected IOException for version mismatch");
            } catch (IOException e) {
                // expected
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    static void testHashMismatch() throws Exception {
        GenomeLineage lineage = new GenomeLineage(5);
        lineage.addRoot("data".getBytes(StandardCharsets.UTF_8), "src", "recipe", 1);

        Path tmp = Files.createTempFile("store_hash", ".json");
        try {
            GenomeSpecimenStore.save(lineage, tmp);
            String content = Files.readString(tmp, StandardCharsets.UTF_8);
            content = content.replace("\"recipe\"", "\"tampered\"");
            Files.writeString(tmp, content, StandardCharsets.UTF_8);
            try {
                GenomeSpecimenStore.load(tmp);
                throw new AssertionError("expected IOException for hash mismatch");
            } catch (IOException e) {
                // expected
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    static void testMissingParent() throws Exception {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("version", "1");
        List<Map<String, Object>> specimens = new ArrayList<>();
        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("id", "abc123");
        spec.put("bytesHex", "00ff");
        spec.put("bytesLength", 2);
        spec.put("parentIds", List.of("nonexistent"));
        spec.put("source", "");
        spec.put("recipe", "r1");
        spec.put("seed", 0);
        specimens.add(spec);
        root.put("specimens", specimens);

        Path tmp = Files.createTempFile("store_parent", ".json");
        try {
            Files.writeString(tmp, shared.Json.write(root), StandardCharsets.UTF_8);
            try {
                GenomeSpecimenStore.load(tmp);
                throw new AssertionError("expected IOException for missing parent");
            } catch (IOException e) {
                // expected
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    static void testInterruptedSave() throws Exception {
        Path tmp = Files.createTempFile("store_interrupted", ".json");
        try {
            Files.writeString(tmp, "{\"version\":\"1\",\"specimens\":[", StandardCharsets.UTF_8);
            try {
                GenomeSpecimenStore.load(tmp);
                throw new AssertionError("expected IOException for truncated file");
            } catch (IOException e) {
                // expected
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
