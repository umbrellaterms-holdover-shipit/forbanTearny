package tests;

import toys.KanbanCardEditor;
import toys.KanbanCardEditor.CardUpdate;
import capabilities.KanbanBoard.*;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.HashMap;

public class KanbanCardEditorTest {
    public static void main(String[] args) {
        testEditCancel();
        testValidationEmptyTitle();
        testValidationDependencyNotFound();
        testChecklistUpdate();
        testLabelUpdate();
        testDependencyChoice();
        testSaveReturnsChangedModel();
        testCancelNoChange();
        testValidationCycleRejection();
        testChecklistToggleAndRemove();
        testDependencyAddRemove();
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

    // Test that save returns a CardUpdate reflecting actual changes made via setters
    static void testSaveReturnsChangedModel() {
        Card card = new Card("C6", "Original");
        KanbanCardEditor editor = new KanbanCardEditor(card, List.of(card));
        editor.setTitle("Updated Title");
        editor.setDescription("New description");
        editor.addLabel("urgent");
        editor.addChecklistItem(new ChecklistItem("Step 1", false));
        editor.addComment("First comment");
        // No dependency set to avoid cycle issues
        CardUpdate result = editor.save();
        if (result == null) {
            throw new AssertionError("Save should succeed with valid data");
        }
        if (!"Updated Title".equals(result.title())) {
            throw new AssertionError("Title not updated in save result");
        }
        if (!"New description".equals(result.description())) {
            throw new AssertionError("Description not updated in save result");
        }
        if (!result.labels().contains("urgent")) {
            throw new AssertionError("Label not present in save result");
        }
        if (result.checklist().size() != 1 || !"Step 1".equals(result.checklist().get(0).getText())) {
            throw new AssertionError("Checklist not updated in save result");
        }
        if (result.comments().size() != 1 || !"First comment".equals(result.comments().get(0).getText())) {
            throw new AssertionError("Comment not updated in save result");
        }
    }

    // Test that cancel restores original state and save after cancel returns original data
    static void testCancelNoChange() {
        Card card = new Card("C7", "Original Title");
        // Original description is null; editor initializes to "" if null
        KanbanCardEditor editor = new KanbanCardEditor(card, List.of(card));
        editor.setTitle("Changed");
        editor.setDescription("Changed desc");
        editor.addLabel("newlabel");
        editor.addChecklistItem(new ChecklistItem("new item", false));
        editor.cancel();
        CardUpdate result = editor.save();
        if (result == null) {
            throw new AssertionError("Save after cancel should succeed");
        }
        if (!"Original Title".equals(result.title())) {
            throw new AssertionError("Title should be original after cancel");
        }
        // Original description is null, editor stores "" after cancel
        if (!"".equals(result.description())) {
            throw new AssertionError("Description should be empty after cancel (original was null)");
        }
        if (!result.labels().isEmpty()) {
            throw new AssertionError("Labels should be empty after cancel");
        }
        if (!result.checklist().isEmpty()) {
            throw new AssertionError("Checklist should be empty after cancel");
        }
    }

    // Test that cycle detection rejects a dependency that would create a cycle
    static void testValidationCycleRejection() {
        Card cardA = new Card("A", "Card A");
        Card cardB = new Card("B", "Card B");
        // Simulate existing dependency B -> A via the existingDependencies map
        Map<String, List<String>> existingDeps = new HashMap<>();
        existingDeps.put("B", List.of("A"));
        List<Card> all = List.of(cardA, cardB);
        KanbanCardEditor editor = new KanbanCardEditor(cardA, all, existingDeps);
        // Try to add dependency A -> B, creating cycle A -> B -> A
        editor.setDependency("B");
        if (editor.validate()) {
            throw new AssertionError("Cycle should be detected and validation should fail");
        }
        if (editor.getValidationError() == null || !editor.getValidationError().contains("cycle")) {
            throw new AssertionError("Validation error should mention cycle");
        }
    }

    // Test checklist toggle and remove with multiple items
    static void testChecklistToggleAndRemove() {
        Card card = new Card("C8", "Checklist test");
        KanbanCardEditor editor = new KanbanCardEditor(card, List.of(card));
        editor.addChecklistItem(new ChecklistItem("Item 1", false));
        editor.addChecklistItem(new ChecklistItem("Item 2", false));
        editor.addChecklistItem(new ChecklistItem("Item 3", false));
        editor.toggleChecklistItem(1); // toggle Item 2 to done
        editor.removeChecklistItem(0); // remove Item 1
        CardUpdate result = editor.save();
        if (result == null || result.checklist().size() != 2) {
            throw new AssertionError("Checklist should have 2 items after removal");
        }
        // Remaining items: Item 2 (done), Item 3 (not done)
        if (!result.checklist().get(0).isDone() || !"Item 2".equals(result.checklist().get(0).getText())) {
            throw new AssertionError("First remaining item should be Item 2 and done");
        }
        if (result.checklist().get(1).isDone() || !"Item 3".equals(result.checklist().get(1).getText())) {
            throw new AssertionError("Second remaining item should be Item 3 and not done");
        }
    }

    // Test dependency add and remove with multiple dependencies
    static void testDependencyAddRemove() {
        Card card1 = new Card("X1", "First");
        Card card2 = new Card("X2", "Second");
        Card card3 = new Card("X3", "Third");
        List<Card> all = List.of(card1, card2, card3);
        KanbanCardEditor editor = new KanbanCardEditor(card1, all);
        editor.setDependency("X2");
        editor.setDependency("X3");
        if (!editor.validate()) {
            throw new AssertionError("Valid dependencies should pass validation");
        }
        CardUpdate result = editor.save();
        if (result == null || result.dependencies().size() != 2) {
            throw new AssertionError("Should have 2 dependencies");
        }
        if (!result.dependencies().contains("X2") || !result.dependencies().contains("X3")) {
            throw new AssertionError("Dependencies should contain X2 and X3");
        }
        // Remove first dependency (X2)
        editor.removeDependency(0);
        result = editor.save();
        if (result == null || result.dependencies().size() != 1) {
            throw new AssertionError("Should have 1 dependency after removal");
        }
        if (!result.dependencies().contains("X3")) {
            throw new AssertionError("Remaining dependency should be X3");
        }
    }
}