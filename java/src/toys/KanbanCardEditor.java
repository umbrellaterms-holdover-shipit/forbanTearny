package toys;

import capabilities.KanbanBoard.*;
import shared.Theme;
import javax.swing.*;
import java.awt.*;
import java.util.*;
import java.util.List;

public class KanbanCardEditor {

    /**
     * CardUpdate record holds the edited fields after a successful save.
     * Immutable snapshot of the draft state.
     */
    public record CardUpdate(
        String title,
        String description,
        List<String> labels,
        List<ChecklistItem> checklist,
        List<Comment> comments,
        List<String> dependencies
    ) {}

    private final Card original;
    private final List<Card> allCards;
    // Map of existing dependencies from the board: cardId -> list of dependency cardIds
    // Used for cycle detection. Cannot read from Card objects because Card does not expose getDependencies().
    private final Map<String, List<String>> existingDependencies;

    private String title;
    private String description;
    private final List<String> labels = new ArrayList<>();
    private final List<ChecklistItem> checklist = new ArrayList<>();
    private final List<Comment> comments = new ArrayList<>();
    private final List<String> dependencies = new ArrayList<>();

    private boolean deleted = false;
    private String validationError = null;

    private JDialog dialog;

    /**
     * Constructor with existing dependency map for cycle detection.
     * The two-argument constructor delegates to this with an empty map.
     */
    public KanbanCardEditor(Card card, List<Card> allCards, Map<String, List<String>> existingDependencies) {
        this.original = Objects.requireNonNull(card);
        this.allCards = Objects.requireNonNullElseGet(allCards, ArrayList::new);
        this.existingDependencies = Objects.requireNonNullElseGet(existingDependencies, HashMap::new);
        copyFromOriginal();
    }

    /**
     * Convenience constructor that assumes no existing dependencies (cycle detection limited to self-loops).
     * Provided for backward compatibility and simple usage.
     */
    public KanbanCardEditor(Card card, List<Card> allCards) {
        this(card, allCards, new HashMap<>());
    }

    private void copyFromOriginal() {
        this.title = original.getTitle();
        this.description = original.getDescription() != null ? original.getDescription() : "";
        this.labels.clear();
        this.labels.addAll(original.getLabels() != null ? original.getLabels() : List.of());
        this.checklist.clear();
        this.checklist.addAll(original.getChecklist() != null ? original.getChecklist() : List.of());
        this.comments.clear();
        this.comments.addAll(original.getComments() != null ? original.getComments() : List.of());
        // Cannot read dependencies from Card because getDependencies() is not exposed.
        // Start with empty; original dependencies are unknown and will be ignored on cancel.
        this.dependencies.clear();
    }

    // ---------- programmatic setters ----------
    public void setTitle(String title) { this.title = title; }
    public void setDescription(String description) { this.description = description; }
    public void addLabel(String label) { if (label != null && !label.isEmpty()) labels.add(label); }
    public void removeLabel(int index) { if (index >= 0 && index < labels.size()) labels.remove(index); }
    public void reorderLabels(int from, int to) {
        if (from >= 0 && from < labels.size() && to >= 0 && to < labels.size()) {
            String moved = labels.remove(from);
            labels.add(to, moved);
        }
    }
    public void addChecklistItem(ChecklistItem item) { if (item != null) checklist.add(item); }
    public void toggleChecklistItem(int index) {
        if (index >= 0 && index < checklist.size()) {
            ChecklistItem old = checklist.get(index);
            checklist.set(index, new ChecklistItem(old.getText(), !old.isDone()));
        }
    }
    public void removeChecklistItem(int index) {
        if (index >= 0 && index < checklist.size()) checklist.remove(index);
    }
    public void reorderChecklist(int from, int to) {
        if (from >= 0 && from < checklist.size() && to >= 0 && to < checklist.size()) {
            ChecklistItem moved = checklist.remove(from);
            checklist.add(to, moved);
        }
    }
    public void addComment(String text) {
        if (text != null && !text.isEmpty()) {
            comments.add(new Comment(text, System.currentTimeMillis()));
        }
    }
    public void setDependency(String cardId) {
        if (cardId != null && allCards.stream().anyMatch(c -> c.getId().equals(cardId))) {
            if (!dependencies.contains(cardId)) dependencies.add(cardId);
        }
    }
    public void removeDependency(int index) {
        if (index >= 0 && index < dependencies.size()) dependencies.remove(index);
    }

