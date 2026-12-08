package maritime;

import java.io.*;
import java.util.*;

/** Crafting changes form, not genomes. Stock and definitions live in the
 * inventory snapshot, alongside the world's authoritative raw material stock.
 * Menu reservations are transient and never consume raw matter. */
final class Craft05 {
    record Role(String name,int quantity){}
    record Recipe(String name,List<Role> roles){}
    record Ingredient(String role,int material,int quantity){}
    record Part(String recipe,List<Ingredient> ingredients){
        Part{ingredients=List.copyOf(ingredients);}
        double mass(MaritimeAge.World w){double n=0;for(var i:ingredients)n+=(double)w.materials.get(i.material).genome.size*i.quantity;return n;}
    }
    static final List<Recipe> RECIPES=List.of(
        new Recipe("Post",List.of(new Role("Structural",2))),
        new Recipe("Crossbar",List.of(new Role("Structural",3))),
        new Recipe("Panel",List.of(new Role("Surface",3),new Role("Frame",1))),
        new Recipe("Hinge",List.of(new Role("Housing",2),new Role("Pin",1))),
        new Recipe("Rudder",List.of(new Role("Blade",3),new Role("Shaft",2))),
        new Recipe("Lever",List.of(new Role("Handle",2),new Role("Pivot",1)))
    );
    final ArrayList<Part> parts=new ArrayList<>();
    final Map<Part,Integer> ids=new HashMap<>();
    final TreeMap<Integer,Integer> stock=new TreeMap<>();
    int recipeIndex,activeRole;
    final int[] material=new int[3],count=new int[3];
    Craft05(){parts.add(null);}
    Recipe recipe(){return RECIPES.get(recipeIndex);}
    Part part(int id){return parts.get(id);}
    boolean missing(int id,MaritimeAge.World w){return parts.get(id).ingredients().stream().anyMatch(i->w.missing(i.material()));}
    void pruneMissing(MaritimeAge.World w){stock.keySet().removeIf(id->missing(id,w));}
    int reserved(int id){int n=0;if(id!=0)for(int i=0;i<count.length;i++)if(material[i]==id)n+=count[i];return n;}
    void clear(){Arrays.fill(material,0);Arrays.fill(count,0);activeRole=0;}
    void selectRecipe(int index,MaritimeInventory inv,MaritimeAge.World w){
        if(index<0||index>=RECIPES.size())return;
        clear();recipeIndex=index;inv.sync(w);
    }
    void clearRole(int i,MaritimeInventory inv,MaritimeAge.World w){
        material[i]=count[i]=0;inv.sync(w);
    }
    void assign(int id,int amount,MaritimeInventory inv,MaritimeAge.World w){
        if(id<=0||id>=w.materials.size()||amount<=0)return;
        int i=activeRole;
        if(i<0||i>=recipe().roles.size())throw new IllegalStateException("Choose an ingredient role");
        int old=material[i]==id?count[i]:0;
        int free=inv.available(w,id);
        int add=Math.min(Math.min(amount,MaritimeInventory.LIMIT-old),free);
        if(add<=0)throw new IllegalStateException("No unreserved material or ingredient slot is full");
        material[i]=id;count[i]=old+add;inv.sync(w);
    }
    int maximum(){
        int max=MaritimeInventory.LIMIT;
        for(int i=0;i<recipe().roles.size();i++)max=Math.min(max,count[i]/recipe().roles.get(i).quantity);
        return max;
    }
    int craft(int n,MaritimeInventory inv,MaritimeAge.World w){
        if(n<1||n>maximum())throw new IllegalStateException("Not enough assigned ingredients");
        var ingredients=new ArrayList<Ingredient>();var consume=new TreeMap<Integer,Integer>();
        for(int i=0;i<recipe().roles.size();i++){
            var role=recipe().roles.get(i);ingredients.add(new Ingredient(role.name,material[i],role.quantity));
            consume.merge(material[i],Math.multiplyExact(n,role.quantity),Math::addExact);
        }
        for(var e:consume.entrySet())if(inv.unreserved(w,e.getKey())<e.getValue())throw new IllegalStateException("Ingredients no longer available");
        var p=new Part(recipe().name,ingredients);
        Integer existing=ids.get(p);int id=existing==null?parts.size():existing;
        int total=Math.addExact(stock.getOrDefault(id,0),n);
        if(existing==null&&id>=1_000_000)throw new IllegalStateException("Component identity limit reached");
        // All arithmetic and ownership checks precede the transaction.
        for(var e:consume.entrySet())w.give(e.getKey(),-e.getValue());
        for(int i=0;i<ingredients.size();i++){count[i]-=n*ingredients.get(i).quantity;if(count[i]==0)material[i]=0;}
        if(existing==null){parts.add(p);ids.put(p,id);}
        stock.put(id,total);inv.sync(w);return id;
    }
    void dismantle(int id,int n,MaritimeInventory inv,MaritimeAge.World w){
        int owned=stock.getOrDefault(id,0);
        if(n<=0||n>owned)throw new IllegalStateException("Not enough components");
        var give=new TreeMap<Integer,Integer>();
        for(var i:part(id).ingredients)give.merge(i.material,Math.multiplyExact(i.quantity,n),Math::addExact);
        for(var e:give.entrySet())Math.addExact(w.count(e.getKey()),e.getValue());
        for(var e:give.entrySet())w.give(e.getKey(),e.getValue());
        if(n==owned)stock.remove(id);else stock.put(id,owned-n);
        inv.sync(w);
    }
    void write(DataOutputStream o)throws IOException{
        o.writeInt(parts.size()-1);
        for(int id=1;id<parts.size();id++){
            Part p=parts.get(id);o.writeUTF(p.recipe);o.writeInt(p.ingredients.size());
            for(var i:p.ingredients){o.writeUTF(i.role);o.writeInt(i.material);o.writeInt(i.quantity);}
            o.writeInt(stock.getOrDefault(id,0));
        }
    }
    void read(DataInputStream in,MaritimeAge.World w)throws IOException{
        int n=in.readInt();if(n<0||n>=1_000_000)throw new IOException("Component catalogue size");
        for(int id=1;id<=n;id++){
            String name=in.readUTF();int roles=in.readInt();
            if(name.isBlank()||roles<1||roles>32)throw new IOException("Invalid component recipe");
            var ingredients=new ArrayList<Ingredient>();var names=new HashSet<String>();
            for(int i=0;i<roles;i++){
                String role=in.readUTF();int m=in.readInt(),q=in.readInt();
                if(role.isBlank()||!names.add(role)||m<1||m>=w.materials.size()||q<1||q>MaritimeInventory.LIMIT)throw new IOException("Invalid component ingredient");
                ingredients.add(new Ingredient(role,m,q));
            }
            int c=in.readInt();if(c<0)throw new IOException("Invalid component stock");
            var p=new Part(name,ingredients);if(ids.put(p,id)!=null)throw new IOException("Duplicate component identity");
            parts.add(p);if(c>0)stock.put(id,c);
        }
    }
}
