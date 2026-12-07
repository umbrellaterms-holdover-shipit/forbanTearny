package tests;

import capabilities.KanbanBoard;
import capabilities.KanbanBoard.Lane;
import capabilities.KanbanBoard.Column;
import capabilities.KanbanBoard.Card;
import capabilities.KanbanBoard.ChecklistItem;
import capabilities.KanbanBoard.Comment;
import capabilities.KanbanBoard.CardLocation;
import capabilities.KanbanBoard.KanbanBoardSnapshot;

import java.util.*;

/**
 * Comprehensive tests for the KanbanBoard model.
 * All tests use plain assertions and run via main().
 */
public class KanbanBoardTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {
        testBasicCreation();
        testDefaultBoardFactory();
        testLaneManagement();
        testColumnManagement();
        testCardCreationAndDeletion();
        testCardFieldMutations();
        testCardMoveAndReorder();
        testDependencies();
        testCycleDetection();
        testSnapshotIsolation();
        testEdgeCases();

        System.out.println("\n=== Results ===");
        System.out.println("Passed: " + passed);
        System.out.println("Failed: " + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    // ---------- Test runners ----------

    private static void testBasicCreation() {
        System.out.print("testBasicCreation... ");
        try {
            KanbanBoard board = new KanbanBoard("b1", "Test");
            assertEqual("b1", board.getBoardId(), "Board ID");
            assertEqual("Test", board.getName(), "Board name");
            assertTrue(board.getLanes().isEmpty(), "Initially no lanes");
            assertTrue(board.getColumns().isEmpty(), "Initially no columns");
            assertTrue(board.getCards().isEmpty(), "Initially no cards");
            passed++;
            System.out.println("OK");
        } catch (AssertionError e) {
            failed++;
            System.out.println("FAIL: " + e.getMessage());
        }
    }

    private static void testDefaultBoardFactory() {
        System.out.print("testDefaultBoardFactory... ");
        try {
            KanbanBoard board = KanbanBoard.createDefaultBoard("default");
            assertEqual("default", board.getBoardId(), "Board ID");
            assertEqual("Default Board", board.getName(), "Board name");
            assertEqual(5, board.getLanes().size(), "Number of lanes");
            assertEqual(3, board.getColumns().size(), "Number of columns");

            // Check lane IDs
            Set<String> laneIds = new HashSet<>();
            for (Lane l : board.getLanes()) laneIds.add(l.getId());
            assertTrue(laneIds.contains("backlog"), "Contains backlog lane");
            assertTrue(laneIds.contains("ready"), "Contains ready lane");
            assertTrue(laneIds.contains("in_progress"), "Contains in_progress lane");
            assertTrue(laneIds.contains("done"), "Contains done lane");
            assertTrue(laneIds.contains("general"), "Contains general lane");

            // Check column IDs
            Set<String> colIds = new HashSet<>();
            for (Column c : board.getColumns()) colIds.add(c.getId());
            assertTrue(colIds.contains("todo"), "Contains todo column");
            assertTrue(colIds.contains("doing"), "Contains doing column");
            assertTrue(colIds.contains("done_col"), "Contains done_col column");

            // All cells should be empty
            for (String lid : laneIds) {
                for (String cid : colIds) {
                    assertTrue(board.getCardsInCell(lid, cid).isEmpty(),
                            "Cell " + lid + "/" + cid + " should be empty");
                }
            }
            passed++;
            System.out.println("OK");
        } catch (AssertionError e) {
            failed++;
            System.out.println("FAIL: " + e.getMessage());
        }
    }

    private static void testLaneManagement() {
        System.out.print("testLaneManagement... ");
        try {
            KanbanBoard board = new KanbanBoard("b2", "Lane Test");
            board.createLane("lane1", "Lane One");
            board.createLane("lane2", "Lane Two");
            assertEqual(2, board.getLanes().size(), "Lane count after creation");

            // Rename
            board.renameLane("lane1", "Lane One Renamed");
            assertEqual("Lane One Renamed", board.getLanes().get(0).getName(), "Lane renamed");

            // Delete lane with cards requires destination
            board.createColumn("col1", "Col1");
            board.createCard("c1", "Card1");
            board.moveCard("c1", "lane1", "col1", 0);
            try {
                board.deleteLane("lane1", null);
                throw new AssertionError("Should have thrown on deleting occupied lane without destination");
            } catch (IllegalStateException e) {
                // expected
            }
            // Move card to lane2 then delete lane1
            board.moveCard("c1", "lane2", "col1", 0);
            board.deleteLane("lane1", "lane2");
            assertEqual(1, board.getLanes().size(), "Lane count after deletion");
            assertEqual("lane2", board.getLanes().get(0).getId(), "Remaining lane");

            // Delete empty lane without destination
            board.createLane("lane3", "Lane Three");
            board.deleteLane("lane3", null);
            assertEqual(1, board.getLanes().size(), "Lane count after deleting empty lane");

            passed++;
            System.out.println("OK");
        } catch (AssertionError e) {
            failed++;
            System.out.println("FAIL: " + e.getMessage());
        }
    }

    private static void testColumnManagement() {
        System.out.print("testColumnManagement... ");
        try {
            KanbanBoard board = new KanbanBoard("b3", "Column Test");
            board.createLane("lane1", "Lane1");
            board.createColumn("col1", "Column One");
            board.createColumn("col2", "Column Two");
            assertEqual(2, board.getColumns().size(), "Column count after creation");

            // Rename
            board.renameColumn("col1", "Column One Renamed");
            assertEqual("Column One Renamed", board.getColumns().get(0).getName(), "Column renamed");

            // Delete column with cards requires destination
            board.createCard("c1", "Card1");
            board.moveCard("c1", "lane1", "col1", 0);
            try {
                board.deleteColumn("col1", null);
                throw new AssertionError("Should have thrown on deleting occupied column without destination");
            } catch (IllegalStateException e) {
                // expected
            }
            // Move card to col2 then delete col1
            board.moveCard("c1", "lane1", "col2", 0);
            board.deleteColumn("col1", "col2");
            assertEqual(1, board.getColumns().size(), "Column count after deletion");
            assertEqual("col2", board.getColumns().get(0).getId(), "Remaining column");

            // Delete empty column without destination
            board.createColumn("col3", "Column Three");
            board.deleteColumn("col3", null);
            assertEqual(1, board.getColumns().size(), "Column count after deleting empty column");

            passed++;
            System.out.println("OK");
        } catch (AssertionError e) {
            failed++;
            System.out.println("FAIL: " + e.getMessage());
        }
    }

    private static void testCardCreationAndDeletion() {
        System.out.print("testCardCreationAndDeletion... ");
        try {
            KanbanBoard board = new KanbanBoard("b4", "Card Test");
            board.createLane("lane1", "Lane1");
            board.createColumn("col1", "Col1");

            // Create card with minimal args
            board.createCard("c1", "Card One");
            assertEqual(1, board.getCards().size(), "Card count after creation");
            assertEqual("c1", board.getCards().get(0).getId(), "Card ID");
            assertEqual("Card One", board.getCards().get(0).getTitle(), "Card title");

            // Create card with full args
            List<String> labels = Arrays.asList("bug", "urgent");
            List<ChecklistItem> checklist = new ArrayList<>();
            checklist.add(new ChecklistItem("step1", false));
            List<Comment> comments = new ArrayList<>();
            comments.add(new Comment("note", 1000L));
            board.createCard("c2", "Card Two", "Description", labels, checklist, comments);
            Card c2 = board.getCards().stream().filter(c -> c.getId().equals("c2")).findFirst().orElse(null);
            assertNotNull(c2, "Card c2 exists");
            assertEqual("Description", c2.getDescription(), "Description");
            assertEqual(labels, c2.getLabels(), "Labels");
            assertEqual(1, c2.getChecklist().size(), "Checklist size");
            assertEqual("step1", c2.getChecklist().get(0).getText(), "Checklist text");
            assertEqual(1, c2.getComments().size(), "Comments size");

            // Delete card
            board.deleteCard("c1");
            assertEqual(1, board.getCards().size(), "Card count after deletion");
            assertNull(board.getCardLocation("c1"), "Location of deleted card should be null");

            // Deleting card removes dependency references
            board.createCard("c3", "Card Three");
            board.createCard("c4", "Card Four");
            board.addDependency("c3", "c4");
            board.deleteCard("c4");
            assertTrue(board.getDependencies("c3").isEmpty(), "Dependency removed after deleting target");

            passed++;
            System.out.println("OK");
        } catch (AssertionError e) {
            failed++;
            System.out.println("FAIL: " + e.getMessage());
        }
    }

    private static void testCardFieldMutations() {
        System.out.print("testCardFieldMutations... ");
        try {
            KanbanBoard board = new KanbanBoard("b5", "Field Test");
            board.createCard("c1", "Initial Title");

            // Title
            board.setCardTitle("c1", "Updated Title");
            assertEqual("Updated Title", board.getCards().get(0).getTitle(), "Title updated");

            // Description
            board.setCardDescription("c1", "New description");
            assertEqual("New description", board.getCards().get(0).getDescription(), "Description updated");

            // Labels
            board.addLabel("c1", "important");
            board.addLabel("c1", "urgent");
            assertEqual(2, board.getCards().get(0).getLabels().size(), "Label count after add");
            board.removeLabel("c1", "urgent");
            assertEqual(1, board.getCards().get(0).getLabels().size(), "Label count after remove");
            assertEqual("important", board.getCards().get(0).getLabels().get(0), "Remaining label");

            // Checklist
            board.addChecklistItem("c1", "Task 1");
            board.addChecklistItem("c1", "Task 2");
            assertEqual(2, board.getCards().get(0).getChecklist().size(), "Checklist size after add");
            board.toggleChecklistItem("c1", 0);
            assertTrue(board.getCards().get(0).getChecklist().get(0).isDone(), "First item done");
            board.removeChecklistItem("c1", 1);
            assertEqual(1, board.getCards().get(0).getChecklist().size(), "Checklist size after remove");

            // Comments
            board.addComment("c1", "First comment", 2000L);
            board.addComment("c1", "Second comment", 3000L);
            assertEqual(2, board.getCards().get(0).getComments().size(), "Comment count after add");
            board.removeComment("c1", 0);
            assertEqual(1, board.getCards().get(0).getComments().size(), "Comment count after remove");
            assertEqual("Second comment", board.getCards().get(0).getComments().get(0).getText(), "Remaining comment");

            passed++;
            System.out.println("OK");
        } catch (AssertionError e) {
            failed++;
            System.out.println("FAIL: " + e.getMessage());
        }
    }

    private static void testCardMoveAndReorder() {
        System.out.print("testCardMoveAndReorder... ");
        try {
            KanbanBoard board = new KanbanBoard("b6", "Move Test");
            board.createLane("lane1", "Lane1");
            board.createLane("lane2", "Lane2");
            board.createColumn("col1", "Col1");
            board.createColumn("col2", "Col2");

            board.createCard("c1", "Card1");
            board.createCard("c2", "Card2");
            board.createCard("c3", "Card3");

            // Place cards in lane1/col1
            board.moveCard("c1", "lane1", "col1", 0);
            board.moveCard("c2", "lane1", "col1", 1);
            board.moveCard("c3", "lane1", "col1", 2);
            assertEqual(Arrays.asList("c1", "c2", "c3"), board.getCardsInCell("lane1", "col1"), "Order after placement");

            // Move c2 to lane2/col1
            board.moveCard("c2", "lane2", "col1", 0);
            assertEqual(Arrays.asList("c1", "c3"), board.getCardsInCell("lane1", "col1"), "After moving c2 out");
            assertEqual(Arrays.asList("c2"), board.getCardsInCell("lane2", "col1"), "c2 in new lane");

            // Reorder within same cell
            board.reorderCard("c3", 0);
            assertEqual(Arrays.asList("c3", "c1"), board.getCardsInCell("lane1", "col1"), "After reorder");

            // Move to different column
            board.moveCard("c1", "lane1", "col2", 0);
            assertEqual(Arrays.asList("c3"), board.getCardsInCell("lane1", "col1"), "After moving c1 to col2");
            assertEqual(Arrays.asList("c1"), board.getCardsInCell("lane1", "col2"), "c1 in col2");

            // Verify card locations
            CardLocation loc = board.getCardLocation("c1");
            assertEqual("lane1", loc.getLaneId(), "c1 lane");
            assertEqual("col2", loc.getColumnId(), "c1 column");
            assertEqual(0, loc.getIndex(), "c1 index");

            passed++;
            System.out.println("OK");
        } catch (AssertionError e) {
            failed++;
            System.out.println("FAIL: " + e.getMessage());
        }
    }

    private static void testDependencies() {
        System.out.print("testDependencies... ");
        try {
            KanbanBoard board = new KanbanBoard("b7", "Dep Test");
            board.createCard("c1", "Card1");
            board.createCard("c2", "Card2");
            board.createCard("c3", "Card3");

            // Add dependencies
            board.addDependency("c1", "c2");
            board.addDependency("c1", "c3");
            assertEqual(2, board.getDependencies("c1").size(), "Dependencies count");
            assertTrue(board.hasDependency("c1", "c2"), "c1 depends on c2");
            assertTrue(board.hasDependency("c1", "c3"), "c1 depends on c3");

            // Remove dependency
            board.removeDependency("c1", "c2");
            assertEqual(1, board.getDependencies("c1").size(), "After removal");
            assertFalse(board.hasDependency("c1", "c2"), "c1 no longer depends on c2");

            // Self-dependency not allowed
            try {
                board.addDependency("c1", "c1");
                throw new AssertionError("Should have thrown on self-dependency");
            } catch (IllegalArgumentException e) {
                // expected
            }

            passed++;
            System.out.println("OK");
        } catch (AssertionError e) {
            failed++;
            System.out.println("FAIL: " + e.getMessage());
        }
    }

    private static void testCycleDetection() {
        System.out.print("testCycleDetection... ");
        try {
            KanbanBoard board = new KanbanBoard("b8", "Cycle Test");
            board.createCard("a", "A");
            board.createCard("b", "B");
            board.createCard("c", "C");

            board.addDependency("a", "b");
            board.addDependency("b", "c");
            // Adding c -> a should create cycle
            try {
                board.addDependency("c", "a");
                throw new AssertionError("Should have thrown on cycle");
            } catch (IllegalArgumentException e) {
                // expected
            }
            // Adding a -> c is fine (no cycle)
            board.addDependency("a", "c");
            assertTrue(board.hasDependency("a", "c"), "a depends on c");

            passed++;
            System.out.println("OK");
        } catch (AssertionError e) {
            failed++;
            System.out.println("FAIL: " + e.getMessage());
        }
    }

    private static void testSnapshotIsolation() {
        System.out.print("testSnapshotIsolation... ");
        try {
            KanbanBoard board = new KanbanBoard("b9", "Snapshot Test");
            board.createLane("lane1", "Lane1");
            board.createColumn("col1", "Col1");
            board.createCard("c1", "Card1");
            board.moveCard("c1", "lane1", "col1", 0);

            KanbanBoardSnapshot snap = board.snapshot();

            // Mutate original
            board.setCardTitle("c1", "Modified");
            board.addLabel("c1", "newlabel");
            board.createCard("c2", "Card2");
            board.moveCard("c2", "lane1", "col1", 1);
            board.addDependency("c1", "c2");

            // Snapshot should be unchanged
            Card snapCard = snap.getCards().stream().filter(c -> c.getId().equals("c1")).findFirst().orElse(null);
            assertNotNull(snapCard, "Snapshot contains c1");
            assertEqual("Card1", snapCard.getTitle(), "Snapshot title unchanged");
            assertTrue(snapCard.getLabels().isEmpty(), "Snapshot labels unchanged");
            assertEqual(1, snap.getCards().size(), "Snapshot card count unchanged");
            assertTrue(snap.getDependencies().isEmpty(), "Snapshot dependencies unchanged");

            // Snapshot location should reflect original state
            CardLocation snapLoc = snap.getCardLocation("c1");
            assertNotNull(snapLoc, "Snapshot has location for c1");
            assertEqual(0, snapLoc.getIndex(), "Snapshot index unchanged");

            passed++;
            System.out.println("OK");
        } catch (AssertionError e) {
            failed++;
            System.out.println("FAIL: " + e.getMessage());
        }
    }

    private static void testEdgeCases() {
        System.out.print("testEdgeCases... ");
        try {
            KanbanBoard board = new KanbanBoard("b10", "Edge Cases");

            // Invalid IDs
            try {
                board.createLane("", "name");
                throw new AssertionError("Should reject empty lane ID");
            } catch (IllegalArgumentException e) { /* expected */ }

            try {
                board.createLane(null, "name");
                throw new AssertionError("Should reject null lane ID");
            } catch (IllegalArgumentException e) { /* expected */ }

            try {
                board.createLane("a".repeat(65), "name");
                throw new AssertionError("Should reject too long lane ID");
            } catch (IllegalArgumentException e) { /* expected */ }

            // Invalid names
            try {
                board.renameLane("nonexistent", "newname");
                throw new AssertionError("Should reject renaming non-existent lane");
            } catch (IllegalArgumentException e) { /* expected */ }

            // Duplicate IDs
            board.createLane("l1", "L1");
            try {
                board.createLane("l1", "L1 again");
                throw new AssertionError("Should reject duplicate lane ID");
            } catch (IllegalArgumentException e) { /* expected */ }

            // Card operations on non-existent card
            try {
                board.setCardTitle("nonexistent", "title");
                throw new AssertionError("Should reject setting title on non-existent card");
            } catch (IllegalArgumentException e) { /* expected */ }

            // Move non-existent card
            try {
                board.moveCard("nonexistent", "l1", "col1", 0);
                throw new AssertionError("Should reject moving non-existent card");
            } catch (IllegalArgumentException e) { /* expected */ }

            // Move to non-existent lane
            board.createCard("c1", "Card1");
            try {
                board.moveCard("c1", "nonexistent", "col1", 0);
                throw new AssertionError("Should reject moving to non-existent lane");
            } catch (IllegalArgumentException e) { /* expected */ }

            // Delete non-existent card
            try {
                board.deleteCard("nonexistent");
                throw new AssertionError("Should reject deleting non-existent card");
            } catch (IllegalArgumentException e) { /* expected */ }

            // Dependency on non-existent card
            try {
                board.addDependency("c1", "nonexistent");
                throw new AssertionError("Should reject dependency on non-existent card");
            } catch (IllegalArgumentException e) { /* expected */ }

            // Remove non-existent dependency
            try {
                board.removeDependency("c1", "c2");
                throw new AssertionError("Should reject removing non-existent dependency");
            } catch (IllegalArgumentException e) { /* expected */ }

            // Empty label
            try {
                board.addLabel("c1", "");
                throw new AssertionError("Should reject empty label");
            } catch (IllegalArgumentException e) { /* expected */ }

            // Empty checklist item
            try {
                board.addChecklistItem("c1", "");
                throw new AssertionError("Should reject empty checklist item");
            } catch (IllegalArgumentException e) { /* expected */ }

            // Empty comment
            try {
                board.addComment("c1", "", 0L);
                throw new AssertionError("Should reject empty comment");
            } catch (IllegalArgumentException e) { /* expected */ }

            // Out of bounds checklist toggle
            try {
                board.toggleChecklistItem("c1", 0);
                throw new AssertionError("Should reject out-of-bounds checklist toggle");
            } catch (IndexOutOfBoundsException e) { /* expected */ }

            // Out of bounds comment removal
            try {
                board.removeComment("c1", 0);
                throw new AssertionError("Should reject out-of-bounds comment removal");
            } catch (IndexOutOfBoundsException e) { /* expected */ }

            passed++;
            System.out.println("OK");
        } catch (AssertionError e) {
            failed++;
            System.out.println("FAIL: " + e.getMessage());
        }
    }

    // ---------- Assertion helpers ----------

    private static void assertEqual(Object expected, Object actual, String message) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError(message + ": expected <" + expected + "> but got <" + actual + ">");
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void assertFalse(boolean condition, String message) {
        if (condition) {
            throw new AssertionError(message);
        }
    }

    private static void assertNotNull(Object obj, String message) {
        if (obj == null) {
            throw new AssertionError(message + ": expected non-null");
        }
    }

    private static void assertNull(Object obj, String message) {
        if (obj != null) {
            throw new AssertionError(message + ": expected null but got " + obj);
        }
    }
}
