package capabilities;

import java.util.*;
import java.util.stream.Collectors;

public class KanbanBoard {
    private final String boardId;
    private String name;
    private final List<Lane> lanes;
    private final List<Column> columns;
    private final List<Card> cards;
    private final Map<String, Set<String>> dependencies;

    // Internal maps for fast lookup
    private final Map<String, Lane> laneMap;
    private final Map<String, Column> columnMap;
    private final Map<String, Card> cardMap;
    // Card location: laneId -> columnId -> ordered list of card IDs
    private final Map<String, Map<String, List<String>>> cellCards;
    // Map from cardId to its current location (for quick removal)
    private final Map<String, CardLocation> cardLocations;

    public KanbanBoard(String boardId, String name) {
        this.boardId = boardId;
        this.name = name;
        this.lanes = new ArrayList<>();
        this.columns = new ArrayList<>();
        this.cards = new ArrayList<>();
        this.dependencies = new HashMap<>();
        this.laneMap = new HashMap<>();
        this.columnMap = new HashMap<>();
        this.cardMap = new HashMap<>();
        this.cellCards = new HashMap<>();
        this.cardLocations = new HashMap<>();
    }

    // ---------- Getters (existing API preserved) ----------
    public String getBoardId() { return boardId; }
    public String getName() { return name; }
    public List<Lane> getLanes() { return Collections.unmodifiableList(lanes); }
    public List<Column> getColumns() { return Collections.unmodifiableList(columns); }
    public List<Card> getCards() { return Collections.unmodifiableList(cards); }

    // ---------- Snapshot ----------
    public KanbanBoardSnapshot snapshot() {
        return new KanbanBoardSnapshot(this);
    }

    // ---------- Factory ----------
    public static KanbanBoard createDefaultBoard(String boardId) {
        KanbanBoard board = new KanbanBoard(boardId, "Default Board");
        board.createLane("backlog", "Backlog");
        board.createLane("ready", "Ready");
        board.createLane("in_progress", "In Progress");
        board.createLane("done", "Done");
        board.createLane("general", "General");
        board.createColumn("todo", "To Do");
        board.createColumn("doing", "Doing");
        board.createColumn("done_col", "Done");
        return board;
    }

    // ---------- Lane management ----------
    public void createLane(String id, String name) {
        validateId(id);
        if (laneMap.containsKey(id)) throw new IllegalArgumentException("Lane already exists: " + id);
        Lane lane = new Lane(id, name);
        lanes.add(lane);
        laneMap.put(id, lane);
        // Initialize cell lists for this lane for each column
        cellCards.put(id, new HashMap<>());
        for (Column col : columns) {
            cellCards.get(id).put(col.getId(), new ArrayList<>());
        }
    }

    public void renameLane(String laneId, String newName) {
        Lane lane = laneMap.get(laneId);
        if (lane == null) throw new IllegalArgumentException("Lane not found: " + laneId);
        validateName(newName);
        lane.setName(newName);
    }

    public void deleteLane(String laneId, String destinationLaneId) {
        Lane lane = laneMap.get(laneId);
        if (lane == null) throw new IllegalArgumentException("Lane not found: " + laneId);
        if (destinationLaneId != null && !laneMap.containsKey(destinationLaneId))
            throw new IllegalArgumentException("Destination lane not found: " + destinationLaneId);

        // Move all cards from this lane to destination lane (or first lane if null)
        Map<String, List<String>> cellMap = cellCards.get(laneId);
        if (cellMap != null) {
            List<String> allCardIds = cellMap.values().stream().flatMap(List::stream).collect(Collectors.toList());
            if (!allCardIds.isEmpty()) {
                if (destinationLaneId == null)
                    throw new IllegalStateException("Lane contains cards; provide destination lane");
                for (String cardId : allCardIds) {
                    // Find current column (the first column of the lane where card resides)
                    String colId = null;
                    for (Map.Entry<String, List<String>> entry : cellMap.entrySet()) {
                        if (entry.getValue().contains(cardId)) {
                            colId = entry.getKey();
                            break;
                        }
                    }
                    if (colId != null) {
                        // Move to same column in destination lane if exists, else first column
                        String destCol = columnMap.containsKey(colId) ? colId : columns.get(0).getId();
                        moveCardInternal(cardId, destinationLaneId, destCol, -1);
                    }
                }
            }
        }
        lanes.remove(lane);
        laneMap.remove(laneId);
        cellCards.remove(laneId);
        // Remove lane from cardLocations (should be empty by now)
    }

