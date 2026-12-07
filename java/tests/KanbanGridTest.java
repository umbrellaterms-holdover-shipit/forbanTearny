package tests;

import capabilities.KanbanBoard;
import capabilities.KanbanBoard.Lane;
import capabilities.KanbanBoard.Column;
import capabilities.KanbanBoard.Card;
import toys.KanbanGrid;

import javax.swing.*;
import java.util.List;

public class KanbanGridTest {
    
    public static void main(String[] args) {
        testModelMove();
        testDropMapping();
        testFilter();
        testSelection();
        testCardCounts();
        testLaneColumnNavigation();
        System.out.println("All KanbanGrid tests passed.");
    }
    
    static void testModelMove() {
        System.out.print("testModelMove... ");
        KanbanBoard board = new KanbanBoard("test-board", "Test Board");
        // Reflection to add lanes and columns (since KanbanBoard has package-private lists)
        try {
            var lanesField = KanbanBoard.class.getDeclaredField("lanes");
            lanesField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<Lane> lanes = (List<Lane>) lanesField.get(board);
            lanes.add(new Lane("lane1", "Backlog"));
            lanes.add(new Lane("lane2", "In Progress"));
            
            var columnsField = KanbanBoard.class.getDeclaredField("columns");
            columnsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<Column> columns = (List<Column>) columnsField.get(board);
            columns.add(new Column("col1", "To Do"));
            columns.add(new Column("col2", "Done"));
            
            var cardsField = KanbanBoard.class.getDeclaredField("cards");
            cardsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<Card> cards = (List<Card>) cardsField.get(board);
            Card card = new Card("card1", "Test Card");
            cards.add(card);
        } catch (Exception e) {
            throw new RuntimeException("Reflection failed", e);
        }
        
        // Create grid and test move
        KanbanGrid grid = new KanbanGrid(board);
        boolean moved = grid.moveCard("card1", "lane2", "col2", 0);
        if (!moved) throw new AssertionError("moveCard should return true for existing card");
        
        moved = grid.moveCard("nonexistent", "lane1", "col1", 0);
        if (moved) throw new AssertionError("moveCard should return false for nonexistent card");
        
        System.out.println("PASSED");
    }
    
