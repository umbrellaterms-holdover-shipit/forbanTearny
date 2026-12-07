package capabilities;

import java.util.*;

public class KanbanBoard {
    private final String boardId;
    private final String name;
    private final List<Lane> lanes;
    private final List<Column> columns;
    private final List<Card> cards;
    private final Map<String, Set<String>> dependencies;

    public KanbanBoard(String boardId, String name) {
        this.boardId = boardId;
        this.name = name;
        this.lanes = new ArrayList<>();
        this.columns = new ArrayList<>();
        this.cards = new ArrayList<>();
        this.dependencies = new HashMap<>();
    }

    public String getBoardId() { return boardId; }
    public String getName() { return name; }
    public List<Lane> getLanes() { return Collections.unmodifiableList(lanes); }
    public List<Column> getColumns() { return Collections.unmodifiableList(columns); }
    public List<Card> getCards() { return Collections.unmodifiableList(cards); }

    public static class Lane {
        private final String id;
        private final String name;
        public Lane(String id, String name) { this.id = id; this.name = name; }
        public String getId() { return id; }
        public String getName() { return name; }
    }

    public static class Column {
        private final String id;
        private final String name;
        public Column(String id, String name) { this.id = id; this.name = name; }
        public String getId() { return id; }
        public String getName() { return name; }
    }

    public static class Card {
        private final String id;
        private final String title;
        private final String description;
        private final List<String> labels;
        private final List<ChecklistItem> checklist;
        private final List<Comment> comments;
        public Card(String id, String title) {
            this.id = id; this.title = title; this.description = "";
            this.labels = new ArrayList<>(); this.checklist = new ArrayList<>(); this.comments = new ArrayList<>();
        }
        public String getId() { return id; }
        public String getTitle() { return title; }
    }

    public static class ChecklistItem {
        private final String text;
        private final boolean done;
        public ChecklistItem(String text, boolean done) { this.text = text; this.done = done; }
        public String getText() { return text; }
        public boolean isDone() { return done; }
    }

    public static class Comment {
        private final String text;
        private final long timestamp;
        public Comment(String text, long timestamp) { this.text = text; this.timestamp = timestamp; }
        public String getText() { return text; }
        public long getTimestamp() { return timestamp; }
    }
}