    // ---------- Column management ----------
    public void createColumn(String id, String name) {
        validateId(id);
        if (columnMap.containsKey(id)) throw new IllegalArgumentException("Column already exists: " + id);
        Column col = new Column(id, name);
        columns.add(col);
        columnMap.put(id, col);
        // Add empty list for each existing lane
        for (Map<String, List<String>> laneCells : cellCards.values()) {
            laneCells.put(id, new ArrayList<>());
        }
    }

    public void renameColumn(String columnId, String newName) {
        Column col = columnMap.get(columnId);
        if (col == null) throw new IllegalArgumentException("Column not found: " + columnId);
        validateName(newName);
        col.setName(newName);
    }

    public void deleteColumn(String columnId, String destinationColumnId) {
        Column col = columnMap.get(columnId);
        if (col == null) throw new IllegalArgumentException("Column not found: " + columnId);
        if (destinationColumnId != null && !columnMap.containsKey(destinationColumnId))
            throw new IllegalArgumentException("Destination column not found: " + destinationColumnId);

        // Collect all cards in this column across all lanes
        List<String> cardIds = new ArrayList<>();
        for (Map<String, List<String>> laneCells : cellCards.values()) {
            List<String> cellList = laneCells.get(columnId);
            if (cellList != null) {
                cardIds.addAll(cellList);
            }
        }
        if (!cardIds.isEmpty()) {
            if (destinationColumnId == null)
                throw new IllegalStateException("Column contains cards; provide destination column");
            for (String cardId : cardIds) {
                // Find lane of card
                String laneId = cardLocations.get(cardId).laneId;
                moveCardInternal(cardId, laneId, destinationColumnId, -1);
            }
        }
        // Remove column from all lane cells
        for (Map<String, List<String>> laneCells : cellCards.values()) {
            laneCells.remove(columnId);
        }
        columns.remove(col);
        columnMap.remove(columnId);
    }

    // ---------- Card management ----------
    public void createCard(String id, String title, String description,
                           List<String> labels, List<ChecklistItem> checklist,
                           List<Comment> comments) {
        validateId(id);
        if (cardMap.containsKey(id)) throw new IllegalArgumentException("Card already exists: " + id);
        Card card = new Card(id, title, description, labels, checklist, comments);
        cards.add(card);
        cardMap.put(id, card);
    }

