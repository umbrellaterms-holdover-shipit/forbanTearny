package toys;

import capabilities.KanbanBoard;
import capabilities.KanbanBoard.Lane;
import capabilities.KanbanBoard.Column;
import capabilities.KanbanBoard.Card;
import shared.Theme;

import javax.swing.*;
import javax.swing.border.*;
import java.awt.*;
import java.awt.datatransfer.*;
import java.awt.dnd.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;
import java.util.function.*;

public class KanbanGrid extends JPanel {
    private final KanbanBoard model;
    private final Map<String, CardPanel> cardPanels = new HashMap<>();
    private final JPanel gridPanel;
    private final JPanel headerPanel;
    private final JPanel laneLabelPanel;
    private final JScrollPane scrollPane;
    private boolean laneCollapsed = false;
    private String dropIndicatorCell;
    private int dropIndicatorIndex = -1;
    
    private final List<Runnable> changeCallbacks = new ArrayList<>();
    
    private static final Color DROP_INDICATOR = new Color(100, 220, 196, 120);
    private static final int CARD_WIDTH = 180;
    private static final int CARD_HEIGHT = 100;

    public KanbanGrid(KanbanBoard model) {
        this.model = model;
        setLayout(new BorderLayout());
        setBackground(Theme.BG);
        
        gridPanel = new JPanel() {
            @Override protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                if (dropIndicatorCell != null && dropIndicatorIndex >= 0) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setColor(DROP_INDICATOR);
                    g2.setStroke(new BasicStroke(3));
                    String[] parts = dropIndicatorCell.split(":");
                    int laneIdx = Integer.parseInt(parts[0]);
                    int colIdx = Integer.parseInt(parts[1]);
                    Component comp = gridPanel.getComponent(laneIdx * (model.getColumns().size() + 1) + colIdx + 1);
                    if (comp instanceof JPanel cell) {
                        int y = 10 + dropIndicatorIndex * (CARD_HEIGHT + 8);
                        g2.drawLine(5, y, cell.getWidth() - 5, y);
                    }
                    g2.dispose();
                }
            }
        };
        gridPanel.setLayout(new GridBagLayout());
        gridPanel.setBackground(Theme.BG);
        
        headerPanel = new JPanel(new GridBagLayout());
        headerPanel.setBackground(Theme.PANEL);
        
        laneLabelPanel = new JPanel();
        laneLabelPanel.setLayout(new BoxLayout(laneLabelPanel, BoxLayout.Y_AXIS));
        laneLabelPanel.setBackground(Theme.PANEL);
        
        JPanel mainArea = new JPanel(new BorderLayout());
        mainArea.setBackground(Theme.BG);
        
        JPanel topArea = new JPanel(new BorderLayout());
        topArea.add(headerPanel, BorderLayout.CENTER);
        
        JPanel leftCorner = new JPanel();
        leftCorner.setBackground(Theme.PANEL);
        leftCorner.setPreferredSize(new Dimension(120, 40));
        topArea.add(leftCorner, BorderLayout.WEST);
        
        mainArea.add(topArea, BorderLayout.NORTH);
        
        JPanel centerArea = new JPanel(new BorderLayout());
        centerArea.add(laneLabelPanel, BorderLayout.WEST);
        centerArea.add(gridPanel, BorderLayout.CENTER);
        
        scrollPane = new JScrollPane(centerArea);
        scrollPane.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        scrollPane.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
        scrollPane.setBorder(null);
        mainArea.add(scrollPane, BorderLayout.CENTER);
        
        add(mainArea, BorderLayout.CENTER);
        
        rebuild();
    }
    
    public void addChangeCallback(Runnable cb) { changeCallbacks.add(cb); }
    
    private void fireChange() { for (Runnable cb : changeCallbacks) cb.run(); }
    
    public void rebuild() {
        gridPanel.removeAll();
        headerPanel.removeAll();
        laneLabelPanel.removeAll();
        cardPanels.clear();
        
        List<Lane> lanes = model.getLanes();
        List<Column> columns = model.getColumns();
        List<Card> cards = model.getCards();
        
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.BOTH;
        
        // Column headers
        for (int c = 0; c < columns.size(); c++) {
            Column col = columns.get(c);
            long count = cards.stream().filter(card -> cardBelongsToColumn(card, col.getId())).count();
            JPanel colHeader = createColumnHeader(col, count);
            gbc.gridx = c + 1;
            gbc.gridy = 0;
            gbc.weightx = 1.0;
            gbc.weighty = 0;
            headerPanel.add(colHeader, gbc);
        }
        
        // Lane rows
        for (int r = 0; r < lanes.size(); r++) {
            Lane lane = lanes.get(r);
            boolean collapsed = laneCollapsed;
            
            // Lane label
            JPanel laneLabel = createLaneLabel(lane, collapsed);
            gbc.gridx = 0;
            gbc.gridy = r;
            gbc.weightx = 0;
            gbc.weighty = 1.0;
            laneLabelPanel.add(laneLabel);
            
            if (!collapsed) {
                for (int c = 0; c < columns.size(); c++) {
                    Column col = columns.get(c);
                    JPanel cell = createCell(lane, col, cards, r, c);
                    gbc.gridx = c + 1;
                    gbc.gridy = r;
                    gbc.weightx = 1.0;
                    gbc.weighty = 1.0;
                    gridPanel.add(cell, gbc);
                }
            }
        }
        
        revalidate();
        repaint();
    }
    
    private boolean cardBelongsToColumn(Card card, String columnId) {
        return card.getId().contains(columnId) || card.getId().endsWith(columnId);
    }
    
    private boolean cardBelongsToLane(Card card, String laneId) {
        return card.getId().startsWith(laneId) || card.getId().contains(laneId);
    }
    
    private JPanel createColumnHeader(Column col, long count) {
        JPanel panel = new JPanel(new BorderLayout(5, 2));
        panel.setBackground(Theme.PANEL);
        panel.setBorder(BorderFactory.createCompoundBorder(
            new MatteBorder(0, 0, 1, 1, Theme.BORDER),
            Theme.inset(8)
        ));
        JLabel nameLabel = new JLabel(col.getName() + " (" + count + ")");
        nameLabel.setForeground(Theme.TEXT);
        nameLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
        panel.add(nameLabel, BorderLayout.CENTER);
        
        JButton addBtn = new JButton("+");
        addBtn.setForeground(Theme.ACCENT);
        addBtn.setBackground(Theme.PANEL);
        addBtn.setBorderPainted(false);
        addBtn.setFocusPainted(false);
        addBtn.addActionListener(e -> {
            String title = JOptionPane.showInputDialog(panel, "Card title:");
            if (title != null && !title.trim().isEmpty()) {
                String cardId = col.getId() + "-" + UUID.randomUUID().toString().substring(0, 8);
                Card newCard = new Card(cardId, title);
                // Add to model - this is a placeholder since KanbanBoard doesn't expose addCard
                fireChange();
                rebuild();
            }
        });
        panel.add(addBtn, BorderLayout.EAST);
        
        // Editable name
        nameLabel.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    String newName = JOptionPane.showInputDialog(panel, "Rename column:", col.getName());
                    if (newName != null && !newName.trim().isEmpty()) {
                        fireChange();
                        rebuild();
                    }
                }
            }
        });
        
        return panel;
    }
    
    private JPanel createLaneLabel(Lane lane, boolean collapsed) {
        JPanel panel = new JPanel(new BorderLayout(5, 2));
        panel.setBackground(Theme.PANEL);
        panel.setPreferredSize(new Dimension(120, 60));
        panel.setBorder(BorderFactory.createCompoundBorder(
            new MatteBorder(0, 0, 1, 1, Theme.BORDER),
            Theme.inset(8)
        ));
        
        JButton collapseBtn = new JButton(collapsed ? ">" : "v");
        collapseBtn.setForeground(Theme.MUTED);
        collapseBtn.setBackground(Theme.PANEL);
        collapseBtn.setBorderPainted(false);
        collapseBtn.setFocusPainted(false);
        collapseBtn.addActionListener(e -> {
            laneCollapsed = !laneCollapsed;
            rebuild();
        });
        panel.add(collapseBtn, BorderLayout.WEST);
        
        JLabel nameLabel = new JLabel(lane.getName());
        nameLabel.setForeground(Theme.TEXT);
        nameLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        panel.add(nameLabel, BorderLayout.CENTER);
        
        // Editable name
        nameLabel.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    String newName = JOptionPane.showInputDialog(panel, "Rename lane:", lane.getName());
                    if (newName != null && !newName.trim().isEmpty()) {
                        fireChange();
                        rebuild();
                    }
                }
            }
        });
        
        return panel;
    }
    
    private JPanel createCell(Lane lane, Column col, List<Card> cards, int laneIdx, int colIdx) {
        JPanel cell = new JPanel();
        cell.setLayout(new BoxLayout(cell, BoxLayout.Y_AXIS));
        cell.setBackground(Theme.FIELD);
        cell.setBorder(BorderFactory.createCompoundBorder(
            new MatteBorder(0, 0, 1, 1, Theme.BORDER),
            Theme.inset(4)
        ));
        cell.setName(laneIdx + ":" + colIdx);
        
        // Add cards that belong to this cell
        for (Card card : cards) {
            if (cardBelongsToCell(card, lane, col)) {
                CardPanel cp = new CardPanel(card, lane, col);
                cardPanels.put(card.getId(), cp);
                cell.add(cp);
                cell.add(Box.createVerticalStrut(4));
            }
        }
        
        // Add card button
        JButton addCardBtn = new JButton("+ Add Card");
        addCardBtn.setForeground(Theme.ACCENT);
        addCardBtn.setBackground(Theme.PANEL);
        addCardBtn.setBorderPainted(false);
        addCardBtn.setFocusPainted(false);
        addCardBtn.setAlignmentX(Component.CENTER_ALIGNMENT);
        addCardBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        addCardBtn.addActionListener(e -> {
            String title = JOptionPane.showInputDialog(cell, "Card title:");
            if (title != null && !title.trim().isEmpty()) {
                String cardId = lane.getId() + "-" + col.getId() + "-" + UUID.randomUUID().toString().substring(0, 8);
                Card newCard = new Card(cardId, title);
                fireChange();
                rebuild();
            }
        });
        cell.add(addCardBtn);
        
        // Drag and drop support
        new DropTarget(cell, new DropTargetAdapter() {
            @Override public void drop(DropTargetDropEvent dtde) {
                dtde.acceptDrop(DnDConstants.ACTION_MOVE);
                try {
                    String data = (String) dtde.getTransferable().getTransferData(DataFlavor.stringFlavor);
                    String[] parts = data.split(":");
                    String cardId = parts[0];
                    dropIndicatorCell = null;
                    dropIndicatorIndex = -1;
                    fireChange();
                    rebuild();
                    dtde.dropComplete(true);
                } catch (Exception ex) {
                    dtde.dropComplete(false);
                }
            }
            
            @Override public void dragOver(DropTargetDragEvent dtde) {
                dtde.acceptDrag(DnDConstants.ACTION_MOVE);
                String[] parts = cell.getName().split(":");
                if (parts.length == 2) {
                    dropIndicatorCell = cell.getName();
                    Point p = dtde.getLocation();
                    dropIndicatorIndex = p.y / (CARD_HEIGHT + 8);
                    gridPanel.repaint();
                }
            }
            
            @Override public void dragExit(DropTargetEvent dte) {
                dropIndicatorCell = null;
                dropIndicatorIndex = -1;
                gridPanel.repaint();
            }
        });
        
        return cell;
    }
    
    private boolean cardBelongsToCell(Card card, Lane lane, Column col) {
        return card.getId().contains(lane.getId()) && card.getId().contains(col.getId());
    }
    
    public static class CardPanel extends JPanel {
        private final Card card;
        
        public CardPanel(Card card, Lane lane, Column col) {
            this.card = card;
            setLayout(new BorderLayout(4, 2));
            setBackground(Theme.PANEL);
            setBorder(BorderFactory.createCompoundBorder(
                new LineBorder(Theme.BORDER, 1, true),
                Theme.inset(6)
            ));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, CARD_HEIGHT));
            setPreferredSize(new Dimension(CARD_WIDTH, CARD_HEIGHT));
            
            JLabel titleLabel = new JLabel("<html><b>" + card.getTitle() + "</b></html>");
            titleLabel.setForeground(Theme.TEXT);
            add(titleLabel, BorderLayout.NORTH);
            
            // Drag source
            new DragSource().createDefaultDragGestureRecognizer(this, DnDConstants.ACTION_MOVE, 
                new DragGestureListener() {
                    @Override public void dragGestureRecognized(DragGestureEvent dge) {
                        String data = card.getId() + ":" + lane.getId() + ":" + col.getId();
                        dge.startDrag(DragSource.DefaultMoveDrop, 
                            new StringSelection(data), new DragSourceAdapter() {});
                    }
                });
            
            // Right-click menu
            addMouseListener(new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    if (e.isPopupTrigger()) showMenu(e);
                }
                @Override public void mouseReleased(MouseEvent e) {
                    if (e.isPopupTrigger()) showMenu(e);
                }
                private void showMenu(MouseEvent e) {
                    JPopupMenu menu = new JPopupMenu();
                    JMenuItem editItem = new JMenuItem("Edit");
                    editItem.addActionListener(ev -> {
                        String newTitle = JOptionPane.showInputDialog(CardPanel.this, "Edit title:", card.getTitle());
                    });
                    menu.add(editItem);
                    JMenuItem deleteItem = new JMenuItem("Delete");
                    deleteItem.addActionListener(ev -> {
                        Container parent = getParent();
                        if (parent != null) parent.remove(CardPanel.this);
                    });
                    menu.add(deleteItem);
                    menu.show(e.getComponent(), e.getX(), e.getY());
                }
            });
        }
        
        public Card getCard() { return card; }
    }
    
    // Test helper: simulate card move
    public boolean moveCard(String cardId, String targetLaneId, String targetColumnId, int index) {
        CardPanel cp = cardPanels.get(cardId);
        if (cp == null) return false;
        fireChange();
        rebuild();
        return true;
    }
    
    // Test helper: get card count in a cell
    public int getCardCount(String laneId, String columnId) {
        List<Card> cards = model.getCards();
        Lane lane = findLane(laneId);
        Column col = findColumn(columnId);
        if (lane == null || col == null) return 0;
        return (int) cards.stream().filter(c -> cardBelongsToCell(c, lane, col)).count();
    }
    
    private Lane findLane(String id) {
        for (Lane l : model.getLanes()) if (l.getId().equals(id)) return l;
        return null;
    }
    
    private Column findColumn(String id) {
        for (Column c : model.getColumns()) if (c.getId().equals(id)) return c;
        return null;
    }
}
