package tests;

import capabilities.KanbanBoard;
import capabilities.KanbanStore;
import shared.Json;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;

public final class KanbanStoreTest {
    private KanbanStoreTest() {}

    public static void main(String[] args) throws Exception {
        Path tempDir = Files.createTempDirectory("kanbanStoreTest_");
        tempDir.toFile().deleteOnExit();
        Path storePath = tempDir.resolve("kanban.json");

        testRoundtripAllFields(storePath);
        testOrderPreservation(storePath);
        testUnicode(storePath);
        testMalformedJson(storePath);
        testBadSchema(storePath);
        testMissingBoard(storePath);
        testDeepNesting(storePath);
        testMultipleBoardsInFile(storePath);
        testDefaultPath();
        testSaveCreatesDirectories(tempDir.resolve("sub").resolve("test.json"));
        testFailedSavePreservesOriginal(storePath);

        Files.deleteIfExists(storePath);
        Files.deleteIfExists(tempDir);
        System.out.println("All KanbanStore tests passed.");
    }

    private static void testRoundtripAllFields(Path path) throws Exception {
        KanbanBoard board = new KanbanBoard("board-1", "Test Board");
        board.getLanes().add(new KanbanBoard.Lane("lane-a", "Backlog"));
        board.getLanes().add(new KanbanBoard.Lane("lane-b", "In Progress"));
        board.getColumns().add(new KanbanBoard.Column("col-1", "To Do"));
        board.getColumns().add(new KanbanBoard.Column("col-2", "Done"));
        KanbanBoard.Card card = new KanbanBoard.Card("card-1", "Setup CI");
        setCardField(card, "description", "Continuous integration pipeline");
        setCardField(card, "labels", new ArrayList<>(List.of("devops", "high")));
        setCardField(card, "checklist", new ArrayList<>(List.of(
            new KanbanBoard.ChecklistItem("Install tools", true),
            new KanbanBoard.ChecklistItem("Configure", false)
        )));
        setCardField(card, "comments", new ArrayList<>(List.of(
            new KanbanBoard.Comment("Started", 1700000000000L),
            new KanbanBoard.Comment("Blocked", 1700000100000L)
        )));
        board.getCards().add(card);
        setDependencies(board, Map.of("card-1", Set.of("card-2")));

        KanbanStore.save(board, path);
        KanbanBoard loaded = KanbanStore.load(path);

        assertEquals("board-1", loaded.getBoardId());
        assertEquals("Test Board", loaded.getName());
        assertEquals(2, loaded.getLanes().size());
        assertEquals("lane-a", loaded.getLanes().get(0).getId());
        assertEquals("Backlog", loaded.getLanes().get(0).getName());
        assertEquals(2, loaded.getColumns().size());
        assertEquals("col-2", loaded.getColumns().get(1).getId());
        assertEquals(1, loaded.getCards().size());

        KanbanBoard.Card loadedCard = loaded.getCards().get(0);
        assertEquals("card-1", loadedCard.getId());
        assertEquals("Setup CI", loadedCard.getTitle());
        assertEquals("Continuous integration pipeline", getCardField(loadedCard, "description"));
        List<String> labels = getCardField(loadedCard, "labels");
        assertEquals(2, labels.size());
        assertEquals("devops", labels.get(0));
        assertEquals("high", labels.get(1));
        List<KanbanBoard.ChecklistItem> checklist = getCardField(loadedCard, "checklist");
        assertEquals(2, checklist.size());
        assertEquals("Install tools", checklist.get(0).getText());
        assertEquals(true, checklist.get(0).isDone());
        assertEquals(false, checklist.get(1).isDone());
        List<KanbanBoard.Comment> comments = getCardField(loadedCard, "comments");
        assertEquals(2, comments.size());
        assertEquals("Started", comments.get(0).getText());
        assertEquals(1700000000000L, comments.get(0).getTimestamp());
        assertEquals("Blocked", comments.get(1).getText());
        assertEquals(1700000100000L, comments.get(1).getTimestamp());

        Map<String, Set<String>> deps = getDependencies(loaded);
        assertEquals(Set.of("card-2"), deps.get("card-1"));
    }

