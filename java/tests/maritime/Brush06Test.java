package maritime;

import java.util.*;

public final class Brush06Test {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    static List<Integer> neighbors(int x){return List.of(x-1,x+1);}
    public static void main(String[] args){
        check(Brush06.limit(0)==1&&Brush06.limit(1)==8&&Brush06.limit(2)==32&&Brush06.limit(3)==1,"brush modes");
        var order=Brush06.walk(0,8,Brush06Test::neighbors,(x,p)->true);
        check(order.equals(List.of(0,-1,1,-2,2,-3,3,-4)),"deterministic breadth first");
        check(Brush06.walk(0,32,Brush06Test::neighbors,(x,p)->x>=-1&&x<=1).equals(List.of(0,-1,1)),"blocked sites stop growth");
        check(Brush06.walk(0,8,Brush06Test::neighbors,(x,p)->x!=0).isEmpty(),"blocked seed");
        var visited=new HashSet<Integer>();
        var connected=Brush06.walk(0,32,Brush06Test::neighbors,(x,p)->{
            check(p==null?x==0:visited.contains(p)&&Math.abs(x-p)==1,"accepted parent");
            check(visited.add(x),"no duplicate mutation");return true;
        });
        check(connected.size()==32&&visited.size()==32,"bounded connected operation");
        System.out.println("Brush06 traversal tests passed.");
    }
}
