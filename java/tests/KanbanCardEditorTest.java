package tests;

import toys.KanbanCardEditor;
import toys.KanbanCardEditor.CardUpdate;
import capabilities.KanbanBoard.*;
import java.util.List;
import java.util.ArrayList;

public class KanbanCardEditorTest {
    public static void main(String[] args) {
        testEditCancel();
        testValidationEmptyTitle();
        testValidationDependencyNotFound();
        testChecklistUpdate();
        testLabelUpdate();
        testDependencyChoice();
        System.out.println("All KanbanCardEditor tests passed.");
    }

    static void testEditCancel() {
        Card card = new Card("C1", "Original Title");
        KanbanCardEditor editor = new KanbanCardEditor(card, List.of(card));
        editor.setTitle("Modified Title");
        editor.cancel();
        CardUpdate result = editor.save();
        if (result == null || !"Original Title".equals(result.title())) {
            throw new AssertionError("Cancel did not restore original title");
        }
    }

    static void testValidationEmptyTitle() {
        Card card = new Card("C2", "Something");
        KanbanCardEditor editor = new KanbanCardEditor(card, List.of(card));
        editor.setTitle("");
        if (editor.validate() != false) {
            throw new AssertionError("Empty title should be invalid");
        }
        if (editor.getValidationError() == null || !editor.getValidationError().contains("Title is required")) {
            throw new AssertionError("Validation error message missing");
        }
    }

    static void testValidationDependencyNotFound() {
        Card card = new Card("C3", "Card with dep");
        KanbanCardEditor editor = new KanbanCardEditor(card, List.of(card));
        editor.setDependency("NONEXISTENT");
        if (editor.validate() != false) {
            throw new AssertionError("Non-existent dependency should be invalid");
        }
        if (editor.getValidationError() == null || !editor.getValidationError().contains("not found")) {
            throw new AssertionError("Validation error for missing dep missing");
        }
    }

    static void testChecklistUpdate() {
        Card card = new Card("C4", "Checklist test");
        KanbanCardEditor editor = new KanbanCardEditor(card, List.of(card));
        editor.addChecklistItem(new ChecklistItem("Task 1", false));
        editor.addChecklistItem(new ChecklistItem("Task 2", false));
        editor.toggleChecklistItem(0);
        editor.removeChecklistItem(1);
        CardUpdate result = editor.save();
        if (result == null || result.checklist().size() != 1) {
            throw new AssertionError("Checklist should have 1 item after removal");
        }
        if (!result.checklist().get(0).isDone()) {
            throw new AssertionError("First checklist item should be toggled done");
        }
    }

    static void testLabelUpdate() {
        Card card = new Card("C5", "Label test");
        KanbanCardEditor editor = new KanbanCardEditor(card, List.of(card));
        editor.addLabel("bug");
        editor.addLabel("feature");
        editor.addLabel("urgent");
        editor.removeLabel(1);
        editor.reorderLabels(1, 0);
        CardUpdate result = editor.save();
        if (result == null || result.labels().size() != 2) {
            throw new AssertionError("Labels should have 2 items");
        }
        if (!"urgent".equals(result.labels().get(0)) || !"bug".equals(result.labels().get(1))) {
            throw new AssertionError("Labels order incorrect after reorder");
        }
    }

    static void testDependencyChoice() {
        Card card1 = new Card("D1", "First");
        Card card2 = new Card("D2", "Second");
        List<Card> all = List.of(card1, card2);
        KanbanCardEditor editor = new KanbanCardEditor(card1, all);
        editor.setDependency("D2");
        if (!editor.validate()) {
            throw new AssertionError("Valid dependency should pass validation");
        }
        CardUpdate result = editor.save();
        if (result == null || !result.dependencies().contains("D2")) {
            throw new AssertionError("Dependency not saved");
        }
        editor.removeDependency(0);
        result = editor.save();
        if (result != null && !result.dependencies().isEmpty()) {
            throw new AssertionError("Dependency should be removed");
        }
    }
}