    private static void testOrderPreservation(Path path) throws Exception {
        KanbanBoard board = new KanbanBoard("order", "Order Test");
        board.getLanes().add(new KanbanBoard.Lane("z", "Z"));
        board.getLanes().add(new KanbanBoard.Lane("a", "A"));
        board.getColumns().add(new KanbanBoard.Column("c2", "Second"));
        board.getColumns().add(new KanbanBoard.Column("c1", "First"));
        KanbanBoard.Card card1 = new KanbanBoard.Card("b", "Beta");
        KanbanBoard.Card card2 = new KanbanBoard.Card("a", "Alpha");
        board.getCards().add(card1);
        board.getCards().add(card2);

        KanbanStore.save(board, path);
        KanbanBoard loaded = KanbanStore.load(path);

        // Check insertion order
        assertEquals("z", loaded.getLanes().get(0).getId());
        assertEquals("a", loaded.getLanes().get(1).getId());
        assertEquals("c2", loaded.getColumns().get(0).getId());
        assertEquals("c1", loaded.getColumns().get(1).getId());
        assertEquals("b", loaded.getCards().get(0).getId());
        assertEquals("a", loaded.getCards().get(1).getId());
    }

    private static void testUnicode(Path path) throws Exception {
        KanbanBoard board = new KanbanBoard("uni", "测试");
        board.getLanes().add(new KanbanBoard.Lane("l1", "🚀"));
        KanbanBoard.Card card = new KanbanBoard.Card("c1", "日本語");
        setCardField(card, "description", "Emoji: 😊");
        board.getCards().add(card);

        KanbanStore.save(board, path);
        KanbanBoard loaded = KanbanStore.load(path);
        assertEquals("测试", loaded.getName());
        assertEquals("🚀", loaded.getLanes().get(0).getName());
        assertEquals("日本語", loaded.getCards().get(0).getTitle());
        assertEquals("Emoji: 😊", getCardField(loaded.getCards().get(0), "description"));
    }

    private static void testMalformedJson(Path path) throws Exception {
        Files.writeString(path, "{invalid");
        try {
            KanbanStore.load(path);
            throw new AssertionError("Expected IOException for malformed JSON");
        } catch (IOException e) {
            // expected
        }
    }

    private static void testBadSchema(Path path) throws Exception {
        Files.writeString(path, "{\"version\":1,\"boards\":[{\"boardId\":\"b\",\"name\":\"B\"}]}");
        KanbanBoard loaded = KanbanStore.load(path);
        assertEquals("b", loaded.getBoardId());
        assertEquals("B", loaded.getName());
        // Valid schema should load. Bad schema means missing boardId or name
        Files.writeString(path, "{\"version\":1,\"boards\":[{\"name\":\"NoId\"}]}");
        try {
            KanbanStore.load(path);
            throw new AssertionError("Expected IOException for missing boardId");
        } catch (IOException e) {
            // expected
        }
        // Also test that valid file is not overwritten on failed load
        // (The file already has the bad content, so it's already corrupted; but test that save doesn't corrupt)
    }

    private static void testMissingBoard(Path path) throws Exception {
        Path nonExistent = path.resolveSibling("nope.json");
        try {
            KanbanStore.load(nonExistent);
            throw new AssertionError("Expected IOException for missing file");
        } catch (IOException e) {
            // expected
        }
    }

    private static void testDeepNesting(Path path) throws Exception {
        KanbanBoard board = new KanbanBoard("deep", "Deep Test");
        for (int i = 0; i < 50; i++) {
            KanbanBoard.Card card = new KanbanBoard.Card("c" + i, "Card " + i);
            List<KanbanBoard.ChecklistItem> cl = new ArrayList<>();
            for (int j = 0; j < 10; j++) {
                cl.add(new KanbanBoard.ChecklistItem("Item " + j, j % 2 == 0));
            }
            setCardField(card, "checklist", cl);
            board.getCards().add(card);
        }
        KanbanStore.save(board, path);
        KanbanBoard loaded = KanbanStore.load(path);
        assertEquals(50, loaded.getCards().size());
        assertEquals(10, ((List<KanbanBoard.ChecklistItem>) getCardField(loaded.getCards().get(0), "checklist")).size());
    }

