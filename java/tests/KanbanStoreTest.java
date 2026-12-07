package tests;

import capabilities.KanbanBoard;
import capabilities.KanbanStore;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/**
 * KanbanStoreTest – verifies roundtrip persistence via public API only.
 *
 * Uses KanbanBoard.createLane/createColumn/createCard (with all fields) and
 * board.addDependency/board.moveCard for placement.  No direct Card mutators
 * (they are not public).  Dependencies verified via board.getDependencies.
 * Placement verified via board.getCardLocation and board.getCardsInCell.
 */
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
        board.createLane("lane-a", "Backlog");
        board.createLane("lane-b", "In Progress");
        board.createColumn("col-1", "To Do");
        board.createColumn("col-2", "Done");

        // Create dependency target first
        board.createCard("card-2", "Dependency target");

        // Build card-1 with all fields
        List<KanbanBoard.ChecklistItem> checklist = new ArrayList<>();
        checklist.add(new KanbanBoard.ChecklistItem("Install tools", true));
        checklist.add(new KanbanBoard.ChecklistItem("Configure", false));

        List<KanbanBoard.Comment> comments = new ArrayList<>();
        comments.add(new KanbanBoard.Comment("Started", 1700000000000L));
        comments.add(new KanbanBoard.Comment("Blocked", 1700000100000L));

        List<String> labels = new ArrayList<>();
        labels.add("devops");
        labels.add("high");

        board.createCard("card-1", "Setup CI",
                "Continuous integration pipeline",
                labels, checklist, comments);

        // Add dependency
        board.addDependency("card-1", "card-2");

        // Place card-1 in lane-a, col-1 at index 0
        board.moveCard("card-1", "lane-a", "col-1", 0);

        KanbanStore.save(board, path);
        KanbanBoard loaded = KanbanStore.load(path);

        assertEquals("board-1", loaded.getBoardId());
        assertEquals("Test Board", loaded.getName());
        assertEquals(2, loaded.getLanes().size());
        assertEquals("lane-a", loaded.getLanes().get(0).getId());
        assertEquals("Backlog", loaded.getLanes().get(0).getName());
        assertEquals(2, loaded.getColumns().size());
        assertEquals("col-2", loaded.getColumns().get(1).getId());
        assertEquals(2, loaded.getCards().size());

        // Locate cards by id (order may vary)
        KanbanBoard.Card card1 = null;
        KanbanBoard.Card card2 = null;
        for (KanbanBoard.Card c : loaded.getCards()) {
            if (c.getId().equals("card-1")) card1 = c;
            if (c.getId().equals("card-2")) card2 = c;
        }
        if (card1 == null || card2 == null) throw new AssertionError("Missing cards");

        assertEquals("Setup CI", card1.getTitle());
        assertEquals("Continuous integration pipeline", card1.getDescription());
        List<String> loadedLabels = card1.getLabels();
        assertEquals(2, loadedLabels.size());
        assertEquals("devops", loadedLabels.get(0));
        assertEquals("high", loadedLabels.get(1));
        List<KanbanBoard.ChecklistItem> loadedChecklist = card1.getChecklist();
        assertEquals(2, loadedChecklist.size());
        assertEquals("Install tools", loadedChecklist.get(0).getText());
        assertEquals(true, loadedChecklist.get(0).isDone());
        assertEquals(false, loadedChecklist.get(1).isDone());
        List<KanbanBoard.Comment> loadedComments = card1.getComments();
        assertEquals(2, loadedComments.size());
        assertEquals("Started", loadedComments.get(0).getText());
        assertEquals(1700000000000L, loadedComments.get(0).getTimestamp());
        assertEquals("Blocked", loadedComments.get(1).getText());
        assertEquals(1700000100000L, loadedComments.get(1).getTimestamp());

        // Verify dependencies
        Set<String> deps = loaded.getDependencies("card-1");
        assertEquals(1, deps.size());
        assertEquals(true, deps.contains("card-2"));

        // Verify placement
        KanbanBoard.CardLocation loc = loaded.getCardLocation("card-1");
        if (loc == null) throw new AssertionError("Card-1 not placed");
        assertEquals("lane-a", loc.getLaneId());
        assertEquals("col-1", loc.getColumnId());
        List<String> cell = loaded.getCardsInCell("lane-a", "col-1");
        assertEquals(1, cell.size());
        assertEquals("card-1", cell.get(0));
    }

    private static void testOrderPreservation(Path path) throws Exception {
        KanbanBoard board = new KanbanBoard("order", "Order Test");
        board.createLane("z", "Z");
        board.createLane("a", "A");
        board.createColumn("c2", "Second");
        board.createColumn("c1", "First");
        board.createCard("b", "Beta");
        board.createCard("a", "Alpha");

        KanbanStore.save(board, path);
        KanbanBoard loaded = KanbanStore.load(path);

        assertEquals("z", loaded.getLanes().get(0).getId());
        assertEquals("a", loaded.getLanes().get(1).getId());
        assertEquals("c2", loaded.getColumns().get(0).getId());
        assertEquals("c1", loaded.getColumns().get(1).getId());
        assertEquals("b", loaded.getCards().get(0).getId());
        assertEquals("a", loaded.getCards().get(1).getId());
    }

    private static void testUnicode(Path path) throws Exception {
        KanbanBoard board = new KanbanBoard("uni", "测试");
        board.createLane("l1", "🚀");
        board.createCard("c1", "日本語", "Emoji: 😊",
                List.of(), List.of(), List.of());

        KanbanStore.save(board, path);
        KanbanBoard loaded = KanbanStore.load(path);
        assertEquals("测试", loaded.getName());
        assertEquals("🚀", loaded.getLanes().get(0).getName());
        assertEquals("日本語", loaded.getCards().get(0).getTitle());
        assertEquals("Emoji: 😊", loaded.getCards().get(0).getDescription());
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
        // Valid schema
        Files.writeString(path, "{\"version\":1,\"boards\":[{\"boardId\":\"b\",\"name\":\"B\"}]}");
        KanbanBoard loaded = KanbanStore.load(path);
        assertEquals("b", loaded.getBoardId());
        assertEquals("B", loaded.getName());
        // Missing boardId
        Files.writeString(path, "{\"version\":1,\"boards\":[{\"name\":\"NoId\"}]}");
        try {
            KanbanStore.load(path);
            throw new AssertionError("Expected IOException for missing boardId");
        } catch (IOException e) {
            // expected
        }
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
            List<KanbanBoard.ChecklistItem> checklist = new ArrayList<>();
            for (int j = 0; j < 10; j++) {
                checklist.add(new KanbanBoard.ChecklistItem("Item " + j, j % 2 == 0));
            }
            board.createCard("c" + i, "Card " + i, "",
                    List.of(), checklist, List.of());
        }
        KanbanStore.save(board, path);
        KanbanBoard loaded = KanbanStore.load(path);
        assertEquals(50, loaded.getCards().size());
        assertEquals(10, loaded.getCards().get(0).getChecklist().size());
    }

    private static void testMultipleBoardsInFile(Path path) throws Exception {
        KanbanBoard board = new KanbanBoard("first", "First Board");
        KanbanStore.save(board, path);
        // Add second board via direct file manipulation
        String content = Files.readString(path);
        content = content.replace("\"boards\":[",
                "\"boards\":[{\"boardId\":\"second\",\"name\":\"Second\"},");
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
        KanbanBoard original = new KanbanBoard("orig", "Original");
        original.createLane("l1", "Lane");
        KanbanStore.save(original, path);
        String originalContent = Files.readString(path);

        // Simulate failed save by making target a directory
        Path dirPath = path.resolveSibling("isadir");
        Files.createDirectories(dirPath);
        try {
            KanbanStore.save(original, dirPath);
            throw new AssertionError("Expected IOException for save to directory");
        } catch (IOException e) {
            // expected
        }
        assertEquals(originalContent, Files.readString(path));
        Files.deleteIfExists(dirPath);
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