    // ---------- validation ----------
    /**
     * Validate current draft. Checks:
     * - Title non-empty and ≤120 chars
     * - All dependency card IDs exist in allCards
     * - No dependency cycles (including existing dependencies from the board)
     */
    public boolean validate() {
        if (title == null || title.trim().isEmpty()) {
            validationError = "Title is required.";
            return false;
        }
        if (title.length() > 120) {
            validationError = "Title must be 120 characters or fewer.";
            return false;
        }
        for (String dep : dependencies) {
            if (allCards.stream().noneMatch(c -> c.getId().equals(dep))) {
                validationError = "Dependency card ID not found: " + dep;
                return false;
            }
        }
        // Build directed graph for cycle detection: all cards (nodes) with their dependencies.
        // Use existingDependencies map for other cards (since Card.getDependencies() not available).
        Map<String, List<String>> graph = new HashMap<>();
        for (Card c : allCards) {
            String cid = c.getId();
            graph.putIfAbsent(cid, new ArrayList<>());
            // Add existing dependencies from the provided map (if any)
            List<String> existingDeps = existingDependencies.get(cid);
            if (existingDeps != null) {
                for (String d : existingDeps) {
                    if (allCards.stream().anyMatch(c2 -> c2.getId().equals(d))) {
                        graph.get(cid).add(d);
                    }
                }
            }
        }
        // Add this card's proposed dependencies (override any existing ones for this card)
        graph.put(original.getId(), new ArrayList<>(dependencies));

        // DFS cycle detection
        Set<String> visited = new HashSet<>();
        Set<String> inStack = new HashSet<>();
        for (String node : graph.keySet()) {
            if (hasCycle(node, graph, visited, inStack)) {
                validationError = "Dependency cycle detected involving card: " + node;
                return false;
            }
        }
        validationError = null;
        return true;
    }

    private boolean hasCycle(String node, Map<String, List<String>> graph, Set<String> visited, Set<String> inStack) {
        if (inStack.contains(node)) return true;
        if (visited.contains(node)) return false;
        visited.add(node);
        inStack.add(node);
        List<String> neighbors = graph.get(node);
        if (neighbors != null) {
            for (String neighbor : neighbors) {
                if (hasCycle(neighbor, graph, visited, inStack)) return true;
            }
        }
        inStack.remove(node);
        return false;
    }

    public String getValidationError() { return validationError; }

    // ---------- save / cancel / delete ----------
    /**
     * Returns a CardUpdate snapshot of the current draft if valid, else null.
     * The returned record is a snapshot; further edits to the editor do not affect it.
     */
    public CardUpdate save() {
        if (!validate()) return null;
        return new CardUpdate(title, description, new ArrayList<>(labels),
            new ArrayList<>(checklist), new ArrayList<>(comments), new ArrayList<>(dependencies));
    }

    /** Reset all fields to original card values (ignoring original dependencies). */
    public void cancel() { copyFromOriginal(); deleted = false; }

    public void delete() { deleted = true; }
    public boolean isDeleted() { return deleted; }