    public void createCard(String id, String title) {
        createCard(id, title, "", new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
    }

    public void deleteCard(String cardId) {
        Card card = cardMap.get(cardId);
        if (card == null) throw new IllegalArgumentException("Card not found: " + cardId);
        // Remove from cell lists
        CardLocation loc = cardLocations.get(cardId);
        if (loc != null) {
            Map<String, List<String>> laneCells = cellCards.get(loc.laneId);
            if (laneCells != null) {
                List<String> cellList = laneCells.get(loc.columnId);
                if (cellList != null) {
                    cellList.remove(cardId);
                }
            }
            cardLocations.remove(cardId);
        }
        // Remove from dependencies (both as key and in values)
        dependencies.remove(cardId);
        for (Set<String> deps : dependencies.values()) {
            deps.remove(cardId);
        }
        cards.remove(card);
        cardMap.remove(cardId);
    }

    public void moveCard(String cardId, String laneId, String columnId, int index) {
        if (!cardMap.containsKey(cardId)) throw new IllegalArgumentException("Card not found: " + cardId);
        if (!laneMap.containsKey(laneId)) throw new IllegalArgumentException("Lane not found: " + laneId);
        if (!columnMap.containsKey(columnId)) throw new IllegalArgumentException("Column not found: " + columnId);
        moveCardInternal(cardId, laneId, columnId, index);
    }

    public void reorderCard(String cardId, int newIndex) {
        CardLocation loc = cardLocations.get(cardId);
        if (loc == null) throw new IllegalArgumentException("Card not placed on board");
        moveCard(cardId, loc.laneId, loc.columnId, newIndex);
    }

    public List<String> getCardsInCell(String laneId, String columnId) {
        Map<String, List<String>> laneCells = cellCards.get(laneId);
        if (laneCells == null) return Collections.emptyList();
        List<String> cell = laneCells.get(columnId);
        return cell == null ? Collections.emptyList() : Collections.unmodifiableList(cell);
    }

    public CardLocation getCardLocation(String cardId) {
        return cardLocations.get(cardId);
    }

    // ---------- Card field mutations ----------
    public void setCardTitle(String cardId, String title) {
        Card card = cardMap.get(cardId);
        if (card == null) throw new IllegalArgumentException("Card not found: " + cardId);
        validateTitle(title);
        card.setTitle(title);
    }

    public void setCardDescription(String cardId, String description) {
        Card card = cardMap.get(cardId);
        if (card == null) throw new IllegalArgumentException("Card not found: " + cardId);
        card.setDescription(description);
    }

    public void addLabel(String cardId, String label) {
        Card card = cardMap.get(cardId);
        if (card == null) throw new IllegalArgumentException("Card not found: " + cardId);
        if (label == null || label.isEmpty()) throw new IllegalArgumentException("Label cannot be empty");
        card.addLabel(label);
    }

    public void removeLabel(String cardId, String label) {
        Card card = cardMap.get(cardId);
        if (card == null) throw new IllegalArgumentException("Card not found: " + cardId);
        card.removeLabel(label);
    }

    public void addChecklistItem(String cardId, String text) {
        Card card = cardMap.get(cardId);
        if (card == null) throw new IllegalArgumentException("Card not found: " + cardId);
        if (text == null || text.isEmpty()) throw new IllegalArgumentException("Checklist item text cannot be empty");
        card.addChecklistItem(text);
    }

    public void toggleChecklistItem(String cardId, int index) {
        Card card = cardMap.get(cardId);
        if (card == null) throw new IllegalArgumentException("Card not found: " + cardId);
        card.toggleChecklistItem(index);
    }

    public void removeChecklistItem(String cardId, int index) {
        Card card = cardMap.get(cardId);
        if (card == null) throw new IllegalArgumentException("Card not found: " + cardId);
        card.removeChecklistItem(index);
    }

    public void addComment(String cardId, String text, long timestamp) {
        Card card = cardMap.get(cardId);
        if (card == null) throw new IllegalArgumentException("Card not found: " + cardId);
        if (text == null || text.isEmpty()) throw new IllegalArgumentException("Comment text cannot be empty");
        card.addComment(text, timestamp);
    }

    public void removeComment(String cardId, int index) {
        Card card = cardMap.get(cardId);
        if (card == null) throw new IllegalArgumentException("Card not found: " + cardId);
        card.removeComment(index);
    }

    // ---------- Dependencies ----------
    public void addDependency(String fromCardId, String toCardId) {
        if (!cardMap.containsKey(fromCardId)) throw new IllegalArgumentException("From card not found: " + fromCardId);
        if (!cardMap.containsKey(toCardId)) throw new IllegalArgumentException("To card not found: " + toCardId);
        if (fromCardId.equals(toCardId)) throw new IllegalArgumentException("Self-dependency not allowed");
        if (wouldCreateCycle(fromCardId, toCardId))
            throw new IllegalArgumentException("Adding dependency would create a cycle");
        dependencies.computeIfAbsent(fromCardId, k -> new HashSet<>()).add(toCardId);
    }

    public void removeDependency(String fromCardId, String toCardId) {
        Set<String> deps = dependencies.get(fromCardId);
        if (deps == null || !deps.remove(toCardId))
            throw new IllegalArgumentException("Dependency not found");
        if (deps.isEmpty()) dependencies.remove(fromCardId);
    }

    public Set<String> getDependencies(String cardId) {
        Set<String> deps = dependencies.get(cardId);
        return deps == null ? Collections.emptySet() : Collections.unmodifiableSet(deps);
    }

    public boolean hasDependency(String fromCardId, String toCardId) {
        Set<String> deps = dependencies.get(fromCardId);
        return deps != null && deps.contains(toCardId);
    }

    // ---------- Internal helpers ----------
    private void moveCardInternal(String cardId, String laneId, String columnId, int index) {
        CardLocation oldLoc = cardLocations.get(cardId);
        if (oldLoc != null) {
            // Remove from old cell
            Map<String, List<String>> oldLaneCells = cellCards.get(oldLoc.laneId);
            if (oldLaneCells != null) {
                List<String> oldCell = oldLaneCells.get(oldLoc.columnId);
                if (oldCell != null) oldCell.remove(cardId);
            }
        }
        // Insert into new cell
        Map<String, List<String>> laneCells = cellCards.get(laneId);
        if (laneCells == null) throw new IllegalArgumentException("Lane not found in cell map: " + laneId);
        List<String> cellList = laneCells.get(columnId);
        if (cellList == null) throw new IllegalArgumentException("Column not found in lane: " + columnId);
        if (index < 0 || index > cellList.size()) {
            index = cellList.size(); // append
        }
        cellList.add(index, cardId);
        cardLocations.put(cardId, new CardLocation(laneId, columnId, index));
    }

    private boolean wouldCreateCycle(String from, String to) {
        // BFS from 'to' following dependencies
        Set<String> visited = new HashSet<>();
        Queue<String> queue = new LinkedList<>();
        queue.add(to);
        while (!queue.isEmpty()) {
            String current = queue.poll();
            if (current.equals(from)) return true;
            if (visited.add(current)) {
                Set<String> deps = dependencies.get(current);
                if (deps != null) queue.addAll(deps);
            }
        }
        return false;
    }

    private void validateId(String id) {
        if (id == null || id.isEmpty()) throw new IllegalArgumentException("ID cannot be null or empty");
        if (id.length() > 64) throw new IllegalArgumentException("ID too long (max 64)");
    }

    private void validateName(String name) {
        if (name == null || name.isEmpty()) throw new IllegalArgumentException("Name cannot be null or empty");
        if (name.length() > 128) throw new IllegalArgumentException("Name too long (max 128)");
    }

    private void validateTitle(String title) {
        if (title == null || title.isEmpty()) throw new IllegalArgumentException("Title cannot be null or empty");
        if (title.length() > 256) throw new IllegalArgumentException("Title too long (max 256)");
    }

    // ---------- Inner classes ----------

    public static class Lane {
        private final String id;
        private String name;
        public Lane(String id, String name) { this.id = id; this.name = name; }
        public String getId() { return id; }
        public String getName() { return name; }
        void setName(String name) { this.name = name; }
    }

    public static class Column {
        private final String id;
        private String name;
        public Column(String id, String name) { this.id = id; this.name = name; }
        public String getId() { return id; }
        public String getName() { return name; }
        void setName(String name) { this.name = name; }
    }

    public static class Card {
        private final String id;
        private String title;
        private String description;
        private final List<String> labels;
        private final List<ChecklistItem> checklist;
        private final List<Comment> comments;

        // Existing constructor
        public Card(String id, String title) {
            this.id = id;
            this.title = title;
            this.description = "";
            this.labels = new ArrayList<>();
            this.checklist = new ArrayList<>();
            this.comments = new ArrayList<>();
        }

        // Full constructor (for internal use and snapshot)
        public Card(String id, String title, String description,
                    List<String> labels, List<ChecklistItem> checklist,
                    List<Comment> comments) {
            this.id = id;
            this.title = title;
            this.description = description;
            this.labels = new ArrayList<>(labels);
            this.checklist = new ArrayList<>(checklist);
            this.comments = new ArrayList<>(comments);
        }

        public String getId() { return id; }
        public String getTitle() { return title; }
        public String getDescription() { return description; }
        public List<String> getLabels() { return Collections.unmodifiableList(labels); }
        public List<ChecklistItem> getChecklist() { return Collections.unmodifiableList(checklist); }
        public List<Comment> getComments() { return Collections.unmodifiableList(comments); }

        void setTitle(String title) { this.title = title; }
        void setDescription(String description) { this.description = description; }
        void addLabel(String label) { labels.add(label); }
        void removeLabel(String label) { labels.remove(label); }
        void addChecklistItem(String text) { checklist.add(new ChecklistItem(text, false)); }
        void toggleChecklistItem(int index) {
            if (index < 0 || index >= checklist.size()) throw new IndexOutOfBoundsException("Checklist index out of bounds");
            ChecklistItem item = checklist.get(index);
            checklist.set(index, new ChecklistItem(item.getText(), !item.isDone()));
        }
        void removeChecklistItem(int index) {
            if (index < 0 || index >= checklist.size()) throw new IndexOutOfBoundsException("Checklist index out of bounds");
            checklist.remove(index);
        }
        void addComment(String text, long timestamp) { comments.add(new Comment(text, timestamp)); }
        void removeComment(int index) {
            if (index < 0 || index >= comments.size()) throw new IndexOutOfBoundsException("Comment index out of bounds");
            comments.remove(index);
        }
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

    // ---------- Card location ----------
    public static class CardLocation {
        private final String laneId;
        private final String columnId;
        private final int index;

        public CardLocation(String laneId, String columnId, int index) {
            this.laneId = laneId;
            this.columnId = columnId;
            this.index = index;
        }

        public String getLaneId() { return laneId; }
        public String getColumnId() { return columnId; }
        public int getIndex() { return index; }
    }

    // ---------- Snapshot ----------
    public static class KanbanBoardSnapshot {
        private final String boardId;
        private final String name;
        private final List<Lane> lanes;
        private final List<Column> columns;
        private final List<Card> cards;
        private final Map<String, Set<String>> dependencies;
        private final Map<String, CardLocation> cardLocations;

        KanbanBoardSnapshot(KanbanBoard board) {
            this.boardId = board.boardId;
            this.name = board.name;
            this.lanes = deepCopyLanes(board.lanes);
            this.columns = deepCopyColumns(board.columns);
            this.cards = deepCopyCards(board.cards);
            this.dependencies = new HashMap<>();
            for (Map.Entry<String, Set<String>> e : board.dependencies.entrySet()) {
                this.dependencies.put(e.getKey(), new HashSet<>(e.getValue()));
            }
            this.cardLocations = new HashMap<>(board.cardLocations);
        }

        public String getBoardId() { return boardId; }
        public String getName() { return name; }
        public List<Lane> getLanes() { return lanes; }
        public List<Column> getColumns() { return columns; }
        public List<Card> getCards() { return cards; }
        public Map<String, Set<String>> getDependencies() { return Collections.unmodifiableMap(dependencies); }
        public CardLocation getCardLocation(String cardId) { return cardLocations.get(cardId); }

        private List<Lane> deepCopyLanes(List<Lane> original) {
            return original.stream().map(l -> new Lane(l.getId(), l.getName())).collect(Collectors.toList());
        }

        private List<Column> deepCopyColumns(List<Column> original) {
            return original.stream().map(c -> new Column(c.getId(), c.getName())).collect(Collectors.toList());
        }

        private List<Card> deepCopyCards(List<Card> original) {
            return original.stream().map(c -> new Card(c.getId(), c.getTitle(), c.getDescription(),
                    new ArrayList<>(c.getLabels()),
                    c.getChecklist().stream().map(ci -> new ChecklistItem(ci.getText(), ci.isDone())).collect(Collectors.toList()),
                    c.getComments().stream().map(co -> new Comment(co.getText(), co.getTimestamp())).collect(Collectors.toList())
            )).collect(Collectors.toList());
        }
    }
}
