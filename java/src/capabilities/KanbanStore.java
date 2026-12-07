package capabilities;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import shared.Json;

/**
 * KanbanStore: persists KanbanBoard to JSON using only public API.
 * 
 * Design:
 * - Uses KanbanBoard.createLane/createColumn/createCard (public) for reconstruction.
 * - Card fields set via createCard(String id, String title, String description,
 *   List<String> labels, List<ChecklistItem> checklist, List<Comment> comments).
 * - Dependencies saved via board.getDependencies(cardId) and restored via board.addDependency.
 * - Placement (lane/column/index) saved via board.getCardLocation and board.getCardsInCell,
 *   restored via board.moveCard.
 * - Atomic writes via temp file + atomic move.
 * 
 * Known limitations:
 * - If placement data is missing (old schema), cards are created without placement.
 * - Invalid placement (missing lane/column) causes IOException.
 */
public final class KanbanStore {
    private static final int CURRENT_VERSION = 1;
    private static final String DEFAULT_DIR = System.getProperty("user.home") + "/.forbantearny/kanban";

    private KanbanStore() {}

    public static Path defaultPath() {
        return Path.of(DEFAULT_DIR);
    }

    public static void save(KanbanBoard board, Path path) throws IOException {
        Path parent = path.getParent();
        if (parent != null) Files.createDirectories(parent);
        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        try {
            String json = toJson(board);
            Files.writeString(tmp, json, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
            throw e;
        }
    }

    public static KanbanBoard load(Path path) throws IOException {
        if (!Files.exists(path)) throw new IOException("File not found: " + path);
        String content = Files.readString(path);
        Object parsed;
        try {
            parsed = Json.read(content);
        } catch (IllegalArgumentException e) {
            throw new IOException("Malformed JSON: " + e.getMessage(), e);
        }
        if (!(parsed instanceof Map)) throw new IOException("Expected JSON object at root");
        Map<String, Object> root = (Map<String, Object>) parsed;
        Object versionObj = root.get("version");
        if (!(versionObj instanceof Number) || ((Number) versionObj).intValue() != CURRENT_VERSION) {
            throw new IOException("Unsupported version: " + versionObj);
        }
        Object boardsObj = root.get("boards");
        if (!(boardsObj instanceof List) || ((List<?>) boardsObj).isEmpty()) {
            throw new IOException("Missing or empty boards array");
        }
        List<?> boardsList = (List<?>) boardsObj;
        if (boardsList.isEmpty()) throw new IOException("No boards in file");
        Object firstBoard = boardsList.get(0);
        if (!(firstBoard instanceof Map)) throw new IOException("Board entry is not an object");
        return mapToBoard((Map<String, Object>) firstBoard);
    }

    @SuppressWarnings("unchecked")
    private static String toJson(KanbanBoard board) throws IOException {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("version", CURRENT_VERSION);
        List<Map<String, Object>> boards = new ArrayList<>();
        boards.add(boardToMap(board));
        root.put("boards", boards);
        return Json.write(root);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> boardToMap(KanbanBoard board) throws IOException {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("boardId", board.getBoardId());
        map.put("name", board.getName());
        // lanes
        List<Map<String, String>> lanesList = new ArrayList<>();
        for (KanbanBoard.Lane lane : board.getLanes()) {
            Map<String, String> lm = new LinkedHashMap<>();
            lm.put("id", lane.getId());
            lm.put("name", lane.getName());
            lanesList.add(lm);
        }
        map.put("lanes", lanesList);
        // columns
        List<Map<String, String>> colsList = new ArrayList<>();
        for (KanbanBoard.Column col : board.getColumns()) {
            Map<String, String> cm = new LinkedHashMap<>();
            cm.put("id", col.getId());
            cm.put("name", col.getName());
            colsList.add(cm);
        }
        map.put("columns", colsList);
        // cards
        List<Map<String, Object>> cardsList = new ArrayList<>();
        for (KanbanBoard.Card card : board.getCards()) {
            cardsList.add(cardToMap(card));
        }
        map.put("cards", cardsList);
        // placement: cardId -> { laneId, columnId, index }
        Map<String, Object> placementMap = new LinkedHashMap<>();
        for (KanbanBoard.Card card : board.getCards()) {
            String cardId = card.getId();
            KanbanBoard.CardLocation loc = board.getCardLocation(cardId);
            if (loc != null) {
                Map<String, Object> pm = new LinkedHashMap<>();
                pm.put("laneId", loc.getLaneId());
                pm.put("columnId", loc.getColumnId());
                // index within cell
                List<String> cell = board.getCardsInCell(loc.getLaneId(), loc.getColumnId());
                int idx = cell.indexOf(cardId);
                pm.put("index", idx);
                placementMap.put(cardId, pm);
            }
        }
        if (!placementMap.isEmpty()) {
            map.put("placement", placementMap);
        }
        // dependencies via public getDependencies per card
        Map<String, Object> depsMap = new LinkedHashMap<>();
        for (KanbanBoard.Card card : board.getCards()) {
            Set<String> deps = board.getDependencies(card.getId());
            if (!deps.isEmpty()) {
                depsMap.put(card.getId(), new ArrayList<>(deps));
            }
        }
        if (!depsMap.isEmpty()) {
            map.put("dependencies", depsMap);
        }
        return map;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cardToMap(KanbanBoard.Card card) throws IOException {
        Map<String, Object> cm = new LinkedHashMap<>();
        cm.put("id", card.getId());
        cm.put("title", card.getTitle());
        cm.put("description", card.getDescription());
        cm.put("labels", new ArrayList<>(card.getLabels()));
        List<Map<String, Object>> checkList = new ArrayList<>();
        for (KanbanBoard.ChecklistItem ci : card.getChecklist()) {
            Map<String, Object> ciMap = new LinkedHashMap<>();
            ciMap.put("text", ci.getText());
            ciMap.put("done", ci.isDone());
            checkList.add(ciMap);
        }
        cm.put("checklist", checkList);
        List<Map<String, Object>> commList = new ArrayList<>();
        for (KanbanBoard.Comment co : card.getComments()) {
            Map<String, Object> coMap = new LinkedHashMap<>();
            coMap.put("text", co.getText());
            coMap.put("timestamp", co.getTimestamp());
            commList.add(coMap);
        }
        cm.put("comments", commList);
        return cm;
    }

    @SuppressWarnings("unchecked")
    private static KanbanBoard mapToBoard(Map<String, Object> map) throws IOException {
        String boardId = (String) map.get("boardId");
        String name = (String) map.get("name");
        if (boardId == null || name == null) throw new IOException("Missing boardId or name");
        KanbanBoard board = new KanbanBoard(boardId, name);
        // lanes
        List<Map<String, String>> lanesMap = (List<Map<String, String>>) map.getOrDefault("lanes", List.of());
        for (Map<String, String> lm : lanesMap) {
            board.createLane(lm.get("id"), lm.get("name"));
        }
        // columns
        List<Map<String, String>> colsMap = (List<Map<String, String>>) map.getOrDefault("columns", List.of());
        for (Map<String, String> cm : colsMap) {
            board.createColumn(cm.get("id"), cm.get("name"));
        }
        // cards
        List<Map<String, Object>> cardsMap = (List<Map<String, Object>>) map.getOrDefault("cards", List.of());
        for (Map<String, Object> cm : cardsMap) {
            String id = (String) cm.get("id");
            String title = (String) cm.get("title");
            if (id == null || title == null) throw new IOException("Card missing id or title");
            String description = (String) cm.getOrDefault("description", "");
            List<String> labels = (List<String>) cm.getOrDefault("labels", List.of());
            List<Map<String, Object>> checkIn = (List<Map<String, Object>>) cm.getOrDefault("checklist", List.of());
            List<KanbanBoard.ChecklistItem> checklist = new ArrayList<>();
            for (Map<String, Object> ciMap : checkIn) {
                String text = (String) ciMap.get("text");
                boolean done = Boolean.TRUE.equals(ciMap.get("done"));
                checklist.add(new KanbanBoard.ChecklistItem(text, done));
            }
            List<Map<String, Object>> commIn = (List<Map<String, Object>>) cm.getOrDefault("comments", List.of());
            List<KanbanBoard.Comment> comments = new ArrayList<>();
            for (Map<String, Object> coMap : commIn) {
                String text = (String) coMap.get("text");
                long ts = ((Number) coMap.get("timestamp")).longValue();
                comments.add(new KanbanBoard.Comment(text, ts));
            }
            board.createCard(id, title, description, labels, checklist, comments);
        }
        // placement
        Map<String, Map<String, Object>> placementMap = (Map<String, Map<String, Object>>) map.getOrDefault("placement", Map.of());
        for (Map.Entry<String, Map<String, Object>> entry : placementMap.entrySet()) {
            String cardId = entry.getKey();
            Map<String, Object> pm = entry.getValue();
            String laneId = (String) pm.get("laneId");
            String columnId = (String) pm.get("columnId");
            int index = ((Number) pm.get("index")).intValue();
            if (laneId == null || columnId == null) {
                throw new IOException("Invalid placement for card " + cardId);
            }
            // Validate lane and column exist
            boolean laneExists = false;
            for (KanbanBoard.Lane l : board.getLanes()) {
                if (l.getId().equals(laneId)) { laneExists = true; break; }
            }
            boolean colExists = false;
            for (KanbanBoard.Column c : board.getColumns()) {
                if (c.getId().equals(columnId)) { colExists = true; break; }
            }
            if (!laneExists || !colExists) {
                throw new IOException("Placement references unknown lane or column for card " + cardId);
            }
            board.moveCard(cardId, laneId, columnId, index);
        }
        // dependencies
        Map<String, List<String>> depsMap = (Map<String, List<String>>) map.getOrDefault("dependencies", Map.of());
        for (Map.Entry<String, List<String>> entry : depsMap.entrySet()) {
            String from = entry.getKey();
            for (String to : entry.getValue()) {
                board.addDependency(from, to);
            }
        }
        return board;
    }
}