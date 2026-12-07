package capabilities;

import java.util.*;

public final class ThoughtNoveltyTest {
    public static void main(String[] args) {
        // Test 1: exact duplicate detection
        ThoughtNovelty novelty = new ThoughtNovelty(100, 10, 0.7);
        String thought1 = "a machine identifies an input by partially destroying it";
        ThoughtNovelty.NoveltyResult r1 = novelty.register(thought1, "test", "recipe1", 42);
        assert r1.isNovel() : "First registration should be novel";
        assert !r1.isExactDuplicate() : "Not exact duplicate";
        String id1 = r1.id();

        ThoughtNovelty.NoveltyResult r2 = novelty.register(thought1, "test", "recipe2", 99);
        assert r2.isExactDuplicate() : "Same thought should be exact duplicate";
        assert r2.id().equals(id1) : "Should return same ID";
        System.out.println("PASS: exact duplicate detection");

        // Test 2: near-duplicate detection
        String thought2 = "a machine identifies an input by partially destroying them";
        ThoughtNovelty.NoveltyResult r3 = novelty.register(thought2, "test", "recipe3", 1);
        assert r3.isNovel() : "Near-duplicate should still be novel";
        assert r3.nearDuplicateReason().isPresent() : "Should have near-duplicate reason";
        System.out.println("PASS: near-duplicate reason: " + r3.nearDuplicateReason().get());

        // Test 3: revisit
        boolean revisited = novelty.revisit(id1);
        assert revisited : "Revisit should succeed";
        List<String> recent = novelty.recentIds();
        assert recent.get(recent.size() - 1).equals(id1) : "Revisited ID should be most recent";
        System.out.println("PASS: explicit revisit");

        // Test 4: branching via GenomeLineage
        GenomeLineage lineage = novelty.lineage();
        GenomeLineage.Specimen branch = lineage.branch("branch-recipe", 7);
        String branchThought = "a machine identifies an input by partially destroying them (branch)";
        ThoughtNovelty.NoveltyResult r4 = novelty.register(branchThought, List.of(branch.id()), "test", "branch-recipe", 7);
        assert r4.isNovel() : "Branch thought should be novel";
        assert !r4.isExactDuplicate() : "Not exact duplicate";
        System.out.println("PASS: branching");

        // Test 5: bounded recent history
        ThoughtNovelty smallNovelty = new ThoughtNovelty(100, 3, 0.7);
        String[] thoughts = {"A", "B", "C", "D"};
        String[] ids = new String[4];
        for (int i = 0; i < 4; i++) {
            ThoughtNovelty.NoveltyResult r = smallNovelty.register(thoughts[i], "test", "r" + i, i);
            ids[i] = r.id();
        }
        List<String> recentIds = smallNovelty.recentIds();
        assert recentIds.size() == 3 : "Recent history should be bounded to 3";
        assert recentIds.contains(ids[1]) : "Should contain B";
        assert recentIds.contains(ids[2]) : "Should contain C";
        assert recentIds.contains(ids[3]) : "Should contain D";
        assert !recentIds.contains(ids[0]) : "Should have evicted A";
        System.out.println("PASS: bounded recent history");

        // Test 6: near-duplicate threshold
        ThoughtNovelty strictNovelty = new ThoughtNovelty(100, 10, 0.9);
        String t1 = "hello world foo bar";
        String t2 = "hello world foo baz";
        strictNovelty.register(t1, "test", "r1", 1);
        ThoughtNovelty.NoveltyResult r5 = strictNovelty.register(t2, "test", "r2", 2);
        assert !r5.nearDuplicateReason().isPresent() : "Should not be near-duplicate at 0.9 threshold";
        System.out.println("PASS: near-duplicate threshold");

        System.out.println("ALL TESTS PASSED");
    }
}