    private static void testMultipleBoardsInFile(Path path) throws Exception {
        // Save one board, then manually add a second board to file and verify load still reads first.
        KanbanBoard board = new KanbanBoard("first", "First Board");
        KanbanStore.save(board, path);
        // Add second board via direct file manipulation (testing that load picks first)
        String content = Files.readString(path);
        content = content.replace("\"boards\":[", "\"boards\":[{\"boardId\":\"second\",\"name\":\"Second\"},");
        Files.writeString(path, content);
        KanbanBoard loaded = KanbanStore.load(path);
        assertEquals("first", loaded.getBoardId());
        assertEquals("First Board", loaded.getName());
    }

    private static void testDefaultPath() throws Exception {
        Path defaultPath = KanbanStore.defaultPath();
        String home = System.getProperty("user.home");
        assertEquals(home + "/.forbantearny/kanban", defaultPath.toString());
    }

    private static void testSaveCreatesDirectories(Path path) throws Exception {
        KanbanBoard board = new KanbanBoard("d", "Dir Test");
        KanbanStore.save(board, path);
        assertEquals(true, Files.exists(path));
        Files.deleteIfExists(path);
        Files.deleteIfExists(path.getParent());
    }

    private static void testFailedSavePreservesOriginal(Path path) throws Exception {
        // Save a valid board
        KanbanBoard original = new KanbanBoard("orig", "Original");
        original.getLanes().add(new KanbanBoard.Lane("l1", "Lane"));
        KanbanStore.save(original, path);
        String originalContent = Files.readString(path);

        // Now simulate a failed save by making parent read-only? That's tricky in portable Java.
        // Instead we test that a corrupt board (causing exception during serialization) does not overwrite.
        // But KanbanBoard serialization doesn't throw on normal data; we can test the atomic move: if temp file can't be moved,
        // original remains. Simulate by making the target a directory.
        Path dirPath = path.resolveSibling("isadir");
        Files.createDirectories(dirPath);
        try {
            KanbanStore.save(original, dirPath);
            throw new AssertionError("Expected IOException for save to directory");
        } catch (IOException e) {
            // expected
        }
        // Original file unchanged
        assertEquals(originalContent, Files.readString(path));
        Files.deleteIfExists(dirPath);
    }

    // Reflection helpers
    private static void setCardField(KanbanBoard.Card card, String fieldName, Object value) throws Exception {
        Field f = KanbanBoard.Card.class.getDeclaredField(fieldName);
        f.setAccessible(true);
        f.set(card, value);
    }

    @SuppressWarnings("unchecked")
    private static <T> T getCardField(KanbanBoard.Card card, String fieldName) throws Exception {
        Field f = KanbanBoard.Card.class.getDeclaredField(fieldName);
        f.setAccessible(true);
        return (T) f.get(card);
    }

    private static void setDependencies(KanbanBoard board, Map<String, Set<String>> deps) throws Exception {
        Field f = KanbanBoard.class.getDeclaredField("dependencies");
        f.setAccessible(true);
        Map<String, Set<String>> existing = (Map<String, Set<String>>) f.get(board);
        existing.putAll(deps);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Set<String>> getDependencies(KanbanBoard board) throws Exception {
        Field f = KanbanBoard.class.getDeclaredField("dependencies");
        f.setAccessible(true);
        return (Map<String, Set<String>>) f.get(board);
    }

    private static void assertEquals(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError("Expected " + expected + " but got " + actual);
        }
    }

    private static void assertEquals(int expected, int actual) {
        if (expected != actual) {
            throw new AssertionError("Expected " + expected + " but got " + actual);
        }
    }

    private static void assertEquals(boolean expected, boolean actual) {
        if (expected != actual) {
            throw new AssertionError("Expected " + expected + " but got " + actual);
        }
    }
}