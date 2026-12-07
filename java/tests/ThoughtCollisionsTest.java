package capabilities;

import java.util.Locale;

public final class ThoughtCollisionsTest {

    public static void main(String[] args) {
        // 1. Prompt constants are present and non-null
        assertNotNull(ThoughtCollisions.ASSOCIATION_SYSTEM_PROMPT, "ASSOCIATION_SYSTEM_PROMPT must not be null");
        assertNotNull(ThoughtCollisions.COLLISION_SYSTEM_PROMPT, "COLLISION_SYSTEM_PROMPT must not be null");

        // Verify key excerpts from original pipeline are preserved
        assertTrue(ThoughtCollisions.ASSOCIATION_SYSTEM_PROMPT.contains("Your job is to make ASSOCIATIONS from small clusters inside it."),
            "ASSOCIATION_SYSTEM_PROMPT must contain the job instruction");
        assertTrue(ThoughtCollisions.ASSOCIATION_SYSTEM_PROMPT.contains("a friendship that went to the wrong place without pointing in the wrong direction"),
            "ASSOCIATION_SYSTEM_PROMPT must contain the first good example");
        assertTrue(ThoughtCollisions.ASSOCIATION_SYSTEM_PROMPT.contains("something becomes cute because a barcode approves it"),
            "ASSOCIATION_SYSTEM_PROMPT must contain the second good example");
        assertTrue(ThoughtCollisions.ASSOCIATION_SYSTEM_PROMPT.contains("relationships can be complicated"),
            "ASSOCIATION_SYSTEM_PROMPT must contain the first bad example");
        assertTrue(ThoughtCollisions.COLLISION_SYSTEM_PROMPT.contains("Try to imagine one possible interaction between these two associations."),
            "COLLISION_SYSTEM_PROMPT must contain the job instruction");
        assertTrue(ThoughtCollisions.COLLISION_SYSTEM_PROMPT.contains("inspection may destroy the property required for certification"),
            "COLLISION_SYSTEM_PROMPT must contain the first good example");
        assertTrue(ThoughtCollisions.COLLISION_SYSTEM_PROMPT.contains("NO ASSOCIATION"),
            "COLLISION_SYSTEM_PROMPT must contain NO ASSOCIATION");

        // 2. buildCollisionPrompt produces correct format
        String assocA = "a machine identifies an input by partially destroying it";
        String assocB = "products need permission to possess certain traits";
        String prompt = ThoughtCollisions.buildCollisionPrompt(assocA, assocB);
        assertTrue(prompt.contains("ASSOCIATION A:\n" + assocA), "Prompt must contain ASSOCIATION A with the given text");
        assertTrue(prompt.contains("ASSOCIATION B:\n" + assocB), "Prompt must contain ASSOCIATION B with the given text");
        assertTrue(prompt.contains("\n\n"), "Prompt must have blank line between sections");

        // 3. parseCollisionResponse with null input
        ThoughtCollisions.CollisionResult result = ThoughtCollisions.parseCollisionResponse(null, assocA, assocB);
        assertNotNull(result, "parseCollisionResponse must never return null");
        assertFalse(result.hasCollision(), "Null response should yield no collision");
        assertEquals(assocA, result.sourceA(), "sourceA must match");
        assertEquals(assocB, result.sourceB(), "sourceB must match");

        // 4. parseCollisionResponse with empty string
        result = ThoughtCollisions.parseCollisionResponse("", assocA, assocB);
        assertFalse(result.hasCollision(), "Empty response should yield no collision");

        // 5. parseCollisionResponse with whitespace-only string
        result = ThoughtCollisions.parseCollisionResponse("   \n\t  ", assocA, assocB);
        assertFalse(result.hasCollision(), "Whitespace-only response should yield no collision");

        // 6. parseCollisionResponse with exact "NO ASSOCIATION"
        result = ThoughtCollisions.parseCollisionResponse("NO ASSOCIATION", assocA, assocB);
        assertFalse(result.hasCollision(), "Exact NO ASSOCIATION should yield no collision");

        // 7. parseCollisionResponse with "NO ASSOCIATION" plus extra (starts with)
        result = ThoughtCollisions.parseCollisionResponse("NO ASSOCIATION because nothing fits", assocA, assocB);
        assertFalse(result.hasCollision(), "Response starting with NO ASSOCIATION should yield no collision");

        // 8. parseCollisionResponse with lowercase "no association"
        result = ThoughtCollisions.parseCollisionResponse("no association", assocA, assocB);
        assertFalse(result.hasCollision(), "Lowercase no association should yield no collision");

        // 9. parseCollisionResponse with mixed case "No Association"
        result = ThoughtCollisions.parseCollisionResponse("No Association", assocA, assocB);
        assertFalse(result.hasCollision(), "Mixed case No Association should yield no collision");

        // 10. parseCollisionResponse returns no collision if response equals association A
        result = ThoughtCollisions.parseCollisionResponse(assocA, assocA, assocB);
        assertFalse(result.hasCollision(), "Response identical to association A should yield no collision");

        // 11. parseCollisionResponse returns no collision if response equals association B
        result = ThoughtCollisions.parseCollisionResponse(assocB, assocA, assocB);
        assertFalse(result.hasCollision(), "Response identical to association B should yield no collision");

        // 12. parseCollisionResponse returns collision for a novel idea
        String novelIdea = "inspection may destroy the property required for certification";
        result = ThoughtCollisions.parseCollisionResponse(novelIdea, assocA, assocB);
        assertTrue(result.hasCollision(), "A novel idea should yield a collision");
        assertEquals(novelIdea, result.result(), "result must equal the novel idea");

        // 13. parseCollisionResponse trims whitespace from response
        result = ThoughtCollisions.parseCollisionResponse("  " + novelIdea + "  ", assocA, assocB);
        assertTrue(result.hasCollision(), "Whitespace-padded novel idea should yield collision");
        assertEquals(novelIdea, result.result(), "result must be trimmed");

        // 14. Deterministic fixture: repeated malformed candidates
        // Test that "NO ASSOCIATION" with punctuation still yields no collision
        result = ThoughtCollisions.parseCollisionResponse("NO ASSOCIATION.", assocA, assocB);
        assertFalse(result.hasCollision(), "NO ASSOCIATION with period should yield no collision");

        result = ThoughtCollisions.parseCollisionResponse("no association!", assocA, assocB);
        assertFalse(result.hasCollision(), "no association with exclamation should yield no collision");

        // Test case where response is exactly "NO ASSOCIATION" but with leading/trailing space
        result = ThoughtCollisions.parseCollisionResponse("  NO ASSOCIATION  ", assocA, assocB);
        assertFalse(result.hasCollision(), "Whitespace around NO ASSOCIATION should yield no collision");

        // Test that response different from both but not starting with NO ASSOCIATION yields collision
        result = ThoughtCollisions.parseCollisionResponse("a new emergent property", assocA, assocB);
        assertTrue(result.hasCollision(), "A novel response should yield collision");
        assertEquals("a new emergent property", result.result(), "result must be the novel response");

        // 15. Reject multi-line responses (explanations or lists)
        result = ThoughtCollisions.parseCollisionResponse("line1\nline2", assocA, assocB);
        assertFalse(result.hasCollision(), "Multi-line response should yield no collision");

        result = ThoughtCollisions.parseCollisionResponse("first line\nsecond line\nthird", assocA, assocB);
        assertFalse(result.hasCollision(), "Multi-line response with three lines should yield no collision");

        // 16. Reject list-like responses (bulleted or numbered)
        result = ThoughtCollisions.parseCollisionResponse("- bullet item", assocA, assocB);
        assertFalse(result.hasCollision(), "Bulleted response should yield no collision");

        result = ThoughtCollisions.parseCollisionResponse("* asterisk item", assocA, assocB);
        assertFalse(result.hasCollision(), "Asterisk list response should yield no collision");

        result = ThoughtCollisions.parseCollisionResponse("1. numbered item", assocA, assocB);
        assertFalse(result.hasCollision(), "Numbered list response should yield no collision");

        result = ThoughtCollisions.parseCollisionResponse("2) parenthetical number", assocA, assocB);
        assertFalse(result.hasCollision(), "Parenthetical number response should yield no collision");

        // 17. Reject over-limit responses (length > 1024)
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            sb.append("overlimit");
        }
        String overLimit = sb.toString();
        assertTrue(overLimit.length() > 1024, "Test string must exceed 1024 characters");
        result = ThoughtCollisions.parseCollisionResponse(overLimit, assocA, assocB);
        assertFalse(result.hasCollision(), "Over-limit response should yield no collision");

