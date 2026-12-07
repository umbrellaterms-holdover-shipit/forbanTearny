import capabilities.KanbanBoard;

public class KanbanBoardTest {
    public static void main(String[] args) {
        KanbanBoard board = new KanbanBoard("b1", "Test");
        assert board.getBoardId().equals("b1") : "Board ID should be b1";
        assert board.getName().equals("Test") : "Board name should be Test";
        assert board.getLanes().isEmpty() : "Initially no lanes";
        assert board.getColumns().isEmpty() : "Initially no columns";
        assert board.getCards().isEmpty() : "Initially no cards";
        System.out.println("All basic tests passed.");
    }
}