    // ---------- UI dialog ----------
    public void open(JFrame parent) {
        if (dialog != null) { dialog.toFront(); return; }
        dialog = new JDialog(parent, "Edit Card", true);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) { dialog = null; }
        });

        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBackground(Theme.BG);
        panel.setBorder(Theme.inset(12));

        // title field
        JTextField titleField = new JTextField(title, 30);
        titleField.setBackground(Theme.FIELD);
        titleField.setForeground(Theme.TEXT);
        titleField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { title = titleField.getText(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { title = titleField.getText(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { title = titleField.getText(); }
        });

        // description area
        JTextArea descArea = new JTextArea(description, 6, 30);
        descArea.setBackground(Theme.FIELD);
        descArea.setForeground(Theme.TEXT);
        descArea.setLineWrap(true);
        descArea.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { description = descArea.getText(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { description = descArea.getText(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { description = descArea.getText(); }
        });

        // labels panel
        JPanel labelsPanel = new JPanel(new BorderLayout(4, 4));
        labelsPanel.setOpaque(false);
        DefaultListModel<String> labelModel = new DefaultListModel<>();
        labels.forEach(labelModel::addElement);
        JList<String> labelList = new JList<>(labelModel);
        labelList.setBackground(Theme.FIELD);
        labelList.setForeground(Theme.TEXT);
        JButton addLabelBtn = Theme.action("Add Label", () -> {
            String lbl = JOptionPane.showInputDialog(dialog, "Label:");
            if (lbl != null && !lbl.trim().isEmpty()) {
                labelModel.addElement(lbl.trim());
                labels.add(lbl.trim());
            }
        });
        JButton removeLabelBtn = Theme.action("Remove", () -> {
            int idx = labelList.getSelectedIndex();
            if (idx >= 0) {
                labelModel.remove(idx);
                labels.remove(idx);
            }
        });
        JPanel labelBtns = Theme.row();
        labelBtns.add(addLabelBtn);
        labelBtns.add(removeLabelBtn);
        labelsPanel.add(new JScrollPane(labelList), BorderLayout.CENTER);
        labelsPanel.add(labelBtns, BorderLayout.SOUTH);

        // checklist panel
        JPanel checkPanel = new JPanel(new BorderLayout(4, 4));
        checkPanel.setOpaque(false);
        DefaultListModel<ChecklistItem> checkModel = new DefaultListModel<>();
        checklist.forEach(checkModel::addElement);
        JList<ChecklistItem> checkList = new JList<>(checkModel);
        checkList.setBackground(Theme.FIELD);
        checkList.setForeground(Theme.TEXT);
        checkList.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {
                ChecklistItem item = (ChecklistItem) value;
                String text = (item.isDone() ? "[x] " : "[ ] ") + item.getText();
                return super.getListCellRendererComponent(list, text, index, isSelected, cellHasFocus);
            }
        });
        JButton addCheckBtn = Theme.action("Add Item", () -> {
            String txt = JOptionPane.showInputDialog(dialog, "Item:");
            if (txt != null && !txt.trim().isEmpty()) {
                ChecklistItem ci = new ChecklistItem(txt.trim(), false);
                checkModel.addElement(ci);
                checklist.add(ci);
            }
        });
        JButton toggleCheckBtn = Theme.action("Toggle", () -> {
            int idx = checkList.getSelectedIndex();
            if (idx >= 0) {
                toggleChecklistItem(idx);
                checkModel.set(idx, checklist.get(idx));
            }
        });
        JButton removeCheckBtn = Theme.action("Remove", () -> {
            int idx = checkList.getSelectedIndex();
            if (idx >= 0) {
                checkModel.remove(idx);
                checklist.remove(idx);
            }
        });
        JPanel checkBtns = Theme.row();
        checkBtns.add(addCheckBtn);
        checkBtns.add(toggleCheckBtn);
        checkBtns.add(removeCheckBtn);
        checkPanel.add(new JScrollPane(checkList), BorderLayout.CENTER);
        checkPanel.add(checkBtns, BorderLayout.SOUTH);

        // comments panel
        JPanel commentPanel = new JPanel(new BorderLayout(4, 4));
        commentPanel.setOpaque(false);
        DefaultListModel<String> commentModel = new DefaultListModel<>();
        comments.forEach(c -> commentModel.addElement(c.getTimestamp() + ": " + c.getText()));
        JList<String> commentList = new JList<>(commentModel);
        commentList.setBackground(Theme.FIELD);
        commentList.setForeground(Theme.TEXT);
        JButton addCommentBtn = Theme.action("Add Comment", () -> {
            String txt = JOptionPane.showInputDialog(dialog, "Comment:");
            if (txt != null && !txt.trim().isEmpty()) {
                long ts = System.currentTimeMillis();
                comments.add(new Comment(txt.trim(), ts));
                commentModel.addElement(ts + ": " + txt.trim());
            }
        });
        commentPanel.add(new JScrollPane(commentList), BorderLayout.CENTER);
        commentPanel.add(addCommentBtn, BorderLayout.SOUTH);

        // dependency picker
        JPanel depPanel = new JPanel(new BorderLayout(4, 4));
        depPanel.setOpaque(false);
        DefaultListModel<String> depModel = new DefaultListModel<>();
        dependencies.forEach(depModel::addElement);
        JList<String> depList = new JList<>(depModel);
        depList.setBackground(Theme.FIELD);
        depList.setForeground(Theme.TEXT);
        JComboBox<String> depCombo = new JComboBox<>();
        depCombo.setBackground(Theme.FIELD);
        depCombo.setForeground(Theme.TEXT);
        allCards.stream().filter(c -> !c.getId().equals(original.getId())).forEach(c -> depCombo.addItem(c.getId()));
        JButton addDepBtn = Theme.action("Add", () -> {
            String selected = (String) depCombo.getSelectedItem();
            if (selected != null && !depModel.contains(selected)) {
                depModel.addElement(selected);
                dependencies.add(selected);
            }
        });
        JButton removeDepBtn = Theme.action("Remove", () -> {
            int idx = depList.getSelectedIndex();
            if (idx >= 0) {
                depModel.remove(idx);
                dependencies.remove(idx);
            }
        });
        JPanel depBtns = Theme.row();
        depBtns.add(depCombo);
        depBtns.add(addDepBtn);
        depBtns.add(removeDepBtn);
        depPanel.add(new JScrollPane(depList), BorderLayout.CENTER);
        depPanel.add(depBtns, BorderLayout.SOUTH);

        // buttons
        JPanel buttonRow = Theme.row();
        JButton saveBtn = Theme.action("Save", () -> {
            if (validate()) {
                dialog.dispose();
            } else {
                JOptionPane.showMessageDialog(dialog, validationError, "Validation Error", JOptionPane.ERROR_MESSAGE);
            }
        });
        JButton cancelBtn = Theme.action("Cancel", () -> {
            cancel();
            dialog.dispose();
        });
        JButton deleteBtn = Theme.action("Delete", () -> {
            int confirm = JOptionPane.showConfirmDialog(dialog, "Delete this card?", "Confirm", JOptionPane.YES_NO_OPTION);
            if (confirm == JOptionPane.YES_OPTION) {
                delete();
                dialog.dispose();
            }
        });
        buttonRow.add(saveBtn);
        buttonRow.add(cancelBtn);
        buttonRow.add(deleteBtn);

        // layout
        JPanel north = new JPanel(new GridBagLayout());
        north.setOpaque(false);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0; gbc.gridy = 0; gbc.anchor = GridBagConstraints.WEST;
        gbc.insets = new Insets(4, 4, 4, 4);
        north.add(new JLabel("Title:"), gbc);
        gbc.gridy = 1;
        north.add(new JLabel("Description:"), gbc);
        gbc.gridx = 1; gbc.gridy = 0; gbc.fill = GridBagConstraints.HORIZONTAL; gbc.weightx = 1.0;
        north.add(titleField, gbc);
        gbc.gridy = 1; gbc.fill = GridBagConstraints.BOTH; gbc.weighty = 1.0;
        north.add(new JScrollPane(descArea), gbc);

        JTabbedPane tabs = new JTabbedPane();
        tabs.setBackground(Theme.BG);
        tabs.setForeground(Theme.TEXT);
        tabs.addTab("Labels", labelsPanel);
        tabs.addTab("Checklist", checkPanel);
        tabs.addTab("Comments", commentPanel);
        tabs.addTab("Dependencies", depPanel);

        panel.add(north, BorderLayout.NORTH);
        panel.add(tabs, BorderLayout.CENTER);
        panel.add(buttonRow, BorderLayout.SOUTH);

        dialog.add(panel);
        dialog.pack();
        dialog.setLocationRelativeTo(parent);
        dialog.setVisible(true);
    }
}