        // 18. Provenance: valid collision yields SYNTHESIZED
        result = ThoughtCollisions.parseCollisionResponse("a new emergent property", assocA, assocB);
        assertTrue(result.hasCollision(), "A novel response should yield collision");
        assertEquals(ThoughtCollisions.Provenance.SYNTHESIZED, result.provenance(), "Valid collision provenance must be SYNTHESIZED");

        // 19. Provenance: no collision yields SOURCE
        result = ThoughtCollisions.parseCollisionResponse(null, assocA, assocB);
        assertFalse(result.hasCollision(), "Null response should yield no collision");
        assertEquals(ThoughtCollisions.Provenance.SOURCE, result.provenance(), "No collision provenance must be SOURCE");

        result = ThoughtCollisions.parseCollisionResponse("NO ASSOCIATION", assocA, assocB);
        assertFalse(result.hasCollision(), "NO ASSOCIATION should yield no collision");
        assertEquals(ThoughtCollisions.Provenance.SOURCE, result.provenance(), "No collision provenance must be SOURCE");

        result = ThoughtCollisions.parseCollisionResponse("", assocA, assocB);
        assertFalse(result.hasCollision(), "Empty response should yield no collision");
        assertEquals(ThoughtCollisions.Provenance.SOURCE, result.provenance(), "No collision provenance must be SOURCE");