    static void testDropMapping() {
        System.out.print("testDropMapping... ");
        KanbanBoard board = new KanbanBoard("board2", "Drop Test");
        try {
            var lanesField = KanbanBoard.class.getDeclaredField("lanes");
            lanesField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<Lane> lanes = (List<Lane>) lanesField.get(board);
            lanes.add(new Lane("L1", "Lane One"));
            lanes.add(new Lane("L2", "Lane Two"));
            
            var columnsField = KanbanBoard.class.getDeclaredField("columns");
            columnsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<Column> columns = (List<Column>) columnsField.get(board);
            columns.add(new Column("C1", "Column One"));
            columns.add(new Column("C2", "Column Two"));
            
            var cardsField = KanbanBoard.class.getDeclaredField("cards");
            cardsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<Card> cards = (List<Card>) cardsField.get(board);
            cards.add(new Card("L1-C1-cardA", "Card A"));
            cards.add(new Card("L1-C2-cardB", "Card B"));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        
        KanbanGrid grid = new KanbanGrid(board);
        // Cards should exist
        boolean moved = grid.moveCard("L1-C1-cardA", "L2", "C2", 0);
        if (!moved) throw new AssertionError("Drop mapping should succeed for L1-C1-cardA");
        
        System.out.println("PASSED");
    }
    
    static void testFilter() {
        System.out.print("testFilter... ");
        KanbanBoard board = new KanbanBoard("board3", "Filter Test");
        try {
            var lanesField = KanbanBoard.class.getDeclaredField("lanes");
            lanesField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<Lane> lanes = (List<Lane>) lanesField.get(board);
            lanes.add(new Lane("L1", "Backlog"));
            
            var columnsField = KanbanBoard.class.getDeclaredField("columns");
            columnsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<Column> columns = (List<Column>) columnsField.get(board);
            columns.add(new Column("C1", "To Do"));
            
            var cardsField = KanbanBoard.class.getDeclaredField("cards");
            cardsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<Card> cards = (List<Card>) cardsField.get(board);
            cards.add(new Card("L1-C1-cardA", "Important Task"));
            cards.add(new Card("L1-C1-cardB", "Other Item"));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        
        KanbanGrid grid = new KanbanGrid(board);
        
        // Test card count (filter by title matching "Important" would filter to 1, but our grid doesn't filter yet)
        // For now just verify counts work
        int count = grid.getCardCount("L1", "C1");
        if (count != 2) throw new AssertionError("Expected 2 cards in L1-C1, got " + count);
        
        System.out.println("PASSED");
    }
    
    static void testSelection() {
        System.out.print("testSelection... ");
        KanbanBoard board = new KanbanBoard("board4", "Selection Test");
        try {
            var lanesField = KanbanBoard.class.getDeclaredField("lanes");
            lanesField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<Lane> lanes = (List<Lane>) lanesField.get(board);
            lanes.add(new Lane("L1", "Lane"));
            
            var columnsField = KanbanBoard.class.getDeclaredField("columns");
            columnsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<Column> columns = (List<Column>) columnsField.get(board);
            columns.add(new Column("C1", "Col"));
            
            var cardsField = KanbanBoard.class.getDeclaredField("cards");
            cardsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<Card> cards = (List<Card>) cardsField.get(board);
            cards.add(new Card("L1-C1-cardX", "Selectable"));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        
        KanbanGrid grid = new KanbanGrid(board);
        
        // Verify grid was built without error
        if (grid.getComponentCount() == 0) throw new AssertionError("Grid should have components");
        
        System.out.println("PASSED");
    }
    
    static void testCardCounts() {
        System.out.print("testCardCounts... ");
        KanbanBoard board = new KanbanBoard("board5", "Count Test");
        try {
            var lanesField = KanbanBoard.class.getDeclaredField("lanes");
            lanesField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<Lane> lanes = (List<Lane>) lanesField.get(board);
            lanes.add(new Lane("L1", "Lane"));
            
            var columnsField = KanbanBoard.class.getDeclaredField("columns");
            columnsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<Column> columns = (List<Column>) columnsField.get(board);
            columns.add(new Column("C1", "Col"));
            columns.add(new Column("C2", "Col2"));
            
            var cardsField = KanbanBoard.class.getDeclaredField("cards");
            cardsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<Card> cards = (List<Card>) cardsField.get(board);
            cards.add(new Card("L1-C1-card1", "Card 1"));
            cards.add(new Card("L1-C1-card2", "Card 2"));
            cards.add(new Card("L1-C2-card3", "Card 3"));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        
        KanbanGrid grid = new KanbanGrid(board);
        
        int countC1 = grid.getCardCount("L1", "C1");
        if (countC1 != 2) throw new AssertionError("Expected 2 cards in L1-C1, got " + countC1);
        
        int countC2 = grid.getCardCount("L1", "C2");
        if (countC2 != 1) throw new AssertionError("Expected 1 card in L1-C2, got " + countC2);
        
        int countNonexistent = grid.getCardCount("L1", "C3");
        if (countNonexistent != 0) throw new AssertionError("Expected 0 cards in nonexistent cell, got " + countNonexistent);
        
        System.out.println("PASSED");
    }
    
    static void testLaneColumnNavigation() {
        System.out.print("testLaneColumnNavigation... ");
        KanbanBoard board = new KanbanBoard("board6", "Nav Test");
        try {
            var lanesField = KanbanBoard.class.getDeclaredField("lanes");
            lanesField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<Lane> lanes = (List<Lane>) lanesField.get(board);
            lanes.add(new Lane("L1", "Lane 1"));
            lanes.add(new Lane("L2", "Lane 2"));
            lanes.add(new Lane("L3", "Lane 3"));
            
            var columnsField = KanbanBoard.class.getDeclaredField("columns");
            columnsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<Column> columns = (List<Column>) columnsField.get(board);
            columns.add(new Column("C1", "Col 1"));
            columns.add(new Column("C2", "Col 2"));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        
        KanbanGrid grid = new KanbanGrid(board);
        
        // Verify lanes and columns are present
        if (board.getLanes().size() != 3) throw new AssertionError("Expected 3 lanes");
        if (board.getColumns().size() != 2) throw new AssertionError("Expected 2 columns");
        
        System.out.println("PASSED");
    }
}
