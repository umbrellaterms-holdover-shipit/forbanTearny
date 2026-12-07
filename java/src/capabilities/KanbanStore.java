package capabilities;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;
import shared.Json;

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
        // dependencies
        Map<String, Object> depsMap = new LinkedHashMap<>();
        try {
            Field depsField = KanbanBoard.class.getDeclaredField("dependencies");
            depsField.setAccessible(true);
            Map<String, Set<String>> deps = (Map<String, Set<String>>) depsField.get(board);
            for (Map.Entry<String, Set<String>> e : deps.entrySet()) {
                depsMap.put(e.getKey(), new ArrayList<>(e.getValue()));
            }
        } catch (Exception ex) {
            throw new IOException("Cannot access dependencies field", ex);
        }
        map.put("dependencies", depsMap);
        return map;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cardToMap(KanbanBoard.Card card) throws IOException {
        Map<String, Object> cm = new LinkedHashMap<>();
        try {
            Field idF = KanbanBoard.Card.class.getDeclaredField("id");
            idF.setAccessible(true);
            cm.put("id", idF.get(card));
            Field titleF = KanbanBoard.Card.class.getDeclaredField("title");
            titleF.setAccessible(true);
            cm.put("title", titleF.get(card));
            Field descF = KanbanBoard.Card.class.getDeclaredField("description");
            descF.setAccessible(true);
            cm.put("description", descF.get(card));
            Field labelsF = KanbanBoard.Card.class.getDeclaredField("labels");
            labelsF.setAccessible(true);
            List<String> labels = (List<String>) labelsF.get(card);
            cm.put("labels", new ArrayList<>(labels));
            Field checkF = KanbanBoard.Card.class.getDeclaredField("checklist");
            checkF.setAccessible(true);
            List<KanbanBoard.ChecklistItem> check = (List<KanbanBoard.ChecklistItem>) checkF.get(card);
            List<Map<String, Object>> checkList = new ArrayList<>();
            for (KanbanBoard.ChecklistItem ci : check) {
                Map<String, Object> ciMap = new LinkedHashMap<>();
                ciMap.put("text", ci.getText());
                ciMap.put("done", ci.isDone());
                checkList.add(ciMap);
            }
            cm.put("checklist", checkList);
            Field commF = KanbanBoard.Card.class.getDeclaredField("comments");
            commF.setAccessible(true);
            List<KanbanBoard.Comment> comments = (List<KanbanBoard.Comment>) commF.get(card);
            List<Map<String, Object>> commList = new ArrayList<>();
            for (KanbanBoard.Comment co : comments) {
                Map<String, Object> coMap = new LinkedHashMap<>();
                coMap.put("text", co.getText());
                coMap.put("timestamp", co.getTimestamp());
                commList.add(coMap);
            }
            cm.put("comments", commList);
        } catch (Exception e) {
            throw new IOException("Cannot access card fields", e);
        }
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
            board.getLanes().add(new KanbanBoard.Lane(lm.get("id"), lm.get("name")));
        }
        // columns
        List<Map<String, String>> colsMap = (List<Map<String, String>>) map.getOrDefault("columns", List.of());
        for (Map<String, String> cm : colsMap) {
            board.getColumns().add(new KanbanBoard.Column(cm.get("id"), cm.get("name")));
        }
        // cards
        List<Map<String, Object>> cardsMap = (List<Map<String, Object>>) map.getOrDefault("cards", List.of());
        for (Map<String, Object> cm : cardsMap) {
            board.getCards().add(mapToCard(cm));
        }
        // dependencies
        Map<String, List<String>> depsMap = (Map<String, List<String>>) map.getOrDefault("dependencies", Map.of());
        try {
            Field depsField = KanbanBoard.class.getDeclaredField("dependencies");
            depsField.setAccessible(true);
            Map<String, Set<String>> deps = (Map<String, Set<String>>) depsField.get(board);
            for (Map.Entry<String, List<String>> e : depsMap.entrySet()) {
                deps.put(e.getKey(), new LinkedHashSet<>(e.getValue()));
            }
        } catch (Exception e) {
            throw new IOException("Cannot set dependencies", e);
        }
        return board;
    }

    @SuppressWarnings("unchecked")
    private static KanbanBoard.Card mapToCard(Map<String, Object> cm) throws IOException {
        String id = (String) cm.get("id");
        String title = (String) cm.get("title");
        if (id == null || title == null) throw new IOException("Card missing id or title");
        KanbanBoard.Card card = new KanbanBoard.Card(id, title);
        try {
            Field descF = KanbanBoard.Card.class.getDeclaredField("description");
            descF.setAccessible(true);
            String desc = (String) cm.getOrDefault("description", "");
            descF.set(card, desc);
            Field labelsF = KanbanBoard.Card.class.getDeclaredField("labels");
            labelsF.setAccessible(true);
            List<String> labels = (List<String>) cm.getOrDefault("labels", List.of());
            labelsF.set(card, new ArrayList<>(labels));
            Field checkF = KanbanBoard.Card.class.getDeclaredField("checklist");
            checkF.setAccessible(true);
            List<Map<String, Object>> checkIn = (List<Map<String, Object>>) cm.getOrDefault("checklist", List.of());
            List<KanbanBoard.ChecklistItem> checklist = new ArrayList<>();
            for (Map<String, Object> ciMap : checkIn) {
                String text = (String) ciMap.get("text");
                boolean done = Boolean.TRUE.equals(ciMap.get("done"));
                checklist.add(new KanbanBoard.ChecklistItem(text, done));
            }
            checkF.set(card, checklist);
            Field commF = KanbanBoard.Card.class.getDeclaredField("comments");
            commF.setAccessible(true);
            List<Map<String, Object>> commIn = (List<Map<String, Object>>) cm.getOrDefault("comments", List.of());
            List<KanbanBoard.Comment> comments = new ArrayList<>();
            for (Map<String, Object> coMap : commIn) {
                String text = (String) coMap.get("text");
                long ts = ((Number) coMap.get("timestamp")).longValue();
                comments.add(new KanbanBoard.Comment(text, ts));
            }
            commF.set(card, comments);
        } catch (Exception e) {
            throw new IOException("Cannot set card fields", e);
        }
        return card;
    }
}