        result = ThoughtCollisions.parseCollisionResponse("   \n\t  ", assocA, assocB);
        assertFalse(result.hasCollision(), "Whitespace-only response should yield no collision");
        assertEquals(ThoughtCollisions.Provenance.SOURCE, result.provenance(), "No collision provenance must be SOURCE");

        result = ThoughtCollisions.parseCollisionResponse(assocA, assocA, assocB);
        assertFalse(result.hasCollision(), "Response identical to association A should yield no collision");
        assertEquals(ThoughtCollisions.Provenance.SOURCE, result.provenance(), "No collision provenance must be SOURCE");

        result = ThoughtCollisions.parseCollisionResponse("line1\nline2", assocA, assocB);
        assertFalse(result.hasCollision(), "Multi-line response should yield no collision");
        assertEquals(ThoughtCollisions.Provenance.SOURCE, result.provenance(), "No collision provenance must be SOURCE");

        result = ThoughtCollisions.parseCollisionResponse("- bullet", assocA, assocB);
        assertFalse(result.hasCollision(), "Bulleted response should yield no collision");
        assertEquals(ThoughtCollisions.Provenance.SOURCE, result.provenance(), "No collision provenance must be SOURCE");

        System.out.println("All ThoughtCollisionsTest checks passed.");
    }

    private static void assertNotNull(Object obj, String message) {
        if (obj == null) {
            throw new AssertionError(message);
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void assertFalse(boolean condition, String message) {
        if (condition) {
            throw new AssertionError(message);
        }
    }

    private static void assertEquals(Object expected, Object actual, String message) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError(message + " expected: " + expected + " but got: " + actual);
        }
    }
}
