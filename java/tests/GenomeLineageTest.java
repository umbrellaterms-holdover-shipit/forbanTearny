import capabilities.GenomeLineage;
import capabilities.GenomeLineage.Specimen;
import java.util.List;
import java.util.ArrayList;
import java.util.Arrays;

public class GenomeLineageTest {
    public static void main(String[] args) {
        // Test 1: Ambiguous field boundaries - encode length-delimited
        // source='a', recipe='bc' should NOT collide with source='ab', recipe='c'
        GenomeLineage lg = new GenomeLineage(100);
        Specimen s1 = lg.addSpecimen(new byte[]{1}, List.of(), "a", "bc", 0);
        Specimen s2 = lg.addSpecimen(new byte[]{1}, List.of(), "ab", "c", 0);
        assert !s1.id().equals(s2.id()) : "Ambiguous fields should produce different IDs";
        System.out.println("PASS: ambiguous field boundaries produce different IDs");

        // Test 2: Parent order matters for distinct recipe lineage
        Specimen parentA = lg.addSpecimen(new byte[]{1}, List.of(), "src", "parentA", 0);
        Specimen parentB = lg.addSpecimen(new byte[]{2}, List.of(), "src", "parentB", 0);
        Specimen childAB = lg.addSpecimen(new byte[]{3}, List.of(parentA.id(), parentB.id()), "src", "child", 0);
        Specimen childBA = lg.addSpecimen(new byte[]{3}, List.of(parentB.id(), parentA.id()), "src", "child", 0);
        assert !childAB.id().equals(childBA.id()) : "Parent order should produce different IDs";
        System.out.println("PASS: parent order produces distinct IDs");

        // Test 3: Exact duplicate insertion returns existing specimen
        GenomeLineage dedup = new GenomeLineage(100);
        Specimen orig = dedup.addSpecimen(new byte[]{5,6}, List.of(), "dupSrc", "dupRecipe", 42);
        Specimen dup = dedup.addSpecimen(new byte[]{5,6}, List.of(), "dupSrc", "dupRecipe", 42);
        assert orig.id().equals(dup.id()) : "Duplicate insertion should return same ID";
        assert dedup.size() == 1 : "Duplicate should not increase size";
        // verify dedup returns the original instance reference
        assert orig == dup : "Duplicate should return original instance";
        System.out.println("PASS: exact duplicate insertion deduplicates");

        // Test 4: Snapshot isolation - all() returns immutable copy
        GenomeLineage snap = new GenomeLineage(10);
        snap.addRoot(new byte[]{1}, "snap", "r1", 0);
        List<Specimen> firstView = snap.all();
        snap.branch("r2", 1);
        List<Specimen> secondView = snap.all();
        assert firstView.size() == 1 : "Snapshot before branch should have 1";
        assert secondView.size() == 2 : "Snapshot after branch should have 2";
        assert !firstView.equals(secondView) : "Snapshots should be isolated";
        // Ensure returned list is immutable
        try {
            firstView.add(null);
            throw new AssertionError("all() should return unmodifiable list");
        } catch (UnsupportedOperationException e) {
            // expected
        }
        System.out.println("PASS: snapshot isolation works");

        // Test 5: Cap behavior
        GenomeLineage capTest = new GenomeLineage(3);
        capTest.addRoot(new byte[]{1}, "a", "r", 0);
        capTest.branch("b", 1);
        capTest.addSpecimen(new byte[]{2}, List.of(), "c", "d", 0);
        boolean capCaught = false;
        try {
            capTest.addSpecimen(new byte[]{3}, List.of(), "e", "f", 0);
        } catch (IllegalStateException e) {
            capCaught = true;
        }
        assert capCaught : "Should throw when cap reached";
        System.out.println("PASS: cap enforcement works");

        // Test 6: Bound checks for bytes, source, recipe lengths
        // Individual genome bytes limit (MAX_BYTES = 8192)
        boolean bytesTooBig = false;
        try {
            lg.addSpecimen(new byte[8193], List.of(), "src", "recipe", 0);
        } catch (IllegalArgumentException e) {
            bytesTooBig = true;
        }
        assert bytesTooBig : "Should reject bytes exceeding MAX_BYTES";

        // Source too long
        boolean srcTooLong = false;
        try {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 257; i++) sb.append('x');
            lg.addSpecimen(new byte[]{1}, List.of(), sb.toString(), "r", 0);
        } catch (IllegalArgumentException e) {
            srcTooLong = true;
        }
        assert srcTooLong : "Should reject source exceeding MAX_SOURCE_LENGTH";

        // Recipe too long
        boolean recipeTooLong = false;
        try {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 257; i++) sb.append('y');
            lg.addSpecimen(new byte[]{1}, List.of(), "s", sb.toString(), 0);
        } catch (IllegalArgumentException e) {
            recipeTooLong = true;
        }
        assert recipeTooLong : "Should reject recipe exceeding MAX_RECIPE_LENGTH";

        System.out.println("PASS: bound checks work");

        // Test 7: Total retained bytes cap (MAX_TOTAL_BYTES = 65536)
        GenomeLineage totalTest = new GenomeLineage(100);
        totalTest.addSpecimen(new byte[64000], List.of(), "src", "r", 0);
        boolean totalCaught = false;
        try {
            totalTest.addSpecimen(new byte[2000], List.of(), "src2", "r2", 0);
        } catch (IllegalArgumentException e) {
            totalCaught = true;
        }
        assert totalCaught : "Should reject when total bytes would exceed MAX_TOTAL_BYTES";
        // But a small addition should work
        totalTest.addSpecimen(new byte[1000], List.of(), "src3", "r3", 0);
        assert totalTest.size() == 2 : "Should allow addition when total within limit";
        System.out.println("PASS: total retained bytes bound works");

        // Test 8: Navigation API preserved
        GenomeLineage nav = new GenomeLineage(10);
        Specimen navRoot = nav.addRoot(new byte[]{1,2}, "nav", "root", 10);
        Specimen navB1 = nav.branch("b1", 20);
        assert nav.current().id().equals(navB1.id());
        boolean backed = nav.back();
        assert backed && nav.current().id().equals(navRoot.id());
        boolean forwarded = nav.forward();
        assert forwarded && nav.current().id().equals(navB1.id());
        System.out.println("PASS: navigation API works");

        // Test 9: Null source and recipe handling
        GenomeLineage nullTest = new GenomeLineage(10);
        Specimen nullSrc = nullTest.addSpecimen(new byte[]{1}, List.of(), null, "r", 0);
        Specimen nullRecipe = nullTest.addSpecimen(new byte[]{2}, List.of(), "s", null, 0);
        Specimen bothNull = nullTest.addSpecimen(new byte[]{3}, List.of(), null, null, 0);
        assert nullSrc.source() == null : "Null source should be preserved";
        assert nullRecipe.recipe() == null : "Null recipe should be preserved";
        assert bothNull.source() == null && bothNull.recipe() == null : "Both null should be preserved";
        System.out.println("PASS: null source/recipe handling works");

        System.out.println("\nAll GenomeLineage tests passed.");
    }
}
