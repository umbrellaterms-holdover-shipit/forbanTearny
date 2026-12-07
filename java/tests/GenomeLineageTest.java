import capabilities.GenomeLineage;
import capabilities.GenomeLineage.Specimen;
import java.util.List;

public class GenomeLineageTest {
    public static void main(String[] args) {
        // Test branching
        GenomeLineage lineage = new GenomeLineage(10);
        Specimen root = lineage.addRoot(new byte[]{1,2,3}, "test", "root", 0);
        assert root.parentIds().isEmpty() : "Root should have no parents";
        Specimen branch1 = lineage.branch("branch1", 42);
        assert branch1.parentIds().size() == 1 : "Branch should have one parent";
        assert branch1.parentIds().get(0).equals(root.id()) : "Parent should be root";
        assert lineage.current().id().equals(branch1.id()) : "Current should be branch1";
        boolean backed = lineage.back();
        assert backed : "back() should succeed";
        assert lineage.current().id().equals(root.id()) : "After back, current should be root";

        // Test mutation isolation: branch again from root, ensure original branch unchanged
        Specimen branch2 = lineage.branch("branch2", 99);
        assert !branch2.id().equals(branch1.id()) : "Different branch should have different id";
        assert lineage.current().id().equals(branch2.id()) : "Current should be branch2";
        // Check that branch1 still exists and is unchanged
        boolean selected = lineage.select(branch1.id());
        assert selected : "Should select branch1";
        assert lineage.current().bytes().length == 3 : "branch1 bytes unchanged";
        assert lineage.current().recipe().equals("branch1") : "branch1 recipe unchanged";

        // Test invalid parent
        boolean caught = false;
        try {
            lineage.addSpecimen(new byte[]{4}, List.of("nonexistent"), "test", "bad", 0);
        } catch (IllegalArgumentException e) {
            caught = true;
        }
        assert caught : "Should throw on invalid parent";

        // Test cap
        GenomeLineage small = new GenomeLineage(2);
        small.addRoot(new byte[]{1}, "a", "r", 0);
        small.branch("b", 1);
        boolean capCaught = false;
        try {
            small.branch("c", 2);
        } catch (IllegalStateException e) {
            capCaught = true;
        }
        assert capCaught : "Should throw when cap reached";

        System.out.println("All GenomeLineage tests passed.");
    }
}
